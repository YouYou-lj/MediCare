package com.medicare.pharmacy.app;

import com.medicare.exception.BusinessException;
import com.medicare.pharmacy.domain.InventoryLog;
import com.medicare.pharmacy.domain.Medicine;
import com.medicare.pharmacy.infra.InventoryLogRepository;
import com.medicare.pharmacy.infra.MedicineRepository;
import com.medicare.pharmacy.spi.InventoryLogView;
import com.medicare.pharmacy.spi.MedicineDraft;
import com.medicare.pharmacy.spi.MedicineOperationPort;
import com.medicare.pharmacy.spi.MedicinePatch;
import com.medicare.pharmacy.spi.MedicineView;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.List;

/**
 * {@link MedicineOperationPort} 实现：AI 受控操作使用的药品档案读写。
 *
 * <p>档案写入复用 {@link MedicineService}（缓存失效、审计、唯一约束与页面操作一致）；
 * 库存数量不在这里修改，入库/出库仍走 {@link MedicineStockService}。
 */
@Service
@RequiredArgsConstructor
public class MedicineOperationService implements MedicineOperationPort {

    private static final int MAX_LIMIT = 50;

    private final MedicineRepository medicineRepository;
    private final InventoryLogRepository inventoryLogRepository;
    private final MedicineService medicineService;
    private final MedicineStockService medicineStockService;

    @Override
    public List<MedicineView> search(String keyword, int limit) {
        int size = clamp(limit);
        String trimmed = keyword == null ? "" : keyword.trim();
        List<Medicine> medicines = trimmed.isEmpty()
                ? medicineRepository.findByStatus(1).stream().limit(size).toList()
                : medicineRepository.searchByKeyword(trimmed, PageRequest.of(0, size)).getContent();
        return medicines.stream().map(MedicineOperationService::toView).toList();
    }

    @Override
    public List<MedicineView> listActive() {
        return medicineRepository.findByStatus(1).stream().map(MedicineOperationService::toView).toList();
    }

    @Override
    public MedicineView findById(Long id) {
        if (id == null) {
            return null;
        }
        return medicineRepository.findById(id).map(MedicineOperationService::toView).orElse(null);
    }

    @Override
    public MedicineView create(MedicineDraft draft) {
        if (draft == null || draft.name() == null || draft.name().isBlank()) {
            throw new BusinessException(422, "药品名称不能为空");
        }
        Medicine medicine = new Medicine();
        medicine.setName(draft.name().trim());
        medicine.setSpec(blankToNull(draft.spec()));
        medicine.setUnit(blankToNull(draft.unit()) == null ? "盒" : draft.unit().trim());
        medicine.setSafetyStock(draft.safetyStock() == null ? 10 : Math.max(draft.safetyStock(), 0));
        medicine.setPrice(draft.price() == null ? BigDecimal.ZERO : draft.price());
        medicine.setPinyinCode(blankToNull(draft.pinyinCode()));
        medicine.setManufacturer(blankToNull(draft.manufacturer()));
        medicine.setStatus(1);
        Medicine saved = medicineService.create(medicine);
        return toView(saved);
    }

    @Override
    @org.springframework.transaction.annotation.Transactional
    public MedicineView createAndStockIn(MedicineDraft draft, int quantity, String operator, String remark) {
        MedicineView created = create(draft);
        medicineStockService.stockIn(created.id(), quantity, operator, remark);
        return findById(created.id());
    }

    @Override
    public MedicineView update(Long id, MedicinePatch patch) {
        Medicine existing = medicineRepository.findById(id)
                .orElseThrow(() -> new BusinessException(404, "药品不存在"));
        if (patch == null) {
            throw new BusinessException(400, "没有需要修改的字段");
        }
        Medicine merged = new Medicine();
        merged.setName(patch.name() == null || patch.name().isBlank() ? existing.getName() : patch.name().trim());
        merged.setSpec(patch.spec() == null ? existing.getSpec() : blankToNull(patch.spec()));
        merged.setUnit(patch.unit() == null || patch.unit().isBlank() ? existing.getUnit() : patch.unit().trim());
        merged.setSafetyStock(patch.safetyStock() == null ? existing.getSafetyStock() : Math.max(patch.safetyStock(), 0));
        merged.setPrice(patch.price() == null ? existing.getPrice() : patch.price());
        merged.setPinyinCode(patch.pinyinCode() == null ? existing.getPinyinCode() : blankToNull(patch.pinyinCode()));
        merged.setManufacturer(patch.manufacturer() == null ? existing.getManufacturer() : blankToNull(patch.manufacturer()));
        merged.setStatus(patch.status() == null ? existing.getStatus() : patch.status());
        Medicine saved = medicineService.update(id, merged);
        return toView(saved);
    }

    @Override
    public void delete(Long id) {
        medicineService.delete(id);
    }

    @Override
    public List<InventoryLogView> recentLogs(Long medicineId, int limit) {
        int size = clamp(limit);
        List<InventoryLog> logs = medicineId == null
                ? inventoryLogRepository.findAllByOrderByLogTimeDescIdDesc(PageRequest.of(0, size)).getContent()
                : inventoryLogRepository.findByMedicineIdOrderByLogTimeDescIdDesc(medicineId, PageRequest.of(0, size))
                        .getContent();
        java.util.Map<Long, String> names = medicineId == null
                ? medicineRepository.findAllById(logs.stream().map(InventoryLog::getMedicineId).distinct().toList())
                        .stream().collect(java.util.stream.Collectors.toMap(Medicine::getId, Medicine::getName))
                : java.util.Map.of(medicineId, medicineRepository.findById(medicineId)
                        .map(Medicine::getName).orElse(""));
        return logs.stream()
                .map(log -> new InventoryLogView(log.getId(), log.getCode(), log.getMedicineId(), log.getType(),
                        log.getQuantity(), log.getBatchNo(), log.getExpiryDate(), log.getOperator(),
                        log.getRemark(), log.getLogTime(), names.get(log.getMedicineId())))
                .toList();
    }

    private static int clamp(int limit) {
        if (limit <= 0) {
            return 10;
        }
        return Math.min(limit, MAX_LIMIT);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    static MedicineView toView(Medicine medicine) {
        return new MedicineView(
                medicine.getId(),
                medicine.getCode(),
                medicine.getName(),
                medicine.getSpec(),
                medicine.getUnit(),
                medicine.getStock(),
                medicine.getSafetyStock(),
                medicine.getPrice(),
                medicine.getManufacturer(),
                medicine.getPinyinCode(),
                medicine.getExpiryDate(),
                medicine.getBatchNo(),
                medicine.getStatus(),
                medicine.getCreateTime(),
                medicine.getLastStockInTime());
    }
}
