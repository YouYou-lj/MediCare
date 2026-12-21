// 全局导航守卫。
//
// 顺序：标题 → 登录态 → 角色。任何一步失败都有明确落点，不存在“空页面”：
//   未登录        → /login?redirect=<原地址>
//   角色不匹配    → /403?from=<原地址>
//   路径不存在    → 路由表里的 catch-all（NotFoundView）
//
// 注意：守卫只做页面级判定；接口级授权仍由后端 `@PreAuthorize` 决定，
// 前端 `usePermission` 只负责隐藏按钮，绝不能作为安全边界。
import type { Router } from 'vue-router'
import { useUserStore } from '@/stores/user'

const APP_TITLE_SUFFIX = ' - 智慧医疗'

function applyDocumentTitle(title?: string): void {
  if (typeof document === 'undefined') return
  document.title = `${title || 'MediCare'}${APP_TITLE_SUFFIX}`
}

/** 安装守卫；与 `createRouter` 分离，便于单测/Storybook 复用同一套规则。 */
export function installGuards(router: Router): void {
  router.beforeEach(async (to) => {
    applyDocumentTitle(to.meta.title)

    // 只有显式 requiresAuth: false 才是公开页（登录页）；其余一律需要登录。
    if (to.meta.requiresAuth === false) return true

    const userStore = useUserStore()

    // 刷新页面后先用 sessionStorage 恢复（仅用于避免闪屏），再以 /auth/current 为准。
    if (!userStore.isLoggedIn) userStore.loadFromStorage()
    await userStore.syncFromServer()

    if (!userStore.isLoggedIn) {
      return { path: '/login', query: { redirect: to.fullPath } }
    }

    const roles = to.meta.roles
    if (roles && roles.length > 0 && !userStore.hasRole(...roles)) {
      return { path: '/403', query: { from: to.fullPath } }
    }

    return true
  })
}
