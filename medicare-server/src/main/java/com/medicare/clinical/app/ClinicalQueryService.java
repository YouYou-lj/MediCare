package com.medicare.clinical.app;

import com.medicare.clinical.infra.MedicalRecordRepository;
import com.medicare.clinical.infra.ScheduleRepository;
import com.medicare.clinical.spi.ClinicalQueryPort;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.List;
import java.util.Locale;

/**
 * {@link ClinicalQueryPort} 实现：AI 只读查询病历与排班号源。
 *
 * <p>关键词过滤与条数限制全部下沉到 clinical 自有仓储的 native SQL（只读），
 * 不再依赖旧 masterdata 仓储与内存过滤，结果不会因固定抽样窗口而漏项。
 */
@Service
@RequiredArgsConstructor
public class ClinicalQueryService implements ClinicalQueryPort {

    private static final int MAX_LIMIT = 20;

    private final MedicalRecordRepository medicalRecordRepository;
    private final ScheduleRepository scheduleRepository;

    @Override
    public List<RecordView> searchRecords(String keyword, int limit) {
        int size = clamp(limit);
        return medicalRecordRepository.searchForAssistant(normalize(keyword), size).stream()
                .map(row -> new RecordView(
                        row.getId(),
                        row.getCode(),
                        row.getPatientName(),
                        row.getDoctorName(),
                        row.getChiefComplaint(),
                        row.getDiagnosis(),
                        row.getAdvice(),
                        row.getCreateTime()))
                .toList();
    }

    @Override
    public List<ScheduleView> searchSchedules(LocalDate date, String departmentKeyword, int limit) {
        int size = clamp(limit);
        return scheduleRepository.searchForAssistant(date, normalize(departmentKeyword), size).stream()
                .map(row -> new ScheduleView(
                        row.getId(),
                        row.getCode(),
                        row.getDoctorName(),
                        row.getDepartmentName(),
                        row.getWorkDate(),
                        row.getTimeSlot(),
                        row.getTotalSlots(),
                        row.getRemainSlots()))
                .toList();
    }

    private static String normalize(String keyword) {
        return keyword == null ? "" : keyword.trim().toLowerCase(Locale.ROOT);
    }

    private static int clamp(int limit) {
        return limit <= 0 ? 10 : Math.min(limit, MAX_LIMIT);
    }
}
