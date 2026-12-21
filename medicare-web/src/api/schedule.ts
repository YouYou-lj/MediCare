import request from './index'
import type { Result, Schedule, ScheduleUpsertRequest, PageParams, PageResponse } from '../types'

export interface ScheduleListQuery extends PageParams {
  date?: string
  deptId?: number
}

/** 排班分页列表（可按日期、科室筛选）。 */
export function listSchedules(params: ScheduleListQuery = {}) {
  return request.get<any, Result<PageResponse<Schedule>>>('/schedules', { params })
}

/** 可用号源分页（仅 remainSlots > 0）。 */
export function getAvailableSchedules(params: ScheduleListQuery = {}) {
  return request.get<any, Result<PageResponse<Schedule>>>('/schedules/available', { params })
}

/**
 * 新建排班。
 *
 * B10 严格 JSON：后端 `ScheduleRequest` 只认 `doctorId/workDate/timeSlot/totalSlots`；
 * `remainSlots` 由服务端派生（创建 = totalSlots，更新按差额平移），客户端不可写。
 */
export function createSchedule(data: ScheduleUpsertRequest) {
  return request.post<any, Result<Schedule>>('/schedules', data)
}

/** 更新排班——只发 `doctorId/workDate/timeSlot/totalSlots`，不提交 `remainSlots`。 */
export function updateSchedule(id: number, data: ScheduleUpsertRequest) {
  return request.put<any, Result<Schedule>>(`/schedules/${id}`, data)
}

export function deleteSchedule(id: number) {
  return request.delete<any, Result<void>>(`/schedules/${id}`)
}
