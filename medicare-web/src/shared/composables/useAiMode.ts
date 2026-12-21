import { computed, ref } from 'vue'
import { fetchAiStatus, type AiStatus } from '../../api/ai'

/**
 * AI 运行模式（模块级单例缓存，跨页面共享一次探测结果）。
 *
 * mode=local 表示未配置模型或外发被关闭：依赖向量/模型的写操作会被后端以 422 拒绝。
 * 页面据此禁用入口并展示可读原因，而不是等用户点击后才收到报错。
 * 探测失败不阻断页面（按非降级处理），最终仍以后端返回为准。
 */
const status = ref<AiStatus | null>(null)
let pending: Promise<void> | null = null

async function loadAiStatus(force = false): Promise<void> {
  if (status.value && !force) return
  if (!pending) {
    pending = fetchAiStatus()
      .then((res) => {
        status.value = res.data
      })
      .catch(() => undefined)
      .finally(() => {
        pending = null
      })
  }
  await pending
}

export function useAiMode() {
  const aiDegraded = computed(() => status.value?.mode === 'local')
  const aiDegradedReason = computed(
    () => status.value?.reason || 'AI 服务未启用，知识库索引相关操作暂不可用',
  )
  return { aiStatus: status, aiDegraded, aiDegradedReason, loadAiStatus }
}
