package com.medicare.pharmacy.spi;

import java.math.BigDecimal;

/**
 * 药品只读视图（跨模块用）——开方定价与处方 VO 展示所需的最小子集，不含库存/审计字段。
 *
 * @param id     药品 id
 * @param name   名称
 * @param spec   规格
 * @param unit   单位
 * @param code   编号
 * @param price  售价（数据库权威值；null 视作 0）
 * @param active 是否启用（status == 1）
 */
public record MedicineInfo(
        Long id,
        String name,
        String spec,
        String unit,
        String code,
        BigDecimal price,
        boolean active
) {
}
