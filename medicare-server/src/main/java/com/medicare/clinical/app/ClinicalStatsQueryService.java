package com.medicare.clinical.app;

import com.medicare.clinical.infra.PrescriptionRepository;
import com.medicare.clinical.infra.RegistrationRepository;
import com.medicare.clinical.spi.ClinicalStatsQuery;
import com.medicare.clinical.spi.DeptCount;
import com.medicare.clinical.spi.TrendPoint;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.List;

/**
 * {@link ClinicalStatsQuery} 端口实现：仪表盘所需的临床统计。
 * <p>
 * 数值来源为挂号列表条数、处方今日计数、趋势与科室分布的原生查询，
 * 只把 {@code Object[]} 行映射成只读 record。
 */
@Service
@RequiredArgsConstructor
public class ClinicalStatsQueryService implements ClinicalStatsQuery {

    private final RegistrationRepository registrationRepository;
    private final PrescriptionRepository prescriptionRepository;

    @Override
    public int todayRegistrationCount() {
        return (int) registrationRepository.countByDate(LocalDate.now());
    }

    @Override
    public int todayWaitingCount() {
        return (int) registrationRepository.countByDateAndStatus(LocalDate.now(), 0);
    }

    @Override
    public int todayDispensedCount() {
        return (int) prescriptionRepository.countDispensedToday(LocalDate.now());
    }

    @Override
    public int todayPendingDispenseCount() {
        return (int) prescriptionRepository.countPendingDispenseToday(LocalDate.now());
    }

    @Override
    public List<TrendPoint> registrationTrend(LocalDate from) {
        return registrationRepository.countRegByDateRange(from).stream()
                .map(row -> new TrendPoint(
                        LocalDate.parse(row[0].toString()),
                        ((Number) row[1]).longValue()))
                .toList();
    }

    @Override
    public List<DeptCount> todayRegistrationsByDept() {
        return registrationRepository.countTodayRegByDept(LocalDate.now()).stream()
                .map(row -> new DeptCount(
                        row[0] != null ? row[0].toString() : null,
                        ((Number) row[1]).longValue()))
                .toList();
    }
}
