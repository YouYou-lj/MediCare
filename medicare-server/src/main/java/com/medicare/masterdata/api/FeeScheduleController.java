package com.medicare.masterdata.api;

import com.medicare.masterdata.app.FeeScheduleService;
import com.medicare.platform.web.PageQuery;
import com.medicare.platform.web.PageResponse;
import com.medicare.platform.web.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 挂号费价目管理（C5 金额权威）。
 * <p>
 * 授权矩阵（B5 会枚举本控制器的全部 handler）：读=登录即可，写=超级管理员/管理员。
 * <p>
 * 分页：价目量级是「科室数 × 号别数」，几十行以内，但 S12 要求所有集合 GET 统一返回
 * {@link PageResponse}，前端按 items 消费；取价逻辑不受影响（{@code FeeScheduleQuery} 走单条查询）。
 */
@RestController
@RequestMapping("/api/fee-schedules")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
@Tag(name = "挂号费价目", description = "挂号费价目：科室/全院 × 号别的金额配置")
public class FeeScheduleController {

    private final FeeScheduleService feeScheduleService;

    /** 价目分页列表（登录可读） */
    @GetMapping
    @Operation(summary = "查询挂号费价目列表")
    public Result<PageResponse<FeeScheduleResponse>> list(
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {
        return Result.ok(feeScheduleService.list(PageQuery.of(page, size)));
    }

    /** 新增价目 */
    @PostMapping
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    @Operation(summary = "新增挂号费价目")
    public Result<FeeScheduleResponse> create(@Valid @RequestBody FeeScheduleCreateRequest request) {
        return Result.ok(feeScheduleService.create(request));
    }

    /** 更新价目（维度 + 金额） */
    @PutMapping("/{id}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    @Operation(summary = "更新挂号费价目")
    public Result<FeeScheduleResponse> update(@PathVariable Long id,
                                              @Valid @RequestBody FeeScheduleUpdateRequest request) {
        return Result.ok(feeScheduleService.update(id, request));
    }

    /** 启停价目（0=停用 1=启用） */
    @PatchMapping("/{id}/status")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    @Operation(summary = "启停挂号费价目")
    public Result<FeeScheduleResponse> changeStatus(@PathVariable Long id,
                                                    @Valid @RequestBody FeeScheduleStatusRequest request) {
        return Result.ok(feeScheduleService.changeStatus(id, request.status()));
    }

    /** 删除价目 */
    @DeleteMapping("/{id}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    @Operation(summary = "删除挂号费价目")
    public Result<Void> delete(@PathVariable Long id) {
        feeScheduleService.delete(id);
        return Result.ok();
    }
}
