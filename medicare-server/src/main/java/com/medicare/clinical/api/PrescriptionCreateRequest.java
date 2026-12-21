package com.medicare.clinical.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.Data;

import java.util.List;

/**
 * 创建处方请求 DTO
 */
@Data
public class PrescriptionCreateRequest {

    @Data
    public static class PrescriptionInfo {
        @NotNull(message = "病历ID不能为空")
        private Long recordId;

        @NotNull(message = "患者ID不能为空")
        private Long patientId;

        @NotNull(message = "医生ID不能为空")
        private Long doctorId;
    }

    @Data
    public static class ItemInfo {
        @NotNull(message = "药品ID不能为空")
        private Long medicineId;

        @NotNull(message = "数量不能为空")
        @Min(value = 1, message = "数量至少为1")
        @Max(value = 9999, message = "数量不能超过9999")
        private Integer quantity;

        @Size(max = 200, message = "用法用量长度不能超过200")
        private String dosage;

        @Size(max = 200, message = "医嘱说明长度不能超过200")
        private String usageDesc;
    }

    @NotNull(message = "处方信息不能为空")
    @Valid
    private PrescriptionInfo prescription;

    @NotEmpty(message = "处方明细不能为空")
    @Valid
    private List<@Valid ItemInfo> items;
}
