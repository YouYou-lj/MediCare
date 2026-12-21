// 兼容层：`main.ts` 仍从这里导入路由。
// 真实路由表/守卫在 `src/app/router/`；本文件不得再出现 `createRouter` 或第二份路由表。
export { default } from '../app/router'
export * from '../app/router'
