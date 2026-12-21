import request from './index'
import type { Result, Registration, PageParams, PageResponse } from '../types'

export interface RegistrationListQuery extends PageParams {
  /** 默认今天；后端按 reg_time 的日期过滤。 */
  date?: string
  status?: number
}

/** 挂号分页列表（按日期/状态筛选，默认今天；page 从 0 起）。 */
export function listRegistrations(params: RegistrationListQuery = {}) {
  return request.get<any, Result<PageResponse<Registration>>>('/registrations', { params })
}

/**
 * 挂号（可选幂等键）。
 *
 * 传 `idempotencyKey` 时带上 `Idempotency-Key` 请求头：后端按 (user, endpoint, key) 唯一键去重，
 * 同一 Key + 同一请求体重放会返回首次结果并带 `Idempotent-Replay: true`；
 * 同一 Key + 不同请求体返回 409；Key 需为 8–64 位 `[A-Za-z0-9_-]`（`crypto.randomUUID()` 满足）。
 * 不传则保持旧行为（兼容脚本/旧客户端）。
 */
export function register(data: { patientId: number; scheduleId: number }, idempotencyKey?: string) {
  return request.post<any, Result<Registration>>(
    '/registrations',
    data,
    idempotencyKey ? { headers: { 'Idempotency-Key': idempotencyKey } } : undefined,
  )
}

export function callPatient(id: number) {
  return request.put<any, Result<void>>(`/registrations/${id}/call`)
}

export function completeRegistration(id: number) {
  return request.put<any, Result<void>>(`/registrations/${id}/complete`)
}

export function cancelRegistration(id: number) {
  return request.delete<any, Result<void>>(`/registrations/${id}`)
}
