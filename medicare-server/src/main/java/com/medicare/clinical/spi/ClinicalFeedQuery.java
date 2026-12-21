package com.medicare.clinical.spi;

import java.util.List;

/**
 * 临床动态只读端口（供 AI 业务上下文快照使用）。
 * <p>
 * 每个 record 只含消费方拼装提示词真正用到的字段，避免把实体/仓储暴露给其它模块。
 */
public interface ClinicalFeedQuery {

    /** 最近 n 位患者（按 id 倒序） */
    List<PatientBrief> recentPatients(int n);

    /** 今日全部挂号（消费方自行截取最近若干条） */
    List<RegistrationBrief> todayRegistrations();

    /** 最近 n 份病历（按 id 倒序） */
    List<RecordBrief> recentRecords(int n);

    /** 最近 n 张处方（按 id 倒序） */
    List<PrescriptionBrief> recentPrescriptions(int n);
}
