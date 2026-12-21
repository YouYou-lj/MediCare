package com.medicare.clinical.api;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * 挂号请求 —— 只允许客户端提供业务键（B10 严格 JSON：多余字段直接 400）。
 * <p>
 * 请求体与前端/脚本现有 payload 完全一致：{@code {"patientId":1,"scheduleId":2}}。
 */
@Data
public class RegistrationCreateRequest {

    @NotNull(message = "患者ID不能为空")
    private Long patientId;

    @NotNull(message = "排班ID不能为空")
    private Long scheduleId;
}
