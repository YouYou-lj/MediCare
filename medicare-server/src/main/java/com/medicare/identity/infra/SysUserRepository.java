package com.medicare.identity.infra;

import com.medicare.identity.domain.SysUser;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface SysUserRepository extends JpaRepository<SysUser, Long> {

    Optional<SysUser> findByUsername(String username);

    boolean existsByUsername(String username);
    boolean existsByUsernameAndIdNot(String username, Long id);

    /**
     * 原子提升会话吊销版本 —— 禁止读-改-写（并发改密/停用会互相覆盖，导致某次吊销丢失）。
     * <p>
     * 不 clearAutomatically：调用方事务里通常还有未 flush 的审计 insert，
     * 清空持久化上下文会把这些写入一起丢掉；版本列实体侧 updatable=false，
     * 上下文里的旧值不会回写，所以无需清缓存。
     */
    @Modifying(flushAutomatically = true)
    @Query("update SysUser u set u.securityVersion = u.securityVersion + 1 where u.id = :id")
    int bumpSecurityVersion(@Param("id") Long id);
}
