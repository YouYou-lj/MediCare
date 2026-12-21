package com.medicare.masterdata.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** 更新医生请求 —— 状态通过独立的 {@code PATCH /{id}/status} 修改。 */
public record DoctorUpdateRequest(

        @NotBlank(message = "医生姓名不能为空")
        @Size(max = 50, message = "医生姓名不能超过 50 个字符")
        String name,

        @NotNull(message = "所属科室不能为空")
        Long departmentId,

        @Size(max = 30, message = "职称不能超过 30 个字符")
        String title
) {
}
