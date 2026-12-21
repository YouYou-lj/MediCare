import request from './index'
import type { Result, SysUser, UserCreateRequest, UserUpdateRequest, PageParams, PageResponse } from '../types'

/** 用户分页列表（page 从 0 起、size 默认 20、上限 100）。 */
export function listUsers(params: PageParams = {}) {
  return request.get<any, Result<PageResponse<SysUser>>>('/users', { params })
}

/**
 * 新建用户。
 *
 * B10 严格 JSON：后端 `UserCreateRequest` 只认
 * `username/password/realName/role/status/doctorId`；`id`/`code`/`superAdmin`/审计字段
 * 一律由服务端决定，客户端多传一个就是 400。
 */
export function createUser(data: UserCreateRequest) {
  return request.post<any, Result<SysUser>>('/users', data)
}

/** 更新用户 —— **不含 password**（改密只能走 {@link updatePassword}），不含 id。 */
export function updateUser(id: number, data: UserUpdateRequest) {
  return request.put<any, Result<SysUser>>(`/users/${id}`, data)
}

/**
 * 启停用户。
 *
 * 后端没有 `PATCH /api/users/{id}/status`，只能用 `PUT /api/users/{id}` 提交完整可写字段；
 * 而 `username` 是 `@NotBlank` 必填，所以签名收整行用户（id + username + role...），
 * 只把 status 改成目标值。
 */
export function updateUserStatus(user: SysUser, status: number) {
  return updateUser(user.id, {
    username: user.username,
    realName: user.realName,
    role: user.role,
    status,
    doctorId: user.doctorId ?? null,
  })
}

export function deleteUser(id: number) {
  return request.delete<any, Result<void>>(`/users/${id}`)
}

export function updatePassword(id: number, data: { oldPassword: string; newPassword: string }) {
  return request.put<any, Result<void>>(`/users/${id}/password`, data)
}

export function getDashboardStats() {
  return request.get<any, Result<{
    todayRegCount: number
    waitingCount: number
    stockAlertCount: number
    completedCount: number
    pendingDispenseCount: number
    regTrend: { date: string; count: number }[]
    deptRegDistribution: { deptName: string; count: number }[]
    lowStockTopN: { medicineId: number; name: string; stock: number; safetyStock: number }[]
  }>>('/dashboard/stats')
}
