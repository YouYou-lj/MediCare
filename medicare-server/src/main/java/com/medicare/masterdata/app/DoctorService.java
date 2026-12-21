package com.medicare.masterdata.app;

import com.medicare.entity.Department;
import com.medicare.entity.Doctor;
import com.medicare.exception.BusinessException;
import com.medicare.identity.spi.DoctorAccountBinding;
import com.medicare.masterdata.api.DoctorCreateRequest;
import com.medicare.masterdata.api.DoctorResponse;
import com.medicare.masterdata.api.DoctorUpdateRequest;
import com.medicare.masterdata.domain.DoctorStatus;
import com.medicare.masterdata.infra.JpaDepartmentRepository;
import com.medicare.masterdata.infra.JpaDoctorRepository;
import com.medicare.platform.audit.AuditActions;
import com.medicare.platform.audit.AuditDetail;
import com.medicare.platform.audit.AuditRecorder;
import com.medicare.platform.security.CurrentUserProvider;
import com.medicare.platform.web.PageQuery;
import com.medicare.platform.web.PageResponse;
import com.medicare.util.CodeUtils;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * 医生管理用例。
 * <p>
 * 关键不变量：
 * <ul>
 *   <li>医生必须属于一个存在的科室；工号由服务端生成且唯一；</li>
 *   <li>医生 ↔ 账号一对一：一个医生至多绑定一个 {@code role=doctor} 账号，反之亦然；</li>
 *   <li>停用只影响后续排班，不影响历史病历/挂号（因此不提供硬删除）。</li>
 * </ul>
 * {@link #assertAssignable(Long)} 是给排班模块（C3）预留的校验入口，本轮只实现不接线。
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class DoctorService {

    private final JpaDoctorRepository doctorRepository;
    private final JpaDepartmentRepository departmentRepository;
    private final DoctorAccountBinding doctorAccountBinding;
    private final CurrentUserProvider currentUserProvider;
    private final AuditRecorder auditRecorder;

    /**
     * 医生分页列表。
     *
     * @param query        页码/每页条数
     * @param departmentId 科室过滤，可空
     * @param status       状态过滤 0/1，可空
     */
    public PageResponse<DoctorResponse> list(PageQuery query, Long departmentId, Integer status) {
        PageQuery pageQuery = query == null ? PageQuery.defaults() : query;
        Integer statusFilter = status == null ? null : requireStatus(status).value();
        PageRequest pageRequest = PageRequest.of(pageQuery.page(), pageQuery.size(), Sort.by(Sort.Direction.ASC, "id"));

        Page<Doctor> page = (departmentId == null && statusFilter == null)
                ? doctorRepository.findAll(pageRequest)
                : doctorRepository.findAll(specification(departmentId, statusFilter), pageRequest);

        Map<Long, String> departmentNames = departmentNames(page.getContent());
        List<DoctorResponse> items = page.getContent().stream()
                .map(doctor -> toResponse(doctor, departmentNames.get(doctor.getDepartmentId())))
                .toList();
        return pageQuery.toResponse(items, page.getTotalElements());
    }

    /** 医生详情；不存在 → 404 */
    public DoctorResponse get(Long id) {
        Doctor doctor = require(id);
        return toResponse(doctor, departmentName(doctor.getDepartmentId()));
    }

    /** 新建医生；科室不存在 → 404 */
    @Transactional
    public DoctorResponse create(DoctorCreateRequest request) {
        requireDepartment(request.departmentId());

        Doctor doctor = new Doctor();
        doctor.setName(request.name().trim());
        doctor.setDepartmentId(request.departmentId());
        doctor.setTitle(trimToNull(request.title()));
        doctor.setStatus(DoctorStatus.ACTIVE.value());
        // 同科室：code 在基线中为 NOT NULL + UNIQUE，先占位取得自增 id，再回填 DOC-000001。
        doctor.setCode(placeholderCode());
        doctor = doctorRepository.save(doctor);
        doctor.setCode(CodeUtils.generateCode("DOC", doctor.getId()));
        doctor = doctorRepository.save(doctor);

        auditRecorder.record(AuditActions.DOCTOR_CREATE, AuditActions.EntityType.DOCTOR,
                String.valueOf(doctor.getId()), null,
                AuditDetail.builder()
                        .put("code", doctor.getCode())
                        .put("name", doctor.getName())
                        .put("departmentId", doctor.getDepartmentId())
                        .put("title", doctor.getTitle())
                        .put("status", doctor.getStatus()));
        return toResponse(doctor, departmentName(request.departmentId()));
    }

    /** 更新医生；科室不存在 → 404 */
    @Transactional
    public DoctorResponse update(Long id, DoctorUpdateRequest request) {
        Doctor existing = require(id);
        requireDepartment(request.departmentId());

        String oldName = existing.getName();
        Long oldDepartmentId = existing.getDepartmentId();
        String oldTitle = existing.getTitle();
        existing.setName(request.name().trim());
        existing.setDepartmentId(request.departmentId());
        existing.setTitle(trimToNull(request.title()));
        Doctor saved = doctorRepository.save(existing);

        auditRecorder.record(AuditActions.DOCTOR_UPDATE, AuditActions.EntityType.DOCTOR,
                String.valueOf(id), null,
                AuditDetail.builder()
                        .putChange("name", oldName, saved.getName())
                        .putChange("departmentId", oldDepartmentId, saved.getDepartmentId())
                        .putChange("title", oldTitle, saved.getTitle()));
        return toResponse(saved, departmentName(saved.getDepartmentId()));
    }

    /** 启停医生；停用后 {@link #assertAssignable(Long)} 会拒绝排班。 */
    @Transactional
    public DoctorResponse changeStatus(Long id, Integer status) {
        Doctor existing = require(id);
        Integer oldStatus = existing.getStatus();
        existing.setStatus(requireStatus(status).value());
        Doctor saved = doctorRepository.save(existing);

        auditRecorder.record(AuditActions.DOCTOR_STATUS, AuditActions.EntityType.DOCTOR,
                String.valueOf(id), null,
                AuditDetail.builder().putChange("status", oldStatus, saved.getStatus()));
        return toResponse(saved, departmentName(saved.getDepartmentId()));
    }

    /**
     * 绑定医生账号（一对一）。
     * <p>
     * 只允许绑定 {@code role=doctor} 的账号；医生或账号已绑定了别的对象 → 409。
     * 绑定成功后立即失效该用户的权威快照缓存，使 {@code doctorId} 在下一请求生效。
     */
    @Transactional
    @CacheEvict(cacheNames = "users", allEntries = true)
    public void bindAccount(Long doctorId, Long userId) {
        require(doctorId);
        // 账号存在性/医生角色/一对一冲突由 identity.spi.DoctorAccountBinding 统一校验（404/422/409 文案不变）
        doctorAccountBinding.bind(userId, doctorId);
        // 绑定关系进入 CurrentUser.doctorId，必须让该用户的会话快照立即收敛（而不是等 5s TTL）。
        currentUserProvider.invalidate(userId);

        auditRecorder.record(AuditActions.DOCTOR_ACCOUNT_BIND, AuditActions.EntityType.DOCTOR,
                String.valueOf(doctorId), null,
                AuditDetail.builder().put("userId", userId));
    }

    /** 解绑医生账号；未绑定视为幂等成功（不删账号，只清关系）。 */
    @Transactional
    @CacheEvict(cacheNames = "users", allEntries = true)
    public void unbindAccount(Long doctorId) {
        require(doctorId);
        // 先取被解绑账号 id 用于失效缓存/审计，再走 SPI 解绑（未绑定 → no-op，保持幂等）
        Optional<Long> accountId = doctorAccountBinding.findAccountIdByDoctorId(doctorId);
        doctorAccountBinding.unbind(doctorId);
        accountId.ifPresent(userId -> {
            currentUserProvider.invalidate(userId);

            auditRecorder.record(AuditActions.DOCTOR_ACCOUNT_UNBIND, AuditActions.EntityType.DOCTOR,
                    String.valueOf(doctorId), null,
                    AuditDetail.builder().put("userId", userId));
        });
    }

    /**
     * 排班前置校验：医生存在且处于「在职」状态。
     * <p>
     * C3 创建号源时调用；停用医生 → 422（业务规则不满足，而不是 404）。
     *
     * @throws BusinessException 404 医生不存在；422 医生已停用
     */
    public void assertAssignable(Long doctorId) {
        Doctor doctor = require(doctorId);
        if (!DoctorStatus.isActive(doctor.getStatus())) {
            throw new BusinessException(422, "医生已停用，不能排班");
        }
    }

    // ------------------------------------------------------------------ helpers

    private Doctor require(Long id) {
        return doctorRepository.findById(id)
                .orElseThrow(() -> new BusinessException(404, "医生不存在"));
    }

    private void requireDepartment(Long departmentId) {
        if (departmentId == null || !departmentRepository.existsById(departmentId)) {
            throw new BusinessException(404, "所属科室不存在");
        }
    }

    private static DoctorStatus requireStatus(Integer raw) {
        return DoctorStatus.from(raw)
                .orElseThrow(() -> new BusinessException(400, "状态值不合法"));
    }

    private String departmentName(Long departmentId) {
        return departmentRepository.findById(departmentId)
                .map(Department::getName)
                .orElse(null);
    }

    /** 批量取科室名，避免列表 N+1 */
    private Map<Long, String> departmentNames(List<Doctor> doctors) {
        Set<Long> departmentIds = doctors.stream()
                .map(Doctor::getDepartmentId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (departmentIds.isEmpty()) {
            return Map.of();
        }
        return departmentRepository.findAllById(departmentIds).stream()
                .collect(Collectors.toMap(Department::getId, Department::getName));
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static Specification<Doctor> specification(Long departmentId, Integer status) {
        return (root, query, criteriaBuilder) -> {
            List<Predicate> predicates = new ArrayList<>(2);
            if (departmentId != null) {
                predicates.add(criteriaBuilder.equal(root.get("departmentId"), departmentId));
            }
            if (status != null) {
                predicates.add(criteriaBuilder.equal(root.get("status"), status));
            }
            return criteriaBuilder.and(predicates.toArray(Predicate[]::new));
        };
    }

    private static DoctorResponse toResponse(Doctor doctor, String departmentName) {
        return new DoctorResponse(
                doctor.getId(),
                doctor.getCode(),
                doctor.getName(),
                doctor.getDepartmentId(),
                departmentName,
                doctor.getTitle(),
                doctor.getStatus(),
                doctor.getCreateTime(),
                doctor.getUpdateTime());
    }

    /** 占位编号：32 字符以内、全局唯一，保证 code NOT NULL 的 INSERT 能通过 */
    private static String placeholderCode() {
        String hex = UUID.randomUUID().toString().replace("-", "");
        return "TMP-" + hex.substring(0, 28);
    }
}
