package com.medicare.masterdata.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 更新科室请求 —— 状态通过独立的 {@code PATCH /{id}/status} 修改，不在编辑表单里透传。
 */
public record DepartmentUpdateRequest(

        @NotBlank(message = "科室名称不能为空")
        @Size(max = 50, message = "科室名称不能超过 50 个字符")
        String name,

        @Size(max = 100, message = "科室位置不能超过 100 个字符")
        String location,

        @Size(max = 20, message = "联系电话不能超过 20 个字符")
        String phone
) {
}
