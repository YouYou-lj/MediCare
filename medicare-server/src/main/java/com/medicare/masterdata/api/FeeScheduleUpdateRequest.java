package com.medicare.masterdata.api;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/**
 * 更新挂号费价目请求。
 * <p>
 * 只允许改「维度 + 金额」；启停走独立的 {@code PATCH /{id}/status}，避免编辑表单顺带改状态。
 */
public record FeeScheduleUpdateRequest(

        @NotNull(message = "科室不能为空（0 表示全院默认）")
        @Min(value = 0, message = "科室 ID 不能为负数（0 表示全院默认）")
        Long departmentId,

        @NotBlank(message = "号别不能为空")
        @Size(max = 20, message = "号别不能超过 20 个字符")
        String regType,

        @NotNull(message = "挂号费不能为空")
        @DecimalMin(value = "0.00", message = "挂号费不能为负数")
        @Digits(integer = 8, fraction = 2, message = "挂号费最多 8 位整数与 2 位小数")
        BigDecimal amount
) {
}
