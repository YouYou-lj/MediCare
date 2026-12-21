package com.medicare.masterdata.api;

import com.medicare.masterdata.app.DepartmentService;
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
 * 科室管理—— URL 与历史接口保持一致，仅响应契约升级为统一分页结构。
 * <p>
 * 授权矩阵（读=登录即可，写=管理员/超级管理员）：
 * <ul>
 *   <li>GET {@code /api/departments}、GET {@code /api/departments/{id}} → {@code isAuthenticated()}</li>
 *   <li>POST/PUT/PATCH/DELETE → {@code hasAnyRole('SUPER_ADMIN','ADMIN')}</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/departments")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
@Tag(name = "科室管理", description = "科室主数据：分页查询、维护与启停")
public class DepartmentController {

    private final DepartmentService departmentService;

    /** 科室分页列表（C1：分页 + 关键字 + 状态过滤） */
    @GetMapping
    @Operation(summary = "科室分页列表")
    public Result<PageResponse<DepartmentResponse>> list(
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Integer status) {
        return Result.ok(departmentService.list(PageQuery.of(page, size), keyword, status));
    }

    /** 科室详情 */
    @GetMapping("/{id}")
    @Operation(summary = "根据 ID 查询科室")
    public Result<DepartmentResponse> get(@PathVariable Long id) {
        return Result.ok(departmentService.get(id));
    }

    /** 新建科室；名称重复 → 409 */
    @PostMapping
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    @Operation(summary = "新增科室")
    public Result<DepartmentResponse> create(@Valid @RequestBody DepartmentCreateRequest request) {
        return Result.ok(departmentService.create(request));
    }

    /** 更新科室；名称重复 → 409 */
    @PutMapping("/{id}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    @Operation(summary = "更新科室")
    public Result<DepartmentResponse> update(@PathVariable Long id,
                                             @Valid @RequestBody DepartmentUpdateRequest request) {
        return Result.ok(departmentService.update(id, request));
    }

    /** 启停科室（0=停用 1=启用） */
    @PatchMapping("/{id}/status")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    @Operation(summary = "启停科室")
    public Result<DepartmentResponse> changeStatus(@PathVariable Long id,
                                                   @Valid @RequestBody DepartmentStatusRequest request) {
        return Result.ok(departmentService.changeStatus(id, request.status()));
    }

    /** 删除科室（仅当科室下没有医生） */
    @DeleteMapping("/{id}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    @Operation(summary = "删除科室（无关联医生时）")
    public Result<Void> delete(@PathVariable Long id) {
        departmentService.delete(id);
        return Result.ok();
    }
}
