package com.medicare.repository;

import com.medicare.entity.AiChatMessage;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface AiChatMessageRepository extends JpaRepository<AiChatMessage, Long> {

    Page<AiChatMessage> findBySessionIdOrderByCreateTimeAsc(Long sessionId, Pageable pageable);

    /** 最近 N 条（倒序取，调用方再反转），用于多轮上下文。 */
    Page<AiChatMessage> findBySessionIdOrderByCreateTimeDesc(Long sessionId, Pageable pageable);

    /** 本页内 assistant 消息缺引用时，向前找最近一条 user 消息（跨页也成立） */
    Optional<AiChatMessage> findTopBySessionIdAndRoleAndIdLessThanOrderByIdDesc(
            Long sessionId, String role, Long id);

    void deleteBySessionId(Long sessionId);
}
