package com.medicare.knowledge.domain;

import jakarta.persistence.*;
import lombok.Data;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;

/**
 * 知识库文档元数据（位于 knowledge 模块）。
 * <p>
 * ACL 字段（scope/owner/department/review/sensitivity）由 V7 迁移引入；
 * 判定只在 {@link KnowledgeAcl}，本实体不做任何授权。
 */
@Data
@Entity
@Table(name = "knowledge_document")
public class KnowledgeDocument {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 500)
    private String title;

    @Column(name = "source_type", nullable = false, length = 50)
    private String sourceType;

    @Column(name = "source_path", nullable = false, length = 500, unique = true)
    private String sourcePath;

    @Column(name = "content_hash", nullable = false, length = 64)
    private String contentHash;

    @Column(name = "chunk_count", nullable = false)
    private Integer chunkCount = 0;

    @Column(nullable = false)
    private Integer status = 1;

    @Column(name = "uploaded_by")
    private Long uploadedBy;

    /** 可见范围；V7 默认 PUBLIC（旧文档升级后不改变可见性） */
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 20)
    private KnowledgeScope scope = KnowledgeScope.DEFAULT;

    /** 归属用户；上传时写入，旧数据由 V7 用 uploaded_by 回填 */
    @Column(name = "owner_id")
    private Long ownerId;

    /** DEPARTMENT 范围的科室；无绑定医生时为 NULL */
    @Column(name = "department_id")
    private Long departmentId;

    /** 审核态；v1.0 上传即 APPROVED（F1 偏离），仅 APPROVED 入检索 */
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "review_status", nullable = false, length = 20)
    private KnowledgeReviewStatus reviewStatus = KnowledgeReviewStatus.DEFAULT;

    /** 敏感级预留列：v1.0 只留存默认值，不参与授权（避免半成品脱敏） */
    @Column(nullable = false, length = 20)
    private String sensitivity = "NORMAL";

    @Column(name = "create_time", updatable = false, insertable = false)
    private LocalDateTime createTime;

    @Column(name = "update_time", insertable = false, updatable = false)
    private LocalDateTime updateTime;
}
