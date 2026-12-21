<template>
  <el-dialog
    :model-value="modelValue"
    :title="`AI 操作 · ${plan?.title || '执行'}`"
    width="620px"
    :close-on-click-modal="false"
    :close-on-press-escape="!running"
    :show-close="!running"
    class="ai-operation-dialog"
    @update:model-value="emit('update:modelValue', $event)"
    @closed="emit('closed')"
  >
    <div v-if="plan" class="ai-operation">
      <div class="ai-operation__banner">
        <el-icon v-if="!ready" class="is-loading"><Loading /></el-icon>
        <el-icon v-else><EditPen /></el-icon>
        <span>{{ ready ? '请核对 AI 预填的内容后确认执行' : 'AI 正在准备操作…' }}</span>
      </div>

      <!-- 无字段动作（叫号）也要展示操作对象，避免用户不知道将操作谁。 -->
      <div v-if="!visibleFields.length && plan.targetName" class="ai-operation__summary">
        操作对象：{{ plan.targetName }}
      </div>

      <el-form v-if="visibleFields.length" label-width="96px" class="ai-operation__form" :class="{ 'is-ready': ready }">
        <el-form-item
          v-for="field in visibleFields"
          :key="field.name"
          :label="field.label"
          :required="field.required"
        >
          <template v-if="field.type === 'hidden'">{{ '' }}</template>
          <span v-else-if="!field.editable" class="ai-operation__readonly">{{ formValues[field.name] || '-' }}</span>
          <el-select
            v-else-if="field.type === 'enum'"
            :model-value="formValues[field.name]"
            :disabled="!ready"
            class="ai-operation__control"
            @update:model-value="updateField(field.name, $event)"
          >
            <el-option
              v-for="option in field.options || []"
              :key="option.value"
              :label="option.label"
              :value="option.value"
            />
          </el-select>
          <el-input-number
            v-else-if="field.type === 'integer' || field.type === 'decimal'"
            :model-value="toNumber(formValues[field.name])"
            :disabled="!ready"
            :precision="field.type === 'decimal' ? 2 : 0"
            :min="0"
            class="ai-operation__control"
            @update:model-value="updateField(field.name, $event)"
          />
          <el-date-picker
            v-else-if="field.type === 'date'"
            :model-value="formValues[field.name]"
            type="date"
            value-format="YYYY-MM-DD"
            :disabled="!ready"
            class="ai-operation__control"
            @update:model-value="updateField(field.name, $event)"
          />
          <el-input
            v-else
            :model-value="formValues[field.name]"
            :disabled="!ready"
            :type="field.type === 'textarea' ? 'textarea' : 'text'"
            :rows="field.type === 'textarea' ? 3 : undefined"
            :placeholder="field.placeholder"
            class="ai-operation__control"
            @update:model-value="updateField(field.name, $event)"
          />
          <div v-if="field.help && field.editable" class="ai-operation__help">{{ field.help }}</div>
        </el-form-item>
      </el-form>

      <ol v-if="steps && steps.length" class="ai-operation__steps">
        <li v-for="step in steps" :key="step.key" :class="`is-${step.status}`">
          <el-icon v-if="step.status === 'done'"><CircleCheck /></el-icon>
          <el-icon v-else-if="step.status === 'running'" class="is-loading"><Loading /></el-icon>
          <span v-else class="ai-agent-plan__dot" />
          <span>{{ step.title }}</span>
        </li>
      </ol>
    </div>
    <template #footer>
      <el-button :disabled="running" @click="emit('cancel')">取消</el-button>
      <el-button type="primary" :loading="running" :disabled="!ready || !valid" @click="confirm">
        确认执行
      </el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, reactive, watch } from 'vue'
import { CircleCheck, EditPen, Loading } from '@element-plus/icons-vue'
import type { AiAgentField, AiAgentPlan, AiAgentStep } from '../types'

const props = defineProps<{
  modelValue: boolean
  plan?: AiAgentPlan | null
  steps?: AiAgentStep[]
  ready: boolean
  running: boolean
}>()

const emit = defineEmits<{
  'update:modelValue': [value: boolean]
  confirm: [params: Record<string, unknown>]
  cancel: []
  closed: []
}>()

const formValues = reactive<Record<string, string>>({})

const fields = computed<AiAgentField[]>(() => props.plan?.fields || [])
const visibleFields = computed(() => fields.value.filter((field) => field.type !== 'hidden'))

function resetForm() {
  Object.keys(formValues).forEach((key) => delete formValues[key])
  for (const field of fields.value) {
    formValues[field.name] = field.value ?? ''
  }
}

watch(
  () => props.plan?.planId,
  () => resetForm(),
  { immediate: true },
)

const valid = computed(() => {
  return fields.value.every((field) => {
    if (!field.required) return true
    const value = formValues[field.name]
    return value !== undefined && value !== null && String(value).trim() !== ''
  })
})

function updateField(name: string, value: unknown) {
  formValues[name] = value === undefined || value === null ? '' : String(value)
}

function toNumber(value: string | undefined): number | undefined {
  if (value === undefined || value === null || String(value).trim() === '') return undefined
  const parsed = Number(value)
  return Number.isFinite(parsed) ? parsed : undefined
}

function confirm() {
  const params: Record<string, unknown> = {}
  for (const field of fields.value) {
    const value = formValues[field.name]
    if (value === undefined || value === null || String(value).trim() === '') continue
    params[field.name] = value
  }
  emit('confirm', params)
}
</script>

<style scoped>
.ai-operation__summary {
  padding: 9px 12px;
  margin-bottom: 12px;
  font-size: var(--font-size-sm);
  line-height: 1.6;
  color: var(--text-secondary);
  background: var(--bg-page);
  border: 1px dashed var(--border-color);
  border-radius: var(--radius-card);
  white-space: pre-wrap;
}

.ai-operation__banner {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 9px 12px;
  margin-bottom: 12px;
  font-size: var(--font-size-sm);
  color: var(--color-primary);
  background: var(--color-primary-light);
  border-radius: var(--radius-card);
}


:global(.ai-operation-dialog .el-dialog) {
  max-height: 92vh;
  display: flex;
  flex-direction: column;
}

:global(.ai-operation-dialog .el-dialog__body) {
  max-height: calc(92vh - 140px);
  overflow-y: auto;
}

.ai-operation__form {
  padding: 12px 6px 0 0;
}

.ai-operation__form :deep(.el-form-item) {
  margin-bottom: 14px;
}

.ai-operation__control {
  width: 100%;
}

.ai-operation__readonly {
  color: var(--text-primary);
  font-weight: 500;
}

.ai-operation__help {
  margin-top: 2px;
  font-size: 11px;
  line-height: 1.4;
  color: var(--text-muted);
}

.ai-operation__form:not(.is-ready) .ai-operation__readonly {
  opacity: 0.35;
}

.ai-operation__steps {
  margin: 6px 0 0;
  padding: 8px 2px 0;
  border-top: 1px solid var(--border-light, var(--border-color));
  list-style: none;
}

.ai-operation__steps li {
  display: flex;
  align-items: center;
  gap: 7px;
  padding: 4px 0;
  font-size: var(--font-size-xs);
  color: var(--text-secondary);
}

.ai-operation__steps li.is-done {
  color: var(--text-primary);
}

.ai-operation__steps li.is-running {
  color: var(--color-primary);
}

.ai-operation__steps li.is-failed {
  color: var(--color-danger);
}

.ai-agent-plan__dot {
  width: 6px;
  height: 6px;
  flex-shrink: 0;
  border-radius: 50%;
  background: var(--text-placeholder);
}
</style>
