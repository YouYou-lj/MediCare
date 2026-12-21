package com.medicare.clinical.spi;

/**
 * 患者摘要（仅 AI 上下文用到：id/姓名/电话/过敏史）。
 */
public record PatientBrief(Long id, String name, String phone, String allergyInfo) {
}
