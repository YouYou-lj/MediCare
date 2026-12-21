package com.medicare.masterdata.infra;

import com.medicare.entity.FeeSchedule;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

/**
 * 挂号费价目仓储（masterdata 模块自有）。
 * <p>
 * 取价查询只返回**启用**的价目：停用价目不参与挂号定价，由
 * {@code FeeScheduleService#requireRegistrationFee} 按「科室 → 全院默认」顺序回退。
 * 列表分页直接用 {@link JpaRepository#findAll(org.springframework.data.domain.Pageable)}（排序由调用方指定）。
 */
public interface JpaFeeScheduleRepository extends JpaRepository<FeeSchedule, Long> {

    /** 唯一键 {@code uk_fee_schedule_scope} 的应用侧预检 */
    boolean existsByDepartmentIdAndRegType(Long departmentId, String regType);

    /** 更新场景的唯一性预检（排除自身） */
    boolean existsByDepartmentIdAndRegTypeAndIdNot(Long departmentId, String regType, Long id);

    /** 取某科室/全院在指定号别下**启用**的价目（唯一键保证至多一条） */
    Optional<FeeSchedule> findByDepartmentIdAndRegTypeAndStatus(Long departmentId, String regType, Integer status);

    /** 取某科室/全院在指定号别下的价目（不限状态；维度由唯一键保证至多一条） */
    Optional<FeeSchedule> findByDepartmentIdAndRegType(Long departmentId, String regType);

    /** 科室下是否还挂有号别价目（删除科室前的应用侧守卫，含启用/停用） */
    boolean existsByDepartmentId(Long departmentId);
}
