// CSRF token 读取与缓存。
//
// 后端把 `XSRF-TOKEN` Cookie 设为 HttpOnly，脚本读不到；因此每个响应都从
// `X-XSRF-TOKEN` 响应头捕获 token，写请求再以同名请求头回传。

export const CSRF_HEADER = 'X-XSRF-TOKEN'
export const CSRF_COOKIE = 'XSRF-TOKEN'

/** 响应头里带回来的 token（HttpOnly Cookie 读不到时的兜底）。 */
let tokenFromHeader: string | null = null

function safeDecode(value: string): string {
  try {
    return decodeURIComponent(value)
  } catch {
    return value
  }
}

/** 读取 Cookie；`document` 不存在（SSR/单测）时返回 null。 */
function readCookie(name: string): string | null {
  if (typeof document === 'undefined' || !document.cookie) return null
  const prefix = `${name}=`
  for (const part of document.cookie.split(';')) {
    const entry = part.trim()
    if (entry.startsWith(prefix)) return safeDecode(entry.slice(prefix.length))
  }
  return null
}

/** 兼容 AxiosHeaders（有 get 方法）与普通对象两种响应头形态。 */
function readResponseHeader(headers: unknown, name: string): string | null {
  if (!headers || typeof headers !== 'object') return null
  const getter = (headers as { get?: (key: string) => unknown }).get
  if (typeof getter === 'function') {
    const value = getter.call(headers, name)
    if (typeof value === 'string' && value) return value
  }
  const record = headers as Record<string, unknown>
  const value = record[name] ?? record[name.toLowerCase()]
  return typeof value === 'string' && value ? value : null
}

/** 从任意响应头捕获最新 token（每次响应都会刷新，SPA 无需主动 GET token）。 */
export function captureCsrfToken(headers: unknown): void {
  const token = readResponseHeader(headers, CSRF_HEADER)
  if (token) tokenFromHeader = token
}

/** 当前可用 token：Cookie（可读时）优先，其次响应头缓存。 */
export function resolveCsrfToken(): string | null {
  return readCookie(CSRF_COOKIE) ?? tokenFromHeader
}
