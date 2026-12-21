package com.medicare.ai.rag;

import com.medicare.clinical.spi.ClinicalFeedQuery;
import com.medicare.clinical.spi.PrescriptionBrief;
import com.medicare.clinical.spi.RecordBrief;
import com.medicare.clinical.spi.RegistrationBrief;
import com.medicare.pharmacy.spi.InventoryInsight;
import com.medicare.pharmacy.spi.LowStockItem;
import com.medicare.repository.DoctorRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * AI 对话使用的门诊运行概览。
 *
 * <p>该文本会随提示词发往外部模型，只允许包含聚合数据和非个人字段：
 * 患者姓名、电话、过敏史、诊断、医嘱以及处方与患者的对应关系一律不外发
 * （ADR-007 决策 3）。数据来自 {@link ClinicalFeedQuery}/{@link InventoryInsight}
 * 只读端口，本类不做任何写操作。
 */
@Service
@RequiredArgsConstructor
public class LiveBusinessContextService {

    private final ClinicalFeedQuery clinicalFeedQuery;
    private final InventoryInsight inventoryInsight;
    private final DoctorRepository doctorRepository;

    public String buildSnapshot() {
        StringBuilder snapshot = new StringBuilder("【门诊运行概览】\n");
        appendPatientStats(snapshot);
        appendRegistrationStats(snapshot);
        appendRecordStats(snapshot);
        appendPrescriptionStats(snapshot);
        appendInventory(snapshot);
        return snapshot.toString().trim();
    }

    private void appendPatientStats(StringBuilder snapshot) {
        snapshot.append("- 最近建档患者：").append(clinicalFeedQuery.recentPatients(8).size()).append(" 人。\n");
    }

    private void appendRegistrationStats(StringBuilder snapshot) {
        List<RegistrationBrief> registrations = clinicalFeedQuery.todayRegistrations();
        snapshot.append("- 今日挂号：共 ").append(registrations.size()).append(" 条");
        if (registrations.isEmpty()) {
            snapshot.append("。\n");
            return;
        }
        Map<String, Long> byDepartment = registrations.stream()
                .filter(Objects::nonNull)
                .map(RegistrationBrief::departmentName)
                .filter(Objects::nonNull)
                .filter(name -> !name.isBlank())
                .collect(Collectors.groupingBy(name -> name, LinkedHashMap::new, Collectors.counting()));
        if (!byDepartment.isEmpty()) {
            snapshot.append("；按科室：");
            snapshot.append(byDepartment.entrySet().stream()
                    .map(entry -> entry.getKey() + " " + entry.getValue())
                    .collect(Collectors.joining("、")));
        }
        snapshot.append("。\n");
    }

    private void appendRecordStats(StringBuilder snapshot) {
        List<RecordBrief> records = clinicalFeedQuery.recentRecords(6);
        snapshot.append("- 最新病历：").append(records.size()).append(" 份");
        long withAdvice = records.stream()
                .filter(Objects::nonNull)
                .filter(record -> record.advice() != null && !record.advice().isBlank())
                .count();
        snapshot.append("（含医嘱 ").append(withAdvice).append(" 份）。\n");
    }

    private void appendPrescriptionStats(StringBuilder snapshot) {
        List<PrescriptionBrief> prescriptions = clinicalFeedQuery.recentPrescriptions(6);
        snapshot.append("- 最新处方：").append(prescriptions.size()).append(" 张");
        BigDecimal total = prescriptions.stream()
                .filter(Objects::nonNull)
                .map(PrescriptionBrief::totalAmount)
                .filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        snapshot.append("，应收合计 ").append(total.toPlainString()).append(" 元。\n");
    }

    private void appendInventory(StringBuilder snapshot) {
        List<LowStockItem> lowStock = inventoryInsight.lowStockTopN(8);
        long activeDoctors = doctorRepository.findByStatus(1).size();
        snapshot.append("- 当前医生：启用 ").append(activeDoctors).append(" 人。\n");
        snapshot.append("- 低库存药品：");
        if (lowStock.isEmpty()) {
            snapshot.append("暂无低库存预警。\n");
            return;
        }
        snapshot.append(lowStock.stream()
                .filter(Objects::nonNull)
                .map(medicine -> "%s 库存:%s 安全线:%s".formatted(
                        safe(medicine.name()),
                        medicine.stock(),
                        medicine.safetyStock()))
                .collect(Collectors.joining("；")))
                .append("。\n");
    }

    private String safe(Object value) {
        if (value == null) return "未填写";
        String text = value.toString().trim();
        return text.isBlank() ? "未填写" : text.replaceAll("[\\r\\n]+", " ");
    }
}
