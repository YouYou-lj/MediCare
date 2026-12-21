// 共享 API 类型（手写部分）。
//
// 为什么需要这个文件：`types.gen.ts` 由 OpenAPI 自动生成，禁止手改；但信封、分页、
// 分页查询这类与后端 `platform.web` 对齐的“传输层形状”在 OpenAPI 里表达得不够直接，
// 因此单独放在这里；业务 DTO 统一从 `types.gen.ts` 取，不在本文件重复声明。

/**
 * 后端统一响应信封：`{code, message, data, traceId}`。
 *
 * 约定（SPEC §5.2）：成功时 `code=200`；失败必须是非 2xx HTTP 状态，
 * 且 `code` 与 HTTP 状态码一致。前端在 axios 响应拦截器里解包为 `data`。
 */
export interface ApiEnvelope<T> {
  code: number
  message: string
  data: T
  traceId?: string
}

/**
 * 分页响应的前端统一形状（与后端 `platform.web.PageResponse` 对齐）。
 *
 * `page` 从 0 开始，`size` 默认 20、上限 100；`totalPages` 由后端按 total/size 推导，
 * 前端不自行重算（否则越界页判断会与后端漂移）。
 */
export interface PageResponse<T> {
  items: T[]
  page: number
  size: number
  total: number
  totalPages: number
}

/** 分页请求参数（可直接作为 axios `params`）。 */
export interface PageParams {
  page?: number
  size?: number
}

/** 分页 / 排序 / 过滤查询参数（可直接作为 axios `params`）。 */
export interface PageQuery {
  page?: number
  size?: number
  /** `field,asc` 形式，由 useTableQuery 统一拼装 */
  sort?: string
  [key: string]: unknown
}

export type SortOrder = 'asc' | 'desc'

/** 表格排序状态；与 Element Plus 的 `ascending/descending` 解耦。 */
export interface TableSort {
  field: string
  order: SortOrder
}
