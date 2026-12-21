package com.medicare.masterdata.app;

import com.medicare.entity.Doctor;
import com.medicare.entity.FeeSchedule;
import com.medicare.exception.BusinessException;
import com.medicare.masterdata.api.FeeScheduleCreateRequest;
import com.medicare.masterdata.api.FeeScheduleResponse;
import com.medicare.masterdata.api.FeeScheduleUpdateRequest;
import com.medicare.masterdata.domain.RegType;
import com.medicare.masterdata.infra.JpaDepartmentRepository;
import com.medicare.masterdata.infra.JpaDoctorRepository;
import com.medicare.masterdata.infra.JpaFeeScheduleRepository;
import com.medicare.masterdata.spi.FeeScheduleQuery;
import com.medicare.platform.audit.AuditActions;
import com.medicare.platform.audit.AuditDetail;
import com.medicare.platform.audit.AuditRecorder;
import com.medicare.platform.money.Money;
import com.medicare.platform.web.PageQuery;
import com.medicare.platform.web.PageResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

/**
 * 挂号费价目用例 —— 金额权威的唯一配置来源（C5）。
 * <p>
 * 挂号码不再硬编码：{@code RegistrationService#register} 通过
 * {@link #requireRegistrationFee(Long)} 取价，顺序为
 * <ol>
 *   <li>医生所属科室的「普通」启用价目；</li>
 *   <li>回退「全院默认」（{@code department_id = 0}）的「普通」启用价目；</li>
 *   <li>两者都没有/都停用 → 409「未配置该科室的挂号费」，**拒绝挂号**（不给默认价兜底）。</li>
 * </ol>
 * 当前 {@code schedule} 没有号别字段，因此固定按 {@link RegType#NORMAL} 取价；
 * {@link RegType#EXPERT} 只是价目表预留维度（V5 种子有专家价），不要为它造挂号入口。
 * <p>
 * 金额用 {@link Money} 归一化（scale=2 HALF_UP）；落库/响应仍是 {@link BigDecimal}。
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class FeeScheduleService implements FeeScheduleQuery {

    private static final int STATUS_ENABLED = 1;
    private static final int STATUS_DISABLED = 0;

    private final JpaFeeScheduleRepository feeScheduleRepository;
    private final JpaDepartmentRepository departmentRepository;
    private final JpaDoctorRepository doctorRepository;
    private final AuditRecorder auditRecorder;

    /**
     * 价目分页列表。
     * <p>排序沿用改造前的「科室 → 号别 → id」升序（SQL 侧排序语义不变）。
     * 价目量级小，但接口契约统一为 PageResponse（S12：所有集合 GET 分页）。
     */
    public PageResponse<FeeScheduleResponse> list(PageQuery query) {
        PageQuery pageQuery = query == null ? PageQuery.defaults() : query;
        PageRequest pageRequest = PageRequest.of(pageQuery.page(), pageQuery.size(),
                Sort.by(Sort.Direction.ASC, "departmentId", "regType", "id"));
        Page<FeeSchedule> page = feeScheduleRepository.findAll(pageRequest);
        return pageQuery.toResponse(
                page.getContent().stream().map(FeeScheduleService::toResponse).toList(),
                page.getTotalElements());
    }

    /** 新增价目：维度唯一（DB 唯一键 + 应用侧预检），冲突 → 409 */
    @Transactional
    public FeeScheduleResponse create(FeeScheduleCreateRequest request) {
        String regType = requireRegType(request.regType());
        Long departmentId = normalizeDepartmentId(request.departmentId());
        if (feeScheduleRepository.existsByDepartmentIdAndRegType(departmentId, regType)) {
            throw new BusinessException(409, "该科室该号别的价目已存在");
        }
        FeeSchedule feeSchedule = new FeeSchedule();
        feeSchedule.setDepartmentId(departmentId);
        feeSchedule.setRegType(regType);
        feeSchedule.setAmount(requireAmount(request.amount()).value());
        feeSchedule.setStatus(request.status() == null ? STATUS_ENABLED : requireStatus(request.status()));
        FeeSchedule saved = feeScheduleRepository.save(feeSchedule);

        // 金额敏感配置：改价必须留痕（ADR-009 决策 6），与业务同事务
        auditRecorder.record(AuditActions.FEE_SCHEDULE_CREATE, AuditActions.EntityType.FEE_SCHEDULE,
                String.valueOf(saved.getId()), null,
                AuditDetail.builder()
                        .put("departmentId", saved.getDepartmentId())
                        .put("regType", saved.getRegType())
                        .put("amount", saved.getAmount())
                        .put("status", saved.getStatus()));
        return toResponse(saved);
    }

    /** 更新价目维度/金额；维度冲突 → 409 */
    @Transactional
    public FeeScheduleResponse update(Long id, FeeScheduleUpdateRequest request) {
        FeeSchedule existing = require(id);
        Long oldDepartmentId = existing.getDepartmentId();
        String oldRegType = existing.getRegType();
        BigDecimal oldAmount = existing.getAmount();
        String regType = requireRegType(request.regType());
        Long departmentId = normalizeDepartmentId(request.departmentId());
        if (feeScheduleRepository.existsByDepartmentIdAndRegTypeAndIdNot(departmentId, regType, id)) {
            throw new BusinessException(409, "该科室该号别的价目已存在");
        }
        existing.setDepartmentId(departmentId);
        existing.setRegType(regType);
        existing.setAmount(requireAmount(request.amount()).value());
        FeeSchedule saved = feeScheduleRepository.save(existing);

        auditRecorder.record(AuditActions.FEE_SCHEDULE_UPDATE, AuditActions.EntityType.FEE_SCHEDULE,
                String.valueOf(id), null,
                AuditDetail.builder()
                        .putChange("departmentId", oldDepartmentId, saved.getDepartmentId())
                        .putChange("regType", oldRegType, saved.getRegType())
                        .putChange("amount", oldAmount, saved.getAmount()));
        return toResponse(saved);
    }

    /** 启停价目；0/1 之外 → 400 */
    @Transactional
    public FeeScheduleResponse changeStatus(Long id, Integer status) {
        FeeSchedule existing = require(id);
        Integer oldStatus = existing.getStatus();
        existing.setStatus(requireStatus(status));
        FeeSchedule saved = feeScheduleRepository.save(existing);

        auditRecorder.record(AuditActions.FEE_SCHEDULE_STATUS, AuditActions.EntityType.FEE_SCHEDULE,
                String.valueOf(id), null,
                AuditDetail.builder().putChange("status", oldStatus, saved.getStatus()));
        return toResponse(saved);
    }

    /** 删除价目（配置错误纠正；没有外键引用） */
    @Transactional
    public void delete(Long id) {
        FeeSchedule existing = require(id);
        feeScheduleRepository.delete(existing);

        auditRecorder.record(AuditActions.FEE_SCHEDULE_DELETE, AuditActions.EntityType.FEE_SCHEDULE,
                String.valueOf(id), null,
                AuditDetail.builder()
                        .put("departmentId", existing.getDepartmentId())
                        .put("regType", existing.getRegType())
                        .put("amount", existing.getAmount())
                        .put("status", existing.getStatus()));
    }

    /**
     * 挂号取价（{@link FeeScheduleQuery} SPI 实现）—— 服务端权威，客户端无法影响金额。
     *
     * @param doctorId 排班上的医生 ID（可为空：排班缺医生时直接走全院默认折算）
     * @return 本次挂号应收金额
     * @throws BusinessException 409：该科室与全院默认都没有启用价目
     */
    @Override
    public Money requireRegistrationFee(Long doctorId) {
        Long departmentId = doctorId == null ? null
                : doctorRepository.findById(doctorId)
                .map(Doctor::getDepartmentId)
                .orElse(null);

        if (departmentId != null) {
            Money departmentFee = feeScheduleRepository
                    .findByDepartmentIdAndRegTypeAndStatus(departmentId, FeeScheduleQuery.REGISTRATION_REG_TYPE, STATUS_ENABLED)
                    .map(fee -> Money.of(fee.getAmount()))
                    .orElse(null);
            if (departmentFee != null) {
                return departmentFee;
            }
        }
        return globalRegistrationFee();
    }

    // ------------------------------------------------------------------ helpers

    private Money globalRegistrationFee() {
        return feeScheduleRepository
                .findByDepartmentIdAndRegTypeAndStatus(FeeSchedule.GLOBAL_DEPARTMENT_ID, FeeScheduleQuery.REGISTRATION_REG_TYPE, STATUS_ENABLED)
                .map(fee -> Money.of(fee.getAmount()))
                .orElseThrow(() -> new BusinessException(409, "未配置该科室的挂号费"));
    }

    private FeeSchedule require(Long id) {
        return feeScheduleRepository.findById(id)
                .orElseThrow(() -> new BusinessException(404, "价目不存在"));
    }

    /** 号别必须是已支持的值（普通/专家）；未知值 → 400 */
    private static String requireRegType(String raw) {
        return RegType.from(raw)
                .map(RegType::value)
                .orElseThrow(() -> new BusinessException(400, "号别只能是：普通/专家"));
    }

    /** 科室 ID 归一化：0=全院默认；非 0 必须是已存在科室 */
    private Long normalizeDepartmentId(Long raw) {
        if (raw == null) {
            throw new BusinessException(400, "科室不能为空（0 表示全院默认）");
        }
        if (raw < 0) {
            throw new BusinessException(400, "科室 ID 不能为负数（0 表示全院默认）");
        }
        if (raw != FeeSchedule.GLOBAL_DEPARTMENT_ID && !departmentRepository.existsById(raw)) {
            throw new BusinessException(404, "科室不存在");
        }
        return raw;
    }

    /** 金额归一化（Money：scale=2 HALF_UP），负数 → 400 */
    private static Money requireAmount(BigDecimal raw) {
        if (raw == null) {
            throw new BusinessException(400, "挂号费不能为空");
        }
        Money amount = Money.of(raw);
        if (amount.isNegative()) {
            throw new BusinessException(400, "挂号费不能为负数");
        }
        return amount;
    }

    private static int requireStatus(Integer raw) {
        if (raw == null || (raw != STATUS_ENABLED && raw != STATUS_DISABLED)) {
            throw new BusinessException(400, "状态只能是 0 或 1");
        }
        return raw;
    }

    private static FeeScheduleResponse toResponse(FeeSchedule feeSchedule) {
        return new FeeScheduleResponse(
                feeSchedule.getId(),
                feeSchedule.getDepartmentId(),
                feeSchedule.getRegType(),
                feeSchedule.getAmount(),
                feeSchedule.getStatus(),
                feeSchedule.getCreateTime(),
                feeSchedule.getUpdateTime());
    }
}
