package com.medicare.clinical.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.time.LocalDate;

/**
 * 排班创建/更新请求 —— 只允许客户端提交业务字段。
 * <p>
 * 刻意不包含 {@code remainSlots}：剩余号源是挂号扣减的结果，只能由服务端维护
 * （创建时 {@code remainSlots = totalSlots}，更新时按号源差额重算），
 * 客户端提交该字段会被严格 JSON 判为未知字段并返回 400。
 */
@Data
public class ScheduleRequest {

    @NotNull(message = "医生不能为空")
    private Long doctorId;

    @NotNull(message = "排班日期不能为空")
    private LocalDate workDate;

    @NotBlank(message = "时段不能为空")
    @Size(max = 20, message = "时段长度不能超过20")
    private String timeSlot;

    @NotNull(message = "号源总数不能为空")
    @Min(value = 1, message = "号源总数至少为1")
    private Integer totalSlots;
}
