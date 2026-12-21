package com.medicare.knowledge.api;

import com.medicare.exception.BusinessException;
import com.medicare.knowledge.app.KnowledgeDocumentService;
import com.medicare.platform.security.CurrentUser;
import com.medicare.platform.security.CurrentUserProvider;
import com.medicare.platform.web.PageQuery;
import com.medicare.platform.web.PageResponse;
import com.medicare.platform.web.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.multipart.MultipartHttpServletRequest;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 知识库控制器 —— 文档上传/查询/预览/删除/系统文件管理（S11 下沉到 knowledge.api）。
 * <p>
 * 分层：controller 只处理 HTTP 语义（参数、权限注解、multipart 解析、响应包装）；
 * 角色门禁、ACL 判定与分页统一在 {@link KnowledgeDocumentService}。
 * <p>
 * 兼容性：URL、类级 {@code isAuthenticated()}、响应 JSON 字段均与 S11 之前一致；
 * 文档列表改为 {@link PageResponse}（S12B 契约：page 从 0 起、size 默认 20、上限 100）。
 * 上传的 {@code scope} 是可选查询参数（默认 PUBLIC），不改变 multipart 请求体形状。
 */
@RestController
@RequestMapping("/api/knowledge")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
@Tag(name = "知识库管理", description = "知识库文档上传、管理、索引与预览")
public class KnowledgeController {

    private final KnowledgeDocumentService knowledgeDocumentService;
    private final CurrentUserProvider currentUserProvider;

    @GetMapping("/documents")
    @Operation(summary = "分页查询可见知识库文档")
    public Result<PageResponse<KnowledgeDocumentResponse>> listDocuments(
            @Parameter(description = "页码，从 0 开始") @RequestParam(value = "page", required = false) Integer page,
            @Parameter(description = "每页条数，默认 20，最大 100") @RequestParam(value = "size", required = false) Integer size) {
        return Result.ok(knowledgeDocumentService.listDocuments(
                PageQuery.of(page, size), currentUserProvider.requireCurrent()));
    }

    @GetMapping("/documents/all")
    @Operation(summary = "分页查询全部可见知识库文档（兼容旧 URL）")
    public Result<PageResponse<KnowledgeDocumentResponse>> listAllDocuments(
            @Parameter(description = "页码，从 0 开始") @RequestParam(value = "page", required = false) Integer page,
            @Parameter(description = "每页条数，默认 20，最大 100") @RequestParam(value = "size", required = false) Integer size) {
        return Result.ok(knowledgeDocumentService.listDocuments(
                PageQuery.of(page, size), currentUserProvider.requireCurrent()));
    }

    @GetMapping("/documents/{id}")
    @Operation(summary = "获取知识库文档详情及内容预览")
    public Result<KnowledgeDocumentContentResponse> getDocument(@PathVariable Long id) {
        return Result.ok(knowledgeDocumentService.getDocument(id, currentUserProvider.requireCurrent()));
    }

    @GetMapping("/documents/{id}/preview")
    @Operation(summary = "获取知识库文档详情及内容预览（登录用户，供 AI 助手引用查看）")
    public Result<KnowledgeDocumentContentResponse> previewDocument(@PathVariable Long id) {
        // 预览不再无条件放行：仍要求登录，但内容按文档 ACL 判定（S11：跨用户不可见）
        return Result.ok(knowledgeDocumentService.previewDocument(id, currentUserProvider.requireCurrent()));
    }

    @PostMapping(value = "/documents/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAnyAuthority('ROLE_ADMIN','ROLE_SUPER_ADMIN')")
    @Operation(summary = "上传文档并写入 RAG 知识库（仅管理员）")
    public Result<KnowledgeUploadResponse> uploadDocument(
            @RequestPart("file") MultipartFile file,
            @Parameter(description = "可见范围 PUBLIC/DEPARTMENT/PRIVATE，默认 PUBLIC")
            @RequestParam(value = "scope", required = false) String scope) {
        return Result.ok(knowledgeDocumentService.uploadDocument(file, scope, currentUserProvider.requireCurrent()));
    }

    @PostMapping(value = "/documents/assistant-upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "AI 助手上传文件并写入 RAG 知识库（文档私有，仅本人可见）")
    public Result<KnowledgeUploadResponse> uploadDocumentForAssistant(@RequestPart("file") MultipartFile file) {
        return Result.ok(knowledgeDocumentService.uploadDocumentForAssistant(
                file, currentUserProvider.requireCurrent()));
    }

    @PutMapping("/documents/{id}")
    @Operation(summary = "更新知识库文档内容并重新索引")
    public Result<KnowledgeDocumentResponse> updateDocument(@PathVariable Long id,
                                                            @RequestBody Map<String, String> body) {
        return Result.ok(knowledgeDocumentService.updateDocument(
                id, body.get("content"), currentUserProvider.requireCurrent()));
    }

    @DeleteMapping("/documents/{id}")
    @Operation(summary = "删除知识库文档及其分块")
    public Result<Void> deleteDocument(@PathVariable Long id) {
        knowledgeDocumentService.deleteDocument(id, currentUserProvider.requireCurrent());
        return Result.ok();
    }

    @DeleteMapping("/documents/system/clear")
    @PreAuthorize("hasAuthority('ROLE_SUPER_ADMIN')")
    @Operation(summary = "清空所有系统文件及已索引的向量数据（超级管理员）")
    public Result<Void> clearSystemDocuments() {
        knowledgeDocumentService.clearSystemDocuments();
        return Result.ok();
    }

    @PostMapping(value = "/documents/system/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAuthority('ROLE_SUPER_ADMIN')")
    @Operation(summary = "上传系统文件并写入 RAG 知识库（支持单个/多个文件和文件夹批量上传，超级管理员）")
    public Result<KnowledgeSystemUploadBatchResponse> uploadSystemDocument(HttpServletRequest request) {
        CurrentUser currentUser = currentUserProvider.requireCurrent();
        if (!(request instanceof MultipartHttpServletRequest multipartRequest)) {
            throw new BusinessException(400, "请选择要上传的系统文件");
        }
        List<MultipartFile> files = new ArrayList<>(multipartRequest.getFiles("files"));
        if (files.isEmpty()) {
            files.addAll(multipartRequest.getFiles("file"));
        }
        return Result.ok(knowledgeDocumentService.uploadSystemDocuments(files, resolveProjectRoot(), currentUser));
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
}
