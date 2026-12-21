package com.medicare.pharmacy.app;

import com.medicare.pharmacy.infra.MedicineRepository;
import com.medicare.pharmacy.spi.InventoryInsight;
import com.medicare.pharmacy.spi.LowStockItem;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.util.List;

/** {@link InventoryInsight} 端口实现：低库存统计/排行（只读）。 */
@Service
@RequiredArgsConstructor
public class InventoryInsightService implements InventoryInsight {

    private final MedicineRepository medicineRepository;

    @Override
    public int lowStockCount() {
        // 只取 COUNT，避免为了一个数字把整张预警列表查回来
        return (int) medicineRepository.countLowStockMedicines();
    }

    @Override
    public List<LowStockItem> lowStockTopN(int n) {
        if (n <= 0) {
            return List.of();
        }
        return medicineRepository.findLowStockTopN(PageRequest.of(0, n)).stream()
                .map(medicine -> new LowStockItem(
                        medicine.getId(),
                        medicine.getName(),
                        medicine.getStock(),
                        medicine.getSafetyStock()))
                .toList();
    }
}
