import { onBeforeUnmount, onMounted } from 'vue'

/**
 * 跨页面的数据变更通知。
 *
 * AI 操作执行后，后端返回 affectedDomains（pharmacy/patients/prescriptions/...），
 * AI 面板通过 window 事件通知当前页面刷新，不整页 reload、不丢表单。
 * 事件只在当前标签页内传播，不涉及跨窗口同步。
 */
export const DATA_CHANGED_EVENT = 'medicare:data-changed'

export type DataDomain =
  | 'pharmacy'
  | 'patients'
  | 'prescriptions'
  | 'registration'
  | 'workstation'
  | 'dashboard'
  | (string & {})

export interface DataChangedDetail {
  domains: DataDomain[]
  source?: string
}

export function notifyDataChanged(domains?: DataDomain[], source = 'ai') {
  if (!domains || domains.length === 0) return
  window.dispatchEvent(
    new CustomEvent<DataChangedDetail>(DATA_CHANGED_EVENT, {
      detail: { domains, source },
    }),
  )
}

/** 页面订阅数据变更；传空数组表示订阅所有域。返回取消订阅函数（组件卸载自动取消）。 */
export function useDataChanged(handler: (domains: DataDomain[]) => void, domains?: DataDomain[]) {
  const listener = (event: Event) => {
    const detail = (event as CustomEvent<DataChangedDetail>).detail
    if (!detail) return
    if (domains && domains.length > 0 && !detail.domains.some((domain) => domains.includes(domain))) {
      return
    }
    handler(detail.domains)
  }
  onMounted(() => window.addEventListener(DATA_CHANGED_EVENT, listener))
  onBeforeUnmount(() => window.removeEventListener(DATA_CHANGED_EVENT, listener))
  return () => window.removeEventListener(DATA_CHANGED_EVENT, listener)
}
