import request from './index'
import type {
  Result,
  Medicine,
  MedicineUpsertRequest,
  StockRequest,
  PageParams,
  PageResponse,
} from '../types'

export interface MedicineListQuery extends PageParams {
  keyword?: string
}

/** 药品分页列表（支持关键词模糊搜索）。 */
export function listMedicines(params: MedicineListQuery = {}) {
  return request.get<any, Result<PageResponse<Medicine>>>('/medicines', { params })
}

/** 库存预警分页（`stock <= safetyStock` 的启用药品）。 */
export function listLowStock(params: PageParams = {}) {
  return request.get<any, Result<PageResponse<Medicine>>>('/medicines/low-stock', { params })
}

export function getMedicine(id: number) {
  return request.get<any, Result<Medicine>>(`/medicines/${id}`)
}

/** 新增药品 —— 只接受后端 `MedicineRequest` 白名单字段（B10 严格 JSON：多一个即 400）。 */
export function createMedicine(data: MedicineUpsertRequest) {
  return request.post<any, Result<Medicine>>('/medicines', data)
}

/** 更新药品 —— 同样只接受白名单字段；库存变更只能走 `stockIn`/`stockOut`。 */
export function updateMedicine(id: number, data: MedicineUpsertRequest) {
  return request.put<any, Result<Medicine>>(`/medicines/${id}`, data)
}

export function deleteMedicine(id: number) {
  return request.delete<any, Result<void>>(`/medicines/${id}`)
}

/**
 * 入库（可选幂等键）。
 *
 * 同一 Key + 同一请求体重放返回首次结果（`Idempotent-Replay: true`），不同请求体 409；
 * 前端在「一次用户尝试」内复用同一把 Key（见 `shared/api/idempotency.ts`）。
 */
export function stockIn(id: number, data: StockRequest, idempotencyKey?: string) {
  return request.post<any, Result<void>>(
    `/medicines/${id}/stock-in`,
    data,
    idempotencyKey ? { headers: { 'Idempotency-Key': idempotencyKey } } : undefined,
  )
}

/** 出库（可选幂等键，语义同 {@link stockIn}）。 */
export function stockOut(id: number, data: StockRequest, idempotencyKey?: string) {
  return request.post<any, Result<void>>(
    `/medicines/${id}/stock-out`,
    data,
    idempotencyKey ? { headers: { 'Idempotency-Key': idempotencyKey } } : undefined,
  )
}
