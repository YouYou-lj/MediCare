package com.medicare.clinical.app;

import com.medicare.clinical.api.MedicalRecordVO;
import com.medicare.clinical.domain.MedicalRecord;
import com.medicare.exception.BusinessException;
import com.medicare.platform.audit.AuditActions;
import com.medicare.platform.audit.AuditDetail;
import com.medicare.platform.audit.AuditRecorder;
import com.medicare.clinical.infra.MedicalRecordRepository;
import com.medicare.clinical.infra.PrescriptionRepository;
import com.medicare.platform.web.PageQuery;
import com.medicare.platform.web.PageResponse;
import com.medicare.util.CodeUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 病历服务 — 病历 CRUD，一个挂号只能对应一份病历
 */
@Service
@RequiredArgsConstructor
public class MedicalRecordService {

    private final MedicalRecordRepository medicalRecordRepository;
    private final PrescriptionRepository prescriptionRepository;
    private final AuditRecorder auditRecorder;

    /** 病历分页列表（支持按患者ID或挂号ID筛选，返回含关联名称的 VO） */
    public PageResponse<MedicalRecordVO> findRecordVOList(PageQuery query, Long patientId, Long registrationId) {
        PageQuery pageQuery = query == null ? PageQuery.defaults() : query;
        // 排序由原生 SQL 的 create_time DESC 决定，Pageable 不再带 Sort（否则会叠加第二条 ORDER BY）
        Page<MedicalRecordVO> page = medicalRecordRepository.findRecordVOList(patientId, registrationId,
                PageRequest.of(pageQuery.page(), pageQuery.size()));
        return pageQuery.toResponse(page.getContent(), page.getTotalElements());
    }

    public MedicalRecordVO findRecordVOByRegistrationId(Long registrationId) {
        MedicalRecordVO vo = medicalRecordRepository.findRecordVOByRegistrationId(registrationId);
        if (vo == null) {
            throw new BusinessException("病历不存在");
        }
        return vo;
    }

    public MedicalRecordVO findRecordVOById(Long id) {
        MedicalRecordVO vo = medicalRecordRepository.findRecordVOById(id);
        if (vo == null) {
            throw new BusinessException("病历不存在");
        }
        return vo;
    }

    public MedicalRecord findById(Long id) {
        return medicalRecordRepository.findById(id)
                .orElseThrow(() -> new BusinessException("病历不存在"));
    }

    /** 创建病历 — 校验同一挂号不能重复创建；正文不进审计明细 */
    @Transactional
    public MedicalRecord create(MedicalRecord record) {
        if (medicalRecordRepository.findByRegistrationId(record.getRegistrationId()).isPresent()) {
            throw new BusinessException(409, "该挂号已有病历记录");
        }
        record = medicalRecordRepository.save(record);
        record.setCode(CodeUtils.generateCode("REC", record.getId()));
        MedicalRecord saved = medicalRecordRepository.save(record);

        auditRecorder.record(AuditActions.MEDICAL_RECORD_CREATE, AuditActions.EntityType.MEDICAL_RECORD,
                String.valueOf(saved.getId()), saved.getPatientId(),
                AuditDetail.builder()
                        .put("code", saved.getCode())
                        .put("registrationId", saved.getRegistrationId())
                        .put("doctorId", saved.getDoctorId()));
        return saved;
    }

    /** 更新病历 — 仅更新医学字段；审计只记「哪个字段被修改」，不落正文 */
    @Transactional
    public MedicalRecord update(Long id, MedicalRecord record) {
        MedicalRecord existing = findById(id);
        String oldChiefComplaint = existing.getChiefComplaint();
        String oldPresentIllness = existing.getPresentIllness();
        String oldPastHistory = existing.getPastHistory();
        String oldPhysicalExam = existing.getPhysicalExam();
        String oldDiagnosis = existing.getDiagnosis();
        String oldAdvice = existing.getAdvice();
        existing.setChiefComplaint(record.getChiefComplaint());
        existing.setPresentIllness(record.getPresentIllness());
        existing.setPastHistory(record.getPastHistory());
        existing.setPhysicalExam(record.getPhysicalExam());
        existing.setDiagnosis(record.getDiagnosis());
        existing.setAdvice(record.getAdvice());
        MedicalRecord saved = medicalRecordRepository.save(existing);

        auditRecorder.record(AuditActions.MEDICAL_RECORD_UPDATE, AuditActions.EntityType.MEDICAL_RECORD,
                String.valueOf(id), saved.getPatientId(),
                AuditDetail.builder()
                        .putChange("chiefComplaint", oldChiefComplaint, saved.getChiefComplaint())
                        .putChange("presentIllness", oldPresentIllness, saved.getPresentIllness())
                        .putChange("pastHistory", oldPastHistory, saved.getPastHistory())
                        .putChange("physicalExam", oldPhysicalExam, saved.getPhysicalExam())
                        .putChange("diagnosis", oldDiagnosis, saved.getDiagnosis())
                        .putChange("advice", oldAdvice, saved.getAdvice()));
        return saved;
    }

    /** 删除病历 — 若已存在关联处方则禁止删除 */
    @Transactional
    public void delete(Long id) {
        MedicalRecord existing = findById(id);
        if (prescriptionRepository.existsByRecordId(id)) {
            throw new BusinessException(409, "该病历已关联处方，请先删除或作废相关处方后再删除病历");
        }
        medicalRecordRepository.delete(existing);

        auditRecorder.record(AuditActions.MEDICAL_RECORD_DELETE, AuditActions.EntityType.MEDICAL_RECORD,
                String.valueOf(id), existing.getPatientId(),
                AuditDetail.builder()
                        .put("code", existing.getCode())
                        .put("registrationId", existing.getRegistrationId()));
    }
}
