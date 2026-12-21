package com.medicare.masterdata.api;

import jakarta.validation.constraints.NotNull;

/** 绑定账号请求：{@code userId} 必须是 {@code role=doctor} 的启用账号。 */
public record DoctorAccountRequest(

        @NotNull(message = "账号不能为空")
        Long userId
) {
}
