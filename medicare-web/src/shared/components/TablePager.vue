<template>
  <div v-if="total > 0" class="table-pager" :data-testid="testId">
    <el-pagination
      background
      :current-page="page + 1"
      :page-size="size"
      :page-sizes="pageSizes"
      :total="total"
      :disabled="loading"
      :layout="layout"
      @current-change="handlePageChange"
      @size-change="handleSizeChange"
    />
  </div>
</template>

<script setup lang="ts">
/**
 * 服务端分页条。
 *
 * 与后端契约保持一致：对外 emit 的 `page` 是 **0 起**（Element Plus 内部是 1 起，只在本组件转换）。
 * 视图直接 `:page="list.page"`、`@update:page="list.setPage"` 即可，不需要各处再 ±1。
 */
withDefaults(
  defineProps<{
    /** 0 起页码（后端口径）。 */
    page: number
    size: number
    total: number
    pageSizes?: number[]
    loading?: boolean
    testId?: string
    /** Element Plus pagination layout；紧凑场景（如选择器）可去掉 sizes/jumper。 */
    layout?: string
  }>(),
  {
    pageSizes: () => [10, 20, 50, 100],
    loading: false,
    testId: 'table-pager',
    layout: 'total, sizes, prev, pager, next, jumper',
  },
)

const emit = defineEmits<{
  (e: 'update:page', value: number): void
  (e: 'update:size', value: number): void
}>()

function handlePageChange(value: number): void {
  emit('update:page', Math.max(value - 1, 0))
}

function handleSizeChange(value: number): void {
  emit('update:size', value)
}
</script>

<style scoped>
.table-pager {
  display: flex;
  justify-content: flex-end;
  flex-shrink: 0;
  max-width: 100%;
  overflow-x: auto;
  padding-top: var(--space-md, 12px);
}

.table-pager :deep(.el-pagination) {
  flex-wrap: wrap;
  justify-content: flex-end;
  row-gap: var(--space-sm, 8px);
  max-width: 100%;
}

@media (max-width: 768px) {
  .table-pager {
    justify-content: center;
  }
  .table-pager :deep(.el-pagination) {
    justify-content: center;
  }
  .table-pager :deep(.el-pagination__jump) {
    display: none;
  }
}
</style>
