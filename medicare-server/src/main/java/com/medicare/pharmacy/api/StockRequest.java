package com.medicare.pharmacy.api;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.time.LocalDate;

/**
 * 出入库请求参数
 */
@Data
public class StockRequest {

    @NotNull(message = "数量不能为空")
    @Min(value = 1, message = "数量必须大于0")
    private Integer quantity;

    @Size(max = 50, message = "批号长度不能超过50")
    private String batchNo;
    /** 非法日期字符串由 Jackson 反序列化失败统一返回 400，不再拖到 service 里抛 500 */
    private LocalDate expiryDate;
    @Size(max = 50, message = "操作人长度不能超过50")
    private String operator;
    @Size(max = 200, message = "备注长度不能超过200")
    private String remark;
}
