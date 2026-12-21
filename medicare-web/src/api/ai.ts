import request from './index'
import { CSRF_HEADER, resolveCsrfToken } from '../shared/api/csrf'
import type {
  AiChatMessage,
  AiChatRequest,
  AiChatResponse,
  AiChatSession,
  AiAgentExecuteResult,
  AiAgentPlan,
  AiReference,
  AiReminder,
  RagQueryRequest,
  RagReindexResponse,
  RagSyncResponse,
  Result,
  PageParams,
  PageResponse,
} from '../types'

/** AI 服务运行模式。 */
export interface AiStatus {
  mode: 'local' | 'external'
  provider?: string
  model?: string
  externalEnabled: boolean
  apiKeyConfigured: boolean
  reason?: string
}

export function fetchAiStatus() {
  return request.get<any, Result<AiStatus>>('/ai/status')
}

export function createAiChat(data: AiChatRequest) {
  return request.post<any, Result<AiChatResponse>>('/ai/chat', data, { timeout: 120000 })
}

/** 会话分页列表（按 updateTime desc，page 从 0 起）。 */
export function planAgentTask(message: string, sessionId?: string) {
  return request.post<any, Result<AiAgentPlan | null>>('/ai/agent/plan', { message, sessionId })
}

export function confirmAgentMedicine(planId: string, medicineId: number) {
  return request.post<any, Result<AiAgentPlan>>('/ai/agent/confirm-medicine', { planId, medicineId })
}

export function chooseAgentAction(
  actionId: string,
  params: Record<string, unknown> | undefined,
  message: string,
  sessionId?: string,
) {
  return request.post<any, Result<AiAgentPlan>>('/ai/agent/choose', {
    actionId,
    params,
    message,
    sessionId,
  })
}

export function executeAgentTask(
  planId: string,
  mode: 'visible' | 'silent',
  sessionId?: string,
  params?: Record<string, unknown>,
) {
  return request.post<any, Result<AiAgentExecuteResult>>('/ai/agent/execute', {
    planId,
    mode,
    sessionId,
    params,
  })
}

export function fetchAiReminders() {
  return request.get<any, Result<AiReminder[]>>('/ai/reminders')
}

export interface AiActionResult {
  action: string
  executed: boolean
  targetId?: number
  message: string
  route?: string
}

/** AI 操作：叫下一位候诊患者（前端必须先确认）。 */
export function callNextPatient() {
  return request.post<any, Result<AiActionResult>>('/ai/actions/call-next')
}

export function fetchChatSessions(params: PageParams = {}) {
  return request.get<any, Result<PageResponse<AiChatSession>>>('/ai/chat/sessions', { params })
}

/** 会话消息分页（按 createTime asc，page 从 0 起）。 */
export function fetchChatMessages(sessionId: number, params: PageParams = {}) {
  return request.get<any, Result<PageResponse<AiChatMessage>>>(
    `/ai/chat/sessions/${sessionId}/messages`,
    { params },
  )
}

export function deleteChatSessions(ids: number[]) {
  return request.delete<any, Result<number>>('/ai/chat/sessions', { data: { ids } })
}

export function deleteChatSession(sessionId: number) {
  return request.delete<any, Result<void>>(`/ai/chat/sessions/${sessionId}`)
}

export function createRagSync() {
  return request.post<any, Result<RagSyncResponse>>('/ai/rag/sync', undefined, {
    timeout: 900000
  })
}

export function createRagReindex() {
  return request.post<any, Result<RagReindexResponse>>('/ai/rag/reindex', undefined, {
    timeout: 900000
  })
}

export function createRagQuery(data: RagQueryRequest) {
  return request.post<any, Result<AiChatResponse>>('/ai/rag/query', data, { timeout: 120000 })
}

export interface AiChatStreamCallbacks {
  onChunk: (text: string) => void
  onReferences?: (references: AiReference[]) => void
  onReferencesError?: (message: string) => void
  /** 后端降级为本地检索时触发。 */
  onDegraded?: (reason: string) => void
  onDone?: (meta: Pick<AiChatResponse, 'provider' | 'model' | 'sessionId' | 'references' | 'followUp'>) => void
  onError?: (message: string) => void
}

export async function createAiChatStream(
  data: AiChatRequest,
  callbacks: AiChatStreamCallbacks,
  options?: { signal?: AbortSignal },
) {
  // 流式接口走原生 fetch，不经过 axios 拦截器 → CSRF 头必须自己带，否则后端 403，
  // 面板会一直静默降级到非流式接口（stream 的 degraded 事件也永远收不到）。
  const csrfToken = resolveCsrfToken()
  const response = await fetch('/api/ai/chat/stream', {
    method: 'POST',
    credentials: 'include',
    headers: {
      'Content-Type': 'application/json',
      ...(csrfToken ? { [CSRF_HEADER]: csrfToken } : {})
    },
    body: JSON.stringify(data),
    signal: options?.signal
  })

  if (!response.ok || !response.body) {
    const message = await readErrorMessage(response)
    throw new Error(message)
  }

  const reader = response.body.getReader()
  const decoder = new TextDecoder('utf-8')
  let buffer = ''

  while (true) {
    const { value, done } = await reader.read()
    if (done) break
    buffer += decoder.decode(value, { stream: true })
    buffer = parseSseBuffer(buffer, callbacks)
  }

  buffer += decoder.decode()
  if (buffer.trim()) {
    parseSseBuffer(`${buffer}\n\n`, callbacks)
  }
}

async function readErrorMessage(response: Response) {
  try {
    const result = await response.json()
    return result?.message || 'AI 调用失败'
  } catch {
    if (response.status === 401) {
      return '登录已过期，请重新登录'
    }
    if (response.status === 403) {
      return '权限不足，当前账号无法使用该功能或访问该会话'
    }
    if (response.status === 500) {
      return '后端 AI 服务异常，请确认已启动最新后端并加载 application-secret.yml'
    }
    return `AI 调用失败（HTTP ${response.status}）`
  }
}

function parseSseBuffer(buffer: string, callbacks: AiChatStreamCallbacks) {
  const normalized = buffer.replace(/\r\n/g, '\n')
  const parts = normalized.split('\n\n')
  const rest = parts.pop() || ''

  for (const part of parts) {
    const event = parseSseEvent(part)
    if (event.data === '') continue

    if (event.name === 'chunk') {
      callbacks.onChunk(event.data)
    } else if (event.name === 'references') {
      callbacks.onReferences?.(parseReferences(event.data))
    } else if (event.name === 'references_error') {
      callbacks.onReferencesError?.(event.data || '检索失败')
    } else if (event.name === 'degraded') {
      callbacks.onDegraded?.(event.data || '本地检索模式')
    } else if (event.name === 'done') {
      callbacks.onDone?.(parseDoneMeta(event.data))
    } else if (event.name === 'error') {
      callbacks.onError?.(event.data)
      throw new Error(event.data)
    }
  }

  return rest
}

function parseSseEvent(raw: string) {
  let name = 'message'
  const data: string[] = []

  raw.split('\n').forEach((line) => {
    if (!line || line.startsWith(':')) return
    if (line.startsWith('event:')) {
      name = line.slice(6).trim()
    }
    if (line.startsWith('data:')) {
      const value = line.slice(5)
      data.push(value.startsWith(' ') ? value.slice(1) : value)
    }
  })

  return { name, data: data.join('\n') }
}

function parseReferences(data: string): AiReference[] {
  try {
    const list = JSON.parse(data)
    return Array.isArray(list) ? list : []
  } catch {
    return []
  }
}

function parseDoneMeta(data: string): Pick<AiChatResponse, 'provider' | 'model' | 'sessionId' | 'references' | 'followUp'> {
  try {
    const meta = JSON.parse(data)
    return {
      provider: meta.provider || 'bailian',
      model: meta.model || '',
      sessionId: meta.sessionId || '',
      references: Array.isArray(meta.references) ? meta.references : [],
      followUp: meta.followUp || null,
    }
  } catch {
    return { provider: 'bailian', model: '', sessionId: '', references: [], followUp: null }
  }
}
