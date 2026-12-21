package com.medicare.knowledge.infra;

import com.medicare.knowledge.domain.KnowledgeChunk;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

/**
 * 知识库分块仓储（位于 knowledge 模块）。
 * <p>
 * {@link #searchByKeyword} 是检索的候选集来源，ACL 过滤不在这里做：
 * 调用方（Rag 检索）用 {@code KnowledgeAcl.canRetrieve} 对候选分块所属文档统一过滤。
 */
public interface KnowledgeChunkRepository extends JpaRepository<KnowledgeChunk, Long> {

    void deleteByDocumentId(Long documentId);

    @Modifying
    @Query("DELETE FROM KnowledgeChunk c WHERE c.sourcePath NOT LIKE 'uploads/%' AND c.sourcePath NOT LIKE 'assistant-uploads/%'")
    int deleteAllSystemChunks();

    @Query("SELECT c FROM KnowledgeChunk c WHERE c.sourcePath NOT LIKE 'uploads/%' AND c.sourcePath NOT LIKE 'assistant-uploads/%'")
    List<KnowledgeChunk> findAllSystemChunks();

    @Query("SELECT DISTINCT c.sourcePath FROM KnowledgeChunk c WHERE c.sourcePath NOT LIKE 'uploads/%' AND c.sourcePath NOT LIKE 'assistant-uploads/%'")
    List<String> findAllSystemSourcePaths();

    @Query(value = """
            SELECT *
            FROM knowledge_chunk c
            WHERE c.content LIKE CONCAT('%', :keyword, '%')
               OR c.title LIKE CONCAT('%', :keyword, '%')
               OR c.keywords LIKE CONCAT('%', :keyword, '%')
            ORDER BY c.id DESC
            LIMIT :limit
            """, nativeQuery = true)
    List<KnowledgeChunk> searchByKeyword(@Param("keyword") String keyword, @Param("limit") int limit);

    List<KnowledgeChunk> findByVectorIdIsNotNull();

    long countByVectorIdIsNotNull();

    List<KnowledgeChunk> findByVectorIdIn(Collection<String> vectorIds);

    List<KnowledgeChunk> findByDocumentId(Long documentId);

    List<KnowledgeChunk> findByIdIn(Collection<Long> ids);
}
