package com.medicare.clinical.spi;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 临床只读查询端口（AI 查询动作：病历、排班）。
 *
 * <p>与 {@link ClinicalFeedQuery} 的区别：本端口面向「按关键字/日期检索单条记录」，
 * 返回的是操作人员可见的明细；{@link ClinicalFeedQuery} 只给 AI 上下文做聚合快照。
 */
public interface ClinicalQueryPort {

    /** 按患者姓名/病历关键字/诊断模糊查询病历，最多 limit 条。 */
    List<RecordView> searchRecords(String keyword, int limit);

    /** 按日期/科室关键字查询排班号源，最多 limit 条。 */
    List<ScheduleView> searchSchedules(LocalDate date, String departmentKeyword, int limit);

    /** 病历摘要（AI 结果卡片用）。 */
    record RecordView(
            Long id,
            String code,
            String patientName,
            String doctorName,
            String chiefComplaint,
            String diagnosis,
            String advice,
            LocalDateTime createTime
    ) {
    }

    /** 排班号源摘要（AI 结果卡片用）。 */
    record ScheduleView(
            Long id,
            String code,
            String doctorName,
            String departmentName,
            LocalDate workDate,
            String timeSlot,
            Integer totalSlots,
            Integer remainSlots
    ) {
    }
}
