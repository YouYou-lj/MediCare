package com.medicare.clinical.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.time.LocalDate;

/**
 * 患者创建/更新请求 —— 只允许客户端提交业务字段。
 * <p>
 * 不包含 {@code id} / {@code code} / {@code createTime}：主键、患者编号与审计字段由服务端权威决定。
 */
@Data
public class PatientRequest {

    @NotBlank(message = "身份证号不能为空")
    @Size(max = 18, message = "身份证号长度不能超过18")
    private String idCard;

    @NotBlank(message = "姓名不能为空")
    @Size(max = 50, message = "姓名长度不能超过50")
    private String name;

    @NotNull(message = "性别不能为空")
    private Integer gender;

    private LocalDate birthDate;

    @Size(max = 20, message = "手机号长度不能超过20")
    private String phone;

    @Size(max = 200, message = "地址长度不能超过200")
    private String address;

    @Size(max = 500, message = "过敏信息长度不能超过500")
    private String allergyInfo;
}
