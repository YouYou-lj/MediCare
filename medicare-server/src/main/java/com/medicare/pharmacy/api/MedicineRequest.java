package com.medicare.pharmacy.api;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 药品创建/更新请求 —— 只允许客户端提交业务字段。
 * <p>
 * 不包含 {@code id} / {@code code} / {@code createTime}：主键、药品编号与审计字段由服务端权威决定；
 * 库存数量变更只能走出入库接口，避免客户端用普通编辑绕过库存流水。
 */
@Data
public class MedicineRequest {

    @NotBlank(message = "药品名称不能为空")
    @Size(max = 100, message = "药品名称长度不能超过100")
    private String name;

    @Size(max = 100, message = "规格长度不能超过100")
    private String spec;

    @Size(max = 20, message = "单位长度不能超过20")
    private String unit;

    @Min(value = 0, message = "库存不能为负数")
    private Integer stock;

    @Min(value = 0, message = "安全库存不能为负数")
    private Integer safetyStock;

    private LocalDate expiryDate;

    @Size(max = 50, message = "批号长度不能超过50")
    private String batchNo;

    @Size(max = 50, message = "拼音码长度不能超过50")
    private String pinyinCode;

    @DecimalMin(value = "0.0", message = "零售价不能为负数")
    private BigDecimal price;

    @Size(max = 200, message = "生产厂家长度不能超过200")
    private String manufacturer;

    @Min(value = 0, message = "状态值不合法")
    @Max(value = 1, message = "状态值不合法")
    private Integer status;
}
