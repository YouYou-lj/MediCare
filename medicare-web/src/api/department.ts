import request from './index'
import type { Result, Department, DepartmentUpsertRequest, PageParams, PageResponse } from '../types'

export interface DepartmentListQuery extends PageParams {
  keyword?: string
  status?: number
}

/** 科室分页列表（后端支持 keyword/status 筛选）。 */
export function listDepartments(params: DepartmentListQuery = {}) {
  return request.get<any, Result<PageResponse<Department>>>('/departments', { params })
}

export function getDepartment(id: number) {
  return request.get<any, Result<Department>>(`/departments/${id}`)
}

/**
 * 新建科室。
 *
 * B10 严格 JSON：后端 `DepartmentCreateRequest` 只认 `name/location/phone`，
 * 多传一个字段（如 `id`、`code`、`status`）就是 400，因此入参类型限定为写请求 DTO。
 */
export function createDepartment(data: DepartmentUpsertRequest) {
  return request.post<any, Result<Department>>('/departments', data)
}

/** 更新科室——同样只发 `name/location/phone`；启停走 {@link updateDepartmentStatus}。 */
export function updateDepartment(id: number, data: DepartmentUpsertRequest) {
  return request.put<any, Result<Department>>(`/departments/${id}`, data)
}

/** 启停科室：`PATCH /api/departments/{id}/status`，body 只允许 `{status}`。 */
export function updateDepartmentStatus(id: number, status: number) {
  return request.patch<any, Result<Department>>(`/departments/${id}/status`, { status })
}

export function deleteDepartment(id: number) {
  return request.delete<any, Result<void>>(`/departments/${id}`)
}
