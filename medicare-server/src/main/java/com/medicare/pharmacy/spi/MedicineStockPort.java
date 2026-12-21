package com.medicare.pharmacy.spi;

import java.util.List;

/**
 * 药品库存写端口（AI 受控操作使用）。
 *
 * <p>暴露启用药品清单、入库/出库、新增并首次入库；角色校验在接口层完成，
 * 实际库存变更复用 {@code MedicineService}，因此锁、流水和审计与页面操作一致。</p>
 */
public interface MedicineStockPort {

    /** 全部启用药品（AI 做名称相似度匹配用）。 */
    List<MedicineStockView> listActive();

    /**
     * 入库并返回入库后的库存。
     */
    int stockIn(Long medicineId, int quantity, String operator, String remark);

    /**
     * 出库并返回出库后的库存；库存不足时由库存服务抛业务异常。
     */
    int stockOut(Long medicineId, int quantity, String operator, String remark);

    /**
     * 新增药品并完成首次入库（同一事务）。
     */
    MedicineStockView createAndStockIn(String name, String unit, int quantity, String operator);
}
