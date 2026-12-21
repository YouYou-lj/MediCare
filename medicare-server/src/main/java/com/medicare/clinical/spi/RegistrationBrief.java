package com.medicare.clinical.spi;

/**
 * 今日挂号摘要（仅 AI 上下文用到：患者名/医生名/科室名/状态文案）。
 */
public record RegistrationBrief(String patientName, String doctorName, String departmentName, String statusText) {
}
