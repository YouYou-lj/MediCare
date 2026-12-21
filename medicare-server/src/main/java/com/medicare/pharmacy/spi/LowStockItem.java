package com.medicare.pharmacy.spi;

/**
 * 低库存药品只读视图。
 *
 * @param medicineId  药品 id
 * @param name        名称
 * @param stock       当前库存
 * @param safetyStock 安全库存线
 */
public record LowStockItem(Long medicineId, String name, Integer stock, Integer safetyStock) {
}
