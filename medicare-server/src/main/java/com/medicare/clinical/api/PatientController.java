package com.medicare.clinical.api;

import org.springframework.security.access.prepost.PreAuthorize;
import com.medicare.platform.web.PageQuery;
import com.medicare.platform.web.PageResponse;
import com.medicare.platform.web.Result;
import com.medicare.clinical.api.PatientRequest;
import com.medicare.clinical.domain.Patient;
import com.medicare.clinical.app.PatientService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.Operation;

/**
 * 患者控制器 — 患者 CRUD + 搜索
 * <p>
 * 患者是挂号的前置依赖，身份证号唯一；删除前需确认无关联挂号记录
 */
@RestController
@RequestMapping("/api/patients")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
@Tag(name = "患者管理", description = "患者管理相关接口")
public class PatientController {

    private final PatientService patientService;

    /** 患者分页列表（page 从 0 起，size 默认 20、上限 100） */
    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN','DOCTOR','PHARMACIST')")
    @Operation(summary = "查询患者列表")
    public Result<PageResponse<Patient>> list(
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {
        return Result.ok(patientService.list(PageQuery.of(page, size)));
    }

    /** 模糊搜索 — 按姓名/身份证号/手机号匹配（分页） */
    @GetMapping("/search")
    @PreAuthorize("hasAnyRole('ADMIN','DOCTOR','PHARMACIST')")
    @Operation(summary = "搜索患者")
    public Result<PageResponse<Patient>> search(@RequestParam String keyword,
                                                @RequestParam(required = false) Integer page,
                                                @RequestParam(required = false) Integer size) {
        return Result.ok(patientService.search(PageQuery.of(page, size), keyword));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN','DOCTOR','PHARMACIST')")
    @Operation(summary = "根据ID查询患者详情")
    public Result<Patient> detail(@PathVariable Long id) {
        return Result.ok(patientService.findById(id));
    }

    /** 创建患者 — 身份证号唯一性校验；id/code 由服务端生成 */
    @PostMapping
    @PreAuthorize("hasAnyRole('ADMIN','DOCTOR')")
    @Operation(summary = "新增患者")
    public Result<Patient> create(@Valid @RequestBody PatientRequest request) {
        return Result.ok(patientService.create(toEntity(request)));
    }

    /** 更新患者 — 身份证号唯一性校验（排除自身） */
    @PutMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN','DOCTOR')")
    @Operation(summary = "更新患者")
    public Result<Patient> update(@PathVariable Long id, @Valid @RequestBody PatientRequest request) {
        return Result.ok(patientService.update(id, toEntity(request)));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "删除患者")
    public Result<Void> delete(@PathVariable Long id) {
        patientService.delete(id);
        return Result.ok();
    }

    @DeleteMapping("/{id}/with-related")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "清理关联业务数据并删除患者")
    public Result<Void> deleteWithRelated(@PathVariable Long id) {
        patientService.deleteWithRelated(id);
        return Result.ok();
    }

    /** 请求 DTO → 实体：只映射 DTO 字段；id/code/createTime 保持服务端默认 */
    private static Patient toEntity(PatientRequest request) {
        Patient patient = new Patient();
        patient.setIdCard(request.getIdCard());
        patient.setName(request.getName());
        patient.setGender(request.getGender());
        patient.setBirthDate(request.getBirthDate());
        patient.setPhone(request.getPhone());
        patient.setAddress(request.getAddress());
        patient.setAllergyInfo(request.getAllergyInfo());
        return patient;
    }
}
