package com.medicare.pharmacy.api;

import com.medicare.annotation.RateLimit;
import org.springframework.security.access.prepost.PreAuthorize;
import com.medicare.pharmacy.domain.Medicine;
import com.medicare.platform.idempotency.IdempotencyService;
import com.medicare.platform.web.PageQuery;
import com.medicare.platform.web.PageResponse;
import com.medicare.platform.web.Result;
import com.medicare.pharmacy.app.MedicineService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.Map;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.Operation;

/**
 * 药品控制器 — 药品 CRUD + 库存管理（入库/出库/库存预警）
 * <p>
 * 入库流程：增加库存 + 记录库存日志（含批次号、有效期）
 * 出库流程：安全扣减库存（WHERE stock >= qty 防超卖） + 记录库存日志
 * <p>
 * 入库/出库支持可选 {@code Idempotency-Key}：同一 Key + 同一请求体只执行一次，重放返回首次响应；
 * 药品 id 参与请求体 hash，同一个 Key 换药品/换数量会 409，而不是重放别的药品的库存变动。
 */
@RestController
@RequestMapping("/api/medicines")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
@Tag(name = "药品库存", description = "药品库存相关接口")
public class MedicineController {

    private final MedicineService medicineService;
    private final IdempotencyService idempotencyService;

    /** 药品分页列表（支持关键词模糊搜索，无关键词时返回全部启用状态药品） */
    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN','DOCTOR','PHARMACIST')")
    @Operation(summary = "查询药品列表")
    public Result<PageResponse<Medicine>> list(
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String keyword) {
        return Result.ok(medicineService.list(PageQuery.of(page, size), keyword));
    }

    /** 库存预警 — 查询库存低于安全存量的药品（分页；TopN 语义由调用方按 size 控制） */
    @GetMapping("/low-stock")
    @PreAuthorize("hasAnyRole('ADMIN','DOCTOR','PHARMACIST')")
    @Operation(summary = "查询库存预警药品")
    public Result<PageResponse<Medicine>> lowStock(
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {
        return Result.ok(medicineService.lowStock(PageQuery.of(page, size)));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN','DOCTOR','PHARMACIST')")
    @Operation(summary = "根据ID查询药品详情")
    public Result<Medicine> detail(@PathVariable Long id) {
        return Result.ok(medicineService.findById(id));
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('ADMIN','PHARMACIST')")
    @Operation(summary = "新增药品")
    public Result<Medicine> create(@Valid @RequestBody MedicineRequest request) {
        return Result.ok(medicineService.create(toEntity(request)));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN','PHARMACIST')")
    @Operation(summary = "更新药品")
    public Result<Medicine> update(@PathVariable Long id, @Valid @RequestBody MedicineRequest request) {
        return Result.ok(medicineService.update(id, toEntity(request)));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "删除药品")
    public Result<Void> delete(@PathVariable Long id) {
        medicineService.delete(id);
        return Result.ok();
    }

    /**
     * 入库 — 增加库存 + 记录日志（含批次号、有效期）。
     * <p>可选 {@code Idempotency-Key}：同 Key 同请求体重放首次结果（{@code Idempotent-Replay: true}），
     * 同 Key 不同请求体/正在处理 → 409；不带 Key 与旧客户端行为一致。
     */
    @PostMapping("/{id}/stock-in")
    @PreAuthorize("hasAnyRole('ADMIN','PHARMACIST')")
    @RateLimit(limit = 30, window = 60, type = RateLimit.Type.USER, message = "入库操作过于频繁，请稍后再试")
    @Operation(summary = "药品入库（可选 Idempotency-Key 幂等）")
    public ResponseEntity<?> stockIn(
            @PathVariable Long id,
            @Valid @RequestBody StockRequest request,
            @Parameter(description = "可选幂等键：8-64 位字母/数字/_/-；同一 key + 同一请求体重放首次结果",
                    in = ParameterIn.HEADER)
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            medicineService.stockIn(id, request.getQuantity(), request.getBatchNo(),
                    expiryText(request), request.getOperator(), request.getRemark());
            return ResponseEntity.ok(Result.ok());
        }
        return idempotencyService.execute(IdempotencyService.ENDPOINT_MEDICINE_STOCK_IN, idempotencyKey,
                stockPayload(id, request), () -> {
                    medicineService.stockIn(id, request.getQuantity(), request.getBatchNo(),
                            expiryText(request), request.getOperator(), request.getRemark());
                    return Result.ok();
                });
    }

    /**
     * 出库 — 安全扣减库存（防超卖）+ 记录日志。
     * <p>幂等语义同入库；出入库使用不同幂等域，同一个 Key 可以分别用于一次入库和一次出库。
     */
    @PostMapping("/{id}/stock-out")
    @PreAuthorize("hasAnyRole('ADMIN','PHARMACIST')")
    @RateLimit(limit = 30, window = 60, type = RateLimit.Type.USER, message = "出库操作过于频繁，请稍后再试")
    @Operation(summary = "药品出库（可选 Idempotency-Key 幂等）")
    public ResponseEntity<?> stockOut(
            @PathVariable Long id,
            @Valid @RequestBody StockRequest request,
            @Parameter(description = "可选幂等键：8-64 位字母/数字/_/-；同一 key + 同一请求体重放首次结果",
                    in = ParameterIn.HEADER)
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            medicineService.stockOut(id, request.getQuantity(), request.getBatchNo(),
                    expiryText(request), request.getOperator(), request.getRemark());
            return ResponseEntity.ok(Result.ok());
        }
        return idempotencyService.execute(IdempotencyService.ENDPOINT_MEDICINE_STOCK_OUT, idempotencyKey,
                stockPayload(id, request), () -> {
                    medicineService.stockOut(id, request.getQuantity(), request.getBatchNo(),
                            expiryText(request), request.getOperator(), request.getRemark());
                    return Result.ok();
                });
    }

    /**
     * 入库/出库参与 hash 的字段。
     * <p>药品 id 来自路径、不在 endpoint 常量里，必须显式放进 hash：否则同一 Key 换药品会被误判为
     * 「同一请求」而重放；可空字段（批次号/有效期等）原样保留，保证同一请求稳定得到同一 SHA-256。
     */
    private static Map<String, Object> stockPayload(Long medicineId, StockRequest request) {
        Map<String, Object> payload = new LinkedHashMap<>(8);
        payload.put("medicineId", medicineId);
        payload.put("quantity", request.getQuantity());
        payload.put("batchNo", request.getBatchNo());
        payload.put("expiryDate", request.getExpiryDate());
        payload.put("operator", request.getOperator());
        payload.put("remark", request.getRemark());
        return payload;
    }

    private static String expiryText(StockRequest request) {
        return request.getExpiryDate() == null ? null : request.getExpiryDate().toString();
    }

    /**
     * 请求 DTO → 实体：只映射 DTO 字段；id/code/createTime 保持服务端默认。
     * <p>
     * stock/safetyStock/price/status 未传时保留实体默认值（0 / 10 / 0 / 1），
     * 与改造前「请求体缺字段时 Jackson 不覆盖字段默认值」的行为一致。
     */
    private static Medicine toEntity(MedicineRequest request) {
        Medicine medicine = new Medicine();
        medicine.setName(request.getName());
        medicine.setSpec(request.getSpec());
        medicine.setUnit(request.getUnit());
        if (request.getStock() != null) {
            medicine.setStock(request.getStock());
        }
        if (request.getSafetyStock() != null) {
            medicine.setSafetyStock(request.getSafetyStock());
        }
        medicine.setExpiryDate(request.getExpiryDate());
        medicine.setBatchNo(request.getBatchNo());
        medicine.setPinyinCode(request.getPinyinCode());
        if (request.getPrice() != null) {
            medicine.setPrice(request.getPrice());
        }
        medicine.setManufacturer(request.getManufacturer());
        if (request.getStatus() != null) {
            medicine.setStatus(request.getStatus());
        }
        return medicine;
    }
}
