package com.medicare.platform.idempotency;

/**
 * 幂等键状态 —— 与 {@code idempotency_key.status} 对应。
 */
public enum IdempotencyStatus {

    /** 已占坑，业务尚未结束：并发重放会拿到 409「正在处理」 */
    PROCESSING,

    /** 首次请求成功：保存了原始响应，可原样重放 */
    COMPLETED,

    /** 首次请求失败：允许客户端用同一 Key 重试（重新占坑） */
    FAILED
}
