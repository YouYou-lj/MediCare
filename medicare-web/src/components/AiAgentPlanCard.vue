<template>
  <div class="ai-agent-plan" :class="`ai-agent-plan--${tone}`">
    <div class="ai-agent-plan__head">
      <span class="ai-agent-plan__tag">{{ tag }}</span>
      <span>{{ plan.title }}</span>
    </div>

    <p v-if="plan.summary" class="ai-agent-plan__summary">{{ plan.summary }}</p>

    <ol v-if="steps && steps.length" class="ai-agent-plan__steps">
      <li v-for="step in steps" :key="step.key" :class="`is-${step.status}`">
        <el-icon v-if="step.status === 'done'"><CircleCheck /></el-icon>
        <el-icon v-else-if="step.status === 'running'" class="is-loading"><Loading /></el-icon>
        <span v-else class="ai-agent-plan__dot" />
        <span>{{ step.title }}</span>
      </li>
    </ol>

    <div v-if="plan.result" class="ai-agent-result">
      <div class="ai-agent-result__head">
        <strong>{{ plan.result.title }}</strong>
        <span v-if="plan.result.found" class="ai-agent-result__badge">已找到</span>
        <span v-else class="ai-agent-result__badge ai-agent-result__badge--empty">未找到</span>
      </div>
      <p v-if="plan.result.message && plan.result.message !== plan.summary" class="ai-agent-result__message">{{ plan.result.message }}</p>
      <div v-if="hasTable" class="ai-agent-result__table-wrap">
        <table class="ai-agent-result__table">
          <thead>
            <tr>
              <th v-for="column in plan.result.columns" :key="column">{{ column }}</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="(row, rowIndex) in plan.result.rows" :key="rowIndex">
              <td v-for="(cell, cellIndex) in row" :key="cellIndex">{{ cell }}</td>
            </tr>
          </tbody>
        </table>
      </div>
      <div v-if="plan.suggestion" class="ai-agent-result__suggestion">
        <el-button size="small" type="primary" @click="emit('suggestion', plan.suggestion!.message)">
          {{ plan.suggestion.label }}
        </el-button>
      </div>
    </div>

    <div v-if="plan.question && !plan.result" class="ai-agent-plan__question">
      <el-icon><QuestionFilled /></el-icon>
      <span>{{ plan.question }}</span>
    </div>

    <div v-if="plan.choices?.length" class="ai-agent-choices">
      <button
        v-for="choice in plan.choices"
        :key="choice.actionId"
        type="button"
        class="ai-agent-choice"
        :title="choice.description"
        @click="emit('choice', choice)"
      >
        <strong>{{ choice.title }}</strong>
        <small>{{ choice.description }}</small>
      </button>
      <div v-if="plan.allowCustom" class="ai-agent-choice-custom">
        <button v-if="!customOpen" type="button" class="ai-agent-choice ai-agent-choice--other" @click="openCustom">
          其他（自己输入）
        </button>
        <template v-else>
          <el-input
            v-model="customText"
            size="small"
            maxlength="200"
            placeholder="请输入你的想法，例如：先查库存再决定要不要改"
            @keyup.enter="submitCustom"
          />
          <div class="ai-agent-choice-custom__actions">
            <el-button size="small" text @click="customOpen = false">取消</el-button>
            <el-button size="small" type="primary" :disabled="!customText.trim()" @click="submitCustom">
              提交
            </el-button>
          </div>
        </template>
      </div>
    </div>

    <div v-if="plan.taskType === 'CONFIRM_MEDICINE' && plan.candidates?.length" class="ai-agent-plan__candidates">
      <button
        v-for="candidate in plan.candidates"
        :key="candidate.id"
        type="button"
        class="ai-agent-plan__candidate"
        @click="emit('candidate', candidate.id)"
      >
        <strong>{{ candidate.name }}</strong>
        <small>{{ candidate.spec || '无规格' }} · 库存 {{ candidate.stock }} {{ candidate.unit || '' }}</small>
      </button>
    </div>

    <div v-if="state === 'planned' && canExecute" class="ai-agent-plan__actions">
      <el-button type="primary" @click="emit('visible')">
        {{ plan.createNewMedicine ? '确认新增' : '显示操作' }}
      </el-button>
      <el-button v-if="canSilent" @click="emit('silent')">隐式操作</el-button>
    </div>
    <div v-else-if="state === 'planned' && plan.result?.route" class="ai-agent-plan__actions">
      <el-button size="small" @click="emit('route', plan.result!.route!)">前往相关页面</el-button>
    </div>
    <div v-else-if="state && state !== 'planned' && plan.intent !== 'CHOICE'" class="ai-agent-plan__status">
      {{ stateText }}
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { CircleCheck, Loading, QuestionFilled } from '@element-plus/icons-vue'
import type { AiAgentChoice, AiAgentPlan, AiAgentStep } from '../types'

const props = defineProps<{
  plan: AiAgentPlan
  steps?: AiAgentStep[]
  state?: 'planned' | 'running' | 'done' | 'failed'
}>()

const emit = defineEmits<{
  visible: []
  silent: []
  candidate: [id: number]
  suggestion: [message: string]
  route: [route: string]
  choice: [choice: AiAgentChoice]
  custom: [text: string]
}>()

const customOpen = ref(false)
const customText = ref('')

function openCustom() {
  customOpen.value = true
}

function submitCustom() {
  const text = customText.value.trim()
  if (!text) return
  customOpen.value = false
  customText.value = ''
  emit('custom', text)
}

const tag = computed(() => {
  if (props.plan.intent === 'QUERY') return '查询结果'
  if (props.plan.intent === 'CLARIFY') return '需要补充'
  if (props.plan.intent === 'INFO') return '提示'
  if (props.plan.intent === 'SUGGEST') return '下一步'
  if (props.plan.intent === 'CONFIRM') return '确认药品'
  return 'AI 操作计划'
})

const tone = computed(() => {
  if (props.plan.intent === 'QUERY') return props.plan.result?.found ? 'query' : 'empty'
  if (props.plan.intent === 'CLARIFY' || props.plan.intent === 'INFO') return 'info'
  return 'action'
})

const stateText = computed(() => {
  if (props.state === 'running') return 'AI 正在执行…'
  if (props.state === 'done') return '操作已完成'
  if (props.state === 'failed') return '操作未完成，可重试或换一种说法'
  return ''
})

const canExecute = computed(() => {
  if (!props.plan.actionId) return false
  if (props.plan.intent !== 'ACTION') return false
  return (props.plan.allowedModes || []).includes('visible')
})

const canSilent = computed(() => (props.plan.allowedModes || []).includes('silent'))

const hasTable = computed(() => {
  const result = props.plan.result
  return !!result?.columns?.length && !!result?.rows?.length
})
</script>

<style scoped>
.ai-agent-plan {
  margin-top: 10px;
  padding: 12px;
  background: var(--bg-page);
  border: 1px solid var(--border-color);
  border-radius: 10px;
}

.ai-agent-plan--query {
  border-color: color-mix(in srgb, var(--color-primary) 30%, var(--border-color));
}

.ai-agent-plan--empty {
  border-color: color-mix(in srgb, var(--color-warning, #b88230) 40%, var(--border-color));
}

.ai-agent-plan__head {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 6px;
  font-size: var(--font-size-sm);
  font-weight: 600;
  color: var(--text-primary);
}

.ai-agent-plan__tag {
  padding: 1px 7px;
  font-size: 11px;
  font-weight: 500;
  color: var(--color-primary);
  background: var(--color-primary-light);
  border-radius: 999px;
  white-space: nowrap;
}

.ai-agent-plan__summary {
  margin: 0 0 8px;
  font-size: var(--font-size-sm);
  line-height: 1.6;
  color: var(--text-secondary);
  white-space: pre-wrap;
}

.ai-agent-plan__steps {
  margin: 0;
  padding: 0;
  list-style: none;
}

.ai-agent-plan__steps li {
  display: flex;
  align-items: center;
  gap: 7px;
  padding: 4px 0;
  font-size: var(--font-size-xs);
  color: var(--text-secondary);
}

.ai-agent-plan__steps li.is-done {
  color: var(--text-primary);
}

.ai-agent-plan__steps li.is-running {
  color: var(--color-primary);
}

.ai-agent-plan__steps li.is-failed {
  color: var(--color-danger);
}

.ai-agent-plan__dot {
  width: 6px;
  height: 6px;
  flex-shrink: 0;
  border-radius: 50%;
  background: var(--text-placeholder);
}

.ai-agent-plan__question {
  display: flex;
  align-items: flex-start;
  gap: 6px;
  padding: 8px 10px;
  font-size: var(--font-size-sm);
  color: var(--text-secondary);
  background: var(--bg-card);
  border: 1px dashed var(--border-color);
  border-radius: 8px;
}

.ai-agent-result {
  padding: 8px 10px;
  background: var(--bg-card);
  border: 1px solid var(--border-light, var(--border-color));
  border-radius: 8px;
}

.ai-agent-result__head {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: var(--font-size-sm);
  color: var(--text-primary);
}

.ai-agent-result__badge {
  padding: 0 6px;
  font-size: 11px;
  color: var(--color-success, #2f855a);
  background: color-mix(in srgb, var(--color-success, #2f855a) 12%, transparent);
  border-radius: 999px;
}

.ai-agent-result__badge--empty {
  color: var(--color-warning, #b88230);
  background: color-mix(in srgb, var(--color-warning, #b88230) 14%, transparent);
}

.ai-agent-result__message {
  margin: 4px 0 6px;
  font-size: var(--font-size-xs);
  line-height: 1.6;
  color: var(--text-muted);
  white-space: pre-wrap;
}

.ai-agent-result__table-wrap {
  max-height: 240px;
  overflow: auto;
  border: 1px solid var(--border-light, var(--border-color));
  border-radius: 6px;
}

.ai-agent-result__table {
  width: 100%;
  border-collapse: collapse;
  font-size: var(--font-size-xs);
  white-space: nowrap;
}

.ai-agent-result__table th,
.ai-agent-result__table td {
  padding: 5px 9px;
  text-align: left;
  border-bottom: 1px solid var(--border-light, var(--border-color));
}

.ai-agent-result__table th {
  position: sticky;
  top: 0;
  z-index: 1;
  color: var(--text-secondary);
  font-weight: 600;
  background: var(--bg-toolbar, var(--bg-page));
}

.ai-agent-result__table tbody tr:last-child td {
  border-bottom: none;
}

.ai-agent-result__suggestion {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-top: 8px;
  padding-top: 8px;
  border-top: 1px dashed var(--border-color);
  font-size: var(--font-size-xs);
  color: var(--text-secondary);
}

.ai-agent-plan__candidates {
  display: flex;
  flex-direction: column;
  gap: 6px;
  margin-top: 10px;
}

.ai-agent-plan__candidate {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 2px;
  padding: 8px 10px;
  text-align: left;
  cursor: pointer;
  background: var(--bg-card);
  border: 1px solid var(--border-color);
  border-radius: 8px;
}

.ai-agent-plan__candidate:hover {
  border-color: var(--color-primary);
}

.ai-agent-plan__candidate small {
  color: var(--text-muted);
  font-size: var(--font-size-xs);
}

.ai-agent-plan__actions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 10px;
}

.ai-agent-plan__status {
  margin-top: 8px;
  font-size: var(--font-size-xs);
  color: var(--text-muted);
}

.ai-agent-choices {
  display: grid;
  gap: 7px;
  margin-top: 10px;
}

.ai-agent-choice {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 2px;
  padding: 8px 10px;
  text-align: left;
  cursor: pointer;
  background: var(--bg-card);
  border: 1px solid var(--border-color);
  border-radius: 8px;
}

.ai-agent-choice:hover {
  border-color: var(--color-primary);
}

.ai-agent-choice strong {
  color: var(--text-primary);
  font-size: var(--font-size-sm);
}

.ai-agent-choice small {
  color: var(--text-muted);
  font-size: var(--font-size-xs);
  line-height: 1.5;
}

.ai-agent-choice--other {
  color: var(--color-primary);
  border-style: dashed;
}

.ai-agent-choice-custom {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.ai-agent-choice-custom__actions {
  display: flex;
  justify-content: flex-end;
  gap: 6px;
}
</style>
