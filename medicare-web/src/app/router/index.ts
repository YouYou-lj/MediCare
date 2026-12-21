// 路由实例。
//
// `src/router/index.ts` 只是兼容 re-export；新代码一律从 `@/app/router` 导入，
// 全局唯一的 router 实例，避免 main.ts 与守卫各建一份。
import { createRouter, createWebHistory } from 'vue-router'
import { installGuards } from './guards'
import { routes } from './routes'

export const router = createRouter({
  history: createWebHistory(),
  routes,
  // 前进/后退恢复滚动位置，新导航回到顶部；长表格页不再“导航后停在半空”。
  scrollBehavior(_to, _from, savedPosition) {
    return savedPosition ?? { top: 0 }
  },
})

installGuards(router)

export { routes, installGuards }
export default router
