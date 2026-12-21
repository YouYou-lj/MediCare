package com.medicare.identity.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 更新用户请求 —— 只允许客户端提交业务字段。
 * <p>
 * 刻意不包含 {@code password}（改密只能走 {@code PUT /api/users/{id}/password}，需验证旧密码）
 * 与 {@code id} / {@code code} / {@code superAdmin}（越权与编号由服务端权威决定）。
 */
@Data
public class UserUpdateRequest {

    @NotBlank(message = "用户名不能为空")
    @Size(max = 50, message = "用户名长度不能超过50")
    private String username;

    @Size(max = 50, message = "姓名长度不能超过50")
    private String realName;

    /** admin|doctor|pharmacist；null（创建时默认 doctor）/空串由服务端与注解共同兜底 */
    @Pattern(regexp = "admin|doctor|pharmacist", message = "非法角色")
    private String role;

    @Min(value = 0, message = "状态值不合法")
    @Max(value = 1, message = "状态值不合法")
    private Integer status;

    private Long doctorId;
}
