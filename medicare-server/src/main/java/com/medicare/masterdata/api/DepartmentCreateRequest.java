package com.medicare.masterdata.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 新建科室请求。
 * <p>
 * 只允许客户端提供可编辑字段；{@code id}/{@code code}/{@code status} 由服务端生成，
 * 防止客户端伪造主键或跳过启停流程。
 */
public record DepartmentCreateRequest(

        @NotBlank(message = "科室名称不能为空")
        @Size(max = 50, message = "科室名称不能超过 50 个字符")
        String name,

        @Size(max = 100, message = "科室位置不能超过 100 个字符")
        String location,

        @Size(max = 20, message = "联系电话不能超过 20 个字符")
        String phone
) {
}
