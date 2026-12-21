/**
 * OpenAPI 生成产物占位文件 —— **请勿手改**。
 *
 * 由 `npm run gen:api`（内部调用根目录 `scripts/gen-api.sh`）生成：
 *
 *   npx openapi-typescript "$MEDICARE_API_URL/v3/api-docs" \
 *     -o medicare-web/src/shared/api/types.gen.ts
 *
 * 生成命令会整体覆盖本文件；在真实后端可用之前，这里只提供 `paths` / `components`
 * 等导出名的空壳，保证 `import type { paths, components } from '@/shared/api/types.gen'`
 * 这类代码能通过 `vue-tsc`（无可解析后端时不会产生“模块无导出”的二次错误）。
 *
 * 契约要求（SPEC §5.2 / §6.1）：前端业务 DTO 只能从这里导入；CI 校验
 * `git diff --exit-code src/shared/api/types.gen.ts`，手写修改会在门禁里失败。
 */

/** OpenAPI 路径表（生成后为每个端点提供类型）。 */
export type paths = Record<string, never>

/** OpenAPI 组件表（生成后提供 `schemas` 等分组）。 */
export interface components {
  schemas: Record<string, never>
  responses: Record<string, never>
  parameters: Record<string, never>
  requestBodies: Record<string, never>
  headers: Record<string, never>
  pathItems: Record<string, never>
}

/** OpenAPI webhooks 表。 */
export type webhooks = Record<string, never>

/** 由 `paths` 推导的操作集合。 */
export type operations = Record<string, never>

/** `$ref` 指向的外部组件。 */
export type external = Record<string, never>
