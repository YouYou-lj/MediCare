package com.medicare.pharmacy.app;

import com.medicare.common.RedisLock;
import com.medicare.pharmacy.domain.InventoryLog;
import com.medicare.pharmacy.domain.Medicine;
import com.medicare.exception.BusinessException;
import com.medicare.platform.audit.AuditActions;
import com.medicare.platform.audit.AuditDetail;
import com.medicare.platform.audit.AuditRecorder;
import com.medicare.pharmacy.infra.InventoryLogRepository;
import com.medicare.pharmacy.infra.MedicineRepository;
import com.medicare.platform.web.PageQuery;
import com.medicare.platform.web.PageResponse;
import com.medicare.reporting.spi.StatsCacheInvalidator;
import com.medicare.util.CodeUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.CacheConfig;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 药品服务 — 药品 CRUD + 库存出入库。
 * <p>
 * 查询结果使用 Redis 缓存，库存变更通过分布式锁 + 数据库乐观锁双重保护，
 * 保证多实例并发下库存不会扣成负数。
 */
@Slf4j
@Service
@RequiredArgsConstructor
@CacheConfig(cacheNames = "medicines")
public class MedicineService {

    private static final String LOCK_PREFIX = "lock:medicine:";
    private static final java.time.Duration LOCK_EXPIRE = java.time.Duration.ofSeconds(10);
    private static final long LOCK_WAIT_MS = 3000;
    private static final long LOCK_RETRY_MS = 100;

    private final MedicineRepository medicineRepository;
    private final InventoryLogRepository inventoryLogRepository;
    private final RedisLock redisLock;
    private final StatsCacheInvalidator statsCacheInvalidator;
    private final AuditRecorder auditRecorder;

    /**
     * 药品分页列表：keyword 为空/空白 → 全部启用药品；否则按名称/拼音码模糊匹配。
     * <p>
     * 分页结果不进 Redis 缓存：缓存键要带 page/size/keyword 三个维度，键基数大而收益低，
     * 且任何入库/出库都要 allEntries 失效；详情（{@link #findById}）仍缓存。
     * 无关键词时旧接口没有显式排序，分页后固定 id 升序，保证翻页不重复/漏行。
     */
    public PageResponse<Medicine> list(PageQuery query, String keyword) {
        PageQuery pageQuery = query == null ? PageQuery.defaults() : query;
        PageRequest pageRequest = PageRequest.of(pageQuery.page(), pageQuery.size(),
                Sort.by(Sort.Direction.ASC, "id"));
        Page<Medicine> page = (keyword == null || keyword.isBlank())
                ? medicineRepository.findByStatus(1, pageRequest)
                : medicineRepository.searchByKeyword(keyword.trim(), pageRequest);
        return pageQuery.toResponse(page.getContent(), page.getTotalElements());
    }

    /** 低库存预警分页（stock <= safetyStock 且启用）；排序按 id 升序保证翻页稳定 */
    public PageResponse<Medicine> lowStock(PageQuery query) {
        PageQuery pageQuery = query == null ? PageQuery.defaults() : query;
        Page<Medicine> page = medicineRepository.findLowStockMedicines(
                PageRequest.of(pageQuery.page(), pageQuery.size(), Sort.by(Sort.Direction.ASC, "id")));
        return pageQuery.toResponse(page.getContent(), page.getTotalElements());
    }

    @Cacheable(key = "#id", unless = "#result == null")
    public Medicine findById(Long id) {
        return medicineRepository.findById(id)
                .orElseThrow(() -> new BusinessException("药品不存在"));
    }

    @CacheEvict(allEntries = true)
    @Transactional
    public Medicine create(Medicine medicine) {
        if (medicineRepository.existsByNameAndSpec(medicine.getName(), medicine.getSpec())) {
            throw new BusinessException(409, "该药品规格已存在");
        }
        medicine = medicineRepository.save(medicine);
        medicine.setCode(CodeUtils.generateCode("MED", medicine.getId()));
        Medicine saved = medicineRepository.save(medicine);

        auditRecorder.record(AuditActions.MEDICINE_CREATE, AuditActions.EntityType.MEDICINE,
                String.valueOf(saved.getId()), null,
                AuditDetail.builder()
                        .put("code", saved.getCode())
                        .put("name", saved.getName())
                        .put("spec", saved.getSpec())
                        .put("unit", saved.getUnit())
                        .put("stock", saved.getStock())
                        .put("safetyStock", saved.getSafetyStock())
                        .put("price", saved.getPrice())
                        .put("status", saved.getStatus()));
        return saved;
    }

    @CacheEvict(allEntries = true)
    @Transactional
    public Medicine update(Long id, Medicine medicine) {
        // 写操作必须从数据库读取最新实体：findById 命中缓存时可能拿到库存等字段已过期的副本，
        // 若把它 save 回去会把旧的库存/最近入库时间写回数据库。
        Medicine existing = medicineRepository.findById(id)
                .orElseThrow(() -> new BusinessException("药品不存在"));
        String newName = medicine.getName() != null ? medicine.getName() : existing.getName();
        String newSpec = medicine.getSpec() != null ? medicine.getSpec() : existing.getSpec();
        if (medicineRepository.existsByNameAndSpecAndIdNot(newName, newSpec, id)) {
            throw new BusinessException(409, "该药品规格已存在");
        }
        String oldName = existing.getName();
        String oldSpec = existing.getSpec();
        String oldUnit = existing.getUnit();
        Integer oldSafetyStock = existing.getSafetyStock();
        String oldPinyinCode = existing.getPinyinCode();
        java.math.BigDecimal oldPrice = existing.getPrice();
        String oldManufacturer = existing.getManufacturer();
        Integer oldStatus = existing.getStatus();
        // 非 null 才覆盖：PUT 省略的可选字段保持原值，避免被实体默认值（0/10/1）静默重置。
        existing.setName(newName);
        existing.setSpec(newSpec);
        if (medicine.getUnit() != null) existing.setUnit(medicine.getUnit());
        if (medicine.getSafetyStock() != null) existing.setSafetyStock(medicine.getSafetyStock());
        if (medicine.getPinyinCode() != null) existing.setPinyinCode(medicine.getPinyinCode());
        if (medicine.getPrice() != null) existing.setPrice(medicine.getPrice());
        if (medicine.getManufacturer() != null) existing.setManufacturer(medicine.getManufacturer());
        if (medicine.getStatus() != null) existing.setStatus(medicine.getStatus());
        Medicine saved = medicineRepository.save(existing);

        auditRecorder.record(AuditActions.MEDICINE_UPDATE, AuditActions.EntityType.MEDICINE,
                String.valueOf(id), null,
                AuditDetail.builder()
                        .putChange("name", oldName, saved.getName())
                        .putChange("spec", oldSpec, saved.getSpec())
                        .putChange("unit", oldUnit, saved.getUnit())
                        .putChange("safetyStock", oldSafetyStock, saved.getSafetyStock())
                        .putChange("pinyinCode", oldPinyinCode, saved.getPinyinCode())
                        .putChange("price", oldPrice, saved.getPrice())
                        .putChange("manufacturer", oldManufacturer, saved.getManufacturer())
                        .putChange("status", oldStatus, saved.getStatus()));
        return saved;
    }

    @CacheEvict(allEntries = true)
    @Transactional
    public void delete(Long id) {
        Medicine existing = medicineRepository.findById(id)
                .orElseThrow(() -> new BusinessException("药品不存在"));
        medicineRepository.delete(existing);

        auditRecorder.record(AuditActions.MEDICINE_DELETE, AuditActions.EntityType.MEDICINE,
                String.valueOf(id), null,
                AuditDetail.builder()
                        .put("code", existing.getCode())
                        .put("name", existing.getName())
                        .put("spec", existing.getSpec()));
    }

    /**
     * 入库 — 事务操作：增加库存 + 记录日志。
     * 对同一药品加分布式锁，避免并发导致库存不一致。
     */
    @CacheEvict(allEntries = true)
    @Transactional
    public void stockIn(Long medicineId, int quantity, String batchNo, String expiryDate, String operator, String remark) {
        // 单条原子 UPDATE：与出库/退药回补共用数据库行锁，不再做「读-改-写」，并发入库不会丢失更新。
        int affected = medicineRepository.stockIn(medicineId, quantity, java.time.LocalDateTime.now());
        if (affected == 0) {
            throw new BusinessException(404, "药品不存在");
        }
        Medicine medicine = medicineRepository.findById(medicineId)
                .orElseThrow(() -> new BusinessException(404, "药品不存在"));

        InventoryLog log = buildInventoryLog(medicineId, InventoryLog.TYPE_STOCK_IN, quantity,
                batchNo, expiryDate, operator, remark);
        inventoryLogRepository.save(log);

        auditRecorder.record(AuditActions.MEDICINE_STOCK_IN, AuditActions.EntityType.MEDICINE,
                String.valueOf(medicineId), null,
                AuditDetail.builder()
                        .put("name", medicine.getName())
                        .put("quantity", quantity)
                        .put("stockAfter", medicine.getStock())
                        .put("batchNo", batchNo));

        // 清理仪表盘缓存
        statsCacheInvalidator.invalidate();
    }

    /**
     * 出库 — 事务操作：安全扣减库存 + 记录日志。
     * 对同一药品加分布式锁，再使用数据库乐观锁（WHERE stock >= qty）扣减。
     */
    @CacheEvict(allEntries = true)
    @Transactional
    public void stockOut(Long medicineId, int quantity, String batchNo, String expiryDate, String operator, String remark) {
        String lockKey = LOCK_PREFIX + medicineId;
        try (RedisLock.LockContext ignored = acquireLock(lockKey)) {
            int affected = medicineRepository.safeDecrementStock(medicineId, quantity);
            if (affected == 0) {
                throw new BusinessException(409, "库存不足");
            }

            InventoryLog log = buildInventoryLog(medicineId, InventoryLog.TYPE_STOCK_OUT, quantity,
                    batchNo, expiryDate, operator, remark);
            inventoryLogRepository.save(log);

            auditRecorder.record(AuditActions.MEDICINE_STOCK_OUT, AuditActions.EntityType.MEDICINE,
                    String.valueOf(medicineId), null,
                    AuditDetail.builder()
                            .put("quantity", quantity)
                            .put("batchNo", batchNo));

            // 清理仪表盘缓存
            statsCacheInvalidator.invalidate();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BusinessException("系统繁忙，请稍后重试");
        }
    }

    private InventoryLog buildInventoryLog(Long medicineId, Integer type, Integer quantity,
                                           String batchNo, String expiryDate, String operator, String remark) {
        InventoryLog log = new InventoryLog();
        log.setMedicineId(medicineId);
        log.setType(type);
        log.setQuantity(quantity);
        log.setBatchNo(batchNo);
        if (expiryDate != null && !expiryDate.isBlank()) {
            try {
                log.setExpiryDate(LocalDate.parse(expiryDate.trim()));
            } catch (java.time.format.DateTimeParseException e) {
                throw new BusinessException(400, "有效期格式不正确，应为 yyyy-MM-dd");
            }
        }
        log.setOperator(operator);
        log.setRemark(remark);
        log = inventoryLogRepository.save(log);
        log.setCode(CodeUtils.generateCode("INV", log.getId()));
        return inventoryLogRepository.save(log);
    }

    private RedisLock.LockContext acquireLock(String lockKey) throws InterruptedException {
        RedisLock.LockContext context = redisLock.tryLock(lockKey, LOCK_EXPIRE,
                java.time.Duration.ofMillis(LOCK_WAIT_MS), java.time.Duration.ofMillis(LOCK_RETRY_MS));
        if (context == null) {
            throw new BusinessException("操作过于频繁，请稍后重试");
        }
        return context;
    }
}
