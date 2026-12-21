package com.medicare.knowledge.app;

import com.medicare.exception.BusinessException;
import com.medicare.knowledge.api.KnowledgeDocumentContentResponse;
import com.medicare.knowledge.api.KnowledgeDocumentResponse;
import com.medicare.knowledge.api.KnowledgeSystemUploadBatchResponse;
import com.medicare.knowledge.api.KnowledgeUploadResponse;
import com.medicare.knowledge.domain.KnowledgeAcl;
import com.medicare.knowledge.domain.KnowledgeAclPrincipal;
import com.medicare.knowledge.domain.KnowledgeDocument;
import com.medicare.knowledge.domain.KnowledgeScope;
import com.medicare.knowledge.infra.KnowledgeDepartmentLookup;
import com.medicare.knowledge.infra.KnowledgeDocumentRepository;
import com.medicare.platform.security.CurrentUser;
import com.medicare.platform.security.Role;
import com.medicare.platform.web.PageQuery;
import com.medicare.platform.web.PageResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.nio.file.Path;
import java.util.List;

/**
 * 知识库文档应用服务 —— 角色门禁、ACL 判定与分页的唯一入口（S11）。
 * <p>
 * 分层：controller 只处理 HTTP 语义（参数、权限注解、multipart 解析、响应包装）；
 * 文档可见性一律经 {@link KnowledgeAcl}，本类不复制 scope/owner/科室规则。
 * <ul>
 *   <li>列表/详情/预览：ADMIN/DOCTOR/PHARMACIST 登录可用，按 ACL 过滤（未知角色 fail-closed）；</li>
 *   <li>上传：仅 ADMIN/SUPER_ADMIN（S11 收紧），上传即 APPROVED（F1 无审核 UI 的已知偏离）；</li>
 *   <li>更新/删除：沿用拆分前语义（超管全量、管理员可管非系统文档、其他角色仅自己的非系统文档）。</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
public class KnowledgeDocumentService {

    private final KnowledgeRagService knowledgeRagService;
    private final KnowledgeDocumentRepository knowledgeDocumentRepository;
    private final KnowledgeDepartmentLookup knowledgeDepartmentLookup;

    /**
     * 可见文档分页（GET /documents 与 /all 共用）。
     * <p>
     * 分页在 ACL 过滤之后完成：知识库文档是管理型小表（系统文件 + 上传，量级 10^2），
     * 把 scope/owner/科室下推成 SQL 等于把同一判定写第二份；这里以「列表/详情/预览/检索
     * 四处判定完全一致」优先，见 {@link KnowledgeAcl}。
     */
    @Transactional(readOnly = true)
    public PageResponse<KnowledgeDocumentResponse> listDocuments(PageQuery pageQuery, CurrentUser currentUser) {
        assertKnowledgeAccess(currentUser);
        KnowledgeAclPrincipal principal = principalOf(currentUser);
        List<KnowledgeDocumentResponse> visible = knowledgeDocumentRepository
                .findByStatusOrderByUpdateTimeDescIdDesc(1).stream()
                .filter(document -> KnowledgeAcl.canRead(document, principal))
                .map(this::toDocumentResponse)
                .toList();
        PageQuery query = pageQuery == null ? PageQuery.defaults() : pageQuery;
        int from = (int) Math.min(query.offset(), visible.size());
        int to = Math.min(from + query.size(), visible.size());
        return query.toResponse(visible.subList(from, to), visible.size());
    }

    /** 文档详情（含内容）：角色门禁 + ACL 读可见。 */
    @Transactional(readOnly = true)
    public KnowledgeDocumentContentResponse getDocument(Long id, CurrentUser currentUser) {
        assertKnowledgeAccess(currentUser);
        assertReadable(id, currentUser);
        return knowledgeRagService.getDocument(id);
    }

    /** 文档预览：登录即可（AI 助手引用查看沿用原行为），但 ACL 读可见后才会返回内容。 */
    @Transactional(readOnly = true)
    public KnowledgeDocumentContentResponse previewDocument(Long id, CurrentUser currentUser) {
        assertReadable(id, currentUser);
        return knowledgeRagService.getDocument(id);
    }

    /** 上传文档：仅 ADMIN/SUPER_ADMIN；owner=当前用户，department=绑定医生科室，scope 可选（默认 PUBLIC）。 */
    public KnowledgeUploadResponse uploadDocument(MultipartFile file, String scope, CurrentUser currentUser) {
        assertUploadAllowed(currentUser);
        KnowledgeScope parsedScope = parseScope(scope);
        // 未绑定科室的 DEPARTMENT 文档 departmentId 为 null，仅管理员/owner 可见，保持既有契约
        return knowledgeRagService.uploadDocument(file, currentUser.id(), parsedScope,
                departmentIdOf(currentUser));
    }

    /** AI 助手上传：保持仅登录可用，但文档固定 PRIVATE（个人临时文件不进入全员知识库）。 */
    public KnowledgeUploadResponse uploadDocumentForAssistant(MultipartFile file, CurrentUser currentUser) {
        return knowledgeRagService.uploadDocumentForAssistant(file, currentUser.id(), departmentIdOf(currentUser));
    }

    /** 更新文档内容：角色门禁 + 归属校验后重新索引（不改归属/可见范围）。 */
    public KnowledgeDocumentResponse updateDocument(Long id, String content, CurrentUser currentUser) {
        assertKnowledgeAccess(currentUser);
        KnowledgeDocument document = requireDocument(id);
        boolean system = knowledgeRagService.isSystemSourcePath(document.getSourcePath());
        assertManageable(document, system, currentUser);
        return knowledgeRagService.updateDocument(id, content, currentUser.superAdmin());
    }

    /** 删除文档及分块：角色门禁 + 归属校验。 */
    public void deleteDocument(Long id, CurrentUser currentUser) {
        assertKnowledgeAccess(currentUser);
        KnowledgeDocument document = requireDocument(id);
        boolean system = knowledgeRagService.isSystemSourcePath(document.getSourcePath());
        assertManageable(document, system, currentUser);
        knowledgeRagService.deleteDocument(id, currentUser.superAdmin());
    }

    /** 清空系统文件（controller 侧已限定 SUPER_ADMIN）。 */
    public void clearSystemDocuments() {
        knowledgeRagService.clearSystemDocuments();
    }

    /** 系统文件批量上传（controller 侧已限定 SUPER_ADMIN，并负责 multipart 解析）。 */
    public KnowledgeSystemUploadBatchResponse uploadSystemDocuments(List<MultipartFile> files,
                                                                    Path projectRoot,
                                                                    CurrentUser currentUser) {
        return knowledgeRagService.uploadSystemDocuments(files, projectRoot, currentUser.id());
    }

    // ------------------------------------------------------------------ 内部

    private KnowledgeDocument requireDocument(Long id) {
        if (id == null) {
            throw new BusinessException(404, "文档不存在");
        }
        return knowledgeDocumentRepository.findById(id)
                .orElseThrow(() -> new BusinessException(404, "文档不存在"));
    }

    /** 读可见校验：越权统一 403（S11 验收：B 访问 A 的私有文档必须 403，而不是 404 静默隐藏）。 */
    private void assertReadable(Long id, CurrentUser currentUser) {
        KnowledgeDocument document = requireDocument(id);
        if (!KnowledgeAcl.canRead(document, principalOf(currentUser))) {
            throw new BusinessException(403, "无权查看该文档");
        }
    }

    private void assertManageable(KnowledgeDocument document, boolean system, CurrentUser currentUser) {
        KnowledgeAclPrincipal principal = principalOf(currentUser);
        if (KnowledgeAcl.canManage(document, principal, system)) {
            return;
        }
        if (principal.admin() && system) {
            throw new BusinessException(403, "系统文件不可编辑或删除");
        }
        throw new BusinessException(403, "只能操作自己上传的文档");
    }

    /** 知识库只对三种业务角色开放；未知角色 fail-closed。 */
    private void assertKnowledgeAccess(CurrentUser currentUser) {
        if (currentUser == null) {
            throw new BusinessException(401, "未登录或登录已过期");
        }
        Role role = currentUser.role();
        if (role != Role.ADMIN && role != Role.DOCTOR && role != Role.PHARMACIST) {
            throw new BusinessException(403, "无权访问知识库");
        }
    }

    /** 上传收紧为管理员（S11）：继续保留知识库读权限的角色不自动获得上传权限。 */
    private void assertUploadAllowed(CurrentUser currentUser) {
        if (currentUser == null) {
            throw new BusinessException(401, "未登录或登录已过期");
        }
        if (!currentUser.superAdmin() && currentUser.role() != Role.ADMIN) {
            throw new BusinessException(403, "无权上传知识库文档");
        }
    }

    private KnowledgeScope parseScope(String rawScope) {
        if (!StringUtils.hasText(rawScope)) {
            return KnowledgeScope.DEFAULT;
        }
        return KnowledgeScope.from(rawScope)
                .orElseThrow(() -> new BusinessException(400, "scope 取值非法，仅支持 PUBLIC/DEPARTMENT/PRIVATE"));
    }

    private KnowledgeAclPrincipal principalOf(CurrentUser currentUser) {
        return new KnowledgeAclPrincipal(currentUser.id(), currentUser.superAdmin(),
                currentUser.role() == Role.ADMIN, departmentIdOf(currentUser));
    }

    private Long departmentIdOf(CurrentUser currentUser) {
        return currentUser.doctorId() == null
                ? null : knowledgeDepartmentLookup.departmentIdOf(currentUser.doctorId());
    }

    private KnowledgeDocumentResponse toDocumentResponse(KnowledgeDocument document) {
        return KnowledgeDocumentResponse.builder()
                .id(document.getId())
                .filename(document.getTitle())
                .sourcePath(document.getSourcePath())
                .sourceType(document.getSourceType())
                .chunkCount(document.getChunkCount())
                .status(document.getStatus())
                .isSystem(knowledgeRagService.isSystemSourcePath(document.getSourcePath()))
                .uploadedBy(document.getUploadedBy())
                .createTime(document.getCreateTime())
                .updateTime(document.getUpdateTime())
                .build();
    }
}
