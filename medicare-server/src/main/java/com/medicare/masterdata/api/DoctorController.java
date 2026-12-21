package com.medicare.masterdata.api;

import com.medicare.masterdata.app.DoctorService;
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
 * 医生管理—— URL 与历史接口保持一致，仅响应契约升级为统一分页结构。
 * <p>
 * 授权矩阵（读=登录即可，写=管理员/超级管理员）：
 * <ul>
 *   <li>GET {@code /api/doctors}、GET {@code /api/doctors/{id}} → {@code isAuthenticated()}</li>
 *   <li>POST/PUT/PATCH/PUT|DELETE {@code /{id}/account} → {@code hasAnyRole('SUPER_ADMIN','ADMIN')}</li>
 * </ul>
 * 不提供 {@code DELETE /api/doctors/{id}}：医生离职用状态停用表达，历史病历/挂号继续可查。
 */
@RestController
@RequestMapping("/api/doctors")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
@Tag(name = "医生管理", description = "医生主数据：分页查询、维护、启停与账号绑定")
public class DoctorController {

    private final DoctorService doctorService;

    /**
     * 医生分页列表。
     * <p>
     * 同时接受 {@code deptId}（历史前端参数）与 {@code departmentId}（新契约），前者作为兼容别名。
     */
    @GetMapping
    @Operation(summary = "医生分页列表（按科室/状态过滤）")
    public Result<PageResponse<DoctorResponse>> list(
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size,
            @RequestParam(required = false) Long deptId,
            @RequestParam(required = false) Long departmentId,
            @RequestParam(required = false) Integer status) {
        Long filterDepartmentId = departmentId != null ? departmentId : deptId;
        return Result.ok(doctorService.list(PageQuery.of(page, size), filterDepartmentId, status));
    }

    /** 医生详情 */
    @GetMapping("/{id}")
    @Operation(summary = "根据 ID 查询医生")
    public Result<DoctorResponse> get(@PathVariable Long id) {
        return Result.ok(doctorService.get(id));
    }

    /** 新建医生；科室不存在 → 404 */
    @PostMapping
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    @Operation(summary = "新增医生")
    public Result<DoctorResponse> create(@Valid @RequestBody DoctorCreateRequest request) {
        return Result.ok(doctorService.create(request));
    }

    /** 更新医生 */
    @PutMapping("/{id}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    @Operation(summary = "更新医生")
    public Result<DoctorResponse> update(@PathVariable Long id,
                                         @Valid @RequestBody DoctorUpdateRequest request) {
        return Result.ok(doctorService.update(id, request));
    }

    /** 启停医生；停用后不可再被排班 */
    @PatchMapping("/{id}/status")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    @Operation(summary = "启停医生")
    public Result<DoctorResponse> changeStatus(@PathVariable Long id,
                                               @Valid @RequestBody DoctorStatusRequest request) {
        return Result.ok(doctorService.changeStatus(id, request.status()));
    }

    /** 绑定医生账号（一对一；账号必须为 doctor 角色） */
    @PutMapping("/{id}/account")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    @Operation(summary = "绑定医生账号")
    public Result<Void> bindAccount(@PathVariable Long id,
                                    @Valid @RequestBody DoctorAccountRequest request) {
        doctorService.bindAccount(id, request.userId());
        return Result.ok();
    }

    /** 解绑医生账号（幂等） */
    @DeleteMapping("/{id}/account")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    @Operation(summary = "解绑医生账号")
    public Result<Void> unbindAccount(@PathVariable Long id) {
        doctorService.unbindAccount(id);
        return Result.ok();
    }
}
