package com.medicare.clinical.api;

import com.medicare.annotation.RateLimit;
import org.springframework.security.access.prepost.PreAuthorize;
import com.medicare.clinical.api.PrescriptionCreateRequest;
import com.medicare.clinical.api.PrescriptionListVO;
import com.medicare.clinical.api.PrescriptionVO;
import com.medicare.pharmacy.spi.InventoryLogQuery;
import com.medicare.pharmacy.spi.InventoryLogView;
import com.medicare.platform.idempotency.IdempotencyService;
import com.medicare.platform.web.PageQuery;
import com.medicare.platform.web.PageResponse;
import com.medicare.platform.web.Result;
import com.medicare.clinical.domain.Prescription;
import com.medicare.clinical.domain.PrescriptionItem;
import com.medicare.clinical.app.PrescriptionService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.Operation;

/**
 * 处方控制器 — 开处方 / 取药 / 作废处方 / 库存日志
 * <p>
 * 业务流程：医生开处方(POST) → 药房取药(PUT /{id}/dispense) 或 作废处方(PUT /{id}/cancel)
 * <p>
 * 处方状态码：0=待缴费  1=已缴费/待取药  2=已取药  3=已作废  4=已退药
 * <p>
 * 定价与库存的权威都在服务端：
 * <ul>
 *   <li>开方只保存处方与明细，单价/金额由服务端按 medicine.price 计算，客户端不参与定价；</li>
 *   <li>发药时先条件更新抢占状态，再按药品 ID 升序原子扣减库存并写出库日志；</li>
 *   <li>作废只做状态迁移，不回补库存（此时库存尚未扣减）。</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/prescriptions")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
@Tag(name = "处方管理", description = "处方管理相关接口")
public class PrescriptionController {

    private final PrescriptionService prescriptionService;
    private final InventoryLogQuery inventoryLogQuery;
    private final IdempotencyService idempotencyService;

    /** 处方分页列表（可按患者ID、是否今天筛选） */
    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN','DOCTOR','PHARMACIST')")
    @Operation(summary = "查询处方列表")
    public Result<PageResponse<PrescriptionListVO>> list(
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size,
            @RequestParam(required = false) Long patientId,
            @RequestParam(required = false) Boolean today) {
        return Result.ok(prescriptionService.listPrescriptionVOs(PageQuery.of(page, size), patientId, today));
    }

    /** 处方详情 — 含明细项和关联的药品名称/规格/单位 */
    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN','DOCTOR','PHARMACIST')")
    @Operation(summary = "根据ID查询处方详情")
    public Result<PrescriptionVO> detail(@PathVariable Long id) {
        return Result.ok(prescriptionService.findPrescriptionVOById(id));
    }

    /** 按病历ID查询处方（医生工作站：写完病历后查看对应处方） */
    @GetMapping("/by-record/{recordId}")
    @PreAuthorize("hasAnyRole('ADMIN','DOCTOR','PHARMACIST')")
    @Operation(summary = "按病历ID查询处方")
    public Result<PrescriptionVO> byRecord(@PathVariable Long recordId) {
        return Result.ok(prescriptionService.findByRecordId(recordId));
    }

    /**
     * 开立处方 — 服务端定价：保存处方主表与明细项（不扣库存、不写库存日志）。
     * 请求体使用 PrescriptionCreateRequest DTO 做参数校验，替代不安全的 Map；
     * 单价/金额以服务端读取的 medicine.price 为准，请求体不再接受 unitPrice。
     * <p>
     * <b>幂等：</b>可选的 {@code Idempotency-Key} 请求头开启真正幂等（V6 {@code idempotency_key} 唯一键）：
     * 同一 Key + 同一请求体只执行一次，重放返回首次响应并带 {@code Idempotent-Replay: true}；
     * 同一 Key 换请求体 → 409；首次请求仍在处理 → 409；不带 Key 时与旧客户端行为一致。
     * 请求体 hash 走 JSON 语义规范化（对象键排序、数字去尾零，与挂号同一套 RequestHasher），
     * 客户端字段顺序/空白差异不会被误判成不同请求。
     * <p>
     * 为什么不用「同一用户 N 秒内相同请求」的 Redis 窗口锁：它挡不住网络重试/超时重发，
     * 也会在并发正常提交时误伤；数据库唯一键（user,endpoint,key）跨实例、跨时间窗口都成立。
     */
    @PostMapping
    @PreAuthorize("hasAnyRole('ADMIN','DOCTOR')")
    @RateLimit(limit = 30, window = 60, type = RateLimit.Type.USER, message = "开处方操作过于频繁，请稍后再试")
    @Operation(summary = "开立处方（可选 Idempotency-Key 幂等）")
    public ResponseEntity<?> create(
            @Valid @RequestBody PrescriptionCreateRequest request,
            @Parameter(description = "可选幂等键：8-64 位字母/数字/_/-；同一 key + 同一请求体重放首次结果",
                    in = ParameterIn.HEADER)
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        PrescriptionCreateRequest.PrescriptionInfo info = request.getPrescription();
        Prescription prescription = new Prescription();
        prescription.setRecordId(info.getRecordId());
        prescription.setPatientId(info.getPatientId());
        prescription.setDoctorId(info.getDoctorId());

        List<PrescriptionItem> items = request.getItems().stream().map(itemInfo -> {
            PrescriptionItem item = new PrescriptionItem();
            item.setMedicineId(itemInfo.getMedicineId());
            item.setQuantity(itemInfo.getQuantity());
            item.setDosage(itemInfo.getDosage());
            item.setUsageDesc(itemInfo.getUsageDesc());
            return item;
        }).toList();

        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            return ResponseEntity.ok(Result.ok(prescriptionService.createPrescription(prescription, items)));
        }
        return idempotencyService.execute(IdempotencyService.ENDPOINT_PRESCRIPTION_CREATE, idempotencyKey,
                request, () -> Result.ok(prescriptionService.createPrescription(prescription, items)));
    }

    /**
     * 取药 — 药房确认发药：事务内抢占状态 → 按药品 ID 升序扣减库存 → 写出库日志。
     * 任一药品库存不足时整体回滚（状态与已扣库存一起回滚），返回 409。
     */
    @PutMapping("/{id}/dispense")
    @PreAuthorize("hasAnyRole('ADMIN','PHARMACIST')")
    @Operation(summary = "处方取药")
    public Result<Void> dispense(@PathVariable Long id) {
        prescriptionService.dispense(id);
        return Result.ok();
    }

    /**
     * 退药 — 仅「已取药」处方（状态 2→4）：按明细原子回补库存 + 写 type=5 退药入库流水 + 审计。
     * 并发/重复退药只有一个成功，其余 409；全同事务，任一失败整体回滚。
     */
    @PutMapping("/{id}/return")
    @PreAuthorize("hasAnyRole('ADMIN','PHARMACIST')")
    @Operation(summary = "处方退药")
    public Result<Void> returnPrescription(@PathVariable Long id) {
        prescriptionService.returnPrescription(id);
        return Result.ok();
    }

    /** 作废处方 — 仅状态迁移（未发药，库存从未扣减，因此不回补库存） */
    @PutMapping("/{id}/cancel")
    @PreAuthorize("hasAnyRole('ADMIN','PHARMACIST')")
    @Operation(summary = "作废处方")
    public Result<Void> cancel(@PathVariable Long id) {
        prescriptionService.cancelPrescription(id);
        return Result.ok();
    }

    /** 库存变动日志分页查询（可按药品ID筛选） */
    @GetMapping("/inventory-logs")
    @PreAuthorize("hasAnyRole('ADMIN','PHARMACIST')")
    @Operation(summary = "查询库存变动日志")
    public Result<PageResponse<InventoryLogView>> inventoryLogs(
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size,
            @RequestParam(required = false) Long medicineId) {
        return Result.ok(inventoryLogQuery.list(medicineId, PageQuery.of(page, size)));
    }
}
