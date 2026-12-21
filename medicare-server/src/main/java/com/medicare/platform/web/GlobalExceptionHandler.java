package com.medicare.platform.web;

import com.medicare.exception.BusinessException;
import com.medicare.exception.RateLimitException;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.persistence.OptimisticLockException;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.BindException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.List;
import java.util.stream.Collectors;

/**
 * 全局异常处理器 —— HTTP 状态码权威，响应体统一 {@link Result}。
 * <p>
 * 关键约束：
 * <ul>
 *   <li>错误一律使用非 2xx 状态码，{@code code} 字段与 HTTP 状态一致；</li>
 *   <li>{@link DataIntegrityViolationException} 统一 409，只回通用文案，
 *       约束名/索引名只进日志（避免把库结构泄露给客户端，也避免把唯一键里的业务值回显）；</li>
 *   <li>兜底 500 只返回通用文案，堆栈只进日志；</li>
 *   <li>所有响应体带 {@code traceId}（由 {@link TraceIdFilter} 写入 MDC）。</li>
 * </ul>
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    /** 字段校验失败明细，作为 400 响应的 {@code data} 返回 */
    @Schema(description = "字段校验失败明细")
    public record FieldViolation(
            @Schema(description = "字段名", example = "name") String field,
            @Schema(description = "失败原因", example = "名称不能为空") String message
    ) {
    }

    /** 业务异常 —— 按其携带的状态码映射 HTTP 状态（400/401/403/404/409/422/429/5xx） */
    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<Result<Void>> handleBusinessException(BusinessException e) {
        HttpStatus status = resolveBusinessStatus(e.getCode());
        if (status.is5xxServerError()) {
            log.error("业务异常 status={} message={}", status.value(), e.getMessage(), e);
        } else {
            log.debug("业务异常 status={} message={}", status.value(), e.getMessage());
        }
        return response(ErrorCode.fromHttpStatus(status.value()), e.getMessage());
    }

    /** @Valid / @Validated 请求体校验失败 —— 400，message 保持历史拼接格式，data 给出字段列表 */
    @ExceptionHandler({MethodArgumentNotValidException.class, BindException.class})
    public ResponseEntity<Result<List<FieldViolation>>> handleValidationException(BindException e) {
        List<FieldViolation> violations = e.getBindingResult().getFieldErrors().stream()
                .map(GlobalExceptionHandler::toViolation)
                .toList();
        String message = violations.stream()
                .map(FieldViolation::message)
                .collect(Collectors.joining("; "));
        return ResponseEntity.status(ErrorCode.BAD_REQUEST.httpStatus())
                .body(Result.fail(ErrorCode.BAD_REQUEST, message, violations));
    }

    /** 方法参数（@RequestParam/@PathVariable）校验失败 —— 400 */
    @ExceptionHandler(HandlerMethodValidationException.class)
    public ResponseEntity<Result<Void>> handleHandlerMethodValidation(HandlerMethodValidationException e) {
        log.debug("方法参数校验失败: {}", e.getMessage());
        return response(ErrorCode.BAD_REQUEST, "请求参数校验失败");
    }

    /** 请求体不可解析（JSON 语法错误、未知字段、类型不匹配）—— 400 */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Result<Void>> handleHttpMessageNotReadable(HttpMessageNotReadableException e) {
        log.debug("请求体解析失败: {}", e.getClass().getSimpleName());
        return response(ErrorCode.BAD_REQUEST, "请求体格式错误");
    }

    /** 缺少必要查询参数 —— 400 */
    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<Result<Void>> handleMissingParameter(MissingServletRequestParameterException e) {
        return response(ErrorCode.BAD_REQUEST, "缺少必要参数: " + e.getParameterName());
    }

    /** 缺少上传文件部 —— 400 */
    @ExceptionHandler(MissingServletRequestPartException.class)
    public ResponseEntity<Result<Void>> handleMissingPart(MissingServletRequestPartException e) {
        return response(ErrorCode.BAD_REQUEST, "缺少上传文件: " + e.getRequestPartName());
    }

    /** 参数类型不匹配 —— 400 */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<Result<Void>> handleTypeMismatch(MethodArgumentTypeMismatchException e) {
        return response(ErrorCode.BAD_REQUEST, "参数类型错误: " + e.getName());
    }

    /** 方法参数约束（如 @Min/@Size）校验失败 —— 400 */
    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<Result<Void>> handleConstraintViolation(ConstraintViolationException e) {
        String message = e.getConstraintViolations() == null ? null : e.getConstraintViolations().stream()
                .map(ConstraintViolation::getMessage)
                .collect(Collectors.joining("; "));
        return response(ErrorCode.BAD_REQUEST, message);
    }

    /**
     * 数据完整性冲突（唯一键/外键/非空）—— 409。
     * <p>
     * 约束名只写日志：客户端拿到的是通用文案，杜绝「唯一键名 + 冲突值」泄漏库结构或患者标识。
     */
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<Result<Void>> handleDataIntegrityViolation(DataIntegrityViolationException e) {
        log.warn("数据完整性冲突已拒绝（constraint={}）", constraintNameOf(e));
        return response(ErrorCode.CONFLICT, ErrorCode.CONFLICT.defaultMessage());
    }

    /** 乐观锁冲突 —— 409 */
    @ExceptionHandler({OptimisticLockException.class, OptimisticLockingFailureException.class})
    public ResponseEntity<Result<Void>> handleOptimisticLock(Exception e) {
        log.debug("乐观锁冲突: {}", e.getClass().getSimpleName());
        return response(ErrorCode.CONFLICT, "数据已被修改，请刷新后重试");
    }

    /** 限流 —— 429 */
    @ExceptionHandler(RateLimitException.class)
    public ResponseEntity<Result<Void>> handleRateLimit(RateLimitException e) {
        return response(ErrorCode.TOO_MANY_REQUESTS, e.getMessage());
    }

    /** HTTP 方法不支持 —— 405 */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<Result<Void>> handleMethodNotSupported(HttpRequestMethodNotSupportedException e) {
        return response(ErrorCode.METHOD_NOT_ALLOWED, "请求方法不支持: " + e.getMethod());
    }

    /** 静态资源/未知路径 —— 404（不再是 500） */
    @ExceptionHandler({NoResourceFoundException.class, NoHandlerFoundException.class})
    public ResponseEntity<Result<Void>> handleNoResource(Exception e) {
        return response(ErrorCode.NOT_FOUND, "请求的资源不存在");
    }

    /** 上传体积超限 —— 413 */
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<Result<Void>> handleMaxUploadSize(MaxUploadSizeExceededException e) {
        log.debug("上传体积超限: {}", e.getMessage());
        return response(ErrorCode.PAYLOAD_TOO_LARGE, "上传文件过大");
    }

    /** 其他 multipart 解析错误 —— 400（避免落到兜底 500） */
    @ExceptionHandler(MultipartException.class)
    public ResponseEntity<Result<Void>> handleMultipart(MultipartException e) {
        log.debug("multipart 解析失败: {}", e.getClass().getSimpleName());
        return response(ErrorCode.BAD_REQUEST, "上传请求格式错误");
    }

    /**
     * 方法级鉴权失败（@PreAuthorize / @Secured）—— 必须 403。
     * 注意：AccessDeniedException 在 controller 调用链内抛出，若落到兜底 handler 会变成 500；
     * 这里显式处理，保证「无权限」与「服务异常」在契约上可区分。
     */
    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<Result<Void>> handleAccessDenied(AccessDeniedException e) {
        log.warn("拒绝访问 traceId={}: {}", TraceIdFilter.currentTraceId(), e.getMessage());
        return response(ErrorCode.FORBIDDEN, ErrorCode.FORBIDDEN.defaultMessage());
    }

    /** 未认证（例如过滤器链内抛出的 AuthenticationException 逃逸到 MVC 层）—— 401 */
    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<Result<Void>> handleAuthentication(AuthenticationException e) {
        log.warn("未认证 traceId={}: {}", TraceIdFilter.currentTraceId(), e.getClass().getSimpleName());
        return response(ErrorCode.UNAUTHORIZED, ErrorCode.UNAUTHORIZED.defaultMessage());
    }

    /** 兜底 —— 500 通用文案，堆栈只进日志 */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<Result<Void>> handleUnexpected(Exception e) {
        log.error("未处理异常 traceId={}", TraceIdFilter.currentTraceId(), e);
        return response(ErrorCode.INTERNAL, ErrorCode.INTERNAL.defaultMessage());
    }

    /** 业务码 → HTTP 状态：合法 4xx/5xx 原样使用，其余按 400/500 归一 */
    private static HttpStatus resolveBusinessStatus(int code) {
        HttpStatus resolved = HttpStatus.resolve(code);
        if (resolved != null && resolved.isError()) {
            return resolved;
        }
        return code >= 500 ? HttpStatus.INTERNAL_SERVER_ERROR : HttpStatus.BAD_REQUEST;
    }

    private static ResponseEntity<Result<Void>> response(ErrorCode errorCode, String message) {
        return ResponseEntity.status(errorCode.httpStatus()).body(Result.fail(errorCode, message));
    }

    private static FieldViolation toViolation(FieldError fieldError) {
        String field = fieldError.getField();
        String message = fieldError.isBindingFailure() ? "参数格式错误" : fieldError.getDefaultMessage();
        return new FieldViolation(field, message == null ? ErrorCode.BAD_REQUEST.defaultMessage() : message);
    }

    /** 沿 cause 链取约束名，仅用于日志（Hibernate 的 SQL 异常消息可能含业务值，不能整条记录） */
    private static String constraintNameOf(Throwable throwable) {
        Throwable cause = throwable;
        while (cause != null) {
            if (cause instanceof org.hibernate.exception.ConstraintViolationException constraintViolation
                    && constraintViolation.getConstraintName() != null) {
                return constraintViolation.getConstraintName();
            }
            cause = cause.getCause();
        }
        return "unknown";
    }
}
