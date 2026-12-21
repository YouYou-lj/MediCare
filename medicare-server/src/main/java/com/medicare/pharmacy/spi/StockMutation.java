package com.medicare.pharmacy.spi;

/**
 * 库存变更端口（pharmacy 定义）——其它模块（临床发药/退药）只允许通过本接口改库存。
 * <p>
 * {@link #decrease(Long, int)} 必须是数据库条件更新（{@code WHERE stock >= qty}），
 * 返回 {@code false} 表示库存不足，调用方据此回滚并返回 409；不得退化为查-改-写。
 */
public interface StockMutation {

    /** 条件扣减（库存不足 → false，不做任何修改） */
    boolean decrease(Long medicineId, int quantity);

    /** 原子回补库存（不设上限） */
    void increase(Long medicineId, int quantity);

    /**
     * 写库存流水（与业务同事务）。
     *
     * @param type    动作类型，编码写入 inventory_log.type
     * @param quantity 数量（正数）
     * @param remark  备注（调用方保证文案；退药等由调用方拼接处方号）
     */
    void recordMovement(Long medicineId, InventoryMovement type, int quantity, String remark);
}
