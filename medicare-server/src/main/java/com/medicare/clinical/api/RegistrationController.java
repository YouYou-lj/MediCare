package com.medicare.clinical.api;

import com.medicare.annotation.RateLimit;
import org.springframework.security.access.prepost.PreAuthorize;
import com.medicare.clinical.api.RegistrationCreateRequest;
import com.medicare.clinical.api.RegistrationVO;
import com.medicare.platform.idempotency.IdempotencyService;
import com.medicare.platform.web.PageQuery;
import com.medicare.platform.web.PageResponse;
import com.medicare.platform.web.Result;
import com.medicare.clinical.app.RegistrationService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.Map;
import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.Operation;

/**
 * 挂号控制器 — 挂号预约核心流程
 * <p>
 * 业务流程：管理员挂号(POST) → 叫号(PUT /{id}/call, 状态0→1) → 完成就诊(PUT /{id}/complete, 状态1→2)
 *                    └→ 取消挂号(DELETE /{id}, 状态→已取消 + 回增号源)
 * <p>
 * 挂号状态码：0=候诊  1=就诊中  2=已完成  3=已取消
 */
@RestController
@RequestMapping("/api/registrations")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
@Tag(name = "挂号预约", description = "挂号预约相关接口")
public class RegistrationController {

    private final RegistrationService registrationService;
    private final IdempotencyService idempotencyService;

    /** 查询今日挂号列表（可按日期、状态筛选，默认今天；分页） */
    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN','DOCTOR','PHARMACIST')")
    @Operation(summary = "查询挂号列表")
    public Result<PageResponse<RegistrationVO>> list(
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(required = false) Integer status) {
        if (date == null) date = LocalDate.now();
        return Result.ok(registrationService.findTodayList(PageQuery.of(page, size), date, status));
    }

    /**
     * 挂号 — 原子扣减号源 + 保存挂号记录 + 从 schedule 复制 doctorId。
     * <p>
     * <b>幂等：</b>可选的 {@code Idempotency-Key} 请求头开启真正幂等（V6 {@code idempotency_key} 唯一键）：
     * 同一 Key + 同一请求体只执行一次，重放返回首次响应并带 {@code Idempotent-Replay: true}；
     * 不带 Key 时行为与旧客户端一致（兼容脚本/旧前端）。
     * <p>
     * <b>为什么不用「同一用户 N 秒内相同请求」的 Redis 窗口锁：</b>它挡不住网络重试/超时重发，
     * 也会在并发抢号时误伤正常请求；D2 起重复提交由数据库唯一键（{@code idempotency_key}）兜底，
     * 跨实例、跨时间窗口都成立。
     * <p>
     * 事务保证：号源扣减与挂号记录保存在同一事务内，防止超卖；号序冲突由唯一键 + 重试兜底。
     */
    @PostMapping
    @PreAuthorize("hasRole('ADMIN')")
    @RateLimit(limit = 30, window = 60, type = RateLimit.Type.USER, message = "挂号操作过于频繁，请稍后再试")
    @Operation(summary = "挂号")
    public ResponseEntity<?> register(
            @Valid @RequestBody RegistrationCreateRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            return ResponseEntity.ok(Result.ok(
                    registrationService.register(request.getPatientId(), request.getScheduleId())));
        }
        return idempotencyService.execute(IdempotencyService.ENDPOINT_REGISTRATION, idempotencyKey,
                Map.of("patientId", request.getPatientId(), "scheduleId", request.getScheduleId()),
                () -> Result.ok(registrationService.register(request.getPatientId(), request.getScheduleId())));
    }

    /** 叫号 — 挂号状态 0(候诊) → 1(就诊中) */
    @PutMapping("/{id}/call")
    @PreAuthorize("hasAnyRole('ADMIN','DOCTOR')")
    @Operation(summary = "叫号")
    public Result<Void> callPatient(@PathVariable Long id) {
        registrationService.callPatient(id);
        return Result.ok();
    }

    /** 完成就诊 — 挂号状态 1(就诊中) → 2(已完成) */
    @PutMapping("/{id}/complete")
    @PreAuthorize("hasAnyRole('ADMIN','DOCTOR')")
    @Operation(summary = "完成就诊")
    public Result<Void> complete(@PathVariable Long id) {
        registrationService.completeRegistration(id);
        return Result.ok();
    }

    /** 取消挂号 — 状态→已取消 + 事务内回增号源 */
    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "取消挂号")
    public Result<Void> cancel(@PathVariable Long id) {
        registrationService.cancelRegistration(id);
        return Result.ok();
    }
}
