// 幂等键（V5 / ADR-013）。
//
// 后端契约：处方创建、药品入库/出库接受可选 `Idempotency-Key` 请求头；
// 同一 Key + 同一请求体重放返回首次结果（`Idempotent-Replay: true`），
// 同一 Key + 不同请求体 409。Key 需为 8–64 位 `[A-Za-z0-9_-]`。
//
// 前端语义是「一次用户尝试一把 Key」：
//   - 双击/网络超时重试复用同一把 → 服务端只执行一次；
//   - 用户改了表单内容 → 视为另一笔尝试，必须换新 Key（同 Key 不同 body 会 409）；
//   - 提交成功 → 换新 Key，下一次是新的业务。
import { ref, type Ref } from 'vue'

const KEY_PATTERN = /^[A-Za-z0-9_-]{8,64}$/

/** 生成符合后端校验的幂等键（UUID v4，36 字符）。 */
export function newIdempotencyKey(): string {
  const cryptoApi = globalThis.crypto
  if (cryptoApi && typeof cryptoApi.randomUUID === 'function') {
    return cryptoApi.randomUUID()
  }
  // 兼容非安全上下文（http 局域网 IP）没有 randomUUID 的浏览器：手写 UUID v4。
  const bytes = new Uint8Array(16)
  if (cryptoApi && typeof cryptoApi.getRandomValues === 'function') {
    cryptoApi.getRandomValues(bytes)
  } else {
    for (let i = 0; i < bytes.length; i += 1) {
      bytes[i] = Math.floor(Math.random() * 256)
    }
  }
  bytes[6] = (bytes[6] & 0x0f) | 0x40
  bytes[8] = (bytes[8] & 0x3f) | 0x80
  const hex = Array.from(bytes, (value) => value.toString(16).padStart(2, '0')).join('')
  return `${hex.slice(0, 8)}-${hex.slice(8, 12)}-${hex.slice(12, 16)}-${hex.slice(16, 20)}-${hex.slice(20)}`
}

export function isValidIdempotencyKey(key: string): boolean {
  return KEY_PATTERN.test(key)
}

export interface UseIdempotencyKey {
  /** 当前尝试的 Key（模板里不用，提交时用 `current()`）。 */
  key: Ref<string>
  /**
   * 取本次提交应使用的 Key：若请求体相对上次已变化，自动换新 Key。
   * 同一个未变化的请求体重复调用返回同一把 Key（重试安全）。
   */
  current: () => string
  /** 成功/切换业务后调用：开启新的一次尝试。 */
  rotate: () => string
}

/**
 * 以「请求体签名」判断是否属于同一次尝试。
 *
 * 只比较 JSON 序列化结果：本项目所有写请求体都由显式白名单字段构造，
 * 字段顺序稳定，因此不需要再做键排序。
 */
export function useIdempotencyKey(getPayload: () => unknown): UseIdempotencyKey {
  const key = ref(newIdempotencyKey())
  let signature = JSON.stringify(getPayload() ?? null)

  function rotate(): string {
    signature = JSON.stringify(getPayload() ?? null)
    key.value = newIdempotencyKey()
    return key.value
  }

  function current(): string {
    const next = JSON.stringify(getPayload() ?? null)
    if (next !== signature) rotate()
    return key.value
  }

  return { key, current, rotate }
}
