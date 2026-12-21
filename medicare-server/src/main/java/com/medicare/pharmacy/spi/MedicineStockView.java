package com.medicare.pharmacy.spi;

/**
 * 药品库存视图（AI 操作规划用）：只包含名称、规格、单位与当前库存。
 */
public record MedicineStockView(
        Long id,
        String name,
        String spec,
        String unit,
        Integer stock
) {
}
