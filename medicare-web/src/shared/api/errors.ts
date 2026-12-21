// 统一错误类型。
//
// 目标：把 axios 错误、后端信封错误、超时/断网、任意 thrown 值收敛成同一个
// `ApiError{code,message,traceId}`，让 `useAsyncState` / 视图只处理一种错误形状，
// 从根上消灭 F12 的 42 个空 catch（空 catch 之所以存在，是因为错误没有统一类型）。

/** 后端信封的结构化描述（成功/失败共用；失败时 data 可能是校验明细）。 */
export interface EnvelopeLike {
  code: number
  message: string
  data: unknown
  traceId?: string
}

/**
 * 判断任意响应体是否为本项目的 `{code,message,data,traceId}` 信封。
 *
 * 只认“同时具备数值 code、message、data 三个字段”的对象：`data` 允许为 null，
 * 所以用 `in` 而不是真值判断；数组和非对象一律返回 null（如文件流、纯文本）。
 */
export function parseEnvelope(body: unknown): EnvelopeLike | null {
  if (body === null || typeof body !== 'object' || Array.isArray(body)) return null
  const record = body as Record<string, unknown>
  if (typeof record.code !== 'number') return null
  if (typeof record.message !== 'string') return null
  if (!('data' in record)) return null
  return {
    code: record.code,
    message: record.message,
    data: record.data,
    traceId: typeof record.traceId === 'string' && record.traceId ? record.traceId : undefined,
  }
}

/** HTTP 状态码 → 面向用户的中文兜底文案（后端 message 优先）。 */
const STATUS_MESSAGES: Record<number, string> = {
  400: '请求参数有误，请检查后重试',
  401: '登录已过期，请重新登录',
  403: '无权访问该资源',
  404: '请求的资源不存在',
  405: '请求方法不被允许',
  406: '请求格式不被接受',
  408: '请求超时，请稍后重试',
  409: '数据冲突，请刷新后重试',
  413: '提交内容过大',
  415: '不支持的内容类型',
  422: '数据校验失败',
  429: '操作过于频繁，请稍后重试',
  500: '服务器内部错误',
  502: '网关错误',
  503: '服务暂不可用',
  504: '网关超时',
}

/** 按 HTTP 状态码取兜底文案；未知状态返回通用文案。 */
export function httpStatusMessage(status?: number | null): string {
  if (status && STATUS_MESSAGES[status]) return STATUS_MESSAGES[status]
  return '请求失败，请稍后重试'
}

export interface ApiErrorInit {
  /** 业务错误码；与 HTTP 状态一致。网络层错误为 0。 */
  code?: number
  message?: string
  traceId?: string
  /** HTTP 状态码；网络层错误为 undefined。 */
  status?: number
  /** 后端 `data`（400 时是字段校验明细，便于表单逐项回填）。 */
  details?: unknown
  /** 请求地址，便于定位问题（不含查询参数中的敏感值时应由调用方负责）。 */
  url?: string
  /** 原始错误，保留给日志/上报。 */
  original?: unknown
}

/**
 * 项目唯一错误类型。
 *
 * - `code`：后端业务码（与 HTTP 状态一致）；网络层错误为 0。
 * - `message`：可直接展示给用户的中文文案。
 * - `traceId`：后端 `Result.traceId`（等同响应头 `X-Request-Id`），反馈问题时要带上。
 */
export class ApiError extends Error {
  readonly code: number
  readonly traceId?: string
  readonly status?: number
  readonly details?: unknown
  readonly url?: string
  readonly original?: unknown

  constructor(init: ApiErrorInit = {}) {
    const message = init.message?.trim() || httpStatusMessage(init.status)
    super(message)
    this.name = 'ApiError'
    this.code = init.code ?? init.status ?? 0
    this.traceId = init.traceId
    this.status = init.status
    this.details = init.details
    this.url = init.url
    this.original = init.original
    // 目标 ES2020：Error 子类在部分编译目标/旧浏览器下会丢原型，显式修正。
    Object.setPrototypeOf(this, ApiError.prototype)
  }

  get isUnauthorized(): boolean {
    return this.status === 401 || this.code === 401
  }

  get isForbidden(): boolean {
    return this.status === 403 || this.code === 403
  }

  get isNotFound(): boolean {
    return this.status === 404 || this.code === 404
  }

  get isNetworkError(): boolean {
    return this.status === undefined && this.code === 0
  }

  get isServerError(): boolean {
    return (this.status ?? this.code) >= 500
  }

  /** 上报/日志用的安全快照：不包含响应体（可能含患者信息）。 */
  toJSON(): Record<string, unknown> {
    return {
      name: this.name,
      code: this.code,
      status: this.status,
      message: this.message,
      traceId: this.traceId,
      url: this.url,
    }
  }
}

/** 类型守卫：避免 `instanceof` 在跨包/多实例场景下失效。 */
export function isApiError(error: unknown): error is ApiError {
  return error instanceof ApiError
}

interface AxiosLikeError {
  isAxiosError?: boolean
  code?: string
  message?: string
  response?: {
    status?: number
    data?: unknown
    headers?: unknown
  }
  config?: {
    url?: string
  }
}

function asAxiosLike(error: unknown): AxiosLikeError | null {
  if (error === null || typeof error !== 'object') return null
  const record = error as AxiosLikeError
  if (record.isAxiosError === true) return record
  // 兼容被包装/序列化后丢失 isAxiosError 标记，但保留 response 的错误对象。
  if (record.response && typeof record.response === 'object') return record
  return null
}

function readHeader(headers: unknown, name: string): string | null {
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

/**
 * 把任意 thrown 值收敛为 `ApiError`。
 *
 * 优先级：ApiError 原样返回 → axios 错误按 HTTP 状态 + 后端 message 归一 →
 * 普通 Error 包装 → 其他值字符串化。网络错误不带 `status`，业务码记 0。
 */
export function asApiError(error: unknown): ApiError {
  if (isApiError(error)) return error

  const axiosLike = asAxiosLike(error)
  if (axiosLike) {
    const status = axiosLike.response?.status
    const envelope = parseEnvelope(axiosLike.response?.data)
    const traceId =
      envelope?.traceId ?? readHeader(axiosLike.response?.headers, 'x-request-id') ?? undefined
    const url = axiosLike.config?.url

    let message = envelope?.message?.trim() || ''
    if (!message) {
      if (!axiosLike.response) {
        if (axiosLike.code === 'ECONNABORTED' || axiosLike.code === 'ETIMEDOUT') {
          message = '请求超时（20 秒），请稍后重试'
        } else if (axiosLike.code === 'ERR_NETWORK') {
          message = '网络连接失败，请检查网络或后端服务'
        } else if (axiosLike.code === 'ERR_CANCELED') {
          message = '请求已取消'
        } else {
          message = axiosLike.message?.trim() || httpStatusMessage()
        }
      } else {
        message = httpStatusMessage(status)
      }
    }

    return new ApiError({
      code: envelope?.code ?? status ?? 0,
      message,
      traceId,
      status,
      details: envelope?.data,
      url,
      original: error,
    })
  }

  if (error instanceof Error) {
    return new ApiError({
      code: 0,
      message: error.message?.trim() || '未知错误',
      original: error,
    })
  }

  return new ApiError({
    code: 0,
    message: typeof error === 'string' && error.trim() ? error : '未知错误',
    original: error,
  })
}
