package com.medicare.knowledge.infra;

import com.medicare.knowledge.domain.KnowledgeDocument;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * 知识库文档仓储（位于 knowledge 模块）。
 * <p>
 * 不做 ACL 过滤：可见性由 {@code KnowledgeAcl} 统一判定，避免同一规则在 SQL 与 Java 里写两遍。
 */
public interface KnowledgeDocumentRepository extends JpaRepository<KnowledgeDocument, Long> {

    Optional<KnowledgeDocument> findBySourcePath(String sourcePath);

    List<KnowledgeDocument> findByStatus(Integer status);

    /** 列表排序：最近更新的在前，同时间按 id 倒序保证分页稳定 */
    List<KnowledgeDocument> findByStatusOrderByUpdateTimeDescIdDesc(Integer status);

    List<KnowledgeDocument> findByIdIn(Collection<Long> ids);

    @Query("SELECT d.sourcePath FROM KnowledgeDocument d WHERE d.sourcePath NOT LIKE 'uploads/%' AND d.sourcePath NOT LIKE 'assistant-uploads/%'")
    List<String> findAllSystemSourcePaths();

    @Modifying
    @Query("DELETE FROM KnowledgeDocument d WHERE d.sourcePath NOT LIKE 'uploads/%' AND d.sourcePath NOT LIKE 'assistant-uploads/%'")
    int deleteAllSystemDocuments();
}
