package com.medicare.knowledge.infra;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 当前用户绑定医生的科室查询（DEPARTMENT 范围的判定基准，上传时固化 department_id）。
 * <p>
 * 为什么不走 masterdata 的 SPI：{@code masterdata.spi.DoctorDirectory} 只有 {@code exists}，
 * 扩 SPI 属于 masterdata 的写作用域（S12B/PROD2 并行修改中）；这里用只读单列查询保持 knowledge
 * 模块自洽，后续可按需替换为 SPI。
 */
@Component
@RequiredArgsConstructor
public class KnowledgeDepartmentLookup {

    private final JdbcTemplate jdbcTemplate;

    /** 医生档案所属科室；无绑定/不存在返回 null（fail-safe：null 不匹配任何科室） */
    public Long departmentIdOf(Long doctorId) {
        if (doctorId == null) {
            return null;
        }
        List<Long> departmentIds = jdbcTemplate.queryForList(
                "SELECT department_id FROM doctor WHERE id = ?", Long.class, doctorId);
        return departmentIds.isEmpty() ? null : departmentIds.get(0);
    }
}
