package com.medicare.pharmacy.app;

import com.medicare.pharmacy.domain.InventoryLog;
import com.medicare.pharmacy.infra.InventoryLogRepository;
import com.medicare.pharmacy.infra.MedicineRepository;
import com.medicare.pharmacy.spi.InventoryMovement;
import com.medicare.pharmacy.spi.StockMutation;
import com.medicare.util.CodeUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * {@link StockMutation} 端口实现：库存扣减/回补/流水。
 * <p>
 * 扣减走数据库条件更新（{@code WHERE stock >= qty}），调用方拿到 false 必须回滚并 409；
 * 流水编码由 {@link InventoryMovement#code()} 决定（1/2/5），与 inventory_log.type 对齐。
 */
@Service
@RequiredArgsConstructor
public class StockMutationService implements StockMutation {

    private final MedicineRepository medicineRepository;
    private final InventoryLogRepository inventoryLogRepository;

    @Override
    public boolean decrease(Long medicineId, int quantity) {
        return medicineRepository.safeDecrementStock(medicineId, quantity) > 0;
    }

    @Override
    public void increase(Long medicineId, int quantity) {
        medicineRepository.increaseStock(medicineId, quantity);
    }

    @Override
    public void recordMovement(Long medicineId, InventoryMovement type, int quantity, String remark) {
        InventoryLog log = new InventoryLog();
        log.setMedicineId(medicineId);
        log.setType(type.code());
        log.setQuantity(quantity);
        log.setOperator("system");
        log.setRemark(remark);
        log = inventoryLogRepository.save(log);
        log.setCode(CodeUtils.generateCode("INV", log.getId()));
        inventoryLogRepository.save(log);
    }
}
