package com.medicare.clinical.spi;

import java.time.LocalDate;

/**
 * 患者视图（AI 查询/操作结果用）。
 *
 * <p>身份证号、手机号属于敏感信息：只在操作人员本人会话的 AI 结果卡片中展示，
 * 不写入发往外部模型的提示词（AI 上下文快照只使用聚合数据）。
 */
public record PatientView(
        Long id,
        String code,
        String name,
        String idCard,
        Integer gender,
        LocalDate birthDate,
        String phone,
        String address,
        String allergyInfo
) {
}
