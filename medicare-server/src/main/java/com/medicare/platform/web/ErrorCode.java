package com.medicare.platform.web;

/**
 * 平台级错误码。{@link #httpStatus()} 同时用于 {@code ResponseEntity} 状态与响应体 {@code code}，
 * 二者永远一致——禁止「HTTP 200 携带错误码」。默认文案不得包含约束名/索引名/SQL/堆栈。
 */
public enum ErrorCode {

    /** 成功 — 仅用于 2xx 响应体 */
    OK(200, "success"),

    BAD_REQUEST(400, "请求参数错误"),
    UNAUTHORIZED(401, "未登录或登录已过期"),
    FORBIDDEN(403, "无权访问该资源"),
    NOT_FOUND(404, "资源不存在"),
    METHOD_NOT_ALLOWED(405, "请求方法不支持"),
    CONFLICT(409, "数据冲突，请检查后重试"),
    PAYLOAD_TOO_LARGE(413, "请求体过大"),
    UNPROCESSABLE(422, "业务规则不满足"),
    TOO_MANY_REQUESTS(429, "请求过于频繁，请稍后重试"),
    INTERNAL(500, "服务器内部错误"),
    BAD_GATEWAY(502, "上游服务异常"),
    GATEWAY_TIMEOUT(504, "上游服务超时");

    private final int httpStatus;
    private final String defaultMessage;

    ErrorCode(int httpStatus, String defaultMessage) {
        this.httpStatus = httpStatus;
        this.defaultMessage = defaultMessage;
    }

    /** 权威 HTTP 状态码 */
    public int httpStatus() {
        return httpStatus;
    }

    /** 默认响应文案（不含敏感细节） */
    public String defaultMessage() {
        return defaultMessage;
    }

    /**
     * 按 HTTP 状态码反查枚举；未知状态码按 5xx/4xx 归一到 {@link #INTERNAL} / {@link #BAD_REQUEST}。
     */
    public static ErrorCode fromHttpStatus(int status) {
        for (ErrorCode code : values()) {
            if (code != OK && code.httpStatus == status) {
                return code;
            }
        }
        return status >= 500 ? INTERNAL : BAD_REQUEST;
    }
}
