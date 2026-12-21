package com.medicare.identity.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 创建用户请求 —— 只允许客户端提交业务字段。
 * <p>
 * 刻意不包含 {@code id} / {@code code} / {@code superAdmin} / {@code createTime}：
 * 严格 JSON（{@code spring.jackson.deserialization.fail-on-unknown-properties=true}）会把它们
 * 判为未知字段并返回 400，客户端无法借此自授超级管理员或伪造编号、审计时间。
 */
@Data
public class UserCreateRequest {

    @NotBlank(message = "用户名不能为空")
    @Size(max = 50, message = "用户名长度不能超过50")
    private String username;

    @NotBlank(message = "密码不能为空")
    @Size(max = 100, message = "密码长度不能超过100")
    private String password;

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
