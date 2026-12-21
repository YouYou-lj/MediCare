package com.medicare.clinical.spi;

import java.math.BigDecimal;

/**
 * 处方摘要（仅 AI 上下文用到：id/患者 id/金额/状态文案）。
 */
public record PrescriptionBrief(Long id, Long patientId, BigDecimal totalAmount, String statusText) {
}
