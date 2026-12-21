import request from './index'
import type { Result, Patient, PatientUpsertRequest, PageParams, PageResponse } from '../types'

/** 患者分页列表（page 从 0 起、size 默认 20、上限 100）。 */
export function listPatients(params: PageParams = {}) {
  return request.get<any, Result<PageResponse<Patient>>>('/patients', { params })
}

/** 模糊搜索（姓名/身份证/手机号），分页）。 */
export function searchPatients(keyword: string, params: PageParams = {}) {
  return request.get<any, Result<PageResponse<Patient>>>('/patients/search', {
    params: { keyword, ...params },
  })
}

export function getPatient(id: number) {
  return request.get<any, Result<Patient>>(`/patients/${id}`)
}

/** 新增患者 —— 只接受后端 `PatientRequest` 白名单字段（B10 严格 JSON：多一个即 400）。 */
export function createPatient(data: PatientUpsertRequest) {
  return request.post<any, Result<Patient>>('/patients', data)
}

/** 更新患者 —— 同样只接受白名单字段，`id` 只出现在路径里。 */
export function updatePatient(id: number, data: PatientUpsertRequest) {
  return request.put<any, Result<Patient>>(`/patients/${id}`, data)
}

export function deletePatient(id: number) {
  return request.delete<any, Result<void>>(`/patients/${id}`)
}

export function deletePatientWithRelated(id: number) {
  return request.delete<any, Result<void>>(`/patients/${id}/with-related`)
}
