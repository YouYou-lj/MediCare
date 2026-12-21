package com.medicare.masterdata.api;

import java.time.LocalDateTime;

/**
 * 医生响应。
 * <p>
 * 带出 {@code departmentName} 供列表/详情直接渲染；账号绑定信息单独通过绑定接口维护，
 * 不在列表里做 N+1 查询。
 */
public record DoctorResponse(
        Long id,
        String code,
        String name,
        Long departmentId,
        String departmentName,
        String title,
        Integer status,
        LocalDateTime createTime,
        LocalDateTime updateTime
) {
}
