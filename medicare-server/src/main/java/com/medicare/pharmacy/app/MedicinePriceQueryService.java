package com.medicare.pharmacy.app;

import com.medicare.pharmacy.domain.Medicine;
import com.medicare.pharmacy.infra.MedicineRepository;
import com.medicare.pharmacy.spi.MedicineInfo;
import com.medicare.pharmacy.spi.MedicinePriceQuery;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * {@link MedicinePriceQuery} 端口实现：药品价格/存在性/只读视图。
 * <p>
 * 价格缺失按 0 处理（与原 {@code PrescriptionService.priceOf} 一致）；
 * 是否存在/是否启用由调用方按 {@link MedicineInfo#active()} 判定，文案由调用方维持原样。
 */
@Service
@RequiredArgsConstructor
public class MedicinePriceQueryService implements MedicinePriceQuery {

    private final MedicineRepository medicineRepository;

    @Override
    public Optional<BigDecimal> findPrice(Long medicineId) {
        return findMedicine(medicineId).map(MedicineInfo::price);
    }

    @Override
    public Map<Long, BigDecimal> findPrices(Collection<Long> medicineIds) {
        return findMedicines(medicineIds).entrySet().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, entry -> entry.getValue().price()));
    }

    @Override
    public boolean exists(Long medicineId) {
        return medicineId != null && medicineRepository.existsById(medicineId);
    }

    @Override
    public Optional<MedicineInfo> findMedicine(Long medicineId) {
        if (medicineId == null) {
            return Optional.empty();
        }
        return medicineRepository.findById(medicineId).map(MedicinePriceQueryService::toInfo);
    }

    @Override
    public Map<Long, MedicineInfo> findMedicines(Collection<Long> medicineIds) {
        if (medicineIds == null || medicineIds.isEmpty()) {
            return Map.of();
        }
        return medicineRepository.findAllById(medicineIds).stream()
                .collect(Collectors.toMap(Medicine::getId, MedicinePriceQueryService::toInfo));
    }

    private static MedicineInfo toInfo(Medicine medicine) {
        BigDecimal price = medicine.getPrice() == null ? BigDecimal.ZERO : medicine.getPrice();
        return new MedicineInfo(
                medicine.getId(),
                medicine.getName(),
                medicine.getSpec(),
                medicine.getUnit(),
                medicine.getCode(),
                price,
                medicine.getStatus() != null && medicine.getStatus() == 1);
    }
}
