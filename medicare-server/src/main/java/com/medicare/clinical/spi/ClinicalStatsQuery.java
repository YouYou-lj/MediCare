package com.medicare.clinical.spi;

import java.time.LocalDate;
import java.util.List;

/**
 * 临床统计只读端口（供 dashboard 聚合使用）。
 * <p>
 * 只暴露数字与只读 record，不暴露 entity/repository；实现放 clinical.app。
 */
public interface ClinicalStatsQuery {

    /** 今日挂号总数 */
    int todayRegistrationCount();

    /** 今日候诊数（status=0） */
    int todayWaitingCount();

    /** 今日已完成（已发药）处方数 */
    int todayDispensedCount();

    /** 今日待取药处方数 */
    int todayPendingDispenseCount();

    /** 从 {@code from}（含）起的每日挂号量（与现有 Object[] 输出一致：日期 + 数量） */
    List<TrendPoint> registrationTrend(LocalDate from);

    /** 今日按科室挂号分布（departmentName 可能为 null，由消费方决定展示文案） */
    List<DeptCount> todayRegistrationsByDept();
}
