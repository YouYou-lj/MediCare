package com.medicare.masterdata.app;

import com.medicare.entity.Department;
import com.medicare.exception.BusinessException;
import com.medicare.masterdata.api.DepartmentCreateRequest;
import com.medicare.masterdata.api.DepartmentResponse;
import com.medicare.masterdata.api.DepartmentUpdateRequest;
import com.medicare.masterdata.domain.DepartmentStatus;
import com.medicare.masterdata.infra.JpaDepartmentRepository;
import com.medicare.masterdata.infra.JpaDoctorRepository;
import com.medicare.masterdata.infra.JpaFeeScheduleRepository;
import com.medicare.platform.audit.AuditActions;
import com.medicare.platform.audit.AuditDetail;
import com.medicare.platform.audit.AuditRecorder;
import com.medicare.platform.web.PageQuery;
import com.medicare.platform.web.PageResponse;
import com.medicare.util.CodeUtils;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

/**
 * 科室管理用例。
 * <p>
 * 分层职责：controller 只做协议转换与授权；本类持有唯一性/启停/删除守卫等业务规则；
 * 实体仍是历史 {@code com.medicare.entity.Department}（保持既有 import 不破坏），
 * 状态语义集中在 {@link DepartmentStatus}。
 * <p>
 * 不再使用 Redis 缓存：分页结果缓存收益低且容易脏；写路径少，直接查库更可控。
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class DepartmentService {

    private final JpaDepartmentRepository departmentRepository;
    private final JpaDoctorRepository doctorRepository;
    private final JpaFeeScheduleRepository feeScheduleRepository;
    private final AuditRecorder auditRecorder;

    /**
     * 科室分页列表。
     *
     * @param query   页码/每页条数（已归一化，size 上限 100）
     * @param keyword 名称关键字，可空
     * @param status  状态过滤 0/1，可空
     */
    public PageResponse<DepartmentResponse> list(PageQuery query, String keyword, Integer status) {
        PageQuery pageQuery = query == null ? PageQuery.defaults() : query;
        Integer statusFilter = status == null ? null : requireStatus(status).value();
        String nameKeyword = normalizeKeyword(keyword);
        PageRequest pageRequest = PageRequest.of(pageQuery.page(), pageQuery.size(), Sort.by(Sort.Direction.ASC, "id"));

        Page<Department> page = (nameKeyword == null && statusFilter == null)
                ? departmentRepository.findAll(pageRequest)
                : departmentRepository.findAll(specification(nameKeyword, statusFilter), pageRequest);

        return pageQuery.toResponse(
                page.getContent().stream().map(DepartmentService::toResponse).toList(),
                page.getTotalElements());
    }

    /** 科室详情；不存在 → 404 */
    public DepartmentResponse get(Long id) {
        return toResponse(require(id));
    }

    /** 新建科室；名称唯一（DB 唯一键 + 应用侧预检），冲突 → 409 */
    @Transactional
    public DepartmentResponse create(DepartmentCreateRequest request) {
        String name = request.name().trim();
        if (departmentRepository.existsByName(name)) {
            throw new BusinessException(409, "科室名称已存在");
        }

        Department department = new Department();
        department.setName(name);
        department.setLocation(trimToNull(request.location()));
        department.setPhone(trimToNull(request.phone()));
        department.setStatus(DepartmentStatus.ENABLED.value());
        // code 列在 Flyway 基线中为 NOT NULL + UNIQUE：
        // 先用唯一占位值完成 INSERT 取得自增 id，再回填业务编号（DEP-000001 依赖 id）。
        department.setCode(placeholderCode());
        department = departmentRepository.save(department);
        department.setCode(CodeUtils.generateCode("DEP", department.getId()));
        department = departmentRepository.save(department);

        auditRecorder.record(AuditActions.DEPARTMENT_CREATE, AuditActions.EntityType.DEPARTMENT,
                String.valueOf(department.getId()), null,
                AuditDetail.builder()
                        .put("code", department.getCode())
                        .put("name", department.getName())
                        .put("location", department.getLocation())
                        .put("phone", department.getPhone())
                        .put("status", department.getStatus()));
        return toResponse(department);
    }

    /** 更新科室基础信息；名称冲突 → 409 */
    @Transactional
    public DepartmentResponse update(Long id, DepartmentUpdateRequest request) {
        Department existing = require(id);
        String oldName = existing.getName();
        String oldLocation = existing.getLocation();
        String oldPhone = existing.getPhone();
        String name = request.name().trim();
        if (departmentRepository.existsByNameAndIdNot(name, id)) {
            throw new BusinessException(409, "科室名称已存在");
        }
        existing.setName(name);
        existing.setLocation(trimToNull(request.location()));
        existing.setPhone(trimToNull(request.phone()));
        Department saved = departmentRepository.save(existing);

        auditRecorder.record(AuditActions.DEPARTMENT_UPDATE, AuditActions.EntityType.DEPARTMENT,
                String.valueOf(id), null,
                AuditDetail.builder()
                        .putChange("name", oldName, saved.getName())
                        .putChange("location", oldLocation, saved.getLocation())
                        .putChange("phone", oldPhone, saved.getPhone()));
        return toResponse(saved);
    }

    /** 启停科室；0/1 之外 → 400 */
    @Transactional
    public DepartmentResponse changeStatus(Long id, Integer status) {
        Department existing = require(id);
        Integer oldStatus = existing.getStatus();
        existing.setStatus(requireStatus(status).value());
        Department saved = departmentRepository.save(existing);

        auditRecorder.record(AuditActions.DEPARTMENT_STATUS, AuditActions.EntityType.DEPARTMENT,
                String.valueOf(id), null,
                AuditDetail.builder().putChange("status", oldStatus, saved.getStatus()));
        return toResponse(saved);
    }

    /**
     * 删除科室 —— 只在科室下没有医生时允许，否则 409。
     * <p>
     * 主数据优先用启停表达「不可用」，硬删除仅用于建错数据的纠正。
     */
    @Transactional
    public void delete(Long id) {
        Department existing = require(id);
        if (doctorRepository.existsByDepartmentId(id)) {
            throw new BusinessException(409, "科室下存在医生，不能删除");
        }
        if (feeScheduleRepository.existsByDepartmentId(id)) {
            throw new BusinessException(409, "科室下存在号别价目，不能删除");
        }
        departmentRepository.delete(existing);

        auditRecorder.record(AuditActions.DEPARTMENT_DELETE, AuditActions.EntityType.DEPARTMENT,
                String.valueOf(id), null,
                AuditDetail.builder()
                        .put("code", existing.getCode())
                        .put("name", existing.getName()));
    }

    // ------------------------------------------------------------------ helpers

    private Department require(Long id) {
        return departmentRepository.findById(id)
                .orElseThrow(() -> new BusinessException(404, "科室不存在"));
    }

    private static DepartmentStatus requireStatus(Integer raw) {
        return DepartmentStatus.from(raw)
                .orElseThrow(() -> new BusinessException(400, "状态值不合法"));
    }

    private static String normalizeKeyword(String keyword) {
        if (keyword == null) {
            return null;
        }
        String trimmed = keyword.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static Specification<Department> specification(String keyword, Integer status) {
        return (root, query, criteriaBuilder) -> {
            List<Predicate> predicates = new ArrayList<>(2);
            if (keyword != null) {
                predicates.add(criteriaBuilder.like(
                        criteriaBuilder.lower(root.get("name")),
                        "%" + keyword.toLowerCase(Locale.ROOT) + "%"));
            }
            if (status != null) {
                predicates.add(criteriaBuilder.equal(root.get("status"), status));
            }
            return criteriaBuilder.and(predicates.toArray(Predicate[]::new));
        };
    }

    private static DepartmentResponse toResponse(Department department) {
        return new DepartmentResponse(
                department.getId(),
                department.getCode(),
                department.getName(),
                department.getLocation(),
                department.getPhone(),
                department.getStatus(),
                department.getCreateTime(),
                department.getUpdateTime());
    }

    /** 占位编号：32 字符以内、全局唯一，保证 code NOT NULL 的 INSERT 能通过 */
    private static String placeholderCode() {
        String hex = UUID.randomUUID().toString().replace("-", "");
        return "TMP-" + hex.substring(0, 28);
    }
}
