package com.medicare.pharmacy.app;

import com.medicare.pharmacy.domain.InventoryLog;
import com.medicare.pharmacy.domain.Medicine;
import com.medicare.pharmacy.infra.InventoryLogRepository;
import com.medicare.pharmacy.infra.MedicineRepository;
import com.medicare.pharmacy.spi.InventoryLogQuery;
import com.medicare.pharmacy.spi.InventoryLogView;
import com.medicare.platform.web.PageQuery;
import com.medicare.platform.web.PageResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.stream.Collectors;

/**
 * {@link InventoryLogQuery} 端口实现：库存流水只读查询。
 * <p>
 * 用实体查询 + 批量补药品名（而不是 native 查询直接投影 record）：
 * Spring Data 对 native query 的 class-based 投影不做自动转换，record 会抛 ConverterNotFound。
 * 输出字段与顺序与原 {@code InventoryLogVO} 完全一致。
 */
@Service
@RequiredArgsConstructor
public class InventoryLogQueryService implements InventoryLogQuery {

    private final InventoryLogRepository inventoryLogRepository;
    private final MedicineRepository medicineRepository;

    @Override
    public PageResponse<InventoryLogView> list(Long medicineId, PageQuery query) {
        PageQuery pageQuery = query == null ? PageQuery.defaults() : query;
        // 排序由派生查询方法名里的 OrderByLogTimeDescIdDesc 决定，Pageable 不带 Sort
        PageRequest pageRequest = PageRequest.of(pageQuery.page(), pageQuery.size());
        Page<InventoryLog> page = medicineId == null
                ? inventoryLogRepository.findAllByOrderByLogTimeDescIdDesc(pageRequest)
                : inventoryLogRepository.findByMedicineIdOrderByLogTimeDescIdDesc(medicineId, pageRequest);

        // 只给当前页补药品名（批量 IN 查询），不是全量回表
        Map<Long, String> medicineNames = page.getContent().isEmpty()
                ? Map.of()
                : medicineRepository.findAllById(
                        page.getContent().stream().map(InventoryLog::getMedicineId).distinct().toList())
                .stream()
                .collect(Collectors.toMap(Medicine::getId, Medicine::getName));

        return pageQuery.toResponse(page.getContent().stream()
                .map(log -> new InventoryLogView(
                        log.getId(),
                        log.getCode(),
                        log.getMedicineId(),
                        log.getType(),
                        log.getQuantity(),
                        log.getBatchNo(),
                        log.getExpiryDate(),
                        log.getOperator(),
                        log.getRemark(),
                        log.getLogTime(),
                        medicineNames.get(log.getMedicineId())))
                .toList(), page.getTotalElements());
    }
}
