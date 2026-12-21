package com.medicare.pharmacy.spi;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 药品完整视图（AI 操作/查询用）。
 *
 * <p>只读快照，不暴露 JPA 实体；包含列表页与 AI 结果卡片需要的业务字段。
 * 库存数量以 {@code stock} 为准，写入只能经 {@link MedicineStockPort}。
 */
public record MedicineView(
        Long id,
        String code,
        String name,
        String spec,
        String unit,
        Integer stock,
        Integer safetyStock,
        BigDecimal price,
        String manufacturer,
        String pinyinCode,
        LocalDate expiryDate,
        String batchNo,
        Integer status,
        LocalDateTime createTime,
        LocalDateTime lastStockInTime
) {
}
