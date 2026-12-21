package com.medicare.ai.agent;

import com.medicare.clinical.spi.PatientOperationPort;
import com.medicare.clinical.spi.PatientView;
import com.medicare.pharmacy.spi.MedicineOperationPort;
import com.medicare.pharmacy.spi.MedicineView;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 业务实体本地向量索引（药品 / 患者）。
 *
 * <p>目的：AI 操作完成后，实体检索索引要能实时反映新增/修改；同时每 5 分钟兜底刷新一次，
 * 防止页面上的普通写操作（不经过 AI）让索引长期陈旧。
 *
 * <p><b>为什么是本地向量而不是外部 embedding：</b>患者姓名、手机号属于敏感个人信息，
 * 按 ADR-007 不能发往外部嵌入模型。这里用确定性的中文双字哈希向量（64 维，进程内），
 * 只用于本地相似度/检索，不外发、不持久化；知识库文档向量仍由 Qdrant 负责。
 *
 * <p>写入路径：AI 执行写操作后调用 {@link #refreshNow()}；普通页面写操作由定时任务
 * 检测 dirty 标记后刷新。索引规模是单机构级别（药品 + 最近患者），全量重建成本可控。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AiEntityIndexService {

    private static final int VECTOR_DIMENSION = 64;
    private static final int MAX_PATIENTS = 1000;

    private final MedicineOperationPort medicineOperationPort;
    private final PatientOperationPort patientOperationPort;
    private final AtomicBoolean dirty = new AtomicBoolean(true);
    private final AtomicLong version = new AtomicLong();
    private volatile Snapshot snapshot;
    private volatile LocalDateTime lastRefresh;

    public List<MedicineView> medicines() {
        return snapshot().medicines.stream().map(MedicineEntry::medicine).toList();
    }

    public List<PatientView> patients() {
        return snapshot().patients.stream().map(PatientEntry::patient).toList();
    }

    /** 向量相似度检索（本地、同步、无外呼）。 */
    public List<MedicineView> searchMedicines(String query, int limit) {
        return searchMedicines(query, limit, 0.05);
    }

    public List<MedicineView> searchMedicines(String query, int limit, double minScore) {
        float[] vector = vector(query);
        if (vector.length == 0) {
            return List.of();
        }
        return snapshot().medicines.stream()
                .map(entry -> new Scored<>(entry.medicine(), cosine(vector, entry.vector())))
                .filter(item -> item.score() > minScore)
                .sorted(Comparator.comparingDouble(Scored<MedicineView>::score).reversed())
                .limit(Math.max(1, limit))
                .map(Scored::value)
                .toList();
    }

    public List<PatientView> searchPatients(String query, int limit) {
        float[] vector = vector(query);
        if (vector.length == 0) {
            return List.of();
        }
        return snapshot().patients.stream()
                .map(entry -> new Scored<>(entry.patient(), cosine(vector, entry.vector())))
                .filter(item -> item.score() > 0.05)
                .sorted(Comparator.comparingDouble(Scored<PatientView>::score).reversed())
                .limit(Math.max(1, limit))
                .map(Scored::value)
                .toList();
    }

    /** 标记为脏，由定时任务在下一轮增量刷新。 */
    public void markDirty() {
        dirty.set(true);
    }

    /** AI 写操作后立即重建（单机构数据量小，通常 < 50ms）。 */
    public void refreshNow() {
        dirty.set(false);
        rebuild();
    }

    /**
     * 定时兜底：普通页面（不经过 AI）的写操作没有显式通知，因此每轮都重建；
     * 单机构规模下成本可控，且能保证 5 分钟内把变化部分重新向量化。
     */
    @Scheduled(fixedDelayString = "${ai.entity-index.refresh-ms:300000}",
            initialDelayString = "${ai.entity-index.initial-delay-ms:60000}")
    public void scheduledRefresh() {
        dirty.set(false);
        rebuild();
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onReady() {
        // 启动不阻塞请求，交给定时任务/首次访问懒加载。
        dirty.set(true);
    }

    public Map<String, Object> status() {
        Snapshot current = snapshot();
        Map<String, Object> status = new LinkedHashMap<>();
        status.put("version", version.get());
        status.put("medicineCount", current.medicines.size());
        status.put("patientCount", current.patients.size());
        status.put("vectorDimension", VECTOR_DIMENSION);
        status.put("lastRefresh", lastRefresh == null ? null : lastRefresh.toString());
        status.put("dirty", dirty.get());
        return status;
    }

    private Snapshot snapshot() {
        Snapshot current = snapshot;
        if (current == null || dirty.get()) {
            synchronized (this) {
                if (snapshot == null || dirty.get()) {
                    dirty.set(false);
                    rebuild();
                }
                return snapshot;
            }
        }
        return current;
    }

    private synchronized void rebuild() {
        try {
            List<MedicineEntry> medicines = medicineOperationPort.listActive().stream()
                    .map(medicine -> new MedicineEntry(medicine,
                            vector(medicine.name() + " " + safe(medicine.spec()) + " "
                                    + safe(medicine.pinyinCode()) + " " + safe(medicine.manufacturer()))))
                    .toList();
            List<PatientEntry> patients = patientOperationPort.listRecent(MAX_PATIENTS).stream()
                    .map(patient -> new PatientEntry(patient,
                            vector(patient.name() + " " + safe(patient.phone()) + " " + safe(patient.idCard()))))
                    .toList();
            snapshot = new Snapshot(medicines, patients);
            version.incrementAndGet();
            lastRefresh = LocalDateTime.now();
            log.info("AI 业务实体索引已刷新：药品 {}，患者 {}，版本 {}", medicines.size(), patients.size(), version.get());
        } catch (Exception e) {
            dirty.set(true);
            log.warn("AI 业务实体索引刷新失败，保留上一版本：{}", e.getMessage());
        }
    }

    /** 确定性中文双字/英文词哈希向量；无需模型、无外发。 */
    static float[] vector(String text) {
        if (text == null || text.isBlank()) {
            return new float[0];
        }
        String normalized = text.toLowerCase(Locale.ROOT)
                .replaceAll("[\\s\\p{Punct}（）()【】\\[\\]「」『』]", "");
        float[] vector = new float[VECTOR_DIMENSION];
        int count = 0;
        String cjk = normalized.replaceAll("[^\\u4e00-\\u9fa5]", "");
        for (int i = 0; i + 1 < cjk.length(); i++) {
            vector[Math.floorMod(cjk.substring(i, i + 2).hashCode(), VECTOR_DIMENSION)] += 1;
            count++;
        }
        for (String token : normalized.split("[^a-z0-9]+")) {
            if (token.length() >= 2) {
                vector[Math.floorMod(token.hashCode(), VECTOR_DIMENSION)] += 1;
                count++;
            }
        }
        if (count == 0) {
            vector[Math.floorMod(normalized.hashCode(), VECTOR_DIMENSION)] = 1;
            count = 1;
        }
        for (int i = 0; i < vector.length; i++) {
            vector[i] /= count;
        }
        return vector;
    }

    private static double cosine(float[] left, float[] right) {
        if (left.length == 0 || left.length != right.length) {
            return 0;
        }
        double dot = 0;
        double leftNorm = 0;
        double rightNorm = 0;
        for (int i = 0; i < left.length; i++) {
            dot += left[i] * right[i];
            leftNorm += left[i] * left[i];
            rightNorm += right[i] * right[i];
        }
        if (leftNorm == 0 || rightNorm == 0) {
            return 0;
        }
        return dot / (Math.sqrt(leftNorm) * Math.sqrt(rightNorm));
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    private record MedicineEntry(MedicineView medicine, float[] vector) {
    }

    private record PatientEntry(PatientView patient, float[] vector) {
    }

    private record Scored<T>(T value, double score) {
    }

    private record Snapshot(List<MedicineEntry> medicines, List<PatientEntry> patients) {
    }
}
