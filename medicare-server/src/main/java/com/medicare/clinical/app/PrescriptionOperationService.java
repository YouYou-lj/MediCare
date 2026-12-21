package com.medicare.clinical.app;

import com.medicare.clinical.domain.Patient;
import com.medicare.clinical.domain.Prescription;
import com.medicare.clinical.infra.PatientRepository;
import com.medicare.clinical.infra.PrescriptionRepository;
import com.medicare.clinical.spi.PrescriptionOperationPort;
import com.medicare.clinical.spi.PrescriptionView;
import com.medicare.entity.Doctor;
import com.medicare.exception.BusinessException;
import com.medicare.repository.DoctorRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * {@link PrescriptionOperationPort} 实现：AI 处方查询与状态操作。
 *
 * <p>发药/退药/作废全部委托 {@link PrescriptionService}，不复制状态机与库存逻辑。
 */
@Service
@RequiredArgsConstructor
public class PrescriptionOperationService implements PrescriptionOperationPort {

    private static final int MAX_LIMIT = 20;

    private final PrescriptionRepository prescriptionRepository;
    private final PatientRepository patientRepository;
    private final DoctorRepository doctorRepository;
    private final PrescriptionService prescriptionService;

    @Override
    public List<PrescriptionView> search(String patientKeyword, Boolean today, int limit) {
        int size = clamp(limit);
        List<Prescription> prescriptions;
        if (patientKeyword != null && !patientKeyword.isBlank()) {
            List<Long> patientIds = patientRepository.search(patientKeyword.trim(),
                            PageRequest.of(0, size)).getContent().stream()
                    .map(Patient::getId).toList();
            if (patientIds.isEmpty()) {
                return List.of();
            }
            prescriptions = new ArrayList<>();
            for (Long patientId : patientIds) {
                prescriptions.addAll(prescriptionRepository.findByPatientIdOrderByCreateTimeDesc(patientId));
            }
            prescriptions.sort(Comparator.comparing(Prescription::getCreateTime,
                    Comparator.nullsLast(Comparator.reverseOrder())));
        } else {
            prescriptions = prescriptionRepository.findAll(PageRequest.of(0, size,
                    Sort.by(Sort.Direction.DESC, "createTime"))).getContent();
        }
        List<Prescription> filtered = prescriptions.stream()
                .filter(item -> today == null || !today
                        || (item.getCreateTime() != null && item.getCreateTime().toLocalDate().equals(LocalDate.now())))
                .limit(size)
                .toList();
        return toViews(filtered);
    }

    @Override
    public PrescriptionView findById(Long id) {
        if (id == null) {
            return null;
        }
        return prescriptionRepository.findById(id)
                .map(item -> toViews(List.of(item)).get(0))
                .orElse(null);
    }

    @Override
    public void dispense(Long prescriptionId) {
        prescriptionService.dispense(requireId(prescriptionId));
    }

    @Override
    public void returnPrescription(Long prescriptionId) {
        prescriptionService.returnPrescription(requireId(prescriptionId));
    }

    @Override
    public void cancel(Long prescriptionId) {
        prescriptionService.cancelPrescription(requireId(prescriptionId));
    }

    private List<PrescriptionView> toViews(List<Prescription> prescriptions) {
        if (prescriptions.isEmpty()) {
            return List.of();
        }
        Map<Long, String> patientNames = new LinkedHashMap<>();
        Map<Long, String> doctorNames = new LinkedHashMap<>();
        patientRepository.findAllById(prescriptions.stream().map(Prescription::getPatientId).distinct().toList())
                .forEach(patient -> patientNames.put(patient.getId(), patient.getName()));
        doctorRepository.findAllById(prescriptions.stream().map(Prescription::getDoctorId).distinct().toList())
                .forEach(doctor -> doctorNames.put(doctor.getId(), doctor.getName()));
        return prescriptions.stream()
                .map(item -> new PrescriptionView(
                        item.getId(),
                        item.getCode(),
                        item.getPatientId(),
                        patientNames.get(item.getPatientId()),
                        doctorNames.get(item.getDoctorId()),
                        item.getTotalAmount(),
                        item.getStatus(),
                        statusText(item.getStatus()),
                        item.getCreateTime()))
                .toList();
    }

    private static Long requireId(Long id) {
        if (id == null || id <= 0) {
            throw new BusinessException(422, "处方 id 不能为空");
        }
        return id;
    }

    private static int clamp(int limit) {
        return limit <= 0 ? 10 : Math.min(limit, MAX_LIMIT);
    }

    static String statusText(Integer status) {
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
