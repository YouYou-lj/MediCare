package com.medicare.pharmacy.spi;

import java.util.List;

/**
 * 库存洞察端口（低库存统计/排行），供仪表盘与 AI 业务上下文使用。
 */
public interface InventoryInsight {

    /** 低库存药品数（stock <= safety_stock 且 status=1） */
    int lowStockCount();

    /** 低库存缺口 TopN（按 safety_stock - stock 降序） */
    List<LowStockItem> lowStockTopN(int n);
}
