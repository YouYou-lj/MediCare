package com.medicare.clinical.app;

import com.medicare.clinical.api.RegistrationVO;
import com.medicare.clinical.domain.Registration;
import com.medicare.clinical.domain.Schedule;
import com.medicare.exception.BusinessException;
import com.medicare.masterdata.spi.FeeScheduleQuery;
import com.medicare.platform.audit.AuditActions;
import com.medicare.platform.audit.AuditDetail;
import com.medicare.platform.audit.AuditRecorder;
import com.medicare.platform.money.Money;
import com.medicare.platform.web.PageQuery;
import com.medicare.platform.web.PageResponse;
import com.medicare.clinical.infra.RegistrationRepository;
import com.medicare.clinical.infra.ScheduleRepository;
import com.medicare.util.CodeUtils;
import com.medicare.reporting.spi.StatsCacheInvalidator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.util.List;

/**
 * 挂号服务 — 挂号预约核心流程。
 * <p>
 * 并发正确性<b>全部来自数据库约束</b>（ADR-006：锁不是正确性手段）：
 * 号源由条件 UPDATE 保证不超卖；号序由 {@code uk_reg_schedule_seq} 唯一键 + 冲突重试保证；
 * 重复提交由 controller 层的 {@code idempotency_key} 唯一键保证。本类不再持有任何业务锁。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RegistrationService {

    /**
     * 号序冲突的整笔重试上限。
     * <p>
     * 每次重试都是新事务：MySQL REPEATABLE READ 下同一事务内的普通 SELECT 会复用旧快照，
     * 看不到其它事务刚插入的号序，所以必须在事务外重试。上限 5 覆盖「5 个号位同时被抢」的最坏情况
     * （每一轮只有一个并发插入者成功，最后一个最多需要 5 次尝试）；上限存在是为了避免极端情况下无限重试。
     */
    private static final int MAX_SEQ_NO_ATTEMPTS = 5;

    private final RegistrationRepository registrationRepository;
    private final ScheduleRepository scheduleRepository;
    private final StatsCacheInvalidator statsCacheInvalidator;
    private final AuditRecorder auditRecorder;
    private final FeeScheduleQuery feeScheduleQuery;
    private final TransactionTemplate transactionTemplate;

    /**
     * 今日挂号分页列表（interface 用）。
     * <p>排序沿用 SQL 里的 {@code reg_time DESC}，Pageable 不携带 Sort —— 原生 SQL 自带 ORDER BY，
     * 再叠一层排序会生成两条 ORDER BY。
     */
    public PageResponse<RegistrationVO> findTodayList(PageQuery query, LocalDate date, Integer status) {
        PageQuery pageQuery = query == null ? PageQuery.defaults() : query;
        Page<RegistrationVO> page = registrationRepository.findTodayListPage(date, status,
                PageRequest.of(pageQuery.page(), pageQuery.size()));
        return pageQuery.toResponse(page.getContent(), page.getTotalElements());
    }

    public List<RegistrationVO> findByDoctorAndStatusIn(Long doctorId, List<Integer> statuses) {
        return registrationRepository.findByDoctorAndStatusIn(doctorId, statuses);
    }

    public List<RegistrationVO> findByPatientId(Long patientId) {
        return registrationRepository.findByPatientId(patientId);
    }

    /**
     * 挂号 —— 服务端权威金额 + 数据库约束保证并发正确性（ADR-006：锁不是正确性手段）。
     * <p>
     * 并发正确性来源（全部在数据库）：
     * <ol>
     *   <li><b>号源不超卖</b>：条件 UPDATE {@code remain_slots = remain_slots - 1 WHERE remain_slots > 0}；</li>
     *   <li><b>号序不重复</b>：{@code uk_reg_schedule_seq(schedule_id, seq_no)} 唯一键 + 整笔事务重试
     *       （≤{@value #MAX_SEQ_NO_ATTEMPTS} 次）；</li>
     *   <li><b>重复提交</b>：由 controller 的 {@code Idempotency-Key} + {@code idempotency_key} 唯一键兜底。</li>
     * </ol>
     * 重试用尽 → 409「号序分配冲突，请重试」。
     */
    @CacheEvict(cacheNames = "schedules", allEntries = true)
    public Registration register(Long patientId, Long scheduleId) {
        int attempts = 0;
        while (true) {
            try {
                return transactionTemplate.execute(status -> registerOnce(patientId, scheduleId));
            } catch (DataIntegrityViolationException conflict) {
                if (!isSeqNoConflict(conflict)) {
                    throw conflict;
                }
                attempts++;
                log.warn("挂号号序冲突（uk_reg_schedule_seq），重试 {}/{} scheduleId={}",
                        attempts, MAX_SEQ_NO_ATTEMPTS, scheduleId);
                if (attempts >= MAX_SEQ_NO_ATTEMPTS) {
                    throw new BusinessException(409, "号序分配冲突，请重试");
                }
            }
        }
    }

    /** 单次挂号事务体：扣号源 → 取价 → max+1 分配号序并插入（唯一键兜底）→ 编号/审计/清缓存 */
    private Registration registerOnce(Long patientId, Long scheduleId) {
        // 1. 原子扣减号源（WHERE remain_slots > 0 防超卖）
        int affected = scheduleRepository.decrementRemain(scheduleId);
        if (affected == 0) {
            throw new BusinessException(409, "号源不足，请选择其他号源");
        }

        // 2. 获取排班信息
        Schedule schedule = scheduleRepository.findById(scheduleId)
                .orElseThrow(() -> new BusinessException(404, "排班不存在"));

        // 3. 挂号费服务端权威取价：科室价目 → 全院默认 → 无匹配直接 409（不给客户端/默认价兜底）
        Money fee = feeScheduleQuery.requireRegistrationFee(schedule.getDoctorId());

        // 4. 创建挂号记录（seqNo = 当前 max+1；唯一键冲突由外层整笔重试）
        Registration reg = new Registration();
        reg.setPatientId(patientId);
        reg.setScheduleId(scheduleId);
        reg.setDoctorId(schedule.getDoctorId());
        reg.setStatus(Registration.STATUS_WAITING);
        reg.setSeqNo(registrationRepository.findMaxSeqNoByScheduleId(scheduleId) + 1);
        reg.setFee(fee.value());
        reg = registrationRepository.saveAndFlush(reg);
        reg.setCode(CodeUtils.generateCode("REG", reg.getId()));
        registrationRepository.save(reg);

        // 清理仪表盘缓存
        statsCacheInvalidator.invalidate();

        auditRecorder.record(AuditActions.REGISTRATION_CREATE, AuditActions.EntityType.REGISTRATION,
                String.valueOf(reg.getId()), patientId,
                AuditDetail.builder()
                        .put("code", reg.getCode())
                        .put("scheduleId", scheduleId)
                        .put("doctorId", reg.getDoctorId())
                        .put("seqNo", reg.getSeqNo())
                        .put("regType", feeScheduleQuery.registrationRegType())
                        .put("fee", reg.getFee()));
        return reg;
    }

    /** 是否号序唯一键冲突（其它完整性错误不重试，原样抛出） */
    private static boolean isSeqNoConflict(DataIntegrityViolationException exception) {
        Throwable cause = exception;
        while (cause != null) {
            if (cause instanceof ConstraintViolationException constraintViolation) {
                String constraintName = constraintViolation.getConstraintName();
                if (constraintName != null && constraintName.contains("uk_reg_schedule_seq")) {
                    return true;
                }
            }
            String message = cause.getMessage();
            if (message != null && message.contains("uk_reg_schedule_seq")) {
                return true;
            }
            cause = cause.getCause();
        }
        return false;
    }

    /**
     * 叫号 — 状态 0→1
     */
    @Transactional
    public void callPatient(Long id) {
        int affected = registrationRepository.callPatient(id);
        if (affected == 0) {
            throw new BusinessException(409, "叫号失败，可能该挂号不在候诊状态");
        }
        auditRecorder.record(AuditActions.REGISTRATION_CALL, AuditActions.EntityType.REGISTRATION,
                String.valueOf(id), null, AuditDetail.builder());
    }

    /**
     * 完成就诊 — 状态 1→2
     */
    @Transactional
    public void completeRegistration(Long id) {
        int affected = registrationRepository.completeRegistration(id);
        if (affected == 0) {
            throw new BusinessException(409, "完成就诊失败，可能该挂号不在就诊中状态");
        }
        auditRecorder.record(AuditActions.REGISTRATION_COMPLETE, AuditActions.EntityType.REGISTRATION,
                String.valueOf(id), null, AuditDetail.builder());
    }

    /**
     * 取消挂号 — 状态改为已取消 + 回增号源
     */
    @Transactional
    @CacheEvict(cacheNames = "schedules", allEntries = true)
    public void cancelRegistration(Long id) {
        // 条件更新保证并发取消只有一次成功；只有真正把状态改为已取消的请求才回补号源。
        int affected = registrationRepository.cancelRegistration(id);
        if (affected == 0) {
            Registration existing = registrationRepository.findById(id)
                    .orElseThrow(() -> new BusinessException(404, "挂号不存在"));
            if (existing.getStatus() == Registration.STATUS_CANCELLED) {
                throw new BusinessException(409, "该挂号已取消");
            }
            if (existing.getStatus() == Registration.STATUS_COMPLETED) {
                throw new BusinessException(409, "已完成的挂号不能取消");
            }
            throw new BusinessException(409, "当前状态不能取消挂号");
        }
        Registration reg = registrationRepository.findById(id)
                .orElseThrow(() -> new BusinessException(404, "挂号不存在"));
        // 回增号源（带上界保护，不超过 totalSlots）
        scheduleRepository.incrementRemain(reg.getScheduleId());

        // 清理仪表盘缓存
        statsCacheInvalidator.invalidate();

        auditRecorder.record(AuditActions.REGISTRATION_CANCEL, AuditActions.EntityType.REGISTRATION,
                String.valueOf(id), reg.getPatientId(),
                AuditDetail.builder()
                        .put("code", reg.getCode())
                        .put("scheduleId", reg.getScheduleId()));
    }
}
