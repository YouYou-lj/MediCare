package com.medicare.pharmacy.spi;

/**
 * 药品新增草稿（AI 受控操作）。
 *
 * <p>只包含允许由 AI 填写的业务字段；{@code stock} 不在此处，首次入库必须走
 * {@link MedicineStockPort#stockIn} 以留下流水与审计。
 */
public record MedicineDraft(
        String name,
        String spec,
        String unit,
        Integer safetyStock,
        java.math.BigDecimal price,
        String pinyinCode,
        String manufacturer
) {
}
