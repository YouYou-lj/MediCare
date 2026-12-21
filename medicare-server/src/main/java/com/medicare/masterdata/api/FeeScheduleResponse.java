package com.medicare.masterdata.api;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 挂号费价目响应。
 * <p>
 * {@code amount} 仍以 {@link BigDecimal}（scale=2）输出：金额值对象 {@code Money} 只在服务端
 * 计算层使用，不泄漏成 API 契约。
 */
public record FeeScheduleResponse(
        Long id,
        Long departmentId,
        String regType,
        BigDecimal amount,
        Integer status,
        LocalDateTime createTime,
        LocalDateTime updateTime
) {
}
