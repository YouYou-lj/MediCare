package com.medicare.clinical.app;

import com.medicare.clinical.domain.MedicalRecord;
import com.medicare.clinical.domain.Patient;
import com.medicare.clinical.domain.Prescription;
import com.medicare.clinical.domain.PrescriptionItem;
import com.medicare.clinical.domain.Registration;
import com.medicare.exception.BusinessException;
import com.medicare.platform.audit.AuditActions;
import com.medicare.platform.audit.AuditDetail;
import com.medicare.platform.audit.AuditRecorder;
import com.medicare.clinical.infra.MedicalRecordRepository;
import com.medicare.clinical.infra.PatientRepository;
import com.medicare.util.CodeUtils;
import com.medicare.clinical.infra.PrescriptionItemRepository;
import com.medicare.clinical.infra.PrescriptionRepository;
import com.medicare.clinical.infra.RegistrationRepository;
import com.medicare.clinical.infra.ScheduleRepository;
import com.medicare.platform.web.PageQuery;
import com.medicare.platform.web.PageResponse;
import com.medicare.reporting.spi.StatsCacheInvalidator;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 患者服务 — 患者 CRUD + 搜索，身份证号唯一性校验
 */
@Service
@RequiredArgsConstructor
public class PatientService {

    private final PatientRepository patientRepository;
    private final RegistrationRepository registrationRepository;
    private final MedicalRecordRepository medicalRecordRepository;
    private final PrescriptionRepository prescriptionRepository;
    private final PrescriptionItemRepository prescriptionItemRepository;
    private final ScheduleRepository scheduleRepository;
    private final StatsCacheInvalidator statsCacheInvalidator;
    private final AuditRecorder auditRecorder;

    /**
     * 患者分页列表。
     * <p>排序固定 id 升序：旧接口没有显式排序，分页后必须给稳定顺序，否则翻页会重复/漏行。
     */
    public PageResponse<Patient> list(PageQuery query) {
        PageQuery pageQuery = query == null ? PageQuery.defaults() : query;
        PageRequest pageRequest = PageRequest.of(pageQuery.page(), pageQuery.size(),
                Sort.by(Sort.Direction.ASC, "id"));
        Page<Patient> page = patientRepository.findAll(pageRequest);
        return pageQuery.toResponse(page.getContent(), page.getTotalElements());
    }

    public Patient findById(Long id) {
        return patientRepository.findById(id)
                .orElseThrow(() -> new BusinessException("患者不存在"));
    }

    /** 模糊搜索分页；keyword 由 controller 保证非空 */
    public PageResponse<Patient> search(PageQuery query, String keyword) {
        PageQuery pageQuery = query == null ? PageQuery.defaults() : query;
        PageRequest pageRequest = PageRequest.of(pageQuery.page(), pageQuery.size(),
                Sort.by(Sort.Direction.ASC, "id"));
        Page<Patient> page = patientRepository.search(keyword, pageRequest);
        return pageQuery.toResponse(page.getContent(), page.getTotalElements());
    }

    /** 创建患者 — 身份证号唯一性校验；审计里身份证/手机/地址只落掩码 */
    @Transactional
    public Patient create(Patient patient) {
        if (patientRepository.existsByIdCard(patient.getIdCard())) {
            throw new BusinessException(409, "身份证号已存在");
        }
        patient = patientRepository.save(patient);
        patient.setCode(CodeUtils.generateCode("PAT", patient.getId()));
        patient = patientRepository.save(patient);

        auditRecorder.record(AuditActions.PATIENT_CREATE, AuditActions.EntityType.PATIENT,
                String.valueOf(patient.getId()), patient.getId(),
                AuditDetail.builder()
                        .put("code", patient.getCode())
                        .put("name", patient.getName())
                        .put("gender", patient.getGender())
                        .put("idCard", patient.getIdCard())
                        .put("phone", patient.getPhone())
                        .put("address", patient.getAddress()));
        return patient;
    }

    /** 更新患者 — 身份证号唯一性校验（排除自身） */
    @Transactional
    public Patient update(Long id, Patient patient) {
        Patient existing = findById(id);
        if (patientRepository.existsByIdCardAndIdNot(patient.getIdCard(), id)) {
            throw new BusinessException(409, "身份证号已存在");
        }
        String oldIdCard = existing.getIdCard();
        String oldName = existing.getName();
        Integer oldGender = existing.getGender();
        java.time.LocalDate oldBirthDate = existing.getBirthDate();
        String oldPhone = existing.getPhone();
        String oldAddress = existing.getAddress();
        String oldAllergyInfo = existing.getAllergyInfo();
        existing.setIdCard(patient.getIdCard());
        existing.setName(patient.getName());
        existing.setGender(patient.getGender());
        existing.setBirthDate(patient.getBirthDate());
        existing.setPhone(patient.getPhone());
        existing.setAddress(patient.getAddress());
        existing.setAllergyInfo(patient.getAllergyInfo());
        Patient saved = patientRepository.save(existing);

        auditRecorder.record(AuditActions.PATIENT_UPDATE, AuditActions.EntityType.PATIENT,
                String.valueOf(id), id,
                AuditDetail.builder()
                        .putChange("idCard", oldIdCard, saved.getIdCard())
                        .putChange("name", oldName, saved.getName())
                        .putChange("gender", oldGender, saved.getGender())
                        .putChange("birthDate", oldBirthDate, saved.getBirthDate())
                        .putChange("phone", oldPhone, saved.getPhone())
                        .putChange("address", oldAddress, saved.getAddress())
                        .putChange("allergyInfo", oldAllergyInfo, saved.getAllergyInfo()));
        return saved;
    }

    @Transactional
    public void delete(Long id) {
        Patient existing = findById(id);
        long registrationCount = registrationRepository.countByPatientId(id);
        long medicalRecordCount = medicalRecordRepository.countByPatientId(id);
        long prescriptionCount = prescriptionRepository.countByPatientId(id);
        if (registrationCount > 0 || medicalRecordCount > 0 || prescriptionCount > 0) {
            throw new BusinessException(409, "该患者已有挂号/病历/处方记录，不能直接删除。请先处理关联业务数据，或保留患者档案。");
        }
        patientRepository.delete(existing);

        auditRecorder.record(AuditActions.PATIENT_DELETE, AuditActions.EntityType.PATIENT,
                String.valueOf(id), id,
                AuditDetail.builder()
                        .put("code", existing.getCode())
                        .put("name", existing.getName()));
    }

    /**
     * 管理员显式确认后使用：按外键依赖顺序清理患者关联业务数据，再删除患者档案。
     * 处方只删除明细与主表，不做库存回补 —— 库存在发药时扣减，作废/未发药处方从未扣减。
     */
    @Transactional
    @CacheEvict(cacheNames = "schedules", allEntries = true)
    public void deleteWithRelated(Long id) {
        Patient existing = findById(id);
        List<Prescription> prescriptions = prescriptionRepository.findByPatientIdOrderByCreateTimeDesc(id);
        for (Prescription prescription : prescriptions) {
            cleanupPrescription(prescription);
        }

        List<MedicalRecord> records = medicalRecordRepository.findByPatientIdOrderByCreateTimeDesc(id);
        medicalRecordRepository.deleteAll(records);

        List<Registration> registrations = registrationRepository.findByPatientIdOrderByCreateTimeDesc(id);
        for (Registration registration : registrations) {
            if (registration.getStatus() != null
                    && registration.getStatus() != Registration.STATUS_CANCELLED
                    && registration.getStatus() != Registration.STATUS_COMPLETED) {
                scheduleRepository.incrementRemain(registration.getScheduleId());
            }
        }
        registrationRepository.deleteAll(registrations);
        patientRepository.delete(existing);

        auditRecorder.record(AuditActions.PATIENT_DELETE_WITH_RELATED, AuditActions.EntityType.PATIENT,
                String.valueOf(id), id,
                AuditDetail.builder()
                        .put("code", existing.getCode())
                        .put("prescriptions", prescriptions.size())
                        .put("medicalRecords", records.size())
                        .put("registrations", registrations.size()));
        statsCacheInvalidator.invalidate();
    }

    /**
     * 删除处方明细与处方主表。
     * <p>
     * 不在这里回补库存：库存只在发药成功时扣减，作废/未发药处方从未扣减；
     * 已发药处方对应的库存已经真实出库，删除历史处方记录也不应该把药「退」回库存。
     */
    private void cleanupPrescription(Prescription prescription) {
        List<PrescriptionItem> items = prescriptionItemRepository.findByPrescriptionId(prescription.getId());
        prescriptionItemRepository.deleteAll(items);
        prescriptionRepository.delete(prescription);
    }
}
