package com.medicare.clinical.spi;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 处方视图（AI 结果卡片用）。
 *
 * @param statusText 状态中文文案，由实现方按状态机常量生成，避免调用方复制映射
 */
public record PrescriptionView(
        Long id,
        String code,
        Long patientId,
        String patientName,
        String doctorName,
        BigDecimal totalAmount,
        Integer status,
        String statusText,
        LocalDateTime createTime
) {
}
