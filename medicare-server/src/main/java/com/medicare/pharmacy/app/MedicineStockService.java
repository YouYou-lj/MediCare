package com.medicare.pharmacy.app;

import com.medicare.pharmacy.domain.Medicine;
import com.medicare.pharmacy.infra.MedicineRepository;
import com.medicare.pharmacy.spi.MedicineStockPort;
import com.medicare.pharmacy.spi.MedicineStockView;
import com.medicare.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 药品库存端口实现：查询复用仓储，写入复用 {@link MedicineService}。
 */
@Service
@RequiredArgsConstructor
public class MedicineStockService implements MedicineStockPort {

    private final MedicineRepository medicineRepository;
    private final MedicineService medicineService;

    @Override
    public int stockIn(Long medicineId, int quantity, String operator, String remark) {
        medicineService.stockIn(medicineId, quantity, null, null, operator, remark);
        return currentStock(medicineId);
    }

    @Override
    public List<MedicineStockView> listActive() {
        return medicineRepository.findByStatus(1).stream()
                .map(medicine -> new MedicineStockView(medicine.getId(), medicine.getName(),
                        medicine.getSpec(), medicine.getUnit(), medicine.getStock()))
                .toList();
    }

    @Override
    public int stockOut(Long medicineId, int quantity, String operator, String remark) {
        medicineService.stockOut(medicineId, quantity, null, null, operator, remark);
        return currentStock(medicineId);
    }

    @Override
    @Transactional
    public MedicineStockView createAndStockIn(String name, String unit, int quantity, String operator) {
        Medicine medicine = new Medicine();
        medicine.setName(name);
        medicine.setUnit(unit == null || unit.isBlank() ? "盒" : unit);
        medicine.setStock(0);
        medicine.setSafetyStock(10);
        medicine.setStatus(1);
        Medicine created = medicineService.create(medicine);
        medicineService.stockIn(created.getId(), quantity, null, null, operator, "AI助手新增药品入库");
        Medicine saved = medicineRepository.findById(created.getId())
                .orElseThrow(() -> new BusinessException(404, "药品不存在"));
        return new MedicineStockView(saved.getId(), saved.getName(), saved.getSpec(), saved.getUnit(), saved.getStock());
    }

    /**
     * 库存变更后的权威数量直接查数据库，不经过 @Cacheable 的 findById。
     * 批量 UPDATE 已在仓储层开启 clearAutomatically，持久化上下文里的旧实体不会遮蔽新值。
     */
    private int currentStock(Long medicineId) {
        return medicineRepository.findById(medicineId)
                .map(Medicine::getStock)
                .orElseThrow(() -> new BusinessException(404, "药品不存在"));
    }
}
