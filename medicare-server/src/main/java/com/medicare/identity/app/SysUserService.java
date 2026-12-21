package com.medicare.identity.app;

import com.medicare.identity.domain.SysUser;
import com.medicare.exception.BusinessException;
import com.medicare.platform.audit.AuditActions;
import com.medicare.platform.audit.AuditDetail;
import com.medicare.platform.audit.AuditOutcome;
import com.medicare.platform.audit.AuditRecorder;
import com.medicare.platform.security.CurrentUserProvider;
import com.medicare.platform.security.Role;
import com.medicare.masterdata.spi.DoctorDirectory;
import com.medicare.identity.infra.SysUserRepository;
import com.medicare.platform.web.PageQuery;
import com.medicare.platform.web.PageResponse;
import com.medicare.util.CodeUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheConfig;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;
import java.util.Objects;

/**
 * 系统用户服务 — 用户 CRUD + 登录校验 + 密码管理。
 * <p>
 * 密码策略：创建时 BCrypt 加密；登录与改密的旧密码校验一律走 BCrypt，
 * 不再兼容明文口令（历史明文库必须显式重置口令后才能登录）；修改密码需验证旧密码。
 * 用户信息使用 Redis 缓存，写操作后自动清理缓存。
 */
@Service
@RequiredArgsConstructor
@CacheConfig(cacheNames = "users")
public class SysUserService {

    private final SysUserRepository sysUserRepository;
    private final CurrentUserProvider currentUserProvider;
    private final AuditRecorder auditRecorder;
    private final DoctorDirectory doctorDirectory;
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    /**
     * 用户分页列表（ADMIN 专用接口）。
     * <p>用户量级小，但 S12 要求集合 GET 统一返回 PageResponse；分页结果不进缓存（键带页码，收益低），
     * 固定 id 升序保证翻页稳定。
     */
    public PageResponse<SysUser> list(PageQuery query) {
        PageQuery pageQuery = query == null ? PageQuery.defaults() : query;
        PageRequest pageRequest = PageRequest.of(pageQuery.page(), pageQuery.size(),
                Sort.by(Sort.Direction.ASC, "id"));
        Page<SysUser> page = sysUserRepository.findAll(pageRequest);
        return pageQuery.toResponse(page.getContent(), page.getTotalElements());
    }

    @Cacheable(key = "#id", unless = "#result == null")
    public SysUser findById(Long id) {
        return sysUserRepository.findById(id)
                .orElseThrow(() -> new BusinessException("用户不存在"));
    }

    @Cacheable(key = "#username", unless = "#result == null")
    public SysUser findByUsername(String username) {
        return sysUserRepository.findByUsername(username)
                .orElseThrow(() -> new BusinessException("用户名或密码错误"));
    }

    /** 创建用户 — 密码 BCrypt 加密 + 用户名唯一性校验；审计绝不记录口令值 */
    @CacheEvict(allEntries = true)
    @Transactional
    public SysUser create(SysUser user) {
        if (sysUserRepository.existsByUsername(user.getUsername())) {
            throw new BusinessException(409, "用户名已存在");
        }
        // 服务端二次校验/默认：DTO @Pattern 只是第一道闸；直接调用 service 也不能写入非法角色
        user.setRole(normalizeRoleForCreate(user.getRole()));
        user.setPassword(passwordEncoder.encode(user.getPassword()));
        user = sysUserRepository.save(user);
        user.setCode(CodeUtils.generateCode("USR", user.getId()));
        SysUser saved = sysUserRepository.save(user);

        auditRecorder.record(AuditActions.USER_CREATE, AuditActions.EntityType.SYS_USER,
                String.valueOf(saved.getId()), null,
                AuditDetail.builder()
                        .put("code", saved.getCode())
                        .put("username", saved.getUsername())
                        .put("realName", saved.getRealName())
                        .put("role", saved.getRole())
                        .put("status", saved.getStatus())
                        .put("doctorId", saved.getDoctorId()));
        return saved;
    }

    @CacheEvict(allEntries = true)
    @Transactional
    public SysUser update(Long id, SysUser user) {
        SysUser existing = findById(id);
        if (sysUserRepository.existsByUsernameAndIdNot(user.getUsername(), id)) {
            throw new BusinessException(409, "用户名已存在");
        }
        String oldUsername = existing.getUsername();
        String oldRealName = existing.getRealName();
        String oldRole = existing.getRole();
        Integer oldStatus = existing.getStatus();
        Long oldDoctorId = existing.getDoctorId();
        // 角色：DTO 未传/null/空白表示「不改」，显式传值则服务端二次校验（防止绕过注解写入非法角色）
        String effectiveRole = (user.getRole() == null || user.getRole().isBlank())
                ? existing.getRole()
                : requireValidRole(user.getRole());
        // 更新时 null 表示保持原状态；只接受 0/1，避免绕过 DTO 直接调用 service 写入非法状态
        Integer effectiveStatus = user.getStatus() == null ? existing.getStatus() : user.getStatus();
        if (effectiveStatus == null || (effectiveStatus != 0 && effectiveStatus != 1)) {
            throw new BusinessException(400, "状态值不合法");
        }
        // 关联医生：仅医生角色保留；显式传入时校验存在性；未传且原本已是医生则保持原绑定
        Long requestedDoctorId = user.getDoctorId();
        Long effectiveDoctorId = null;
        if (SysUser.ROLE_DOCTOR.equals(effectiveRole)) {
            if (requestedDoctorId != null) {
                if (requestedDoctorId <= 0) {
                    throw new BusinessException(400, "关联医生不合法");
                }
                if (!doctorDirectory.existsAny(requestedDoctorId)) {
                    throw new BusinessException(404, "关联医生不存在");
                }
                effectiveDoctorId = requestedDoctorId;
            } else if (SysUser.ROLE_DOCTOR.equals(existing.getRole())) {
                effectiveDoctorId = existing.getDoctorId();
            }
        } else if (requestedDoctorId != null) {
            throw new BusinessException(400, "仅医生角色可以关联医生");
        }
        // 角色/状态变化必须吊销该用户全部会话（ADR-003：≤5 秒生效，本节点立即生效）
        boolean roleChanged = !Objects.equals(existing.getRole(), effectiveRole);
        boolean authorizationChanged = roleChanged
                || !Objects.equals(existing.getStatus(), effectiveStatus);
        existing.setUsername(user.getUsername());
        existing.setRealName(user.getRealName());
        existing.setRole(effectiveRole);
        existing.setStatus(effectiveStatus);
        existing.setDoctorId(effectiveDoctorId);
        SysUser saved = sysUserRepository.save(existing);

        auditRecorder.record(AuditActions.USER_UPDATE, AuditActions.EntityType.SYS_USER,
                String.valueOf(id), null,
                AuditDetail.builder()
                        .putChange("username", oldUsername, saved.getUsername())
                        .putChange("realName", oldRealName, saved.getRealName())
                        .putChange("role", oldRole, saved.getRole())
                        .putChange("status", oldStatus, saved.getStatus())
                        .putChange("doctorId", oldDoctorId, saved.getDoctorId()));
        if (roleChanged) {
            auditRecorder.record(AuditActions.USER_ROLE_CHANGE, AuditActions.EntityType.SYS_USER,
                    String.valueOf(id), null,
                    AuditDetail.builder().putChange("role", oldRole, saved.getRole()));
        }
        if (authorizationChanged) {
            revokeSessions(id);
        } else {
            currentUserProvider.invalidate(id);
        }
        return saved;
    }

    /** 删除用户 — 禁止删除超级管理员（DB 标志位，不再是 id == 1L / 用户名硬编码） */
    @CacheEvict(allEntries = true)
    @Transactional
    public void delete(Long id) {
        SysUser user = findById(id);
        if (user.isSuperAdmin()) {
            throw new BusinessException("不能删除超级管理员");
        }
        // 先 bump 再删行：行删除后 UPDATE 命中 0 行，删干净了版本也就无从谈起；
        // 真正兜底是 fail-closed —— 快照为空即 401，其它节点最迟一个缓存 TTL 收敛。
        revokeSessions(id);
        sysUserRepository.deleteById(id);

        auditRecorder.record(AuditActions.USER_DELETE, AuditActions.EntityType.SYS_USER,
                String.valueOf(id), null,
                AuditDetail.builder()
                        .put("username", user.getUsername())
                        .put("role", user.getRole()));
    }

    @CacheEvict(allEntries = true)
    @Transactional
    public void changePassword(Long id, String oldPassword, String newPassword) {
        SysUser user = findById(id);
        if (!passwordEncoder.matches(oldPassword, user.getPassword())) {
            throw new BusinessException("旧密码不正确");
        }
        user.setPassword(passwordEncoder.encode(newPassword));
        sysUserRepository.save(user);

        // 只记录「口令已修改」，新旧口令都不进审计
        auditRecorder.record(AuditActions.USER_PASSWORD_CHANGE, AuditActions.EntityType.SYS_USER,
                String.valueOf(id), null,
                AuditDetail.builder().putChanged("password"));
        // 改密后吊销所有旧会话（含当前会话）：下一请求 401，必须重新登录
        revokeSessions(id);
    }

    /**
     * 同事务吊销该用户全部会话：原子 +1 {@code sys_user.security_version} 并失效本节点缓存。
     * <p>
     * 为什么不用「读版本-加一-写回」：多实例并发改密/停用会互相覆盖，某次吊销直接丢失。
     * 为什么失效两次：提交前那次会被并发请求用旧值回填缓存，只做它就还得等 5s TTL ——
     * 违背 ADR-003「本节点立即生效」；提交后再清一次，保证下一请求一定回源。
     */
    private void revokeSessions(Long userId) {
        sysUserRepository.bumpSecurityVersion(userId);
        currentUserProvider.invalidate(userId);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    currentUserProvider.invalidate(userId);
                }
            });
        }
    }

    /**
     * 登录校验 —— 口令一律按 BCrypt 校验，不做任何明文/前缀分流。
     * <p>
     * 不再按 {@code startsWith("$2a$")} 之类的前缀判断格式（会把 {@code $2y$}/{@code $2b$}
     * 等合法密文误判为明文），也不再有明文比较（库里一旦出现明文口令即可直接登录，属降级/提权隐患）。
     * 非 BCrypt 存储（明文、空、null、非法格式）一律判定失败，统一抛 400「用户名或密码错误」，
     * 不区分「账号不存在 / 口令格式不对 / 口令错误」，避免信息泄露，也不会落到 500。
     * <p>
     * 登录成功会由 AuthController 写入 Session，不缓存登录凭据。
     * 登录/失败都会写一条 {@code LOGIN} 审计；本方法刻意不加 {@code @Transactional}：
     * 失败审计必须先落库再抛出业务异常（不能随回滚丢失）。
     */
    public SysUser login(String username, String rawPassword) {
        SysUser user;
        try {
            user = findByUsername(username);
        } catch (BusinessException e) {
            recordLoginFailure(username, "user_not_found");
            throw e;
        }
        if (user.getStatus() != 1) {
            recordLoginFailure(username, "account_disabled");
            throw new BusinessException("账号已被禁用");
        }
        // 空/掩码口令直接拒绝；其余一律交给 BCrypt 校验（matches 对明文/空/非法格式的存储返回 false）
        if (rawPassword == null || rawPassword.isEmpty()
                || !passwordEncoder.matches(rawPassword, user.getPassword())) {
            recordLoginFailure(username, "bad_credentials");
            throw new BusinessException("用户名或密码错误");
        }

        // 登录成功：认证上下文尚未建立，显式指定操作人（口令绝不进审计）
        auditRecorder.recordAs(user.getId(), user.getRole(), AuditActions.LOGIN,
                AuditActions.EntityType.SYS_USER, String.valueOf(user.getId()), null,
                AuditOutcome.SUCCESS,
                AuditDetail.builder()
                        .put("username", user.getUsername())
                        .put("role", user.getRole()));
        return user;
    }

    /** 创建：null/空白默认 doctor；其余必须是白名单角色 */
    private static String normalizeRoleForCreate(String raw) {
        if (raw == null || raw.isBlank()) {
            return Role.DOCTOR.value();
        }
        return requireValidRole(raw);
    }

    /** 服务端角色白名单（400「非法角色」），不依赖 DTO 注解 */
    private static String requireValidRole(String raw) {
        return Role.from(raw)
                .map(Role::value)
                .orElseThrow(() -> new BusinessException(400, "非法角色"));
    }

    /**
     * 登录失败留痕。
     * <p>
     * 登录不在业务事务内（见方法注释），审计 {@code save} 自成一个事务先落库，再抛出 400 ——
     * 安全事件不能因为业务异常回滚而丢失。明细只记用户名/原因，绝不记口令。
     */
    private void recordLoginFailure(String username, String reason) {
        auditRecorder.record(AuditActions.LOGIN, AuditActions.EntityType.SYS_USER,
                username == null ? "unknown" : username, null, AuditOutcome.FAILURE,
                AuditDetail.builder()
                        .put("username", username)
                        .put("reason", reason));
    }
}
