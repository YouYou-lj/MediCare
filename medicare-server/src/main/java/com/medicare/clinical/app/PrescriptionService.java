package com.medicare.clinical.app;

import com.medicare.clinical.api.PrescriptionItemVO;
import com.medicare.clinical.api.PrescriptionListVO;
import com.medicare.clinical.api.PrescriptionVO;
import com.medicare.clinical.domain.MedicalRecord;
import com.medicare.clinical.domain.Prescription;
import com.medicare.clinical.domain.PrescriptionItem;
import com.medicare.exception.BusinessException;
import com.medicare.platform.audit.AuditActions;
import com.medicare.platform.audit.AuditDetail;
import com.medicare.platform.audit.AuditRecorder;
import com.medicare.pharmacy.spi.InventoryMovement;
import com.medicare.pharmacy.spi.MedicineInfo;
import com.medicare.pharmacy.spi.MedicinePriceQuery;
import com.medicare.pharmacy.spi.StockMutation;
import com.medicare.platform.money.Money;
import com.medicare.platform.web.PageQuery;
import com.medicare.platform.web.PageResponse;
import com.medicare.reporting.spi.StatsCacheInvalidator;
import com.medicare.clinical.infra.MedicalRecordRepository;
import com.medicare.clinical.infra.PatientRepository;
import com.medicare.clinical.infra.PrescriptionItemRepository;
import com.medicare.clinical.infra.PrescriptionRepository;
import com.medicare.repository.DoctorRepository;
import com.medicare.util.CodeUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 处方服务 — 开处方 / 发药 / 作废处方 / 库存日志。
 * <p>
 * 金额与库存的权威都在服务端：
 * <ul>
 *   <li><b>开方定价</b>：单价读取 {@code medicine.price}，明细金额 = 单价 × 数量，
 *       处方总额 = Σ 明细金额，统一 {@link BigDecimal} scale 2 HALF_UP；
 *       客户端请求体不携带单价，无法影响金额。</li>
 *   <li><b>发药扣库存</b>：事务内先用条件更新（WHERE status IN (0,1)）抢占处方状态，
 *       再按 medicineId 升序做 {@code safeDecrementStock}（WHERE stock >= qty）；
 *       任一失败抛业务异常，状态与已扣库存一起回滚，不会出现半发药。</li>
 *   <li><b>开方不扣库存、作废不回补库存</b>：库存只在发药成功时一次性扣减，
 *       因此作废/删除处方不需要也不应该回补库存。</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
public class PrescriptionService {

    private final PrescriptionRepository prescriptionRepository;
    private final PrescriptionItemRepository prescriptionItemRepository;
    private final MedicinePriceQuery medicinePriceQuery;
    private final StockMutation stockMutation;
    private final PatientRepository patientRepository;
    private final DoctorRepository doctorRepository;
    private final MedicalRecordRepository medicalRecordRepository;
    private final StatsCacheInvalidator statsCacheInvalidator;
    private final AuditRecorder auditRecorder;

    /**
     * 开立处方 — 服务端定价：保存处方主表 + 明细项，不扣库存、不写库存日志。
     * <p>
     * 药品不存在或已停用直接拒绝；金额以数据库中的 medicine.price 为准，
     * 客户端即使传入单价也会在 DTO 反序列化阶段被严格 JSON 拒绝。
     */
    @Transactional
    public Prescription createPrescription(Prescription prescription, List<PrescriptionItem> items) {
        if (items == null || items.isEmpty()) {
            throw new BusinessException("处方明细不能为空");
        }
        validateRecordOwnership(prescription);
        prescription.setTotalAmount(applyServerPricing(items).value());
        prescription.setStatus(Prescription.STATUS_PENDING);
        prescription = savePrescription(prescription);
        saveItems(prescription, items);

        auditRecorder.record(AuditActions.PRESCRIPTION_CREATE, AuditActions.EntityType.PRESCRIPTION,
                String.valueOf(prescription.getId()), prescription.getPatientId(),
                AuditDetail.builder()
                        .put("code", prescription.getCode())
                        .put("recordId", prescription.getRecordId())
                        .put("doctorId", prescription.getDoctorId())
                        .put("totalAmount", prescription.getTotalAmount())
                        .put("itemCount", items.size()));
        statsCacheInvalidator.invalidate();
        return prescription;
    }

    /** 处方必须挂在真实病历上，且患者/医生与病历一致，防止客户端伪造归属。 */
    private void validateRecordOwnership(Prescription prescription) {
        MedicalRecord record = medicalRecordRepository.findById(prescription.getRecordId())
                .orElseThrow(() -> new BusinessException(404, "病历不存在"));
        if (!record.getPatientId().equals(prescription.getPatientId())
                || !record.getDoctorId().equals(prescription.getDoctorId())) {
            throw new BusinessException(409, "处方与病历的患者/医生不一致");
        }
    }

    /**
     * 服务端定价：单价取 {@code medicine.price}，金额 = 单价 × 数量，全部经 {@link Money}
     * 归一化（scale=2 HALF_UP）；客户端传入的单价在 DTO 阶段被严格 JSON 拒绝，这里也不读取。
     * <p>
     * 返回 {@link Money}；写回实体/响应时用 {@link Money#value()} 保持 {@code BigDecimal}(2 位)。
     */
    private Money applyServerPricing(List<PrescriptionItem> items) {
        Map<Long, MedicineInfo> medicineMap = loadMedicineInfos(items);
        Money totalAmount = Money.zero();
        for (PrescriptionItem item : items) {
            MedicineInfo medicine = medicineMap.get(item.getMedicineId());
            if (medicine == null) {
                throw new BusinessException(409, "药品不存在，无法开方：ID=" + item.getMedicineId());
            }
            if (!medicine.active()) {
                throw new BusinessException(409, "药品已停用，无法开方：" + medicine.name());
            }
            Money unitPrice = Money.of(medicine.price());
            Money amount = unitPrice.times(item.getQuantity());
            item.setUnitPrice(unitPrice.value());
            item.setAmount(amount.value());
            totalAmount = totalAmount.plus(amount);
        }
        return totalAmount;
    }

    /** 保存处方主表并回填 PRE 业务编号（两段式：先取 ID，再写编号）。 */
    private Prescription savePrescription(Prescription prescription) {
        prescription = prescriptionRepository.save(prescription);
        prescription.setCode(CodeUtils.generateCode("PRE", prescription.getId()));
        return prescriptionRepository.save(prescription);
    }

    /** 保存明细并回填 PIT 业务编号；不产生库存变动。 */
    private void saveItems(Prescription prescription, List<PrescriptionItem> items) {
        for (PrescriptionItem item : items) {
            item.setPrescriptionId(prescription.getId());
            PrescriptionItem saved = prescriptionItemRepository.save(item);
            saved.setCode(CodeUtils.generateCode("PIT", saved.getId()));
            prescriptionItemRepository.save(saved);
        }
    }

    /**
     * 批量取药品只读视图（定价/停用校验/处方 VO 展示共用），只经 pharmacy.spi 端口。
     */
    private Map<Long, MedicineInfo> loadMedicineInfos(List<PrescriptionItem> items) {
        List<Long> medicineIds = items.stream()
                .map(PrescriptionItem::getMedicineId)
                .distinct()
                .sorted()
                .toList();
        if (medicineIds.isEmpty()) {
            return Map.of();
        }
        return medicinePriceQuery.findMedicines(medicineIds);
    }

    /**
     * 发药 — 事务操作：抢占处方状态 → 按 medicineId 升序扣库存 → 写出库日志。
     * <p>
     * 并发/重复发药时只有一个请求能把状态从 0/1 改成 2；库存扣减按药品 ID 升序执行，
     * 固定加锁顺序降低并发事务交叉死锁的概率。任一药品库存不足都会抛 409，
     * 事务回滚使状态与已扣库存一起还原。
     */
    @Transactional
    @CacheEvict(cacheNames = "medicines", allEntries = true)
    public void dispense(Long id) {
        Prescription prescription = prescriptionRepository.findById(id)
                .orElseThrow(() -> new BusinessException(404, "处方不存在"));

        // 计费未决（Open Question）：待接入「未收费不得发药」校验；E2 不实现，方案确定后在此处判断
        // 1. 条件更新抢状态（WHERE status IN (0,1)），affected=0 说明已被发药/作废
        int affected = prescriptionRepository.dispense(id);
        if (affected == 0) {
            throw new BusinessException(409, "取药失败，处方可能已取药、已作废或状态已变更");
        }

        // 2. 按 medicineId 升序扣库存；失败抛异常，由事务回滚状态与已扣库存
        List<PrescriptionItem> items = prescriptionItemRepository.findByPrescriptionId(id).stream()
                .sorted(Comparator.comparing(PrescriptionItem::getMedicineId))
                .toList();
        for (PrescriptionItem item : items) {
            if (!stockMutation.decrease(item.getMedicineId(), item.getQuantity())) {
                throw new BusinessException(409, "药品库存不足：ID=" + item.getMedicineId());
            }
        }

        // 3. 全部扣减成功后再逐条写出库日志（与状态、库存同事务，失败一起回滚）
        String prescriptionCode = prescription.getCode() == null
                ? "PRE-ID-" + id
                : prescription.getCode();
        for (PrescriptionItem item : items) {
            stockMutation.recordMovement(item.getMedicineId(), InventoryMovement.STOCK_OUT, item.getQuantity(),
                    "处方出库 - 处方号:" + prescriptionCode + " / 处方ID:" + id);
        }

        // 发药审计：与状态抢占/库存扣减/出库日志同事务，业务回滚则审计不落
        auditRecorder.record(AuditActions.PRESCRIPTION_DISPENSE, AuditActions.EntityType.PRESCRIPTION,
                String.valueOf(id), prescription.getPatientId(),
                AuditDetail.builder()
                        .put("code", prescriptionCode)
                        .put("itemCount", items.size())
                        .put("totalAmount", prescription.getTotalAmount()));

        // 清理仪表盘缓存（待取药/已完成数等统计会变化）
        statsCacheInvalidator.invalidate();
    }

    /**
     * 退药 — 已取药处方的反向操作：状态 2→4、按 medicineId 升序原子回补库存、写 type=5 退药入库流水。
     * <p>
     * 状态迁移用条件更新（{@code WHERE status = 2}）抢占：并发/重复退药只有一个成功，其余 409；
     * 库存回补用原子 {@code UPDATE stock = stock + ?}（不做查-改-写），与流水、审计同事务，
     * 任一失败整体回滚。退药流水使用独立动作 {@link InventoryMovement#RETURN}（type=5），
     * 报表可区分「采购入库」与「退药入库」。
     */
    @Transactional
    @CacheEvict(cacheNames = "medicines", allEntries = true)
    public void returnPrescription(Long id) {
        Prescription prescription = prescriptionRepository.findById(id)
                .orElseThrow(() -> new BusinessException(404, "处方不存在"));

        // 1. 条件更新抢状态（仅 2 已取药 → 4 已退药），affected=0 说明不是已取药
        int affected = prescriptionRepository.returnPrescription(id);
        if (affected == 0) {
            Integer currentStatus = prescriptionRepository.findById(id)
                    .map(Prescription::getStatus)
                    .orElse(null);
            if (currentStatus != null && currentStatus == Prescription.STATUS_RETURNED) {
                throw new BusinessException(409, "处方已退药");
            }
            throw new BusinessException(409, "只有已取药处方可以退药");
        }

        // 2. 按 medicineId 升序原子回补库存，再逐条写退药入库流水（与状态/库存同事务）
        List<PrescriptionItem> items = prescriptionItemRepository.findByPrescriptionId(id).stream()
                .sorted(Comparator.comparing(PrescriptionItem::getMedicineId))
                .toList();
        String prescriptionCode = prescription.getCode() == null
                ? "PRE-ID-" + id
                : prescription.getCode();
        for (PrescriptionItem item : items) {
            stockMutation.increase(item.getMedicineId(), item.getQuantity());
        }
        for (PrescriptionItem item : items) {
            stockMutation.recordMovement(item.getMedicineId(), InventoryMovement.RETURN, item.getQuantity(),
                    "退药入库 - 处方号:" + prescriptionCode + " / 处方ID:" + id);
        }

        // 3. 审计：状态 2 → 4，与业务同事务
        auditRecorder.record(AuditActions.PRESCRIPTION_RETURN, AuditActions.EntityType.PRESCRIPTION,
                String.valueOf(id), prescription.getPatientId(),
                AuditDetail.builder()
                        .put("code", prescriptionCode)
                        .put("itemCount", items.size())
                        .put("totalAmount", prescription.getTotalAmount())
                        .putChange("status", Prescription.STATUS_DISPENSED, Prescription.STATUS_RETURNED));

        // 清理仪表盘缓存（已取药/待取药等统计会变化）
        statsCacheInvalidator.invalidate();
    }

    /**
     * 作废处方 — 仅状态迁移（未发药，库存从未扣减，因此不回补库存）。
     */
    @Transactional
    public void cancelPrescription(Long id) {
        Prescription prescription = prescriptionRepository.findById(id)
                .orElseThrow(() -> new BusinessException(404, "处方不存在"));
        if (prescription.getStatus() == Prescription.STATUS_CANCELLED) {
            throw new BusinessException(409, "处方已作废");
        }
        if (prescription.getStatus() == Prescription.STATUS_DISPENSED) {
            throw new BusinessException(409, "已取药处方不能作废");
        }
        Integer oldStatus = prescription.getStatus();

        int affected = prescriptionRepository.cancel(id);
        if (affected == 0) {
            throw new BusinessException(409, "作废失败，处方状态已变更");
        }

        auditRecorder.record(AuditActions.PRESCRIPTION_VOID, AuditActions.EntityType.PRESCRIPTION,
                String.valueOf(id), prescription.getPatientId(),
                AuditDetail.builder()
                        .put("code", prescription.getCode())
                        .putChange("status", oldStatus, Prescription.STATUS_CANCELLED));

        // 清理仪表盘缓存
        statsCacheInvalidator.invalidate();
    }



    /**
     * 处方分页列表（带患者名、医生名）。
     * <p>排序由原生 SQL 的 create_time DESC 决定，Pageable 不再带 Sort（否则会叠加第二条 ORDER BY）。
     */
    public PageResponse<PrescriptionListVO> listPrescriptionVOs(PageQuery query, Long patientId, Boolean today) {
        PageQuery pageQuery = query == null ? PageQuery.defaults() : query;
        LocalDate todayDate = (today != null && today) ? LocalDate.now() : null;
        Page<PrescriptionListVO> page = prescriptionRepository.findPrescriptionVOList(patientId, todayDate,
                PageRequest.of(pageQuery.page(), pageQuery.size()));
        return pageQuery.toResponse(page.getContent(), page.getTotalElements());
    }

    /**
     * 查询处方详情（带明细和关联名称）
     * 优化：使用批量查询替代 N+1
     */
    public PrescriptionVO findPrescriptionVOById(Long id) {
        Prescription prescription = prescriptionRepository.findById(id)
                .orElseThrow(() -> new BusinessException("处方不存在"));

        PrescriptionVO vo = new PrescriptionVO();
        vo.setId(prescription.getId());
        vo.setCode(prescription.getCode());
        vo.setRecordId(prescription.getRecordId());
        vo.setPatientId(prescription.getPatientId());
        vo.setDoctorId(prescription.getDoctorId());
        vo.setTotalAmount(prescription.getTotalAmount());
        vo.setStatus(prescription.getStatus());
        vo.setCreateTime(prescription.getCreateTime());

        // 关联名称
        patientRepository.findById(prescription.getPatientId())
                .ifPresent(p -> vo.setPatientName(p.getName()));
        doctorRepository.findById(prescription.getDoctorId())
                .ifPresent(d -> vo.setDoctorName(d.getName()));

        // 明细列表 — 批量查询药品信息，避免 N+1
        List<PrescriptionItem> items = prescriptionItemRepository.findByPrescriptionId(id);
        Map<Long, MedicineInfo> medicineMap = loadMedicineInfos(items);

        List<PrescriptionItemVO> itemVOs = new ArrayList<>();
        for (PrescriptionItem item : items) {
            PrescriptionItemVO itemVO = new PrescriptionItemVO();
            itemVO.setId(item.getId());
            itemVO.setCode(item.getCode());
            itemVO.setPrescriptionId(item.getPrescriptionId());
            itemVO.setMedicineId(item.getMedicineId());
            itemVO.setQuantity(item.getQuantity());
            itemVO.setDosage(item.getDosage());
            itemVO.setUsageDesc(item.getUsageDesc());
            itemVO.setUnitPrice(item.getUnitPrice());
            itemVO.setAmount(item.getAmount());
            MedicineInfo med = medicineMap.get(item.getMedicineId());
            if (med != null) {
                itemVO.setMedicineName(med.name());
                itemVO.setMedicineSpec(med.spec());
                itemVO.setMedicineUnit(med.unit());
                itemVO.setMedicineCode(med.code());
            }
            itemVOs.add(itemVO);
        }
        vo.setItems(itemVOs);

        return vo;
    }

    /**
     * 按病历ID查询处方 —— 一个病历可有多张处方（历史/复诊），本接口返回**最近一张**（id 最大）。
     * 需要全量请使用按患者/医生的列表接口；不要改成列表，前端按单对象消费。
     */
    public PrescriptionVO findByRecordId(Long recordId) {
        return prescriptionRepository.findTopByRecordIdOrderByIdDesc(recordId)
                .map(p -> findPrescriptionVOById(p.getId()))
                .orElse(null);
    }


}
