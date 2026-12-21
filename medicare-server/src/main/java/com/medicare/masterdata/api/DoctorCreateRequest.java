package com.medicare.masterdata.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 新建医生请求。
 * <p>
 * 工号（{@code code}）由服务端按 {@code DOC-000001} 规则生成，客户端不可指定；
 * 状态默认在职，离职走独立的启停接口。
 */
public record DoctorCreateRequest(

        @NotBlank(message = "医生姓名不能为空")
        @Size(max = 50, message = "医生姓名不能超过 50 个字符")
        String name,

        @NotNull(message = "所属科室不能为空")
        Long departmentId,

        @Size(max = 30, message = "职称不能超过 30 个字符")
        String title
) {
}
