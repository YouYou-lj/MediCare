// 服务端分页列表状态。
//
// 后端集合 GET 统一返回 `PageResponse{items,page,size,total,totalPages}`，`page` 从 0 起、
// `size` 默认 20、上限 100。本 composable 只做三件事：
//   1. 维护 0 起页码与页大小，并把请求参数显式交给调用方（不猜后端默认值）；
//   2. 用递增令牌丢弃过期响应，避免快速翻页时后发先至的旧页覆盖新页；
//   3. 删除/筛选导致当前页越界时自动收敛到最后一页（Element Plus 的页码不会自己回退）。
//
// 注意：不要在这里「一次取 size=100 再本地切」——列表必须按页请求，否则 total/totalPages
// 只是摆设，且大数据量下会把整表拉进浏览器。
import { ref, type Ref } from 'vue'
import { asApiError } from '../api/errors'
import type { PageResponse } from '../api/types'

export const DEFAULT_PAGE_SIZE = 20

export interface UsePagedListOptions<T> {
  /** 初始页码（0 起）。 */
  page?: number
  /** 初始页大小；默认 20。 */
  size?: number
  /** 加载成功后回调（用于同步 total/缓存等）。 */
  onLoaded?: (response: PageResponse<T>) => void
}

export interface UsePagedList<T> {
  rows: Ref<T[]>
  /** 0 起页码，与后端契约一致。 */
  page: Ref<number>
  size: Ref<number>
  total: Ref<number>
  totalPages: Ref<number>
  loading: Ref<boolean>
  error: Ref<Error | null>
  load: () => Promise<T[] | null>
  reload: () => Promise<T[] | null>
  /** 回到第一页并加载（筛选条件变化后调用）。 */
  reset: () => Promise<T[] | null>
  /** 跳到指定页（0 起）。 */
  setPage: (page: number) => Promise<T[] | null>
  /** 修改页大小并回到第一页。 */
  setSize: (size: number) => Promise<T[] | null>
  /** TablePager / el-pagination 事件直连（emit 的 page 已是 0 起）。 */
  onPageChange: (page: number) => Promise<T[] | null>
  onSizeChange: (size: number) => Promise<T[] | null>
}

function normalizePageSize(value: number): number {
  const size = Math.trunc(value)
  return Number.isFinite(size) && size > 0 ? size : DEFAULT_PAGE_SIZE
}

export function usePagedList<T>(
  fetcher: (page: number, size: number) => Promise<PageResponse<T>>,
  options: UsePagedListOptions<T> = {},
): UsePagedList<T> {
  const page = ref(options.page && options.page > 0 ? Math.trunc(options.page) : 0)
  const size = ref(normalizePageSize(options.size ?? DEFAULT_PAGE_SIZE))
  const rows = ref<T[]>([]) as Ref<T[]>
  const total = ref(0)
  const totalPages = ref(0)
  const loading = ref(false)
  const error = ref<Error | null>(null)

  // 递增令牌：只有最后一次 load 的结果能落盘（翻页竞态）。
  let sequence = 0

  async function fetchPage(targetPage: number, targetSize: number): Promise<T[] | null> {
    const current = ++sequence
    loading.value = true
    error.value = null
    try {
      const response = await fetcher(targetPage, targetSize)
      if (current !== sequence) return null

      total.value = response.total
      totalPages.value = response.totalPages
      // 删除最后一页的最后一行后，后端仍会返回 200 + 空 items；此时回退到最后一页。
      if (response.items.length === 0 && response.total > 0 && targetPage > 0) {
        const lastPage = Math.max(response.totalPages - 1, 0)
        if (lastPage < targetPage) {
          page.value = lastPage
          return fetchPage(lastPage, targetSize)
        }
      }
      page.value = targetPage
      size.value = targetSize
      rows.value = response.items
      options.onLoaded?.(response)
      return response.items
    } catch (cause) {
      if (current === sequence) {
        error.value = asApiError(cause)
        rows.value = []
      }
      return null
    } finally {
      if (current === sequence) loading.value = false
    }
  }

  function load(): Promise<T[] | null> {
    return fetchPage(page.value, size.value)
  }

  function setPage(next: number): Promise<T[] | null> {
    const target = Number.isFinite(next) && next > 0 ? Math.trunc(next) : 0
    return fetchPage(target, size.value)
  }

  function setSize(next: number): Promise<T[] | null> {
    return fetchPage(0, normalizePageSize(next))
  }

  function reset(): Promise<T[] | null> {
    return fetchPage(0, size.value)
  }

  return {
    rows,
    page,
    size,
    total,
    totalPages,
    loading,
    error,
    load,
    reload: load,
    reset,
    setPage,
    setSize,
    onPageChange: setPage,
    onSizeChange: setSize,
  }
}
