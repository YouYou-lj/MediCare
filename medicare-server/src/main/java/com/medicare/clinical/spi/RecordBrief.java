package com.medicare.clinical.spi;

/**
 * 病历摘要（仅 AI 上下文用到：患者 id/诊断/建议）。
 */
public record RecordBrief(Long patientId, String diagnosis, String advice) {
}
