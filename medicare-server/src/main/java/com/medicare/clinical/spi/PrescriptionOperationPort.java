package com.medicare.clinical.spi;

import java.util.List;

/**
 * 处方状态操作端口（AI 受控操作用）。
 *
 * <p>发药/退药/作废全部复用 {@code PrescriptionService} 的状态机：库存扣减、
 * 回补、审计与页面操作完全一致；AI 只负责把用户指令映射成明确动作。
 */
public interface PrescriptionOperationPort {

    /** 按患者关键字（姓名/手机号/身份证）与「是否今日」查询处方，最多 limit 条。 */
    List<PrescriptionView> search(String patientKeyword, Boolean today, int limit);

    /** 按处方 id 查详情；不存在返回 null。 */
    PrescriptionView findById(Long id);

    /** 处方发药（已取药，扣库存）。 */
    void dispense(Long prescriptionId);

    /** 处方退药（已取药 → 已退药，回补库存）。 */
    void returnPrescription(Long prescriptionId);

    /** 处方作废（待缴费/已缴费 → 已作废，不回补库存）。 */
    void cancel(Long prescriptionId);
}
