package com.medicare.pharmacy.spi;

import java.math.BigDecimal;

/**
 * 药品字段补丁（AI 修改药品信息）。
 *
 * <p>所有字段可空：null 表示「不修改」。实现方必须先读现有记录再合并，
 * 不允许把 null 直接写回实体（否则会把名称/库存等必填字段清空）。
 */
public record MedicinePatch(
        String name,
        String spec,
        String unit,
        Integer safetyStock,
        BigDecimal price,
        String pinyinCode,
        String manufacturer,
        Integer status
) {
}
