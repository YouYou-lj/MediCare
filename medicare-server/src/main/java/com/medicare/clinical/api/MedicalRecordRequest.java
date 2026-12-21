package com.medicare.clinical.api;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 病历创建/更新请求 —— 只允许客户端提交业务字段。
 * <p>
 * 不包含 {@code id} / {@code code} / {@code createTime}：主键、病历编号与审计字段由服务端权威决定。
 */
@Data
public class MedicalRecordRequest {

    @NotNull(message = "挂号ID不能为空")
    private Long registrationId;

    @NotNull(message = "患者ID不能为空")
    private Long patientId;

    @NotNull(message = "医生ID不能为空")
    private Long doctorId;

    @Size(max = 500, message = "主诉长度不能超过500")
    private String chiefComplaint;

    private String presentIllness;

    @Size(max = 1000, message = "既往史长度不能超过1000")
    private String pastHistory;

    @Size(max = 1000, message = "体格检查长度不能超过1000")
    private String physicalExam;

    @Size(max = 500, message = "诊断长度不能超过500")
    private String diagnosis;

    @Size(max = 1000, message = "医嘱长度不能超过1000")
    private String advice;
}
