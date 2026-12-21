package com.medicare.pharmacy.spi;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 库存流水视图 —— 字段与原 {@code InventoryLogVO} 完全一致，保证
 * {@code /api/prescriptions/inventory-logs} 的 JSON 形状不变。
 */
public record InventoryLogView(
        Long id,
        String code,
        Long medicineId,
        Integer type,
        Integer quantity,
        String batchNo,
        LocalDate expiryDate,
        String operator,
        String remark,
        LocalDateTime logTime,
        String medicineName
) {
}
