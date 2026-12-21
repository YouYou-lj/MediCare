import request from './index'
import type {
  Result,
  Prescription,
  PrescriptionCreateRequest,
  InventoryLog,
  PageParams,
  PageResponse,
} from '../types'

export interface PrescriptionListQuery extends PageParams {
  patientId?: number
  /** true=只看今天；缺省=全部。 */
  today?: boolean
}

export interface InventoryLogQuery extends PageParams {
  /** 只看某一药品的流水；缺省=全部药品。 */
  medicineId?: number
}

/** 处方分页列表（可按患者/是否今天筛选）。 */
export function listPrescriptions(params: PrescriptionListQuery = {}) {
  return request.get<any, Result<PageResponse<Prescription>>>('/prescriptions', { params })
}

export function getPrescription(id: number) {
  return request.get<any, Result<Prescription>>(`/prescriptions/${id}`)
}

/**
 * 库存变动流水分页（可按药品过滤）。
 *
 * 后端 `PrescriptionController` GET `/inventory-logs` 仅 ADMIN/PHARMACIST 可读，
 * 与 `usePermission().canViewInventoryLogs` 对齐；返回体里的 `logTime` 即「入库/出库时间」。
 */
export function listInventoryLogs(params: InventoryLogQuery = {}) {
  return request.get<any, Result<PageResponse<InventoryLog>>>('/prescriptions/inventory-logs', {
    params,
  })
}

export function getByRecord(recordId: number) {
  return request.get<any, Result<Prescription>>(`/prescriptions/by-record/${recordId}`)
}

/**
 * 开立处方（可选幂等键）。
 *
 * 幂等语义见 `registration.register`：同 Key 同 body 重放首次结果，不同 body 409。
 * 只接受 `PrescriptionCreateRequest`（明细仅 medicineId/quantity/dosage/usageDesc）：
 * 金额由服务端按药品价计算；若调用方传 unitPrice/amount，严格 JSON 会直接 400。
 */
export function createPrescription(data: PrescriptionCreateRequest, idempotencyKey?: string) {
  return request.post<any, Result<Prescription>>(
    '/prescriptions',
    data,
    idempotencyKey ? { headers: { 'Idempotency-Key': idempotencyKey } } : undefined,
  )
}

export function dispensePrescription(id: number) {
  return request.put<any, Result<void>>(`/prescriptions/${id}/dispense`)
}

export function cancelPrescription(id: number) {
  return request.put<any, Result<void>>(`/prescriptions/${id}/cancel`)
}

/**
 * 退药（发药的反向操作）。
 *
 * 后端 `PrescriptionController` `PUT /{id}/return` `@PreAuthorize("hasAnyRole('ADMIN','PHARMACIST')")`：
 * 仅「已取药」（status=2）可退 → status=4 已退药、按明细回补库存、写 `type=5` 退药入库流水、审计留痕；
 * 重复退药 409「处方已退药」，其他状态 409「只有已取药处方可以退药」。
 */
export function returnPrescription(id: number) {
  return request.put<any, Result<void>>(`/prescriptions/${id}/return`)
}
