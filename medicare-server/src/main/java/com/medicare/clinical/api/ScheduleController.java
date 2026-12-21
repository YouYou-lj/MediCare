package com.medicare.clinical.api;

import org.springframework.security.access.prepost.PreAuthorize;
import com.medicare.platform.web.PageQuery;
import com.medicare.platform.web.PageResponse;
import com.medicare.platform.web.Result;
import com.medicare.clinical.api.ScheduleRequest;
import com.medicare.clinical.api.ScheduleVO;
import com.medicare.clinical.domain.Schedule;
import com.medicare.clinical.app.ScheduleService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.Operation;

/**
 * 排班控制器 — 排班 CRUD + 可用号源查询
 * <p>
 * 排班是挂号的前置依赖，包含日期、时段、总号源、剩余号源；
 * 创建时自动将剩余号源设为总号源数；挂号时原子扣减剩余号源
 */
@RestController
@RequestMapping("/api/schedules")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
@Tag(name = "排班管理", description = "排班管理相关接口")
public class ScheduleController {

    private final ScheduleService scheduleService;

    /** 排班分页列表 — 可按日期、科室筛选，返回含医生名/科室名的 VO */
    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN','DOCTOR','PHARMACIST')")
    @Operation(summary = "查询排班列表")
    public Result<PageResponse<ScheduleVO>> list(
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(required = false) Long deptId) {
        return Result.ok(scheduleService.findScheduleVOList(PageQuery.of(page, size), date, deptId));
    }

    /** 可用号源 — 仅返回剩余号源 > 0 的排班（供挂号选择，分页） */
    @GetMapping("/available")
    @PreAuthorize("hasAnyRole('ADMIN','DOCTOR','PHARMACIST')")
    @Operation(summary = "查询可用号源")
    public Result<PageResponse<ScheduleVO>> available(
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(required = false) Long deptId) {
        return Result.ok(scheduleService.findAvailableSchedules(PageQuery.of(page, size), date, deptId));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN','DOCTOR','PHARMACIST')")
    @Operation(summary = "根据ID查询排班详情")
    public Result<Schedule> detail(@PathVariable Long id) {
        return Result.ok(scheduleService.findById(id));
    }

    /** 创建排班 — 校验医生存在 + 服务端初始化剩余号源（remainSlots = totalSlots） */
    @PostMapping
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "新增排班")
    public Result<Schedule> create(@Valid @RequestBody ScheduleRequest request) {
        return Result.ok(scheduleService.create(toEntity(request)));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "更新排班")
    public Result<Schedule> update(@PathVariable Long id, @Valid @RequestBody ScheduleRequest request) {
        return Result.ok(scheduleService.update(id, toEntity(request)));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "删除排班")
    public Result<Void> delete(@PathVariable Long id) {
        scheduleService.delete(id);
        return Result.ok();
    }

    /**
     * 请求 DTO → 实体：只映射 DTO 字段。
     * <p>
     * 刻意不设置 {@code remainSlots}：剩余号源由服务端权威维护
     * （create 时 = totalSlots，update 时按号源差额重算），客户端无权写入。
     */
    private static Schedule toEntity(ScheduleRequest request) {
        Schedule schedule = new Schedule();
        schedule.setDoctorId(request.getDoctorId());
        schedule.setWorkDate(request.getWorkDate());
        schedule.setTimeSlot(request.getTimeSlot());
        schedule.setTotalSlots(request.getTotalSlots());
        return schedule;
    }
}
