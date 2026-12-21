package com.medicare.clinical.spi;

/**
 * 供 AI 助手执行「低风险、可审计」的临床动作。
 *
 * <p>当前只暴露叫号：由后端选当前候诊队列的第一位患者，前端必须先让用户确认。
 * 其它写操作（开方、发药、删除等）不在此端口开放，仍由用户在对应业务页面完成。</p>
 */
public interface ClinicalActionPort {

    /**
     * 叫下一位候诊患者。
     *
     * @param doctorId 医生 id；为 null 表示管理员操作，可取任意候诊记录
     * @return 被叫号的挂号 id；没有候诊患者时返回 null
     */
    Long callNextWaiting(Long doctorId);

    /**
     * 处方发药（扣减库存、写流水与审计）。
     *
     * @param prescriptionId 处方 id
     */
    void dispensePrescription(Long prescriptionId);
}
