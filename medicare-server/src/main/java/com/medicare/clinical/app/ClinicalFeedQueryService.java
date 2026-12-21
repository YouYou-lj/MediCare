package com.medicare.clinical.app;

import com.medicare.clinical.domain.Patient;
import com.medicare.clinical.domain.Prescription;
import com.medicare.clinical.domain.Registration;
import com.medicare.clinical.infra.MedicalRecordRepository;
import com.medicare.clinical.infra.PatientRepository;
import com.medicare.clinical.infra.PrescriptionRepository;
import com.medicare.clinical.infra.RegistrationRepository;
import com.medicare.clinical.spi.ClinicalFeedQuery;
import com.medicare.clinical.spi.PatientBrief;
import com.medicare.clinical.spi.PrescriptionBrief;
import com.medicare.clinical.spi.RecordBrief;
import com.medicare.clinical.spi.RegistrationBrief;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.List;

/**
 * {@link ClinicalFeedQuery} 端口实现：AI 业务上下文快照所需的临床动态。
 * <p>
 * 状态文案由领域静态方法统一生成，
 * 保证提示词文本逐字不变；排序/条数与原实现一致（id 倒序）。
 */
@Service
@RequiredArgsConstructor
public class ClinicalFeedQueryService implements ClinicalFeedQuery {

    private static final Sort ID_DESC = Sort.by(Sort.Direction.DESC, "id");

    private final PatientRepository patientRepository;
    private final RegistrationRepository registrationRepository;
    private final MedicalRecordRepository medicalRecordRepository;
    private final PrescriptionRepository prescriptionRepository;

    @Override
    public List<PatientBrief> recentPatients(int n) {
        return patientRepository.findAll(PageRequest.of(0, n, ID_DESC)).getContent().stream()
                .map(patient -> new PatientBrief(
                        patient.getId(),
                        patient.getName(),
                        patient.getPhone(),
                        patient.getAllergyInfo()))
                .toList();
    }

    @Override
    public List<RegistrationBrief> todayRegistrations() {
        return registrationRepository.findTodayList(LocalDate.now(), null).stream()
                .map(item -> new RegistrationBrief(
                        item.getPatientName(),
                        item.getDoctorName(),
                        item.getDepartmentName(),
                        Registration.getStatusText(item.getStatus())))
                .toList();
    }

    @Override
    public List<RecordBrief> recentRecords(int n) {
        return medicalRecordRepository.findAll(PageRequest.of(0, n, ID_DESC)).getContent().stream()
                .map(record -> new RecordBrief(
                        record.getPatientId(),
                        record.getDiagnosis(),
                        record.getAdvice()))
                .toList();
    }

    @Override
    public List<PrescriptionBrief> recentPrescriptions(int n) {
        return prescriptionRepository.findAll(PageRequest.of(0, n, ID_DESC)).getContent().stream()
                .map(prescription -> new PrescriptionBrief(
                        prescription.getId(),
                        prescription.getPatientId(),
                        prescription.getTotalAmount(),
                        prescriptionStatusText(prescription.getStatus())))
                .toList();
    }

    /** 状态文案映射：与临床模块的状态定义保持一致 */
    private static String prescriptionStatusText(Integer status) {
        if (status == null) {
            return "未知";
        }
        return switch (status) {
            case Prescription.STATUS_PENDING -> "待缴费";
            case Prescription.STATUS_PAID -> "已缴费";
            case Prescription.STATUS_DISPENSED -> "已取药";
            case Prescription.STATUS_CANCELLED -> "已作废";
            case Prescription.STATUS_RETURNED -> "已退药";
            default -> "未知";
        };
    }
}
