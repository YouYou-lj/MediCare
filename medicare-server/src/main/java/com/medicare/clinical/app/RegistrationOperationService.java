package com.medicare.clinical.app;

import com.medicare.clinical.domain.Registration;
import com.medicare.clinical.domain.Schedule;
import com.medicare.clinical.infra.PatientRepository;
import com.medicare.clinical.infra.RegistrationRepository;
import com.medicare.clinical.infra.ScheduleRepository;
import com.medicare.clinical.spi.RegistrationOperationPort;
import com.medicare.clinical.spi.RegistrationView;
import com.medicare.entity.Department;
import com.medicare.entity.Doctor;
import com.medicare.exception.BusinessException;
import com.medicare.repository.DepartmentRepository;
import com.medicare.repository.DoctorRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * {@link RegistrationOperationPort} 实现：AI 挂号查询与叫号/完成/退号。
 *
 * <p>状态操作复用 {@link RegistrationService}；查询走既有挂号仓储的今日列表投影。
 */
@Service
@RequiredArgsConstructor
public class RegistrationOperationService implements RegistrationOperationPort {

    private static final int MAX_LIMIT = 20;

    private final RegistrationRepository registrationRepository;
    private final ScheduleRepository scheduleRepository;
    private final PatientRepository patientRepository;
    private final DoctorRepository doctorRepository;
    private final DepartmentRepository departmentRepository;
    private final RegistrationService registrationService;

    @Override
    public List<RegistrationView> search(LocalDate date, String patientKeyword, Integer status, int limit) {
        int size = clamp(limit);
        LocalDate targetDate = date == null ? LocalDate.now() : date;
        List<Registration> registrations = registrationRepository.findTodayList(targetDate, status).stream()
                .map(vo -> registrationRepository.findById(vo.getId()).orElse(null))
                .filter(item -> item != null)
                .toList();
        if (patientKeyword != null && !patientKeyword.isBlank()) {
            List<Long> patientIds = patientRepository.search(patientKeyword.trim(),
                            org.springframework.data.domain.PageRequest.of(0, size)).getContent().stream()
                    .map(com.medicare.clinical.domain.Patient::getId).toList();
            registrations = registrations.stream()
                    .filter(item -> patientIds.contains(item.getPatientId()))
                    .toList();
        }
        return toViews(registrations.stream().limit(size).toList());
    }

    @Override
    public RegistrationView findById(Long id) {
        if (id == null) {
            return null;
        }
        return registrationRepository.findById(id)
                .map(item -> toViews(List.of(item)).get(0))
                .orElse(null);
    }

    @Override
    public void call(Long registrationId) {
        registrationService.callPatient(requireId(registrationId));
    }

    @Override
    public void complete(Long registrationId) {
        registrationService.completeRegistration(requireId(registrationId));
    }

    @Override
    public void cancel(Long registrationId) {
        registrationService.cancelRegistration(requireId(registrationId));
    }

    private List<RegistrationView> toViews(List<Registration> registrations) {
        if (registrations.isEmpty()) {
            return List.of();
        }
        Map<Long, String> patientNames = new LinkedHashMap<>();
        patientRepository.findAllById(registrations.stream().map(Registration::getPatientId).distinct().toList())
                .forEach(patient -> patientNames.put(patient.getId(), patient.getName()));
        Map<Long, Schedule> schedules = new LinkedHashMap<>();
        scheduleRepository.findAllById(registrations.stream().map(Registration::getScheduleId).distinct().toList())
                .forEach(schedule -> schedules.put(schedule.getId(), schedule));
        Map<Long, Doctor> doctors = new LinkedHashMap<>();
        List<Long> doctorIds = new ArrayList<>();
        for (Registration registration : registrations) {
            Long doctorId = registration.getDoctorId();
            Schedule schedule = schedules.get(registration.getScheduleId());
            if (doctorId == null && schedule != null) {
                doctorId = schedule.getDoctorId();
            }
            if (doctorId != null) {
                doctorIds.add(doctorId);
            }
        }
        doctorRepository.findAllById(doctorIds.stream().distinct().toList())
                .forEach(doctor -> doctors.put(doctor.getId(), doctor));
        Map<Long, String> departmentNames = new LinkedHashMap<>();
        departmentRepository.findAllById(doctors.values().stream()
                        .map(Doctor::getDepartmentId).filter(java.util.Objects::nonNull).distinct().toList())
                .forEach(department -> departmentNames.put(department.getId(), department.getName()));

        List<RegistrationView> views = new ArrayList<>(registrations.size());
        for (Registration item : registrations) {
            Schedule schedule = schedules.get(item.getScheduleId());
            Long doctorId = item.getDoctorId() != null ? item.getDoctorId()
                    : (schedule == null ? null : schedule.getDoctorId());
            Doctor doctor = doctorId == null ? null : doctors.get(doctorId);
            views.add(new RegistrationView(
                    item.getId(),
                    item.getCode(),
                    item.getPatientId(),
                    patientNames.get(item.getPatientId()),
                    doctor == null ? null : doctor.getName(),
                    doctor == null ? null : departmentNames.get(doctor.getDepartmentId()),
                    schedule == null ? null : schedule.getTimeSlot(),
                    item.getRegTime(),
                    item.getStatus(),
                    Registration.getStatusText(item.getStatus()),
                    item.getSeqNo(),
                    item.getFee()));
        }
        views.sort((left, right) -> {
            LocalDateTime a = left.regTime();
            LocalDateTime b = right.regTime();
            if (a == null && b == null) return 0;
            if (a == null) return 1;
            if (b == null) return -1;
            return b.compareTo(a);
        });
        return views;
    }

    private static Long requireId(Long id) {
        if (id == null || id <= 0) {
            throw new BusinessException(422, "挂号记录 id 不能为空");
        }
        return id;
    }

    private static int clamp(int limit) {
        return limit <= 0 ? 10 : Math.min(limit, MAX_LIMIT);
    }
}
