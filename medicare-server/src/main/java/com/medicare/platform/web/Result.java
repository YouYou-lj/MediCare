package com.medicare.platform.web;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 统一响应信封：{@code {code, message, data, traceId}}。
 *
 * <p>字段名沿用历史契约（code/message/data），{@code traceId} 为新增。
 * <b>错误语义以 HTTP 状态码为准</b>：失败必须由 {@code BusinessException} 或非 2xx 的
 * {@code ResponseEntity} 表达；{@link #fail} 仅供 {@code GlobalExceptionHandler} 在设好状态码后使用。
 */
@Schema(description = "统一响应信封")
public record Result<T>(

        @Schema(description = "响应码，与 HTTP 状态码一致（200 表示成功）", example = "200")
        int code,

        @Schema(description = "响应消息", example = "success")
        String message,

        @Schema(description = "业务数据")
        T data,

        @Schema(description = "请求追踪号，等同响应头 X-Request-Id")
        String traceId
) {

    public static final String SUCCESS_MESSAGE = "success";

    public static <T> Result<T> ok(T data) {
        return new Result<>(ErrorCode.OK.httpStatus(), SUCCESS_MESSAGE, data, TraceIdFilter.currentTraceId());
    }

    public static <T> Result<T> ok() {
        return ok(null);
    }

    public static <T> Result<T> fail(ErrorCode errorCode) {
        return fail(errorCode, null, null);
    }

    public static <T> Result<T> fail(ErrorCode errorCode, String message) {
        return fail(errorCode, message, null);
    }

    /** {@code message} 为空时回退到错误码默认文案；{@code data} 可承载结构化明细（如字段校验列表）。 */
    public static <T> Result<T> fail(ErrorCode errorCode, String message, T data) {
        ErrorCode code = errorCode == null ? ErrorCode.INTERNAL : errorCode;
        String text = message == null || message.isBlank() ? code.defaultMessage() : message;
        return new Result<>(code.httpStatus(), text, data, TraceIdFilter.currentTraceId());
    }

    public boolean isSuccess() {
        return code >= 200 && code < 300;
    }
}
