package com.medicare.pharmacy.spi;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;

/**
 * 药品价格/存在性查询端口（pharmacy 定义，其它模块只允许依赖本接口）。
 * <p>
 * 定价权威：开方金额只能使用 {@link #findMedicine(Long)} / {@link #findMedicines(Collection)}
 * 返回的服务端价格；客户端传入的单价/金额一律不参与。
 * <p>
 * 说明：除价格外还暴露 {@link MedicineInfo}（名称/规格/单位/编号/启用状态），
 * 供处方 VO 展示与「停用药品拒绝开方（带名称）」文案使用。
 */
public interface MedicinePriceQuery {

    /** 单价（不存在 → empty；price 为 null 时按 0 返回） */
    Optional<BigDecimal> findPrice(Long medicineId);

    /** 批量单价（不存在/无价格的药品不出现在 Map 中） */
    Map<Long, BigDecimal> findPrices(Collection<Long> medicineIds);

    boolean exists(Long medicineId);

    /** 单药只读视图（含启用状态）；不存在 → empty */
    Optional<MedicineInfo> findMedicine(Long medicineId);

    /** 批量只读视图（key = medicineId） */
    Map<Long, MedicineInfo> findMedicines(Collection<Long> medicineIds);
}
