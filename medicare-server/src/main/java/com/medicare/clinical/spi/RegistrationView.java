package com.medicare.clinical.spi;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 挂号视图（AI 结果卡片用）。
 *
 * @param statusText 状态中文文案，由实现方按状态机常量生成
 */
public record RegistrationView(
        Long id,
        String code,
        Long patientId,
        String patientName,
        String doctorName,
        String departmentName,
        String timeSlot,
        LocalDateTime regTime,
        Integer status,
        String statusText,
        Integer seqNo,
        BigDecimal fee
) {
}
