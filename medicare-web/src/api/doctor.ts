import request from './index'
import type { Result, Doctor, DoctorUpsertRequest, PageParams, PageResponse } from '../types'

export interface DoctorListQuery extends PageParams {
  deptId?: number
  status?: number
}

/** 医生分页列表；`deptId` 是后端保留的历史参数别名（与 departmentId 等价）。 */
export function listDoctors(params: DoctorListQuery = {}) {
  return request.get<any, Result<PageResponse<Doctor>>>('/doctors', { params })
}

export function getDoctor(id: number) {
  return request.get<any, Result<Doctor>>(`/doctors/${id}`)
}

/**
 * 新建医生。
 *
 * B10 严格 JSON：后端 `DoctorCreateRequest` 只认 `name/departmentId/title`；
 * `code` 由服务端生成，状态走 `PATCH /{id}/status`，都不能出现在 create/update 里。
 */
export function createDoctor(data: DoctorUpsertRequest) {
  return request.post<any, Result<Doctor>>('/doctors', data)
}

/** 更新医生——只发 `name/departmentId/title`。 */
export function updateDoctor(id: number, data: DoctorUpsertRequest) {
  return request.put<any, Result<Doctor>>(`/doctors/${id}`, data)
}

/** 启停医生：`PATCH /api/doctors/{id}/status`，body 只允许 `{status}`。 */
export function updateDoctorStatus(id: number, status: number) {
  return request.patch<any, Result<Doctor>>(`/doctors/${id}/status`, { status })
}

// 后端刻意不提供 `DELETE /api/doctors/{id}`（医生离职用状态停用表达，
// 避免历史病历/挂号断链），因此本模块不再导出 deleteDoctor。
