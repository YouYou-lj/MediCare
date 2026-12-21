package com.medicare.pharmacy.spi;

/**
 * 库存流水动作 —— 编码与 {@code inventory_log.type} 一致，调用方无需 import 实体常量。
 */
public enum InventoryMovement {

    /** 采购入库（type=1） */
    STOCK_IN(1),

    /** 出库/发药（type=2） */
    STOCK_OUT(2),

    /** 退药入库（type=5） */
    RETURN(5);

    private final int code;

    InventoryMovement(int code) {
        this.code = code;
    }

    /** 落库编码（与 inventory_log.type 对齐） */
    public int code() {
        return code;
    }
}
