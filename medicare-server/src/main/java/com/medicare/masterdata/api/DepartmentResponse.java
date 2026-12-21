package com.medicare.masterdata.api;

import java.time.LocalDateTime;

/** 科室响应 —— 不直接暴露 JPA 实体，避免客户端把实体当作可写契约。 */
public record DepartmentResponse(
        Long id,
        String code,
        String name,
        String location,
        String phone,
        Integer status,
        LocalDateTime createTime,
        LocalDateTime updateTime
) {
}
