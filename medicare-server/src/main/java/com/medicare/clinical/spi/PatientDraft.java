package com.medicare.clinical.spi;

import java.time.LocalDate;

/**
 * 患者草稿/补丁（AI 建档与修改）。
 *
 * <p>新增时 {@code name}/{@code idCard}/{@code gender} 必填；修改时 null 表示「不修改」，
 * 实现方先读现有患者再合并，避免把未提供的字段清空。
 */
public record PatientDraft(
        String name,
        String idCard,
        Integer gender,
        LocalDate birthDate,
        String phone,
        String address,
        String allergyInfo
) {
}
