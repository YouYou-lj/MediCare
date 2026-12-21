<template>
  <div class="data-toolbar">
    <div class="toolbar-left">
      <el-input
        v-if="searchPlaceholder"
        v-model="searchValue"
        :placeholder="searchPlaceholder"
        :aria-label="searchPlaceholder"
        clearable
        class="toolbar-search"
        @input="handleSearch"
        @clear="handleSearch"
        @compositionstart="composing = true"
        @compositionend="handleCompositionEnd"
      >
        <template #prefix>
          <el-icon><Search /></el-icon>
        </template>
      </el-input>
      <slot name="filters" />
    </div>
    <div class="toolbar-right">
      <el-button v-if="showRefresh" :icon="Refresh" @click="$emit('refresh')">
        刷新
      </el-button>
      <el-button v-if="showAdd" type="primary" :icon="Plus" :disabled="addDisabled" @click="$emit('add')">
        {{ addLabel }}
      </el-button>
      <slot name="extra" />
    </div>
  </div>
</template>

<script setup lang="ts">
import { ref, watch } from 'vue'
import { Search, Refresh, Plus } from '@element-plus/icons-vue'

interface Props {
  searchPlaceholder?: string
  searchModelValue?: string
  showRefresh?: boolean
  showAdd?: boolean
  addLabel?: string
  addDisabled?: boolean
}

const props = withDefaults(defineProps<Props>(), {
  searchPlaceholder: '',
  searchModelValue: '',
  showRefresh: false,
  showAdd: false,
  addLabel: '新增',
  addDisabled: false
})

const emit = defineEmits<{
  (e: 'update:searchModelValue', value: string): void
  (e: 'search', value: string): void
  (e: 'refresh'): void
  (e: 'add'): void
}>()

const searchValue = ref(props.searchModelValue)
// 中文输入法组词期间不触发业务搜索，组词结束再发一次，避免把拼音当成关键词查询
const composing = ref(false)

watch(() => props.searchModelValue, (val) => {
  searchValue.value = val
})

function handleSearch() {
  emit('update:searchModelValue', searchValue.value)
  if (composing.value) return
  emit('search', searchValue.value)
}

function handleCompositionEnd() {
  composing.value = false
  emit('search', searchValue.value)
}
</script>

<style scoped>
.data-toolbar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-wrap: wrap;
  gap: var(--space-md);
  margin-bottom: var(--space-lg);
  padding: var(--space-md) var(--space-lg);
  background: var(--bg-toolbar);
  border-radius: var(--radius-table);
  border: 1px solid var(--border-light);
}

.toolbar-left {
  display: flex;
  align-items: center;
  gap: var(--space-md);
  flex-wrap: wrap;
  flex: 1;
  min-width: 0;
}

.toolbar-right {
  display: flex;
  align-items: center;
  gap: var(--space-sm);
  flex-shrink: 0;
  flex-wrap: nowrap;
  white-space: nowrap;
}

.toolbar-search {
  width: 240px;
  max-width: 100%;
  flex-shrink: 1;
}

@media (max-width: 768px) {
  .data-toolbar {
    flex-direction: column;
    align-items: stretch;
  }
  .toolbar-left,
  .toolbar-right {
    width: 100%;
  }
  .toolbar-right {
    flex-wrap: wrap;
    white-space: normal;
    justify-content: flex-end;
  }
  .toolbar-search {
    width: 100%;
  }
}
</style>
