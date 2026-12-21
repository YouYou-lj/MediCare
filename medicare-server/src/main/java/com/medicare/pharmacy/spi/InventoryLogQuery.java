package com.medicare.pharmacy.spi;

import com.medicare.platform.web.PageQuery;
import com.medicare.platform.web.PageResponse;

/**
 * 库存流水查询端口（只读）。
 * <p>分页契约用 platform 的 {@link PageQuery}/{@link PageResponse}：端口与 HTTP 层保持同一形状，
 * 调用方不需要再自己算 total/totalPages。
 */
public interface InventoryLogQuery {

    /** 按药品 id 查流水（null = 全部），按 log_time 倒序分页 */
    PageResponse<InventoryLogView> list(Long medicineId, PageQuery query);
}
