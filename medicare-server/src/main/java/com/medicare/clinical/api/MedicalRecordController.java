package com.medicare.clinical.api;

import org.springframework.security.access.prepost.PreAuthorize;
import com.medicare.clinical.api.MedicalRecordRequest;
import com.medicare.clinical.api.MedicalRecordVO;
import com.medicare.platform.web.PageQuery;
import com.medicare.platform.web.PageResponse;
import com.medicare.platform.web.Result;
import com.medicare.clinical.domain.MedicalRecord;
import com.medicare.clinical.app.MedicalRecordService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.Operation;

/**
 * 病历控制器 — 医生工作站写病历
 * <p>
 * 业务流程：叫号后 → 创建病历(POST) → 查看/编辑病历 → 开处方
 * 一个挂号只能对应一份病历（1:1 关系，由 Service 层做唯一性校验）
 */
@RestController
@RequestMapping("/api/medical-records")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
@Tag(name = "病历管理", description = "病历管理相关接口")
public class MedicalRecordController {

    private final MedicalRecordService medicalRecordService;

    /** 病历分页列表（支持按患者ID或挂号ID筛选） */
    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN','DOCTOR','PHARMACIST')")
    @Operation(summary = "查询病历列表")
    public Result<PageResponse<MedicalRecordVO>> list(
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size,
            @RequestParam(required = false) Long patientId,
            @RequestParam(required = false) Long registrationId) {
        return Result.ok(medicalRecordService.findRecordVOList(PageQuery.of(page, size), patientId, registrationId));
    }

    /** 病历详情（按ID查询，返回含关联名称的 VO） */
    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN','DOCTOR','PHARMACIST')")
    @Operation(summary = "根据ID查询病历详情")
    public Result<MedicalRecordVO> detail(@PathVariable Long id) {
        return Result.ok(medicalRecordService.findRecordVOById(id));
    }

    /** 按挂号ID查询病历（医生工作站：叫号后查看该挂号的病历） */
    @GetMapping("/by-registration/{registrationId}")
    @PreAuthorize("hasAnyRole('ADMIN','DOCTOR','PHARMACIST')")
    @Operation(summary = "按挂号ID查询病历")
    public Result<MedicalRecordVO> getByRegistration(@PathVariable Long registrationId) {
        return Result.ok(medicalRecordService.findRecordVOByRegistrationId(registrationId));
    }

    /** 创建病历 — 同一挂号不允许重复创建；code 由服务端生成 */
    @PostMapping
    @PreAuthorize("hasAnyRole('ADMIN','DOCTOR')")
    @Operation(summary = "创建病历")
    public Result<MedicalRecord> create(@Valid @RequestBody MedicalRecordRequest request) {
        return Result.ok(medicalRecordService.create(toEntity(request)));
    }

    /** 更新病历 — 仅允许修改主诉、现病史、既往史、体格检查、诊断、医嘱 */
    @PutMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN','DOCTOR')")
    @Operation(summary = "更新病历")
    public Result<MedicalRecord> update(@PathVariable Long id, @Valid @RequestBody MedicalRecordRequest request) {
        return Result.ok(medicalRecordService.update(id, toEntity(request)));
    }

    /** 删除病历 */
    @DeleteMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN','DOCTOR')")
    @Operation(summary = "删除病历")
    public Result<Void> delete(@PathVariable Long id) {
        medicalRecordService.delete(id);
        return Result.ok();
    }

    /** 请求 DTO → 实体：只映射 DTO 字段；id/code/createTime 保持服务端默认 */
    private static MedicalRecord toEntity(MedicalRecordRequest request) {
        MedicalRecord record = new MedicalRecord();
        record.setRegistrationId(request.getRegistrationId());
        record.setPatientId(request.getPatientId());
        record.setDoctorId(request.getDoctorId());
        record.setChiefComplaint(request.getChiefComplaint());
        record.setPresentIllness(request.getPresentIllness());
        record.setPastHistory(request.getPastHistory());
        record.setPhysicalExam(request.getPhysicalExam());
        record.setDiagnosis(request.getDiagnosis());
        record.setAdvice(request.getAdvice());
        return record;
    }
}
