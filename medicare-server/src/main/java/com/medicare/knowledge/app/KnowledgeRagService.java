package com.medicare.knowledge.app;

import com.medicare.ai.kernel.AiEndpoints;
import com.medicare.ai.kernel.AiHttpClients;
import com.medicare.ai.kernel.AiHttpRetry;
import com.medicare.ai.policy.AiAvailability;
import com.medicare.ai.policy.AiExternalPolicy;
import com.medicare.knowledge.domain.KnowledgeAcl;
import com.medicare.knowledge.domain.KnowledgeAclPrincipal;
import com.medicare.knowledge.domain.KnowledgeReviewStatus;
import com.medicare.knowledge.domain.KnowledgeScope;
import com.medicare.knowledge.infra.KnowledgeDepartmentLookup;
import com.medicare.platform.security.CurrentUser;
import com.medicare.platform.security.CurrentUserProvider;
import com.medicare.platform.security.Role;
import com.medicare.ai.rag.DocumentTextExtractionService;
import com.medicare.ai.rag.LiveBusinessContextService;
import com.medicare.ai.rag.RagService;
import com.medicare.ai.rag.RerankService;
import com.medicare.ai.rag.VectorStoreService;
import com.medicare.common.CitationCleaner;
import com.fasterxml.jackson.databind.JsonNode;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.medicare.config.AiProperties;
import com.medicare.config.AiTaskExecutorConfig.AiTaskExecutors;
import com.medicare.dto.AiChatResponse;
import com.medicare.knowledge.api.KnowledgeDocumentContentResponse;
import org.springframework.util.StringUtils;
import com.medicare.knowledge.api.KnowledgeDocumentResponse;
import com.medicare.knowledge.api.KnowledgeSystemUploadBatchResponse;
import com.medicare.knowledge.api.KnowledgeUploadResponse;
import com.medicare.dto.RagQueryRequest;
import com.medicare.dto.RagReindexResponse;
import com.medicare.dto.RagSyncResponse;
import com.medicare.dto.VectorRecord;
import com.medicare.knowledge.domain.KnowledgeChunk;
import com.medicare.knowledge.domain.KnowledgeDocument;
import com.medicare.exception.BusinessException;
import com.medicare.knowledge.infra.KnowledgeChunkRepository;
import com.medicare.knowledge.infra.KnowledgeDocumentRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClient;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 知识库索引/检索实现（S11 从 {@code com.medicare.ai.rag.RagService} 下沉到 knowledge 模块）。
 * <p>
 * 对外只暴露 {@link RagService} 端口（检索/重建），文档管理（上传/更新/删除/列表）留在 knowledge 内部；
 * 检索结果统一用 {@link KnowledgeAcl#canRetrieve} 过滤：未 APPROVED 或当前请求用户不可见的文档分块
 * 一律不返回。<b>ACL 判定只调用 KnowledgeAcl，本类不再复制 scope/owner/科室规则。</b>
 * <p>
 * 异步线程（AI 流式回答）没有 SecurityContext：按匿名主体只放行 PUBLIC 文档（fail-closed 退化），
 * 这是为避免「异步线程静默拿到全量」而做的取舍，见 {@link KnowledgeAclPrincipal#anonymous()}。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class KnowledgeRagService implements RagService {

    private static final int MAX_KEYWORD_TERMS = 10;
    private static final int CHUNK_SIZE = 1800;
    private static final int CHUNK_OVERLAP = 240;
    private static final String INDEX_VERSION = "rag-v3-bailian-embedding-v4";
    private static final String USER_UPLOAD_PREFIX = "uploads/";
    private static final String ASSISTANT_UPLOAD_PREFIX = "assistant-uploads/";
    private static final String SYSTEM_UPLOAD_PREFIX = "system-uploads/";
    private static final String RESTRICTED_DIR = "restricted/";
    private static final String SENSITIVITY_RESTRICTED = "RESTRICTED";
    private static final Pattern SYSTEM_UPLOAD_TITLE_PATTERN = Pattern.compile("^SYS-?(\\d{3})\\s+-\\s+.*");

    /** 同一问题在短时间内重复提问时复用向量，少一次外部 embedding 调用。 */
    private final Cache<String, List<Double>> queryEmbeddingCache = Caffeine.newBuilder()
            .maximumSize(300)
            .expireAfterWrite(Duration.ofMinutes(10))
            .build();

    private final KnowledgeDocumentRepository documentRepository;
    private final KnowledgeChunkRepository chunkRepository;
    private final AiProperties aiProperties;
    private final RestClient.Builder restClientBuilder;
    private final DocumentTextExtractionService documentTextExtractionService;
    private final LiveBusinessContextService liveBusinessContextService;
    private final AiTaskExecutors aiTaskExecutors;
    private final VectorStoreService vectorStoreService;
    private final RerankService rerankService;
    private final TransactionTemplate transactionTemplate;
    private final AiExternalPolicy aiExternalPolicy;
    private final CurrentUserProvider currentUserProvider;
    private final KnowledgeDepartmentLookup knowledgeDepartmentLookup;

    /** 上传/索引时写入的新文档 ACL；只在「文档首次创建」时生效，更新内容不改变归属与可见性。 */
    record UploadAcl(KnowledgeScope scope, Long ownerId, Long departmentId,
                     KnowledgeReviewStatus reviewStatus) {
    }

    /** 系统重建/系统上传：系统文档对所有登录用户可见，归属记到操作者，上传即 APPROVED。 */
    static UploadAcl systemAcl(Long uploadedBy) {
        return new UploadAcl(KnowledgeScope.PUBLIC, uploadedBy, null, KnowledgeReviewStatus.APPROVED);
    }

    /** AI 助手上传：固定 PRIVATE，只有上传者本人可见（个人临时文件不进入全员知识库）。 */
    static UploadAcl assistantAcl(Long uploadedBy, Long departmentId) {
        return new UploadAcl(KnowledgeScope.PRIVATE, uploadedBy, departmentId, KnowledgeReviewStatus.APPROVED);
    }

    @Transactional(readOnly = true)
    public KnowledgeDocumentContentResponse getDocument(Long id) {
        KnowledgeDocument document = documentRepository.findById(id)
                .orElseThrow(() -> new BusinessException(404, "文档不存在"));
        String content = buildDocumentContent(document.getId());
        boolean isSystem = isSystemSourcePath(document.getSourcePath());
        return KnowledgeDocumentContentResponse.builder()
                .id(document.getId())
                .filename(document.getTitle())
                .sourcePath(document.getSourcePath())
                .sourceType(document.getSourceType())
                .content(content)
                .chunkCount(document.getChunkCount())
                .status(document.getStatus())
                .isSystem(isSystem)
                .uploadedBy(document.getUploadedBy())
                .createTime(document.getCreateTime())
                .updateTime(document.getUpdateTime())
                .build();
    }

    @Transactional
    public void deleteDocument(Long id, boolean allowSystem) {
        KnowledgeDocument document = documentRepository.findById(id)
                .orElseThrow(() -> new BusinessException(404, "文档不存在"));
        boolean isSystem = isSystemSourcePath(document.getSourcePath());
        if (isSystem && !allowSystem) {
            throw new BusinessException(403, "系统内置文档不可删除");
        }
        List<KnowledgeChunk> chunks = chunkRepository.findByDocumentId(document.getId());
        List<String> vectorIds = chunks.stream().map(KnowledgeChunk::getVectorId).filter(Objects::nonNull).toList();
        if (!vectorIds.isEmpty()) {
            try {
                // 先删向量、成功后再删关系库：向量删失败时文档仍可检索/重试删除，不会留下被吞掉的外部残留
                vectorStoreService.deleteVectors(vectorIds);
            } catch (Exception e) {
                log.error("删除文档向量失败，保留关系库数据以便重试: id={}", id, e);
                throw new BusinessException(502, "删除文档向量失败，请稍后重试");
            }
        }
        chunkRepository.deleteByDocumentId(document.getId());
        documentRepository.delete(document);
        log.info("知识库文档已删除: id={}, title={}", id, document.getTitle());
    }

    public KnowledgeDocumentResponse updateDocument(Long id, String content, boolean allowSystem) {
        if (content == null || content.isBlank()) {
            throw new BusinessException(400, "文档内容不能为空");
        }
        KnowledgeDocument document = documentRepository.findById(id)
                .orElseThrow(() -> new BusinessException(404, "文档不存在"));
        String sourcePath = document.getSourcePath();
        boolean isSystem = isSystemSourcePath(sourcePath);
        if (isSystem && !allowSystem) {
            throw new BusinessException(403, "系统内置文档不可编辑");
        }
        String sourceType = document.getSourceType();
        String title = document.getTitle();
        Path systemFile = null;
        String previousSource = null;
        if (isSystem) {
            systemFile = resolveSystemSourceFile(sourcePath);
            try {
                previousSource = Files.exists(systemFile) ? Files.readString(systemFile, StandardCharsets.UTF_8) : null;
            } catch (Exception e) {
                throw new BusinessException(422, "读取系统源文件失败：" + e.getMessage());
            }
            writeSystemSourceFile(sourcePath, content);
        }
        try {
            IndexResult result = indexContent(title, sourcePath, sourceType, content, true, null);
            return KnowledgeDocumentResponse.builder()
                    .id(document.getId())
                    .filename(title)
                    .sourcePath(sourcePath)
                    .sourceType(sourceType)
                    .chunkCount(result.chunkCount())
                    .status(1)
                    .updateTime(document.getUpdateTime())
                    .build();
        } catch (BusinessException e) {
            restoreSourceFile(systemFile, previousSource);
            throw e;
        } catch (Exception e) {
            restoreSourceFile(systemFile, previousSource);
            throw new BusinessException(422, "文档更新失败：" + e.getMessage());
        }
    }

    /** 索引失败时把系统源文件恢复为改写前的内容，避免磁盘文本与已回滚的索引不一致 */
    private void restoreSourceFile(Path file, String previous) {
        if (file == null || previous == null) {
            return;
        }
        try {
            Files.writeString(file, previous, StandardCharsets.UTF_8);
        } catch (Exception e) {
            log.error("恢复系统源文件失败: {}", file, e);
        }
    }

    private Path resolveSystemSourceFile(String sourcePath) {
        return resolveProjectRoot().resolve(sourcePath);
    }

    private void writeSystemSourceFile(String sourcePath, String content) {
        Path file = resolveSystemSourceFile(sourcePath);
        try {
            Files.writeString(file, content, StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new BusinessException(422, "写入系统源文件失败：" + e.getMessage());
        }
    }

    private Path resolveProjectRoot() {
        Path current = Path.of(System.getProperty("user.dir")).toAbsolutePath();
        if (current.getFileName() != null && "medicare-server".equals(current.getFileName().toString())) {
            Path parent = current.getParent();
            return parent == null ? current : parent;
        }
        if (current.resolve("medicare-server").toFile().exists()) {
            return current;
        }
        Path parent = current.getParent();
        return parent == null ? current : parent;
    }

    private String buildDocumentContent(Long documentId) {
        List<KnowledgeChunk> chunks = new ArrayList<>(chunkRepository.findByDocumentId(documentId));
        if (chunks.isEmpty()) {
            return "";
        }
        chunks.sort(Comparator.comparingInt(KnowledgeChunk::getChunkIndex));
        StringBuilder sb = new StringBuilder();
        for (KnowledgeChunk chunk : chunks) {
            if (sb.length() > 0) sb.append("\n\n");
            sb.append(chunk.getContent());
        }
        return sb.toString();
    }

    /**
     * 清空所有系统文件（含已索引的向量数据），保留用户上传文档。
     */
    public void clearSystemDocuments() {
        List<KnowledgeChunk> systemChunks;
        Set<String> systemSourcePaths = new LinkedHashSet<>();
        try {
            systemChunks = chunkRepository.findAllSystemChunks();
            systemSourcePaths.addAll(chunkRepository.findAllSystemSourcePaths());
            systemSourcePaths.addAll(documentRepository.findAllSystemSourcePaths());
        } catch (Exception e) {
            log.error("读取系统文档索引失败: {}", e.getMessage(), e);
            throw new BusinessException(500, "读取系统文件索引失败：" + e.getMessage());
        }

        List<String> vectorIds = systemChunks.stream()
                .map(KnowledgeChunk::getVectorId)
                .filter(Objects::nonNull)
                .filter(id -> !id.isBlank())
                .distinct()
                .toList();
        deleteSystemVectors(vectorIds, systemSourcePaths);

        try {
            transactionTemplate.executeWithoutResult(status -> {
                int chunks = chunkRepository.deleteAllSystemChunks();
                int docs = documentRepository.deleteAllSystemDocuments();
                log.info("已删除系统文档 {} 条、分块 {} 条", docs, chunks);
            });
        } catch (Exception e) {
            log.error("清空关系库系统文档失败: {}", e.getMessage(), e);
            throw new BusinessException(422, "清空系统文件失败：" + e.getMessage());
        }
        log.info("已清空所有系统知识库文档及向量索引");
    }

    private void deleteSystemVectors(List<String> vectorIds, Collection<String> sourcePaths) {
        if (!vectorIds.isEmpty()) {
            try {
                vectorStoreService.deleteVectors(vectorIds);
            } catch (Exception e) {
                log.warn("按 vectorId 删除系统向量失败，继续按 sourcePath 清理: {}", e.getMessage());
            }
        }
        List<String> cleanedSourcePaths = sourcePaths.stream()
                .filter(Objects::nonNull)
                .filter(path -> !path.isBlank())
                .distinct()
                .toList();
        if (!cleanedSourcePaths.isEmpty()) {
            try {
                vectorStoreService.deleteVectorsBySourcePaths(cleanedSourcePaths);
            } catch (Exception e) {
                log.warn("按 sourcePath 删除系统向量失败，继续清空关系库系统索引: {}", e.getMessage());
            }
        }
    }

    @Override
    public RagReindexResponse reindex(Path projectRoot, Long uploadedBy) {
        if (aiExternalPolicy.isDegraded(aiProperties)) {
            // 降级时重建需要 embedding，直接返回可读原因（422，不是 500），不发起外呼。
            throw new BusinessException(422, "AI 服务暂时不可用，无法生成向量索引，知识库重建已跳过。请稍后重试。");
        }
        // 1. 清空向量数据库与关系库中的旧系统文档
        clearSystemDocuments();

        List<Path> files = collectKnowledgeFiles(projectRoot);

        // 2. 文件级索引保持顺序执行，避免占满 vectorExecutor 后内部 embedding 任务无可用线程。
        // 系统文件统一编号 SYS-001 起，与上传系统文件格式保持一致。
        int documents = 0;
        int chunks = 0;
        int sequence = 1;
        List<String> failures = new ArrayList<>();
        for (Path file : files) {
            try {
                String title = String.format("SYS-%03d - %s", sequence++, file.getFileName());
                IndexResult result = indexSystemFile(projectRoot, file, title, uploadedBy, true);
                if (result.updated()) documents++;
                chunks += result.chunkCount();
            } catch (Exception e) {
                failures.add(file.getFileName() + ": " + e.getMessage());
                log.warn("知识库文档处理失败: {}", file, e);
            }
        }

        if (!failures.isEmpty()) {
            throw new BusinessException(422, "知识库重建失败，失败文件数 " + failures.size()
                    + "：" + String.join("；", failures.stream().limit(3).toList()));
        }

        return RagReindexResponse.builder()
                .documentCount(documents)
                .chunkCount(chunks)
                .message("知识库重建完成")
                .build();
    }

    private IndexResult indexSystemFile(Path projectRoot, Path file, String title, Long uploadedBy,
                                        boolean forceUpdate) {
        try {
            String content = normalizeContent(file, Files.readString(file, StandardCharsets.UTF_8));
            if (content.isBlank()) {
                return new IndexResult(false, 0, 0, 0);
            }
            String sourcePath = normalizePath(projectRoot.relativize(file).toString());
            return indexContent(title, sourcePath, resolveSourceType(file), content, forceUpdate, systemAcl(uploadedBy));
        } catch (Exception e) {
            throw new RuntimeException("知识库文档处理失败: " + file, e);
        }
    }

    /**
     * 增量同步 systemRAGFiles：文件级按内容哈希跳过未变化文件，变化文件内再按分块内容复用已有向量，
     * 即只对新增/改动的分块调用 embedding；目录中已删除文件对应的索引会被清理。
     * 用于「新增一个 PDF」场景，避免把已有文件与未变化分块全部重算。
     */
    @Override
    public RagSyncResponse syncSystemFiles(Path projectRoot, Long uploadedBy) {
        if (aiExternalPolicy.isDegraded(aiProperties)) {
            throw new BusinessException(422, "AI 服务暂时不可用，无法生成向量索引，增量同步已跳过。");
        }
        List<Path> files = collectKnowledgeFiles(projectRoot);
        String ragPrefix = normalizePath(projectRoot.relativize(projectRoot.resolve("systemRAGFiles")).toString()) + "/";
        List<KnowledgeDocument> activeDocs = documentRepository.findByStatus(1);
        Map<String, KnowledgeDocument> existingByPath = new LinkedHashMap<>();
        Set<String> reservedTitles = new HashSet<>();
        Map<Integer, List<KnowledgeDocument>> docsBySequence = new HashMap<>();
        for (KnowledgeDocument doc : activeDocs) {
            String path = normalizePath(doc.getSourcePath());
            if (doc.getTitle() != null) {
                int sequenceNo = extractSystemUploadSequence(doc.getTitle());
                if (sequenceNo > 0) {
                    docsBySequence.computeIfAbsent(sequenceNo, key -> new ArrayList<>()).add(doc);
                }
            }
            if (path.startsWith(ragPrefix)) {
                existingByPath.put(path, doc);
            } else if (doc.getTitle() != null) {
                reservedTitles.add(doc.getTitle());
            }
        }
        // 历史遗留的 SYS 编号重复：同一编号只保留 id 最小的文档，其余 systemRAGFiles 文档本次改号为未占用编号
        Set<Long> forceRenameDocIds = new HashSet<>();
        for (List<KnowledgeDocument> sameSequence : docsBySequence.values()) {
            if (sameSequence.size() <= 1) {
                continue;
            }
            Long keeperId = sameSequence.stream()
                    .map(KnowledgeDocument::getId)
                    .filter(Objects::nonNull)
                    .min(Long::compare)
                    .orElse(null);
            for (KnowledgeDocument doc : sameSequence) {
                boolean managed = existingByPath.get(normalizePath(doc.getSourcePath())) == doc;
                if (managed && !Objects.equals(doc.getId(), keeperId)) {
                    forceRenameDocIds.add(doc.getId());
                }
            }
        }
        int nextSequence = nextSystemUploadSequence();
        int indexed = 0, skipped = 0, removed = 0, chunks = 0, embeddedChunks = 0, reusedChunks = 0;
        List<String> failures = new ArrayList<>();
        Set<String> seenPaths = new HashSet<>();
        for (Path file : files) {
            String sourcePath = normalizePath(projectRoot.relativize(file).toString());
            seenPaths.add(sourcePath);
            KnowledgeDocument existing = existingByPath.get(sourcePath);
            String basename = file.getFileName().toString();
            String title;
            if (existing != null && existing.getTitle() != null && !existing.getTitle().isBlank()
                    && !forceRenameDocIds.contains(existing.getId()) && !reservedTitles.contains(existing.getTitle())) {
                title = existing.getTitle();
            } else {
                // 新文件或标题冲突（历史遗留重号）时分配未占用的编号，已存在文件不因排序变化而改名
                do {
                    title = String.format("SYS-%03d - %s", nextSequence++, basename);
                } while (reservedTitles.contains(title));
            }
            reservedTitles.add(title);
            try {
                IndexResult result = indexSystemFile(projectRoot, file, title, uploadedBy, false);
                if (result.updated()) {
                    indexed++;
                    chunks += result.chunkCount();
                    embeddedChunks += result.embeddedChunks();
                    reusedChunks += result.reusedChunks();
                } else {
                    skipped++;
                }
            } catch (Exception e) {
                failures.add(file.getFileName() + ": " + e.getMessage());
                log.warn("增量同步失败: {}", file, e);
            }
        }
        // 目录中已不存在的文件：删除其向量与分块/文档（只处理 systemRAGFiles 管辖范围，用户上传文档不受影响）
        for (Map.Entry<String, KnowledgeDocument> entry : existingByPath.entrySet()) {
            if (seenPaths.contains(entry.getKey())) {
                continue;
            }
            KnowledgeDocument doc = entry.getValue();
            try {
                List<String> vectorIds = chunkRepository.findByDocumentId(doc.getId()).stream()
                        .map(KnowledgeChunk::getVectorId)
                        .filter(id -> id != null && !id.isBlank())
                        .toList();
                if (!vectorIds.isEmpty()) {
                    vectorStoreService.deleteVectors(vectorIds);
                }
                transactionTemplate.executeWithoutResult(status -> {
                    chunkRepository.deleteByDocumentId(doc.getId());
                    documentRepository.deleteById(doc.getId());
                });
                removed++;
                log.info("增量同步移除已删除文件对应索引: {}", doc.getSourcePath());
            } catch (Exception e) {
                String name = entry.getKey().substring(entry.getKey().lastIndexOf('/') + 1);
                failures.add(name + ": 删除索引失败 " + e.getMessage());
                log.warn("增量同步移除已删除文件失败: {}", entry.getKey(), e);
            }
        }
        if (!failures.isEmpty()) {
            throw new BusinessException(422, "增量同步完成但有失败文件 " + failures.size()
                    + "：" + String.join("；", failures.stream().limit(3).toList()));
        }
        return RagSyncResponse.builder()
                .scanned(files.size())
                .indexed(indexed)
                .skipped(skipped)
                .removed(removed)
                .chunkCount(chunks)
                .embeddedChunks(embeddedChunks)
                .reusedChunks(reusedChunks)
                .message("增量同步完成")
                .build();
    }

    /**
     * 知识库上传（controller 侧限定 ADMIN/SUPER_ADMIN）。
     * <p>
     * v1.0 没有审核 UI，上传即 {@code APPROVED}（F1 已知偏离，见 tasks/plan.md 决策 3）；
     * owner/科室在写入时固化，之后更新内容不改归属。
     *
     * @param scope        可选可见范围，null 走默认 PUBLIC
     * @param departmentId 上传者绑定医生的科室（无绑定为 null）
     */
    public KnowledgeUploadResponse uploadDocument(MultipartFile file, Long uploadedBy,
                                                  KnowledgeScope scope, Long departmentId) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException(400, "请选择要上传的知识库文档");
        }
        String filename = Optional.ofNullable(file.getOriginalFilename()).orElse("document").trim();
        if (filename.isBlank()) {
            filename = "document";
        }
        String content = normalizeUploadedContent(documentTextExtractionService.extractText(file));
        if (content.isBlank()) {
            throw new BusinessException(400, "文档中未解析到可用于知识库的文本内容");
        }
        String sourceType = documentTextExtractionService.resolveSourceType(filename);
        String sourcePath = "uploads/" + System.currentTimeMillis() + "-" + sanitizeFilename(filename);
        UploadAcl acl = new UploadAcl(scope == null ? KnowledgeScope.DEFAULT : scope,
                uploadedBy, departmentId, KnowledgeReviewStatus.APPROVED);
        try {
            IndexResult result = indexContent(filename, sourcePath, sourceType, content, true, acl);
            return KnowledgeUploadResponse.builder()
                    .filename(filename)
                    .sourcePath(sourcePath)
                    .sourceType(sourceType)
                    .chunkCount(result.chunkCount())
                    .message("文档上传并写入知识库成功")
                    .build();
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw new BusinessException(422, "文档写入知识库失败：" + e.getMessage());
        }
    }

    /**
     * AI 助手上传：任何登录用户可用（S11 未收紧该入口），但文档固定 PRIVATE，
     * 只有上传者本人能通过详情/预览/检索看到，避免个人临时文件进入全员知识库。
     */
    public KnowledgeUploadResponse uploadDocumentForAssistant(MultipartFile file, Long uploadedBy, Long departmentId) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException(400, "请选择要上传的文件");
        }
        String filename = Optional.ofNullable(file.getOriginalFilename()).orElse("document").trim();
        if (filename.isBlank()) {
            filename = "document";
        }
        String content = normalizeUploadedContent(documentTextExtractionService.extractText(file));
        if (content.isBlank()) {
            throw new BusinessException(400, "文件中未解析到可用于检索的文本内容");
        }
        String sourceType = documentTextExtractionService.resolveSourceType(filename);
        String sourcePath = "assistant-uploads/" + System.currentTimeMillis() + "-" + sanitizeFilename(filename);
        UploadAcl acl = assistantAcl(uploadedBy, departmentId);
        try {
            IndexResult result = indexContent(filename, sourcePath, sourceType, content, true, acl);
            return KnowledgeUploadResponse.builder()
                    .filename(filename)
                    .sourcePath(sourcePath)
                    .sourceType(sourceType)
                    .chunkCount(result.chunkCount())
                    .message("文件解析完成，已可用于 AI 问答")
                    .build();
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw new BusinessException(422, "文件写入知识库失败：" + e.getMessage());
        }
    }

    public KnowledgeSystemUploadBatchResponse uploadSystemDocuments(List<MultipartFile> files, Path projectRoot, Long uploadedBy) {
        if (files == null || files.isEmpty()) {
            throw new BusinessException(400, "请选择要上传的系统文件");
        }
        int sequence = nextSystemUploadSequence();
        List<KnowledgeUploadResponse> results = new ArrayList<>();
        int successCount = 0;
        int failCount = 0;
        int totalChunkCount = 0;

        for (MultipartFile file : files) {
            if (file == null || file.isEmpty()) {
                continue;
            }
            String filename = Optional.ofNullable(file.getOriginalFilename()).orElse("document").trim();
            try {
                KnowledgeUploadResponse response = processSystemFile(file, projectRoot, sequence++, uploadedBy);
                results.add(response);
                successCount++;
                totalChunkCount += Optional.ofNullable(response.getChunkCount()).orElse(0);
            } catch (BusinessException e) {
                failCount++;
                results.add(KnowledgeUploadResponse.builder()
                        .filename(filename)
                        .message("上传失败：" + e.getMessage())
                        .build());
            } catch (Exception e) {
                failCount++;
                results.add(KnowledgeUploadResponse.builder()
                        .filename(filename)
                        .message("上传失败：" + e.getMessage())
                        .build());
            }
        }

        if (successCount == 0) {
            throw new BusinessException(400, "所有文件上传失败：" + results.get(0).getMessage());
        }

        String message = String.format("成功上传 %d 个系统文件，共 %d 个分块", successCount, totalChunkCount);
        if (failCount > 0) {
            message += String.format("，%d 个文件上传失败", failCount);
        }

        return KnowledgeSystemUploadBatchResponse.builder()
                .totalCount(results.size())
                .successCount(successCount)
                .failCount(failCount)
                .totalChunkCount(totalChunkCount)
                .message(message)
                .files(results)
                .build();
    }

    private KnowledgeUploadResponse processSystemFile(MultipartFile file, Path projectRoot, int sequence, Long uploadedBy) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException(400, "请选择要上传的系统文件");
        }
        String originalFilename = Optional.ofNullable(file.getOriginalFilename()).orElse("document").trim();
        if (originalFilename.isBlank()) {
            originalFilename = "document";
        }
        // 文件夹上传时 originalFilename 可能包含相对路径，取 basename 作为展示标题
        String basename = Path.of(originalFilename).getFileName().toString();
        String content = normalizeUploadedContent(documentTextExtractionService.extractText(file));
        if (content.isBlank()) {
            throw new BusinessException(400, "文件中未解析到可用于检索的文本内容");
        }
        String sourceType = documentTextExtractionService.resolveSourceType(basename);

        Path uploadDir = projectRoot.resolve("system-uploads");
        try {
            Files.createDirectories(uploadDir);
        } catch (IOException e) {
            throw new BusinessException(422, "创建系统文件目录失败：" + e.getMessage());
        }
        // 使用完整相对路径构造唯一保存名，避免不同文件夹下同名文件冲突
        String savedName = System.currentTimeMillis() + "-" + sanitizeFilename(originalFilename);
        Path savedFile = uploadDir.resolve(savedName);
        try {
            file.transferTo(savedFile);
        } catch (IOException e) {
            throw new BusinessException(422, "保存系统文件失败：" + e.getMessage());
        }

        String title = String.format("SYS-%03d - %s", sequence, basename);
        String sourcePath = projectRoot.relativize(savedFile).toString();
        try {
            IndexResult result = indexContent(title, sourcePath, sourceType, content, true, systemAcl(uploadedBy));
            return KnowledgeUploadResponse.builder()
                    .filename(title)
                    .sourcePath(sourcePath)
                    .sourceType(sourceType)
                    .chunkCount(result.chunkCount())
                    .message("系统文件上传并写入知识库成功")
                    .build();
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw new BusinessException(422, "系统文件写入知识库失败：" + e.getMessage());
        }
    }

    private int nextSystemUploadSequence() {
        int maxSequence = documentRepository.findByStatus(1).stream()
                .filter(document -> isSystemUploadDocument(document))
                .mapToInt(document -> extractSystemUploadSequence(document.getTitle()))
                .max()
                .orElse(0);
        return maxSequence + 1;
    }

    private boolean isSystemUploadDocument(KnowledgeDocument document) {
        String sourcePath = document.getSourcePath();
        String title = document.getTitle();
        return (sourcePath != null && sourcePath.startsWith(SYSTEM_UPLOAD_PREFIX))
                || (title != null && SYSTEM_UPLOAD_TITLE_PATTERN.matcher(title).matches());
    }

    private int extractSystemUploadSequence(String title) {
        if (title == null) {
            return 0;
        }
        Matcher matcher = SYSTEM_UPLOAD_TITLE_PATTERN.matcher(title);
        return matcher.matches() ? Integer.parseInt(matcher.group(1)) : 0;
    }

    private String sensitivityOf(String sourcePath) {
        String normalized = sourcePath == null ? "" : sourcePath.replace('\\', '/');
        return normalized.contains("/" + RESTRICTED_DIR) || normalized.startsWith(RESTRICTED_DIR)
                ? SENSITIVITY_RESTRICTED : "NORMAL";
    }

    public boolean isSystemSourcePath(String sourcePath) {
        return sourcePath != null
                && !sourcePath.startsWith(USER_UPLOAD_PREFIX)
                && !sourcePath.startsWith(ASSISTANT_UPLOAD_PREFIX);
    }

    @Override
    public AiChatResponse query(RagQueryRequest request) {
        int topK = request.getTopK() == null ? 5 : Math.max(1, Math.min(request.getTopK(), 8));
        if (!retrievalProviderReady()) {
            // 降级路径：只做关键词检索，响应结构与正常路径一致（provider 标明 local）。
            List<KnowledgeChunk> localChunks = keywordRetrieve(request.getQuestion(), null, topK, aclPrincipal(null));
            String localAnswer = localChunks.isEmpty()
                    ? "AI 服务暂时不可用，知识库中也没有检索到与问题相关的内容。请换一个更具体的问题后重试。"
                    : "AI 服务暂时不可用，以下为知识库中检索到的 " + localChunks.size() + " 条相关内容。";
            return AiChatResponse.builder()
                    .answer(localAnswer)
                    .provider("local")
                    .model("local")
                    .references(toReferences(localChunks))
                    .build();
        }
        List<KnowledgeChunk> chunks = retrieve(request.getQuestion(), topK, aclPrincipal(null)).chunks();
        if (chunks.isEmpty()) {
            return AiChatResponse.builder()
                    .answer("知识库中暂未检索到相关向量数据。请先由管理员执行知识库重建，或换一个更具体的问题。")
                    .provider("rag")
                    .model(aiProperties.getEmbeddingModel())
                    .references(List.of())
                    .build();
        }

        String prompt = buildRagPrompt(request.getQuestion(), chunks);
        String answer = CitationCleaner.clean(callModelAsync(prompt));
        return AiChatResponse.builder()
                .answer(answer)
                .provider(normalizeProvider())
                .model(aiProperties.getModel())
                .references(toReferences(chunks))
                .build();
    }

    /**
     * 判断当前是否已有向量索引数据。
     */
    @Transactional(readOnly = true)
    @Override
    public boolean hasEmbeddingIndex() {
        return chunkRepository.countByVectorIdIsNotNull() > 0;
    }

    /**
     * 仅检索知识库，返回引用列表（供 AI 助手对话前置检索使用）。
     */
    @Transactional(readOnly = true)
    @Override
    public List<AiChatResponse.AiReference> retrieveReferences(String question, String sourcePath, int topK) {
        return retrieveReferences(question, sourcePath, topK, null);
    }

    @Override
    public List<AiChatResponse.AiReference> retrieveReferences(String question, String sourcePath, int topK,
                                                               CurrentUser currentUser) {
        if (!StringUtils.hasText(question)) {
            return List.of();
        }
        int limit = Math.max(1, Math.min(topK, 8));
        RetrievalOutcome outcome = retrieve(question, sourcePath, limit, aclPrincipal(currentUser));
        List<AiChatResponse.AiReference> references = new ArrayList<>(toReferences(outcome.chunks()));
        references.addAll(toLockedReferences(outcome.lockedDocuments()));
        return references;
    }

    /**
     * 本地关键词检索：只查关系库，不调用 embedding / 模型 / rerank，
     * 供「本地检索模式」的 AI 对话使用。
     */
    @Transactional(readOnly = true)
    @Override
    public List<AiChatResponse.AiReference> retrieveLocalReferences(String question, String sourcePath, int topK) {
        return retrieveLocalReferences(question, sourcePath, topK, null);
    }

    @Override
    public List<AiChatResponse.AiReference> retrieveLocalReferences(String question, String sourcePath, int topK,
                                                                    CurrentUser currentUser) {
        if (!StringUtils.hasText(question)) {
            return List.of();
        }
        int limit = Math.max(1, Math.min(topK, 8));
        RetrievalOutcome outcome = keywordOutcome(question, sourcePath, limit, aclPrincipal(currentUser));
        List<AiChatResponse.AiReference> references = new ArrayList<>(toReferences(outcome.chunks()));
        references.addAll(toLockedReferences(outcome.lockedDocuments()));
        return references;
    }

    private List<AiChatResponse.AiReference> toReferences(List<KnowledgeChunk> chunks) {
        return chunks.stream()
                .map(chunk -> AiChatResponse.AiReference.builder()
                        .type("document")
                        .id(String.valueOf(chunk.getDocumentId()))
                        .title(chunk.getTitle() + " #" + chunk.getChunkIndex())
                        .sourcePath(chunk.getSourcePath())
                        .content(abbreviate(chunk.getContent(), 600))
                        .build())
                .toList();
    }

    private List<AiChatResponse.AiReference> toLockedReferences(List<KnowledgeDocument> documents) {
        return documents.stream()
                .map(document -> AiChatResponse.AiReference.builder()
                        .type("document")
                        .id(String.valueOf(document.getId()))
                        .title(document.getTitle())
                        .sourcePath(document.getSourcePath())
                        .content("")
                        .locked(true)
                        .sensitivity(document.getSensitivity())
                        .build())
                .toList();
    }

    private String abbreviate(String text, int maxLen) {
        if (text == null || text.length() <= maxLen) {
            return text == null ? "" : text;
        }
        return text.substring(0, maxLen) + "…";
    }

    private List<Path> collectKnowledgeFiles(Path projectRoot) {
        // 仅将 systemRAGFiles 目录下的文件作为系统知识库文档
        Path root = projectRoot.resolve("systemRAGFiles");
        List<Path> files = new ArrayList<>();
        if (!Files.exists(root)) {
            return files;
        }
        try (var stream = Files.walk(root)) {
            stream.filter(Files::isRegularFile)
                    .filter(this::isSupportedDocument)
                    .forEach(files::add);
        } catch (IOException e) {
            log.warn("扫描知识库目录失败: {}", root, e);
            // 不能返回空列表：增量同步会据此判定「文件已删除」并清理索引
            throw new BusinessException(500, "扫描知识库目录失败：" + e.getMessage());
        }
        return files.stream().distinct().sorted().toList();
    }

    private String normalizePath(String path) {
        return path == null ? "" : path.replace('\\', '/');
    }

    private boolean isSupportedDocument(Path file) {
        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
        return name.endsWith(".md")
                || name.endsWith(".html")
                || name.endsWith(".txt")
                || name.endsWith(".java")
                || name.endsWith(".ts")
                || name.endsWith(".vue")
                || name.endsWith(".yml")
                || name.endsWith(".yaml")
                || name.endsWith(".json");
    }

    private String normalizeContent(Path file, String raw) {
        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
        String text = raw;
        if (name.endsWith(".html")) {
            text = text.replaceAll("(?is)<script.*?</script>", " ")
                    .replaceAll("(?is)<style.*?</style>", " ")
                    .replaceAll("(?s)<[^>]+>", " ");
        }
        return text.replace("&nbsp;", " ")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&amp;", "&")
                .replaceAll("[\\t\\x0B\\f\\r]+", " ")
                .replaceAll("\\n{3,}", "\n\n")
                .replaceAll(" {2,}", " ")
                .trim();
    }

    private String normalizeUploadedContent(String raw) {
        return raw == null ? "" : raw
                .replaceAll("[\\t\\x0B\\f\\r]+", " ")
                .replaceAll("\\n{3,}", "\n\n")
                .replaceAll(" {2,}", " ")
                .trim();
    }

    /**
     * 索引内容：先写入关系库（TransactionTemplate），再并行计算 embedding 并写入向量数据库。
     * 该方法可在多线程中被调用，每个调用拥有独立事务。
     * <p>
     * 增量策略：同一文档内，分块正文与 embedding 模型都未变化的旧分块直接复用其 vectorId 与向量，
     * 只有新增分块才调用 embedding；被删除/改写的旧分块在成功后清理向量。
     *
     * @param acl 仅对「首次创建」生效（S11：更新内容不改变归属/可见范围）；null 表示不写 ACL 字段
     */
    private IndexResult indexContent(String title, String sourcePath, String sourceType, String content,
                                     boolean forceUpdate, UploadAcl acl) throws Exception {
        String contentHash = sha256(INDEX_VERSION + "\n" + content);

        IndexContext context = transactionTemplate.execute(status -> {
            KnowledgeDocument document = documentRepository.findBySourcePath(sourcePath)
                    .orElseGet(KnowledgeDocument::new);
            if (!forceUpdate && document.getId() != null && contentHash.equals(document.getContentHash())) {
                String previousTitle = document.getTitle();
                boolean metadataChanged = false;
                if (!Objects.equals(previousTitle, title)) {
                    document.setTitle(title);
                    metadataChanged = true;
                }
                if (!Objects.equals(document.getSourceType(), sourceType)) {
                    document.setSourceType(sourceType);
                    metadataChanged = true;
                }
                String sensitivity = sensitivityOf(sourcePath);
                if (!Objects.equals(document.getSensitivity(), sensitivity)) {
                    document.setSensitivity(sensitivity);
                    metadataChanged = true;
                }
                int chunkCount = document.getChunkCount() == null ? 0 : document.getChunkCount();
                if (metadataChanged) {
                    documentRepository.save(document);
                    if (!Objects.equals(previousTitle, title)) {
                        List<KnowledgeChunk> chunks = chunkRepository.findByDocumentId(document.getId());
                        chunks.forEach(chunk -> {
                            chunk.setTitle(title);
                            chunk.setSourcePath(sourcePath);
                        });
                        chunkRepository.saveAll(chunks);
                    }
                }
                return new IndexContext(document.getId(), false, List.of(), List.of(), List.of(), chunkCount, false,
                        null, null, null, null, 0, 0);
            }

            boolean newDocument = document.getId() == null;
            // 记录索引前元数据：embedding/向量库失败回滚时与旧分块一起恢复，避免 contentHash 已是新值导致重试被误判「未变化」
            String oldTitle = document.getTitle();
            String oldSourceType = document.getSourceType();
            String oldContentHash = document.getContentHash();
            String oldSensitivity = document.getSensitivity();
            document.setTitle(title);
            document.setSourcePath(sourcePath);
            document.setSourceType(sourceType);
            document.setContentHash(contentHash);
            document.setStatus(1);
            if (newDocument && acl != null) {
                document.setUploadedBy(acl.ownerId());
                document.setOwnerId(acl.ownerId());
                document.setDepartmentId(acl.departmentId());
                document.setScope(acl.scope() == null ? KnowledgeScope.DEFAULT : acl.scope());
                document.setReviewStatus(acl.reviewStatus() == null
                        ? KnowledgeReviewStatus.DEFAULT : acl.reviewStatus());
            }
            // 敏感级随索引刷新：放在 newDocument 分支外，已有文档迁移到 restricted/ 后也能生效。
            document.setSensitivity(sensitivityOf(sourcePath));
            document = documentRepository.save(document);
            Long documentId = document.getId();

            List<KnowledgeChunk> oldChunks = chunkRepository.findByDocumentId(document.getId());
            // 回滚需要旧分块原始值，复用旧分块时会原地修改实体，因此先拍快照
            List<KnowledgeChunk> oldChunksSnapshot = oldChunks.stream().map(this::copyChunk).toList();
            Map<String, Deque<KnowledgeChunk>> reusableByContent = new HashMap<>();
            String embeddingModel = aiProperties.getEmbeddingModel();
            for (KnowledgeChunk oldChunk : oldChunks) {
                boolean modelMatches = Objects.equals(oldChunk.getEmbeddingModel(), embeddingModel);
                boolean hasVector = oldChunk.getVectorId() != null && !oldChunk.getVectorId().isBlank();
                boolean hasContent = oldChunk.getContent() != null && !oldChunk.getContent().isBlank();
                if (modelMatches && hasVector && hasContent) {
                    reusableByContent.computeIfAbsent(oldChunk.getContent(), key -> new ArrayDeque<>()).add(oldChunk);
                }
            }

            List<String> pieces = splitIntoChunks(content);
            List<ChunkDraft> drafts = new ArrayList<>(pieces.size());
            Set<Long> reusedChunkIds = new HashSet<>();
            int embeddedChunks = 0;
            int reusedChunks = 0;
            int index = 0;
            for (String piece : pieces) {
                Deque<KnowledgeChunk> candidates = reusableByContent.get(piece);
                KnowledgeChunk reused = candidates == null ? null : candidates.pollFirst();
                if (reused != null) {
                    // 正文与模型未变：复用向量，只更新分块序号/标题等元数据
                    reused.setChunkIndex(index++);
                    reused.setTitle(document.getTitle());
                    reused.setSourcePath(sourcePath);
                    reused.setKeywords(extractKeywords(piece));
                    chunkRepository.save(reused);
                    reusedChunkIds.add(reused.getId());
                    drafts.add(new ChunkDraft(reused, piece, reused.getVectorId(), true));
                    reusedChunks++;
                } else {
                    String vectorId = UUID.randomUUID().toString();
                    KnowledgeChunk chunk = new KnowledgeChunk();
                    chunk.setDocumentId(document.getId());
                    chunk.setChunkIndex(index++);
                    chunk.setTitle(document.getTitle());
                    chunk.setSourcePath(sourcePath);
                    chunk.setContent(piece);
                    chunk.setKeywords(extractKeywords(piece));
                    chunk.setEmbeddingModel(embeddingModel);
                    chunk.setVectorId(vectorId);
                    chunkRepository.save(chunk);
                    drafts.add(new ChunkDraft(chunk, piece, vectorId, false));
                    embeddedChunks++;
                }
            }
            List<String> obsoleteVectorIds = new ArrayList<>();
            for (KnowledgeChunk oldChunk : oldChunks) {
                if (reusedChunkIds.contains(oldChunk.getId())) {
                    continue;
                }
                if (oldChunk.getVectorId() != null && !oldChunk.getVectorId().isBlank()) {
                    obsoleteVectorIds.add(oldChunk.getVectorId());
                }
                chunkRepository.delete(oldChunk);
            }
            document.setChunkCount(pieces.size());
            documentRepository.save(document);
            return new IndexContext(documentId, newDocument, oldChunksSnapshot, obsoleteVectorIds, drafts, pieces.size(), true,
                    oldTitle, oldSourceType, oldContentHash, oldSensitivity, embeddedChunks, reusedChunks);
        });

        if (context == null || !context.updated) {
            return new IndexResult(false, context != null ? context.chunkCount : 0, 0, 0);
        }

        try {
            // 只对新增/改写的分块并行计算 embedding；复用分块直接沿用已有向量
            List<ChunkDraft> pendingDrafts = context.drafts.stream().filter(draft -> !draft.reused()).toList();
            if (!pendingDrafts.isEmpty()) {
                List<CompletableFuture<VectorRecord>> embeddingFutures = pendingDrafts.stream()
                        .map(draft -> CompletableFuture.supplyAsync(
                                () -> new VectorRecord(
                                        draft.vectorId,
                                        createEmbedding(draft.content),
                                        String.valueOf(draft.chunk.getDocumentId()),
                                        sourcePath,
                                        title,
                                        draft.chunk.getChunkIndex()
                                ),
                                aiTaskExecutors.vectorExecutor()
                        ))
                        .toList();

                List<VectorRecord> records = embeddingFutures.stream()
                        .map(this::joinFuture)
                        .collect(Collectors.toList());

                // 批量写入向量数据库
                vectorStoreService.upsertVectors(records);
            }
        } catch (Exception e) {
            rollbackFailedIndex(context);
            throw e;
        }

        // 异步清理被删改分块的旧向量，失败不影响新索引
        if (!context.obsoleteVectorIds.isEmpty()) {
            CompletableFuture.runAsync(
                    () -> {
                        try {
                            vectorStoreService.deleteVectors(context.obsoleteVectorIds);
                        } catch (Exception e) {
                            log.warn("清理旧向量失败: {}", e.getMessage());
                        }
                    },
                    aiTaskExecutors.vectorExecutor()
            );
        }

        return new IndexResult(true, context.chunkCount, context.embeddedChunks, context.reusedChunks);
    }

    private void rollbackFailedIndex(IndexContext context) {
        List<String> newVectorIds = context.drafts.stream()
                .filter(draft -> !draft.reused())
                .map(ChunkDraft::vectorId)
                .filter(Objects::nonNull)
                .toList();
        if (!newVectorIds.isEmpty()) {
            try {
                vectorStoreService.deleteVectors(newVectorIds);
            } catch (Exception e) {
                log.warn("回滚失败索引时清理新向量失败: {}", e.getMessage());
            }
        }
        transactionTemplate.executeWithoutResult(status -> {
            chunkRepository.deleteByDocumentId(context.documentId);
            // 复用分块沿用了旧 vectorId，必须先 flush 删除再插回旧分块，避免唯一键冲突
            chunkRepository.flush();
            if (context.newDocument) {
                documentRepository.findById(context.documentId).ifPresent(documentRepository::delete);
                return;
            }
            for (KnowledgeChunk oldChunk : context.oldChunks) {
                KnowledgeChunk restored = new KnowledgeChunk();
                restored.setDocumentId(oldChunk.getDocumentId());
                restored.setChunkIndex(oldChunk.getChunkIndex());
                restored.setTitle(oldChunk.getTitle());
                restored.setContent(oldChunk.getContent());
                restored.setKeywords(oldChunk.getKeywords());
                restored.setVectorId(oldChunk.getVectorId());
                restored.setEmbeddingModel(oldChunk.getEmbeddingModel());
                restored.setSourcePath(oldChunk.getSourcePath());
                chunkRepository.save(restored);
            }
            documentRepository.findById(context.documentId).ifPresent(document -> {
                document.setChunkCount(context.oldChunks.size());
                document.setTitle(context.oldTitle);
                document.setSourceType(context.oldSourceType);
                document.setContentHash(context.oldContentHash);
                document.setSensitivity(context.oldSensitivity);
                documentRepository.save(document);
            });
        });
    }

    private KnowledgeChunk copyChunk(KnowledgeChunk source) {
        KnowledgeChunk copy = new KnowledgeChunk();
        copy.setDocumentId(source.getDocumentId());
        copy.setChunkIndex(source.getChunkIndex());
        copy.setTitle(source.getTitle());
        copy.setContent(source.getContent());
        copy.setKeywords(source.getKeywords());
        copy.setVectorId(source.getVectorId());
        copy.setEmbeddingModel(source.getEmbeddingModel());
        copy.setSourcePath(source.getSourcePath());
        return copy;
    }

    private record IndexResult(boolean updated, int chunkCount, int embeddedChunks, int reusedChunks) {
    }

    private record ChunkDraft(KnowledgeChunk chunk, String content, String vectorId, boolean reused) {
    }

    private record IndexContext(
            Long documentId,
            boolean newDocument,
            List<KnowledgeChunk> oldChunks,
            List<String> obsoleteVectorIds,
            List<ChunkDraft> drafts,
            int chunkCount,
            boolean updated,
            String oldTitle,
            String oldSourceType,
            String oldContentHash,
            String oldSensitivity,
            int embeddedChunks,
            int reusedChunks
    ) {
    }

    private List<String> splitIntoChunks(String content) {
        List<String> chunks = new ArrayList<>();
        int start = 0;
        while (start < content.length()) {
            int end = Math.min(content.length(), start + CHUNK_SIZE);
            if (end < content.length()) {
                int newline = content.lastIndexOf('\n', end);
                if (newline > start + 300) {
                    end = newline;
                }
            }
            String chunk = content.substring(start, end).trim();
            if (!chunk.isBlank()) {
                chunks.add(chunk);
            }
            if (end >= content.length()) {
                break;
            }
            start = Math.max(end - CHUNK_OVERLAP, start + 1);
        }
        return chunks;
    }

    /** 检索结果：可读分块 + 因权限被锁的系统文档元数据（不含内容）。 */
    private record RetrievalOutcome(List<KnowledgeChunk> chunks, List<KnowledgeDocument> lockedDocuments) {
        static RetrievalOutcome readable(List<KnowledgeChunk> chunks) {
            return new RetrievalOutcome(chunks, List.of());
        }
    }

    private RetrievalOutcome retrieve(String question, int topK, KnowledgeAclPrincipal principal) {
        return retrieve(question, null, topK, principal);
    }

    private RetrievalOutcome retrieve(String question, String sourcePath, int topK,
                                      KnowledgeAclPrincipal principal) {
        long started = System.nanoTime();
        CompletableFuture<RetrievalOutcome> keywordFuture = CompletableFuture.supplyAsync(
                () -> keywordOutcome(question, sourcePath, topK * 2, principal),
                aiTaskExecutors.retrievalExecutor());
        if (aiExternalPolicy.isDegraded(aiProperties) || !retrievalProviderReady()) {
            // 本地降级 / 无向量库：直接用关键词检索，避免任何 embedding 外呼。
            return truncate(joinFuture(keywordFuture), topK);
        }

        List<String> vectorIds;
        try {
            List<Double> queryEmbedding = embedQuery(question);
            vectorIds = vectorStoreService.search(queryEmbedding, sourcePath, topK * 3);
        } catch (Exception e) {
            log.warn("向量检索失败，回退关键词检索：{}", e.getMessage());
            return truncate(joinFuture(keywordFuture), topK);
        }

        RetrievalOutcome keywordOutcome = joinFuture(keywordFuture);
        List<KnowledgeChunk> keywordChunks = keywordOutcome.chunks();
        if (vectorIds.isEmpty()) {
            return truncate(keywordOutcome, topK);
        }

        List<KnowledgeChunk> rawVectorChunks = chunkRepository.findByVectorIdIn(vectorIds);
        // ACL 过滤必须在排序/rerank/limit 之前：不可见文档不能占用 topK 名额。
        List<KnowledgeChunk> vectorChunks = new ArrayList<>(filterRetrievable(rawVectorChunks, principal));
        Map<String, Integer> vectorOrder = new HashMap<>();
        for (int i = 0; i < vectorIds.size(); i++) {
            vectorOrder.putIfAbsent(vectorIds.get(i), i);
        }
        vectorChunks.sort(Comparator.comparingInt(c -> vectorOrder.getOrDefault(c.getVectorId(), Integer.MAX_VALUE)));

        List<KnowledgeDocument> lockedDocuments = new ArrayList<>(lockedDocuments(rawVectorChunks, principal));
        for (KnowledgeDocument locked : keywordOutcome.lockedDocuments()) {
            if (lockedDocuments.stream().noneMatch(existing -> Objects.equals(existing.getId(), locked.getId()))) {
                lockedDocuments.add(locked);
            }
        }

        // Reciprocal Rank Fusion：向量与关键词各自排序后融合，避免某一路独大的分数尺度问题。
        Map<Long, KnowledgeChunk> merged = new LinkedHashMap<>();
        Map<Long, Double> scores = new HashMap<>();
        for (int i = 0; i < vectorChunks.size(); i++) {
            KnowledgeChunk chunk = vectorChunks.get(i);
            merged.putIfAbsent(chunk.getId(), chunk);
            scores.merge(chunk.getId(), 1.0 / (60 + i + 1), Double::sum);
        }
        for (int i = 0; i < keywordChunks.size(); i++) {
            KnowledgeChunk chunk = keywordChunks.get(i);
            merged.putIfAbsent(chunk.getId(), chunk);
            scores.merge(chunk.getId(), 1.0 / (60 + i + 1), Double::sum);
        }
        List<KnowledgeChunk> candidates = new ArrayList<>(merged.values());
        candidates.sort(Comparator.comparingDouble((KnowledgeChunk c) -> scores.getOrDefault(c.getId(), 0.0)).reversed());
        List<KnowledgeChunk> reranked = applyRerank(question, candidates.stream().limit(12).toList());
        List<KnowledgeChunk> result = limit(reranked, topK);
        log.info("RAG 检索完成：vector={} keyword={} merged={} locked={} final={} elapsed={}ms",
                vectorChunks.size(), keywordChunks.size(), merged.size(), lockedDocuments.size(), result.size(),
                (System.nanoTime() - started) / 1_000_000);
        return new RetrievalOutcome(result, lockedDocuments);
    }

    /**
     * 找到命中但当前角色不可读的 RESTRICTED 系统文档，只返回元数据用于前端展示锁态。
     * 内容与分块 ID 一律不返回，预览接口仍由 ACL 二次拦截。
     */
    private List<KnowledgeDocument> lockedDocuments(List<KnowledgeChunk> chunks, KnowledgeAclPrincipal principal) {
        if (chunks == null || chunks.isEmpty() || principal == null || principal.privileged()) {
            return List.of();
        }
        Set<Long> documentIds = chunks.stream().map(KnowledgeChunk::getDocumentId)
                .filter(Objects::nonNull).collect(Collectors.toCollection(LinkedHashSet::new));
        if (documentIds.isEmpty()) {
            return List.of();
        }
        Map<Long, KnowledgeDocument> documents = documentRepository.findByIdIn(documentIds).stream()
                .collect(Collectors.toMap(KnowledgeDocument::getId, d -> d, (a, b) -> a));
        return documentIds.stream()
                .map(documents::get)
                .filter(Objects::nonNull)
                .filter(document -> !KnowledgeAcl.canRead(document, principal))
                .filter(document -> "RESTRICTED".equalsIgnoreCase(document.getSensitivity()))
                .limit(2)
                .toList();
    }

    private List<KnowledgeChunk> limit(List<KnowledgeChunk> chunks, int topK) {
        return chunks.stream().limit(topK).toList();
    }

    /** 截断可读引用到 topK，同时保留锁态元数据。 */
    private RetrievalOutcome truncate(RetrievalOutcome outcome, int topK) {
        return new RetrievalOutcome(limit(outcome.chunks(), topK), outcome.lockedDocuments());
    }

    private List<Double> embedQuery(String question) {
        String key = aiProperties.getEmbeddingModel() + "|" + question.trim().toLowerCase(Locale.ROOT);
        return queryEmbeddingCache.get(key, ignored -> createEmbedding(question));
    }

    /**
     * 用 rerank 模型重排候选；未启用或失败时原样返回（降级不影响可用性）。
     */
    private List<KnowledgeChunk> applyRerank(String question, List<KnowledgeChunk> chunks) {
        if (chunks == null || chunks.size() <= 1 || rerankService == null || !rerankService.isEnabled()) {
            return chunks;
        }
        List<String> documents = chunks.stream()
                .map(c -> c.getTitle() + "\n" + c.getContent())
                .toList();
        List<Integer> order = rerankService.rerank(question, documents, chunks.size());
        if (order == null || order.isEmpty()) {
            return chunks;
        }
        List<KnowledgeChunk> reranked = new ArrayList<>(order.size());
        for (Integer idx : order) {
            if (idx != null && idx >= 0 && idx < chunks.size()) {
                reranked.add(chunks.get(idx));
            }
        }
        return reranked.isEmpty() ? chunks : reranked;
    }

    private List<KnowledgeChunk> keywordRetrieve(String question, String sourcePath, int topK,
                                                 KnowledgeAclPrincipal principal) {
        return filterRetrievable(keywordMatches(question, sourcePath), principal).stream()
                .limit(topK)
                .toList();
    }

    /**
     * 关键词检索的完整结果：可读分块 + 命中但当前角色不可读的受限文档元数据。
     * 降级模式与向量失败回退都走这里，保证与向量检索返回一致的 locked 锁态，而不是静默丢弃。
     */
    private RetrievalOutcome keywordOutcome(String question, String sourcePath, int topK,
                                            KnowledgeAclPrincipal principal) {
        List<KnowledgeChunk> matches = keywordMatches(question, sourcePath);
        return new RetrievalOutcome(
                filterRetrievable(matches, principal).stream().limit(topK).toList(),
                lockedDocuments(matches, principal));
    }

    /** 关键词召回 + 打分（未做 ACL 过滤，仅在服务内部用于衍生可读结果与锁态元数据）。 */
    private List<KnowledgeChunk> keywordMatches(String question, String sourcePath) {
        Set<String> terms = tokenize(question);
        int termBudget = 0;
        Map<Long, KnowledgeChunk> chunkMap = new LinkedHashMap<>();
        Map<Long, Integer> scoreMap = new HashMap<>();
        for (String term : terms) {
            if (++termBudget > MAX_KEYWORD_TERMS) {
                break;
            }
            List<KnowledgeChunk> matches = chunkRepository.searchByKeyword(term, 20);
            for (KnowledgeChunk chunk : matches) {
                if (StringUtils.hasText(sourcePath) && !sourcePath.equals(chunk.getSourcePath())) {
                    continue;
                }
                chunkMap.put(chunk.getId(), chunk);
                scoreMap.merge(chunk.getId(), scoreChunk(chunk, term, question), Integer::sum);
            }
        }
        return new ArrayList<>(chunkMap.values()).stream()
                .sorted((a, b) -> Integer.compare(scoreMap.getOrDefault(b.getId(), 0), scoreMap.getOrDefault(a.getId(), 0)))
                .toList();
    }

    /**
     * 检索结果 ACL 过滤（S11）：按分块所属文档判定「可见 + APPROVED」，判定只在
     * {@link KnowledgeAcl#canRetrieve}；文档缺失（脏数据）一律丢弃，宁可少返回也不越权。
     * <p>
     * 请求线程内使用当前登录用户；AI 流式回答的异步线程没有 SecurityContext，
     * 退化为匿名主体（只放行 PUBLIC），见 {@link KnowledgeAclPrincipal#anonymous()}。
     */
    private List<KnowledgeChunk> filterRetrievable(List<KnowledgeChunk> chunks, KnowledgeAclPrincipal principal) {
        if (chunks == null || chunks.isEmpty()) {
            return List.of();
        }
        Set<Long> documentIds = chunks.stream()
                .map(KnowledgeChunk::getDocumentId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (documentIds.isEmpty()) {
            return List.of();
        }
        Map<Long, KnowledgeDocument> documents = documentRepository.findByIdIn(documentIds).stream()
                .collect(Collectors.toMap(KnowledgeDocument::getId, document -> document, (left, right) -> left));
        return chunks.stream()
                .filter(chunk -> KnowledgeAcl.canRetrieve(documents.get(chunk.getDocumentId()), principal))
                .toList();
    }

    /**
     * ACL 主体：优先使用调用方显式传入的用户（异步线程没有 SecurityContext），
     * 否则回退当前请求用户；两者都没有时退化为匿名的 PUBLIC-only。
     */
    private KnowledgeAclPrincipal aclPrincipal(CurrentUser explicitUser) {
        CurrentUser currentUser = explicitUser != null ? explicitUser : currentUserProvider.current().orElse(null);
        if (currentUser == null) {
            return KnowledgeAclPrincipal.anonymous();
        }
        Long departmentId = currentUser.doctorId() == null
                ? null : knowledgeDepartmentLookup.departmentIdOf(currentUser.doctorId());
        return new KnowledgeAclPrincipal(currentUser.id(), currentUser.superAdmin(),
                currentUser.role() == Role.ADMIN, departmentId);
    }

    private Set<String> tokenize(String question) {
        String normalized = question.toLowerCase(Locale.ROOT).replaceAll("[^\\p{IsHan}a-z0-9]+", " ");
        Set<String> terms = new LinkedHashSet<>();
        for (String part : normalized.split("\\s+")) {
            if (part.length() >= 2) {
                terms.add(part);
            }
            if (part.matches(".*\\p{IsHan}.*") && part.length() > 4) {
                for (int i = 0; i <= part.length() - 2; i++) {
                    terms.add(part.substring(i, i + 2));
                }
            }
        }
        if (question.contains("患者")) {
            terms.add("Patient");
            terms.add("patients");
        }
        if (question.contains("接口")) {
            terms.add("Controller");
            terms.add("RequestMapping");
            terms.add("GetMapping");
            terms.add("PostMapping");
            terms.add("PutMapping");
            terms.add("DeleteMapping");
        }
        return terms.isEmpty() ? Set.of(question.trim()) : terms;
    }

    private int scoreChunk(KnowledgeChunk chunk, String term, String question) {
        String haystack = (chunk.getTitle() + "\n" + chunk.getKeywords() + "\n" + chunk.getContent()).toLowerCase(Locale.ROOT);
        int score = 0;
        int index = haystack.indexOf(term.toLowerCase(Locale.ROOT));
        while (index >= 0) {
            score++;
            index = haystack.indexOf(term.toLowerCase(Locale.ROOT), index + term.length());
        }
        String sourcePath = Optional.ofNullable(chunk.getSourcePath()).orElse("").toLowerCase(Locale.ROOT);
        String title = Optional.ofNullable(chunk.getTitle()).orElse("").toLowerCase(Locale.ROOT);
        if (question.contains("接口") && (sourcePath.contains("/controller/") || sourcePath.contains("/src/api/"))) {
            score += 20;
        }
        if (question.contains("患者") && (title.contains("patient") || sourcePath.contains("patient"))) {
            score += 30;
        }
        return score;
    }

    private String buildRagPrompt(String question, List<KnowledgeChunk> chunks) {
        StringBuilder context = new StringBuilder();
        for (int i = 0; i < chunks.size(); i++) {
            KnowledgeChunk chunk = chunks.get(i);
            context.append("【引用").append(i + 1).append("】")
                    .append(chunk.getTitle()).append(" / ").append(chunk.getSourcePath()).append("\n")
                    .append(chunk.getContent()).append("\n\n");
        }
        return """
                你是 MediCare 项目的文档知识库问答助手。
                只能根据下方检索到的文档片段回答问题；如果片段不足，请明确说明“当前知识库没有足够依据”。
                同时必须结合“实时业务数据快照”中的最新患者、挂号、病历、处方、库存等系统数据；当文档片段与实时数据冲突时，以实时业务数据为准。
                回答要简洁、可执行；直接、自然地回答用户问题，不要输出任何引用标记（如 [引用N]、【引用N】）或 HTML 标签（如 <sup>）。来源由系统在回答下方统一展示。

                用户问题：
                %s

                实时业务数据快照：
                %s

                检索片段：
                %s
                """.formatted(question, liveBusinessContextService.buildSnapshot(), context);
    }

    private String callModel(String prompt) {
        validateProviderConfig();
        Map<String, Object> body = new LinkedHashMap<>(Map.of(
                "model", aiProperties.getModel(),
                "messages", List.of(
                        Map.of("role", "system", "content", "你是 MediCare 文档知识库 RAG 助手，基于检索片段直接回答，不要输出引用标记或 HTML 标签。"),
                        Map.of("role", "user", "content", prompt)
                ),
                "temperature", 0.2
        ));
        AiEndpoints.applyThinkingOption(body, aiProperties.getBaseUrl(), aiProperties.isEnableThinking());

        RestClient client = createAiClient();
        JsonNode response = AiHttpRetry.execute(() -> client.post()
                .uri("/chat/completions")
                .body(body)
                .retrieve()
                .body(JsonNode.class));
        JsonNode content = response == null ? null : response.at("/choices/0/message/content");
        if (content == null || content.isMissingNode() || content.asText().isBlank()) {
            throw new BusinessException(502, "百炼 AI 已响应，但没有返回有效内容");
        }
        return content.asText();
    }

    private String callModelAsync(String prompt) {
        try {
            return CompletableFuture.supplyAsync(
                    () -> callModel(prompt),
                    aiTaskExecutors.generationExecutor()
            ).join();
        } catch (CompletionException e) {
            throw unwrapCompletionException(e);
        }
    }

    private <T> T joinFuture(CompletableFuture<T> future) {
        try {
            return future.join();
        } catch (CompletionException e) {
            throw unwrapCompletionException(e);
        }
    }

    private RuntimeException unwrapCompletionException(CompletionException e) {
        Throwable cause = e.getCause() == null ? e : e.getCause();
        if (cause instanceof RuntimeException runtimeException) {
            return runtimeException;
        }
        return new BusinessException(500, "AI 异步任务异常：" + cause.getMessage());
    }

    private List<Double> createEmbedding(String input) {
        validateProviderConfig();
        Map<String, Object> body = Map.of(
                "model", aiProperties.getEmbeddingModel(),
                "input", input
        );

        RestClient client = createAiClient();
        JsonNode response = AiHttpRetry.execute(() -> client.post()
                .uri(resolveEmbeddingUri())
                .body(body)
                .retrieve()
                .body(JsonNode.class));
        JsonNode embeddingNode = response == null ? null : response.at("/data/0/embedding");
        if (embeddingNode == null || !embeddingNode.isArray() || embeddingNode.isEmpty()) {
            throw new BusinessException(502, "向量服务未返回有效结果");
        }
        List<Double> embedding = new ArrayList<>(embeddingNode.size());
        for (JsonNode value : embeddingNode) {
            embedding.add(value.asDouble());
        }
        return embedding;
    }

    /**
     * embedding 请求地址：未单独配置 {@code ai.embedding-url} 时沿用兼容模式 baseUrl。
     * 配置值可以是 base（自动补 {@code /embeddings}），也可以直接是完整端点。
     */
    private String resolveEmbeddingUri() {
        return AiEndpoints.embeddingEndpoint(aiProperties.getBaseUrl(), aiProperties.getEmbeddingUrl());
    }

    private RestClient createAiClient() {
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(AiHttpClients.shared());
        requestFactory.setReadTimeout(aiProperties.getTimeout());

        return restClientBuilder
                .baseUrl(AiEndpoints.compatibleBase(aiProperties.getBaseUrl()))
                .requestFactory(requestFactory)
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + aiProperties.getApiKey())
                .defaultHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .build();
    }

    /** 外部检索是否可用：外发开关、Key 与提供方协议三者一致判定。 */
    private boolean retrievalProviderReady() {
        return !aiExternalPolicy.isDegraded(aiProperties)
                && AiAvailability.isOpenAiCompatibleProvider(normalizeProvider());
    }

    private void validateProviderConfig() {
        if (!retrievalProviderReady()) {
            // 降级模式下不发起 embedding 外呼，返回可读原因（422），不是 500。
            throw new BusinessException(422, "AI 服务暂时不可用，无法生成向量索引。");
        }
        if (aiProperties.getEmbeddingModel() == null || aiProperties.getEmbeddingModel().isBlank()) {
            throw new BusinessException(422, "AI 服务未完成配置，无法生成向量索引。");
        }
    }

    private String normalizeProvider() {
        return aiProperties.getProvider() == null ? "rag" : aiProperties.getProvider().trim().toLowerCase(Locale.ROOT);
    }

    private String resolveSourceType(Path file) {
        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
        if (name.endsWith(".html")) return "html";
        if (name.endsWith(".md")) return "markdown";
        return "text";
    }

    private String sanitizeFilename(String filename) {
        return filename.replaceAll("[^\\p{IsHan}a-zA-Z0-9._-]+", "_");
    }

    private String extractKeywords(String text) {
        return String.join(" ", tokenize(text).stream().limit(40).toList());
    }

    private String sha256(String content) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] hash = digest.digest(content.getBytes(StandardCharsets.UTF_8));
        StringBuilder hex = new StringBuilder();
        for (byte b : hash) {
            hex.append(String.format("%02x", b));
        }
        return hex.toString();
    }
}
