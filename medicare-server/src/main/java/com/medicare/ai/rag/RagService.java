package com.medicare.ai.rag;

import com.medicare.dto.AiChatResponse;
import com.medicare.dto.RagQueryRequest;
import com.medicare.dto.RagReindexResponse;
import com.medicare.dto.RagSyncResponse;
import com.medicare.platform.security.CurrentUser;

import java.nio.file.Path;
import java.util.List;

/**
 * 知识库检索与重建端口。
 *
 * <p>AI 侧只依赖本接口，实现位于 knowledge 模块。端口只暴露跨模块需要的检索/重建能力，
 * 文档管理留在 knowledge 内部。
 */
public interface RagService {

    /** 检索并生成回答；降级时只做本地关键词检索。 */
    AiChatResponse query(RagQueryRequest request);

    /** 重建系统知识库索引（需要 embedding，降级时 422） */
    RagReindexResponse reindex(Path projectRoot, Long uploadedBy);

    /** 增量同步系统知识库：只索引新增/变更文件，未变化文件按内容哈希跳过 */
    RagSyncResponse syncSystemFiles(Path projectRoot, Long uploadedBy);

    /** 是否已有向量索引（供 AI 助手区分「未建索引」） */
    boolean hasEmbeddingIndex();

    /** 检索引用（向量/关键词均可，按当前请求用户做 ACL 过滤） */
    List<AiChatResponse.AiReference> retrieveReferences(String question, String sourcePath, int topK);

    /** 本地关键词检索引用（不调用 embedding/模型/rerank，按当前请求用户做 ACL 过滤） */
    List<AiChatResponse.AiReference> retrieveLocalReferences(String question, String sourcePath, int topK);

    /**
     * 检索引用（显式主体）：AI 流式回答跑在异步线程，SecurityContext 不会传播；
     * 调用方必须把发起请求的 {@link CurrentUser} 传进来，否则 ACL 只能退化为 PUBLIC-only。
     */
    List<AiChatResponse.AiReference> retrieveReferences(String question, String sourcePath, int topK,
                                                        CurrentUser currentUser);

    /** 本地关键词检索引用（显式主体，语义同 {@link #retrieveReferences(String, String, int, CurrentUser)}） */
    List<AiChatResponse.AiReference> retrieveLocalReferences(String question, String sourcePath, int topK,
                                                             CurrentUser currentUser);
}
