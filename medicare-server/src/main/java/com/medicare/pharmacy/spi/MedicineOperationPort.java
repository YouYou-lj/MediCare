package com.medicare.pharmacy.spi;

import java.util.List;

/**
 * 药品档案操作端口（AI 受控操作用）。
 *
 * <p>查询与档案写入（增/改/删）都在 pharmacy 模块内实现，外部只依赖本 SPI；
 * 库存变更不在本端口，仍走 {@link MedicineStockPort}，保证每次库存变化都有流水与审计。
 */
public interface MedicineOperationPort {

    /** 按名称/拼音码模糊搜索（服务端限制条数）；keyword 为空时返回启用药品前 limit 条。 */
    List<MedicineView> search(String keyword, int limit);

    /** 全部启用药品（AI 做名称匹配用）。 */
    List<MedicineView> listActive();

    /** 按 id 查详情；不存在返回 null（由调用方决定报错文案）。 */
    MedicineView findById(Long id);

    /** 新增药品档案（不写库存流水）。 */
    MedicineView create(MedicineDraft draft);

    /** 新增药品并完成首次入库（同一事务；失败时档案与流水一起回滚）。 */
    MedicineView createAndStockIn(MedicineDraft draft, int quantity, String operator, String remark);

    /** 局部更新药品档案；字段为 null 表示不修改。 */
    MedicineView update(Long id, MedicinePatch patch);

    /** 删除药品档案；复用既有外键/业务校验（有处方引用时由数据库/服务拒绝）。 */
    void delete(Long id);

    /** 某药品最近入库/出库流水（按 log_time 倒序）。 */
    List<InventoryLogView> recentLogs(Long medicineId, int limit);
}
