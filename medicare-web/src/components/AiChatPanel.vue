<template>
  <el-drawer
    :model-value="modelValue"
    size="min(880px, 96vw)"
    direction="rtl"
    :with-header="false"
    custom-class="ai-chat-drawer"
    @close="$emit('update:modelValue', false)"
  >
    <div class="ai-chat-wrapper">
      <div v-if="historyOpen" class="side-panel__backdrop" @click="historyOpen = false" />

      <!-- 会话历史 / 检索来源：覆盖式抽屉，默认收起 -->
      <aside class="side-panel" :class="{ open: historyOpen }">
        <div class="side-panel__header">
          <div class="side-panel__tabs">
            <button
              type="button"
              class="side-panel__tab"
              :class="{ active: activeSideTab === 'sessions' }"
              @click="activeSideTab = 'sessions'"
            >
              <el-icon><ChatLineRound /></el-icon>
              <span>会话</span>
              <span v-if="sessions.length > 0" class="side-panel__tab-badge">{{ sessions.length }}</span>
            </button>
            <button
              type="button"
              class="side-panel__tab"
              :class="{ active: activeSideTab === 'references' }"
              @click="activeSideTab = 'references'"
            >
              <el-icon><Link /></el-icon>
              <span>检索</span>
              <span v-if="currentReferences.length > 0" class="side-panel__tab-badge">{{ currentReferences.length }}</span>
            </button>
          </div>
          <el-button
            class="side-panel__close"
            circle
            text
            :icon="Close"
            aria-label="收起历史"
            @click="historyOpen = false"
          />
        </div>

        <div class="side-panel__body">
          <div v-show="activeSideTab === 'sessions'" class="side-panel__section">
            <el-button class="side-panel__new" type="primary" :icon="Plus" @click="createNewSession">
              新会话
            </el-button>

            <div class="side-panel__batch">
              <el-button text size="small" @click="toggleBatchMode">
                {{ batchMode ? '退出批量' : '批量删除' }}
              </el-button>
              <template v-if="batchMode">
                <el-checkbox
                  :model-value="allSelected"
                  :indeterminate="someSelected && !allSelected"
                  @change="toggleSelectAll"
                >
                  全选
                </el-checkbox>
                <el-button
                  size="small"
                  type="danger"
                  :disabled="selectedSessionIds.length === 0"
                  :loading="batchDeleting"
                  @click="removeSelectedSessions"
                >
                  删除（{{ selectedSessionIds.length }}）
                </el-button>
              </template>
            </div>

            <div v-if="sessions.length === 0" class="side-panel__empty">
              <el-icon class="side-panel__empty-icon"><ChatLineRound /></el-icon>
              <p>暂无历史会话</p>
              <span>提问后会自动保存在这里</span>
            </div>

            <div
              v-for="s in sessions"
              :key="s.id"
              class="session-item"
              :class="{ active: currentSession?.id === s.id, 'is-batch': batchMode }"
              @click="batchMode ? toggleSessionSelection(s.id) : selectSession(s)"
            >
              <el-checkbox
                v-if="batchMode"
                class="session-item__check"
                :model-value="selectedSessionIds.includes(s.id)"
                @click.stop
                @change="toggleSessionSelection(s.id)"
              />
              <el-icon v-else class="session-item__icon"><ChatLineRound /></el-icon>
              <div class="session-item__info">
                <div class="session-item__title" :title="s.title">{{ s.title || '新会话' }}</div>
                <div class="session-item__time">{{ formatSessionTime(s.updateTime) }}</div>
              </div>
              <el-icon
                v-if="!batchMode"
                class="session-item__delete"
                title="删除会话"
                @click.stop="removeSession(s)"
              >
                <Delete />
              </el-icon>
            </div>

            <div v-if="hasMoreSessions" class="side-panel__more">
              <el-button text size="small" :loading="sessionsLoading" @click="loadMoreSessions">
                加载更早会话
              </el-button>
            </div>
          </div>

          <div v-show="activeSideTab === 'references'" class="side-panel__section">
            <div v-if="currentReferences.length === 0" class="side-panel__empty">
              <el-icon class="side-panel__empty-icon"><Document /></el-icon>
              <p>暂无检索来源</p>
              <span>回答引用知识库时会显示在这里</span>
            </div>

            <div
              v-for="(ref, idx) in currentReferences"
              :key="ref.id || idx"
              class="ref-item"
              :class="{ 'ref-item--locked': ref.locked }"
              :title="ref.locked ? '该来源需要更高权限，无法预览' : ''"
              @click="openReference(ref)"
            >
              <el-icon class="ref-item__icon" :class="{ 'ref-item__icon--locked': ref.locked }">
                <Lock v-if="ref.locked" />
                <Document v-else />
              </el-icon>
              <div class="ref-item__info">
                <div class="ref-item__title" :title="ref.title">{{ ref.title || '未命名来源' }}</div>
                <div class="ref-item__type">{{ ref.locked ? '受限文档' : (ref.type || 'reference') }}</div>
              </div>
              <el-icon v-if="ref.locked" class="ref-item__lock"><Lock /></el-icon>
            </div>
          </div>
        </div>
      </aside>

      <!-- 中间：AI 聊天面板 -->
      <div class="ai-chat">
        <header class="ai-chat__header">
          <div class="ai-chat__brand">
            <div class="ai-chat__mark" aria-hidden="true">
              <el-icon><Service /></el-icon>
            </div>
            <h3 class="ai-chat__title">MediCare AI 助手</h3>
          </div>
          <div class="ai-chat__header-actions">
            <el-button
              v-if="currentReferences.length > 0"
              class="ai-chat__header-action"
              text
              size="small"
              :icon="Link"
              @click="openHistory('references')"
            >
              引用 {{ currentReferences.length }}
            </el-button>
            <el-button
              class="ai-chat__header-action"
              text
              size="small"
              :icon="Clock"
              @click="openHistory('sessions')"
            >
              历史
            </el-button>
            <el-button
              class="ai-chat__close"
              circle
              text
              :icon="Close"
              aria-label="关闭 AI 助手"
              @click="$emit('update:modelValue', false)"
            />
          </div>
        </header>

        <div ref="messageListRef" class="ai-chat__messages">
          <div v-if="messages.length === 0" class="ai-chat__empty">
            <div class="ai-chat__empty-mark" aria-hidden="true">
              <el-icon :size="26"><Service /></el-icon>
            </div>
            <h4 class="ai-chat__empty-title">需要我帮你处理什么？</h4>
            <p class="ai-chat__empty-desc">
              可以询问挂号、接诊、处方、库存等操作流程，也可以基于知识库文档回答。
            </p>

            <div v-if="reminders.length > 0" class="ai-chat__reminders">
              <div class="ai-chat__reminders-label">工作提醒</div>
              <button
                v-for="reminder in reminders"
                :key="reminder.code"
                type="button"
                class="ai-chat__reminder"
                @click="goReminder(reminder.route)"
              >
                <span class="ai-chat__reminder-dot" :class="`ai-chat__reminder-dot--${reminder.level || 'info'}`" />
                <span class="ai-chat__reminder-body">
                  <strong>{{ reminder.title }}</strong>
                  <small>{{ reminder.detail }}</small>
                </span>
                <span class="ai-chat__reminder-action">
                  {{ reminder.actionLabel || '查看' }}
                  <el-icon><ArrowRight /></el-icon>
                </span>
              </button>
            </div>

            <div class="ai-chat__suggestions">
              <button
                v-for="item in quickPrompts"
                :key="item"
                type="button"
                class="ai-chat__suggestion"
                @click="fillPrompt(item)"
              >
                <span>{{ item }}</span>
                <el-icon><ArrowRight /></el-icon>
              </button>
            </div>
          </div>
          <div v-if="messagePage > 0" class="ai-chat__more">
            <el-button text size="small" :loading="messagesLoading" @click="loadEarlierMessages">
              加载更早消息
            </el-button>
          </div>
          <div
            v-for="message in messages"
            :key="message.id"
            class="ai-chat__message"
            :class="`ai-chat__message--${message.role}`"
          >
            <div class="ai-chat__avatar">
              <el-icon>
                <component :is="message.role === 'user' ? 'User' : 'Service'" />
              </el-icon>
            </div>
            <div class="ai-chat__bubble">
              <div v-if="message.file" class="ai-chat__file-tag">
                <el-icon><Document /></el-icon>
                <span :title="message.file.filename">{{ message.file.filename }}</span>
              </div>
              <div
                v-if="message.role === 'assistant' && message.content"
                class="ai-chat__content ai-chat__content--markdown"
                v-html="renderMarkdown(message.content)"
              />
              <div v-else-if="message.content" class="ai-chat__content">{{ message.content }}</div>
              <div v-else class="ai-chat__content ai-chat__content--thinking">
                <el-icon class="is-loading"><Loading /></el-icon>
                <span>AI 思考中······</span>
              </div>
              <AiAgentPlanCard
                v-if="message.agentPlan"
                :plan="message.agentPlan"
                :steps="message.agentSteps"
                :state="message.agentState"
                @visible="openVisibleOperation(message)"
                @silent="runSilentOperation(message)"
                @candidate="selectAgentCandidate(message, $event)"
                @suggestion="handleAgentSuggestion"
                @route="handleAgentRoute"
                @choice="selectAgentChoice(message, $event)"
                @custom="handleAgentCustom(message, $event)"
              />

              <div v-if="message.followUp && !message.agentPlan" class="ai-chat__followup">
                <p class="ai-chat__followup-question">{{ message.followUp.question }}</p>
                <div class="ai-chat__followup-actions">
                  <el-button
                    type="primary"
                    size="small"
                    :disabled="loading || isTyping"
                    @click="replyFollowUp(message, '需要')"
                  >
                    需要，带我去
                  </el-button>
                  <el-button size="small" :disabled="loading || isTyping" @click="replyFollowUp(message, '不需要')">
                    不需要
                  </el-button>
                </div>
              </div>

              <div v-if="message.meta" class="ai-chat__meta">
                <span>{{ message.meta }}</span>
                <div v-if="message.references && message.references.length > 0" class="ai-chat__refs">
                  <span class="ai-chat__refs-label">来源：</span>
                  <button
                    v-for="(ref, idx) in message.references"
                    :key="ref.id || idx"
                    type="button"
                    class="ai-chat__ref-link"
                    :class="{ 'ai-chat__ref-link--locked': ref.locked }"
                    :title="ref.locked ? '该来源需要更高权限，无法预览' : ''"
                    :aria-label="`查看引用来源 ${idx + 1}：${ref.title || '未命名来源'}`"
                    @click.stop="openReference(ref)"
                  >
                    <el-icon v-if="ref.locked"><Lock /></el-icon>
                    [{{ idx + 1 }}] {{ ref.title || '未命名来源' }}
                  </button>
                </div>
              </div>
              <div v-if="message.role === 'assistant' && message.content" class="ai-chat__message-actions">
                <button type="button" class="ai-chat__action" @click="copyMessage(message)">
                  <el-icon><CopyDocument /></el-icon>
                  <span>复制</span>
                </button>
                <button
                  type="button"
                  class="ai-chat__action"
                  :disabled="loading || isTyping"
                  @click="regenerate(message)"
                >
                  <el-icon><RefreshRight /></el-icon>
                  <span>重新生成</span>
                </button>
              </div>
            </div>
          </div>
        </div>

        <footer class="ai-chat__footer">
          <div v-if="uploadedFile" class="ai-chat__uploaded-file-bar">
            <div class="ai-chat__uploaded-file" :class="{ 'ai-chat__uploaded-file--parsing': uploadedFile.parsing }">
              <el-icon v-if="uploadedFile.parsing" class="is-loading"><Loading /></el-icon>
              <el-icon v-else><Document /></el-icon>
              <span class="ai-chat__uploaded-name" :title="uploadedFile.filename">
                {{ uploadedFile.parsing ? `正在解析《${uploadedFile.filename}》…` : `已就绪《${uploadedFile.filename}》` }}
              </span>
              <span v-if="!uploadedFile.parsing" class="ai-chat__uploaded-meta">{{ uploadedFile.chunkCount }} 个分块</span>
              <button
                v-if="!uploadedFile.parsing"
                type="button"
                class="ai-chat__uploaded-close"
                :aria-label="`移除已上传文件 ${uploadedFile.filename}`"
                @click="removeUploadedFile"
              >
                <el-icon><Close /></el-icon>
              </button>
            </div>
          </div>
          <div class="ai-chat__composer">
            <el-input
              v-model="input"
              type="textarea"
              :rows="2"
              resize="none"
              maxlength="1000"
              show-word-limit
              :placeholder="uploadedFile ? '请输入关于该文件的问题，例如：请总结这份文档的核心内容' : '请输入想咨询的问题，例如：如何完成挂号到取药流程？'"
              @keydown.enter.exact="handleComposerEnter"
            />
            <div class="ai-chat__actions">
              <div class="ai-chat__actions-left">
                <el-upload
                  :auto-upload="false"
                  :show-file-list="false"
                  accept=".docx,.pdf,.md"
                  :disabled="uploadDisabled"
                  @change="handleFileUpload"
                >
                  <el-button
                    class="ai-chat__upload-btn"
                    :icon="Upload"
                    :loading="uploadedFile?.parsing"
                    :disabled="uploadDisabled"
                    type="primary"
                    plain
                    size="small"
                  >
                    添加文件
                  </el-button>
                </el-upload>
                <span class="ai-chat__hint">Enter 发送 · Shift + Enter 换行</span>
              </div>
              <el-button
                v-if="loading || isTyping"
                class="ai-chat__stop"
                type="danger"
                plain
                :icon="VideoPause"
                @click="stopGenerating"
              >
                停止生成
              </el-button>
              <el-button
                v-else
                class="ai-chat__send"
                type="primary"
                :icon="Position"
                :disabled="!input.trim()"
                @click="sendMessage"
              >
                发送
              </el-button>
            </div>
          </div>
        </footer>
      </div>

      <!-- 引用内容预览弹窗（只读） -->
      <el-dialog
        v-model="previewVisible"
        :title="previewTitle"
        width="700px"
        top="8vh"
        :close-on-click-modal="true"
        class="ref-preview-dialog"
      >
        <div class="ref-preview-content" v-html="renderPreviewMarkdown(previewContent)" />
        <template #footer>
          <el-button @click="previewVisible = false">关闭</el-button>
        </template>
      </el-dialog>

      <AiAgentOperationDialog
        v-model="operationVisible"
        :plan="operationMessage?.agentPlan"
        :steps="operationMessage?.agentSteps"
        :ready="operationReady"
        :running="operationRunning"
        @confirm="confirmVisibleOperation"
        @cancel="cancelVisibleOperation"
        @closed="operationMessage = null"
      />

    </div>
  </el-drawer>
</template>

<script setup lang="ts">
import { nextTick, ref, computed, onMounted, reactive, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import MarkdownIt from 'markdown-it'
import AiAgentPlanCard from './AiAgentPlanCard.vue'
import AiAgentOperationDialog from './AiAgentOperationDialog.vue'
import {
  Close, Loading, Service, ArrowRight, Link, Document, User, Plus, Delete, ChatLineRound, Upload, Clock, Lock,
  CopyDocument, RefreshRight, VideoPause, Position, CircleCheck
} from '@element-plus/icons-vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import dayjs from 'dayjs'
import {
  chooseAgentAction, confirmAgentMedicine, createAiChat, createAiChatStream, executeAgentTask,
  fetchAiReminders, fetchChatSessions, fetchChatMessages, deleteChatSession, deleteChatSessions,
  planAgentTask,
} from '../api/ai'
import { createAssistantKnowledgeDocument, fetchKnowledgeDocumentPreview } from '../api/knowledge'
import { notifyDataChanged } from '../composables/useDataChange'
import type { AiAgentChoice, AiAgentPlan, AiAgentStep, AiChatSession, AiChatMessage, AiFollowUp, AiReference, AiReminder } from '../types'

interface ChatMessage {
  id: string
  role: 'user' | 'assistant'
  content: string
  thinking?: boolean
  /** 触发本轮回答的用户输入，用于重新生成。 */
  sourceText?: string
  meta?: string
  references?: Reference[]
  agentPlan?: AiAgentPlan
  agentSteps?: AiAgentStep[]
  agentState?: 'planned' | 'running' | 'done' | 'failed'
  agentMode?: 'visible' | 'silent'
  /** 普通回答完成后的下一步意图建议。 */
  followUp?: AiFollowUp | null
  file?: {
    filename: string
    sourcePath: string
  }
}

interface Reference {
  id?: string
  type?: string
  title?: string
  locked?: boolean
  sensitivity?: string
}

interface UploadedFile {
  filename: string
  sourcePath: string
  chunkCount: number
  parsing: boolean
}

const props = defineProps<{
  modelValue: boolean
}>()

const emit = defineEmits<{
  (e: 'update:modelValue', value: boolean): void
}>()

const route = useRoute()
const router = useRouter()
const input = ref('')
const loading = ref(false)
const isTyping = ref(false)
const sessions = ref<AiChatSession[]>([])
const currentSession = ref<AiChatSession | null>(null)
const sessionId = ref(generateSessionKey())
const messageListRef = ref<HTMLElement>()
const activeSideTab = ref<'sessions' | 'references'>('sessions')
const reminders = ref<AiReminder[]>([])
const historyOpen = ref(false)
const previewVisible = ref(false)
const previewTitle = ref('')
const previewContent = ref('')
const operationVisible = ref(false)
const operationMessage = ref<ChatMessage | null>(null)
const operationReady = ref(false)
const operationRunning = ref(false)
const markdown = new MarkdownIt({
  // 模型回答与知识库引用属于不可信内容，禁用原始 HTML 避免 v-html 注入脚本
  html: false,
  linkify: true,
  breaks: true
})
const previewMarkdown = new MarkdownIt({
  html: false,
  linkify: true,
  breaks: true
})

const uploadedFile = ref<UploadedFile | null>(null)

/** 解析或发送过程中禁止重复上传。 */
const uploadDisabled = computed(
  () => uploadedFile.value?.parsing || loading.value || isTyping.value,
)

/* ===== 会话/消息服务端分页 ===== */
const SESSION_PAGE_SIZE = 20
const MESSAGE_PAGE_SIZE = 50
const sessionsLoading = ref(false)
const batchMode = ref(false)
const selectedSessionIds = ref<number[]>([])
const batchDeleting = ref(false)
const allSelected = computed(() => sessions.value.length > 0
  && selectedSessionIds.value.length === sessions.value.length)
const someSelected = computed(() => selectedSessionIds.value.length > 0)
const sessionsPage = ref(0)
const sessionsTotal = ref(0)
const messagesLoading = ref(false)
const messagePage = ref(0)
const hasMoreSessions = computed(
  () => (sessionsPage.value + 1) * SESSION_PAGE_SIZE < sessionsTotal.value,
)

// 流式输出状态
let textBuffer = ''
let displayBuffer = ''
let typingTimer: ReturnType<typeof setTimeout> | null = null
let currentAssistantMsg: ChatMessage | null = null
let isRevealing = false
let thinkTimer: ReturnType<typeof setTimeout> | null = null
let activeController: AbortController | null = null
// 历史消息请求的版本号：切换会话、新建会话或开始发送新消息都会递增值，
// 用于丢弃迟到的历史响应，避免它覆盖用户刚发出的消息与操作计划。
let historyLoadToken = 0

const messages = ref<ChatMessage[]>([])

const currentReferences = computed<Reference[]>(() => {
  const lastAssistant = messages.value
    .filter(m => m.role === 'assistant')
    .pop()
  const refs = lastAssistant?.references || []
  // 按 id 去重，同文档不同分块合并为一条
  const seen = new Set<string>()
  return refs.filter(r => {
    const key = r.id || r.title || ''
    if (!key || seen.has(key)) return false
    seen.add(key)
    return true
  })
})

const quickPrompts = [
  '如何完成挂号到取药流程？',
  '药品库存预警如何处理？',
  '医生工作站怎么写病历？',
  '怎样为患者预约挂号？'
]

onMounted(() => {
  loadReminders()
  loadSessions().then(() => {
    if (!currentSession.value) {
      createNewSession(false)
    }
  })
})

watch(
  () => props.modelValue,
  (open) => {
    if (open) loadReminders()
  },
)

function openHistory(tab: 'sessions' | 'references') {
  activeSideTab.value = tab
  historyOpen.value = true
}

async function loadReminders() {
  try {
    const res = await fetchAiReminders()
    reminders.value = res.data || []
  } catch {
    reminders.value = []
  }
}

function goReminder(routePath?: string) {
  if (!routePath) return
  emit('update:modelValue', false)
  router.push(routePath)
}

function generateSessionKey() {
  return `chat-${Date.now()}-${Math.random().toString(36).slice(2, 6)}`
}

async function loadSessions(autoSelect = true) {
  sessionsLoading.value = true
  try {
    const res = await fetchChatSessions({ page: 0, size: SESSION_PAGE_SIZE })
    sessions.value = res.data.items
    sessionsPage.value = 0
    sessionsTotal.value = res.data.total
    if (autoSelect && !currentSession.value && sessions.value.length > 0) {
      await selectSession(sessions.value[0])
    }
  } catch {
    sessions.value = []
    sessionsTotal.value = 0
  } finally {
    sessionsLoading.value = false
  }
}

async function loadMoreSessions() {
  if (sessionsLoading.value || !hasMoreSessions.value) return
  sessionsLoading.value = true
  try {
    const nextPage = sessionsPage.value + 1
    const res = await fetchChatSessions({ page: nextPage, size: SESSION_PAGE_SIZE })
    sessions.value = [...sessions.value, ...res.data.items]
    sessionsPage.value = nextPage
    sessionsTotal.value = res.data.total
  } catch {
    // 保持已加载的会话，用户可重试。
  } finally {
    sessionsLoading.value = false
  }
}

function mapServerMessages(list: AiChatMessage[]): ChatMessage[] {
  return list.map(m => ({
    id: String(m.id),
    role: m.role as 'user' | 'assistant',
    content: m.content,
    references: m.references || []
  }))
}

async function selectSession(session: AiChatSession) {
  const token = ++historyLoadToken
  currentSession.value = session
  sessionId.value = session.sessionKey
  historyOpen.value = false
  messages.value = []
  stopTyping()
  loading.value = false
  isTyping.value = false
  messagePage.value = 0

  try {
    // 消息按 createTime 升序：先取第 0 页拿 totalPages，再取最后一页展示最新对话；
    // 「加载更早消息」向前翻，避免一次把整段会话拉进浏览器。
    const first = await fetchChatMessages(session.id, { page: 0, size: MESSAGE_PAGE_SIZE })
    if (token !== historyLoadToken) return
    const lastPage = Math.max(first.data.totalPages - 1, 0)
    const pageData =
      lastPage === 0
        ? first
        : await fetchChatMessages(session.id, { page: lastPage, size: MESSAGE_PAGE_SIZE })
    if (token !== historyLoadToken) return
    messagePage.value = lastPage
    messages.value = mapServerMessages(pageData.data.items)
  } catch {
    if (token === historyLoadToken) messages.value = []
  }
  await scrollToBottom()
}

async function loadEarlierMessages() {
  if (!currentSession.value || messagePage.value <= 0 || messagesLoading.value) return
  const token = historyLoadToken
  const sessionIdAtStart = currentSession.value.id
  messagesLoading.value = true
  try {
    const target = messagePage.value - 1
    const res = await fetchChatMessages(sessionIdAtStart, {
      page: target,
      size: MESSAGE_PAGE_SIZE,
    })
    if (token !== historyLoadToken || currentSession.value?.id !== sessionIdAtStart) return
    messages.value = [...mapServerMessages(res.data.items), ...messages.value]
    messagePage.value = target
  } catch {
    // 保留当前消息，用户可重试。
  } finally {
    messagesLoading.value = false
  }
}

function createNewSession(clearInput = true) {
  historyLoadToken++
  currentSession.value = null
  sessionId.value = generateSessionKey()
  messages.value = []
  messagePage.value = 0
  if (clearInput) input.value = ''
  stopTyping()
  activeSideTab.value = 'sessions'
  historyOpen.value = false
}

function toggleBatchMode() {
  batchMode.value = !batchMode.value
  if (!batchMode.value) selectedSessionIds.value = []
}

function toggleSessionSelection(id: number) {
  selectedSessionIds.value = selectedSessionIds.value.includes(id)
    ? selectedSessionIds.value.filter(item => item !== id)
    : [...selectedSessionIds.value, id]
}

function toggleSelectAll(value: boolean | string | number) {
  selectedSessionIds.value = value ? sessions.value.map(item => item.id) : []
}

async function removeSelectedSessions() {
  const ids = [...selectedSessionIds.value]
  if (ids.length === 0 || batchDeleting.value) return
  try {
    await ElMessageBox.confirm(
      `确定删除选中的 ${ids.length} 个会话？历史消息将无法恢复。`,
      '批量删除',
      { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  batchDeleting.value = true
  try {
    const res = await deleteChatSessions(ids)
    if (currentSession.value && ids.includes(currentSession.value.id)) {
      createNewSession()
    }
    selectedSessionIds.value = []
    batchMode.value = false
    await loadSessions()
    if (!currentSession.value) createNewSession()
    ElMessage.success(`已删除 ${res.data} 个会话`)
  } finally {
    batchDeleting.value = false
  }
}

async function removeSession(session: AiChatSession) {
  try {
    await ElMessageBox.confirm('确定删除该会话？历史消息将无法恢复。', '提示', { type: 'warning' })
    await deleteChatSession(session.id)
    if (currentSession.value?.id === session.id) {
      createNewSession()
    }
    await loadSessions()
    if (!currentSession.value) {
      createNewSession()
    }
    ElMessage.success('删除成功')
  } catch {
    // 取消删除或删除失败时忽略（失败由 axios 拦截器提示）。
  }
}

function formatSessionTime(time?: string) {
  return time ? dayjs(time).format('MM-DD HH:mm') : ''
}

function fillPrompt(text: string) {
  input.value = text
}

async function handleFileUpload(file: any) {
  const raw = file?.raw
  if (!raw) return
  const filename = raw.name || '上传文件'
  const lower = filename.toLowerCase()
  if (!lower.endsWith('.docx') && !lower.endsWith('.pdf') && !lower.endsWith('.md')) {
    ElMessage.warning('仅支持 docx、pdf、md 格式的文件')
    return
  }
  if (uploadedFile.value?.parsing || loading.value || isTyping.value) {
    ElMessage.warning('请等待当前操作完成后再上传')
    return
  }

  uploadedFile.value = { filename, sourcePath: '', chunkCount: 0, parsing: true }
  try {
    const form = new FormData()
    form.append('file', raw)
    const res = await createAssistantKnowledgeDocument(form)
    const data = res.data
    uploadedFile.value = {
      filename: data.filename,
      sourcePath: data.sourcePath,
      chunkCount: data.chunkCount,
      parsing: false
    }
  } catch (error: any) {
    uploadedFile.value = null
    const msg = error?.response?.data?.message || error?.message || '文件上传失败'
    ElMessage.error(msg)
  }
}

function removeUploadedFile() {
  uploadedFile.value = null
}

function startTyping(assistantMessage: ChatMessage) {
  if (isRevealing) return
  currentAssistantMsg = assistantMessage
  isRevealing = true
  isTyping.value = true
  displayBuffer = ''

  async function revealNext() {
    if (!currentAssistantMsg || !isRevealing) return

    const targetLen = textBuffer.length
    const currentLen = displayBuffer.length

    if (currentLen < targetLen) {
      const remaining = targetLen - currentLen
      const chunkSize = Math.max(5, Math.floor(Math.random() * Math.min(30, remaining)) + 1)
      displayBuffer = textBuffer.substring(0, currentLen + chunkSize)
      currentAssistantMsg.content = displayBuffer

      await nextTick()
      scrollToBottom()

      const delay = 30 + Math.random() * 70
      typingTimer = setTimeout(() => revealNext(), Math.round(delay))
    } else if (loading.value) {
      typingTimer = setTimeout(() => revealNext(), 50)
    } else {
      typingTimer = null
      isRevealing = false
      currentAssistantMsg = null
      isTyping.value = false
      textBuffer = ''
      displayBuffer = ''
    }
  }

  revealNext()
}

function stopTyping() {
  if (typingTimer) {
    clearTimeout(typingTimer)
    typingTimer = null
  }
  if (thinkTimer) {
    clearTimeout(thinkTimer)
    thinkTimer = null
  }
  if (currentAssistantMsg && textBuffer) {
    currentAssistantMsg.content = textBuffer
  }
  isRevealing = false
  currentAssistantMsg = null
  isTyping.value = false
  textBuffer = ''
  displayBuffer = ''
}


function wait(milliseconds: number) {
  return new Promise((resolve) => setTimeout(resolve, milliseconds))
}

function resetAgentSteps(message: ChatMessage) {
  message.agentSteps?.forEach((step) => { step.status = 'pending' })
}

async function requestAgentPlan(userInput: string, assistant: ChatMessage): Promise<AiAgentPlan | null | undefined> {
  try {
    const res = await planAgentTask(userInput, currentSession.value?.sessionKey || sessionId.value)
    if (!res.data) {
      assistant.thinking = false
      return null
    }
    const plan = res.data
    assistant.thinking = false
    assistant.content = plan.summary
    assistant.agentPlan = plan
    assistant.agentSteps = plan.steps.map((step) => ({ ...step, status: 'pending' as const }))
    assistant.agentState = 'planned'
    if (plan.sessionId) {
      sessionId.value = plan.sessionId
      await loadSessions(false)
      currentSession.value = sessions.value.find((item) => item.sessionKey === plan.sessionId) || currentSession.value
    }
    await scrollToBottom()
    return plan
  } catch (error: any) {
    const msg = error?.response?.data?.message || error?.message || '当前操作不可用'
    if (msg.includes('AI 服务暂时不可用') || msg.includes('AI 服务未')) {
      assistant.thinking = false
      return null
    }
    assistant.thinking = false
    assistant.agentState = 'failed'
    assistant.content = `无法执行该操作：${msg}`
    ElMessage.error(msg)
    loading.value = false
    await scrollToBottom()
    return undefined
  }
}

async function selectAgentCandidate(message: ChatMessage, medicineId: number) {
  const plan = message.agentPlan
  if (!plan) return
  try {
    const res = await confirmAgentMedicine(plan.planId, medicineId)
    message.agentPlan = res.data
    message.agentSteps = res.data.steps.map((step) => ({ ...step, status: 'pending' as const }))
    message.agentState = 'planned'
    message.content = res.data.summary
    await scrollToBottom()
  } catch (error: any) {
    ElMessage.error(error?.response?.data?.message || error?.message || '确认药品失败')
  }
}

async function selectAgentChoice(message: ChatMessage, choice: AiAgentChoice) {
  if (!choice?.actionId || loading.value || isTyping.value) return
  loading.value = true
  try {
    const res = await chooseAgentAction(
      choice.actionId,
      choice.params,
      choice.message,
      currentSession.value?.sessionKey || sessionId.value,
    )
    const plan = res.data
    message.agentPlan = plan
    message.agentSteps = plan.steps.map(step => ({ ...step, status: 'pending' as const }))
    message.agentState = 'planned'
    message.content = plan.summary
    if (plan.sessionId) {
      sessionId.value = plan.sessionId
      await loadSessions(false)
      currentSession.value = sessions.value.find(item => item.sessionKey === plan.sessionId) || currentSession.value
    }
    await scrollToBottom()
  } catch (error: any) {
    ElMessage.error(error?.response?.data?.message || error?.message || '生成操作失败')
  } finally {
    loading.value = false
  }
}

async function handleAgentCustom(message: ChatMessage, text: string) {
  if (!text?.trim() || loading.value || isTyping.value) return
  message.agentState = 'planned'
  input.value = text.trim()
  await sendMessage()
}

async function openVisibleOperation(message: ChatMessage) {
  if (!message.agentPlan) return
  operationMessage.value = message
  operationReady.value = false
  operationRunning.value = false
  operationVisible.value = true
  message.agentState = 'running'
  await markPreparationSteps(message, 2)
  operationReady.value = true
}

/** 逐条点亮计划里的准备步骤；执行最后一步由后端真正落库后回填。 */
async function markPreparationSteps(message: ChatMessage, count: number) {
  const steps = message.agentSteps || []
  for (const step of steps.slice(0, count)) {
    step.status = 'running'
    await wait(280)
    step.status = 'done'
  }
}

function cancelVisibleOperation() {
  if (operationRunning.value) return
  if (operationMessage.value?.agentState === 'running') {
    operationMessage.value.agentState = 'planned'
    resetAgentSteps(operationMessage.value)
  }
  operationVisible.value = false
  operationMessage.value = null
}

async function executePlan(
  message: ChatMessage,
  mode: 'visible' | 'silent',
  params?: Record<string, unknown>,
) {
  const plan = message.agentPlan
  if (!plan) return
  message.agentMode = mode
  message.agentState = 'running'
  try {
    const res = await executeAgentTask(plan.planId, mode, plan.sessionId, params)
    message.agentSteps = res.data.steps
    message.agentState = 'done'
    message.content = `${message.content}\n\n${res.data.message}`
    notifyDataChanged(res.data.affectedDomains || [])
    ElMessage.success(res.data.message)
  } catch (error: any) {
    message.agentState = 'failed'
    const msg = error?.response?.data?.message || error?.message || '操作失败'
    message.content = `${message.content}\n\n操作失败：${msg}`
    ElMessage.error(msg)
  }
}

async function confirmVisibleOperation(params: Record<string, unknown>) {
  if (!operationMessage.value) return
  operationRunning.value = true
  await executePlan(operationMessage.value, 'visible', params)
  operationRunning.value = false
  operationVisible.value = false
  operationMessage.value = null
}

async function runSilentOperation(message: ChatMessage) {
  try {
    await ElMessageBox.confirm(
      `AI 将直接执行「${message.agentPlan?.title || '该操作'}」并写入系统，是否继续？`,
      '隐式操作确认',
      { type: 'warning', confirmButtonText: '确认执行', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  message.agentState = 'running'
  await markPreparationSteps(message, 1)
  await executePlan(message, 'silent')
}

/** 查询结果里的「下一步」按钮：把建议话术作为用户消息发回规划器。 */
async function handleAgentSuggestion(message: string) {
  if (!message || loading.value || isTyping.value) return
  input.value = message
  await sendMessage()
}

/** 回答后的意图建议：把「需要 / 不需要」作为用户回复发回规划器，由后端决定跳转或取消。 */
function replyFollowUp(message: ChatMessage, text: '需要' | '不需要') {
  if (loading.value || isTyping.value) return
  message.followUp = null
  input.value = text
  void sendMessage()
}

/** 查询结果里的「前往相关页面」按钮。 */
function handleAgentRoute(route: string) {
  if (!route) return
  emit('update:modelValue', false)
  void router.push(route)
}


function handleComposerEnter(event: KeyboardEvent) {
  // 中文输入法组合态按 Enter 是上屏候选词，不应触发发送
  if (event.isComposing || event.keyCode === 229) return
  event.preventDefault()
  void sendMessage()
}

async function sendMessage() {
  const userInput = input.value.trim()
  if (!userInput || loading.value || isTyping.value) return
  // 若默认会话的历史消息仍在加载，从这里开始丢弃其响应，保留本次发送的实时消息。
  historyLoadToken++
  // 同一时间只保留最新的「下一步」建议可点，用户继续发新消息后旧建议作废。
  messages.value.forEach((item) => { if (item.followUp) item.followUp = null })

  let fileSourcePath: string | undefined
  let file: { filename: string; sourcePath: string } | undefined
  if (uploadedFile.value) {
    file = {
      filename: uploadedFile.value.filename,
      sourcePath: uploadedFile.value.sourcePath,
    }
    fileSourcePath = uploadedFile.value.sourcePath
  }
  input.value = ''
  uploadedFile.value = null

  messages.value.push(reactive({
    id: `${Date.now()}-user`,
    role: 'user',
    content: userInput,
    file,
  }))
  const assistant = reactive<ChatMessage>({
    id: `${Date.now()}-assistant`,
    role: 'assistant',
    content: '',
    thinking: true,
    sourceText: userInput,
    references: [],
  })
  messages.value.push(assistant)
  loading.value = true
  await scrollToBottom()

  const plan = await requestAgentPlan(userInput, assistant)
  if (plan === undefined) return
  if (plan) {
    loading.value = false
    await scrollToBottom()
    // 用户同意 AI 的下一步建议后，后端返回免确认的跳转计划：直接接管导航。
    if (plan.autoNavigate && plan.targetRoute) {
      handleAgentRoute(plan.targetRoute)
    }
    return
  }
  await sendText(userInput, fileSourcePath, assistant)
}

async function sendText(content: string, fileSourcePath?: string, placeholder?: ChatMessage) {
  if (!content) return

  loading.value = true

  const assistantMessage = placeholder ?? reactive<ChatMessage>({
    id: `${Date.now()}-assistant`,
    role: 'assistant',
    content: '',
    meta: '',
    sourceText: content,
    references: []
  })
  if (!placeholder) {
    messages.value.push(assistantMessage)
  }
  assistantMessage.thinking = false
  textBuffer = ''
  displayBuffer = ''
  stopTyping()
  await scrollToBottom()

  const startTime = Date.now()
  const isNewSession = !currentSession.value

  try {
    const requestData = {
      message: content,
      sessionId: currentSession.value?.sessionKey || sessionId.value,
      fileSourcePath,
      context: {
        route: route.fullPath,
        routeName: String(route.name || '')
      }
    }

    thinkTimer = setTimeout(() => {
      if (!isRevealing && textBuffer.length > 0) {
        startTyping(assistantMessage)
      }
    }, 2000)

    activeController = new AbortController()
    await createAiChatStream(requestData, {
      onChunk: (text) => {
        textBuffer += text
        if (!isRevealing && Date.now() - startTime >= 2000) {
          startTyping(assistantMessage)
        }
      },
      onDegraded: () => {
        // 服务不可用时后端会返回可读的降级回答，这里无需额外提示。
      },
      onReferences: (refs) => {
        assistantMessage.references = refs
      },
      onReferencesError: (message) => {
        ElMessage.warning(`检索失败：${message}`)
      },
      onDone: (meta) => {
        assistantMessage.meta = `${meta.provider} / ${meta.model}`
        if (meta.sessionId) {
          sessionId.value = meta.sessionId
        }
        if (meta.references && meta.references.length > 0) {
          assistantMessage.references = meta.references
        }
        assistantMessage.followUp = meta.followUp || null
        loading.value = false
      },
      onError: () => {
        // 具体错误文本交给 catch 统一处理：有已生成内容时追加提示，否则回落非流式接口。
        loading.value = false
      }
    }, { signal: activeController.signal })
  } catch (error) {
    if ((error as Error)?.name === 'AbortError') {
      // 用户主动停止：保留已生成内容，不触发非流式兜底。
      if (currentAssistantMsg && textBuffer) {
        currentAssistantMsg.content = textBuffer
      }
      loading.value = false
      isTyping.value = false
      return
    }
    if (!textBuffer) {
      try {
        const res = await createAiChat({
          message: content,
          sessionId: currentSession.value?.sessionKey || sessionId.value,
          fileSourcePath,
          context: {
            route: route.fullPath,
            routeName: String(route.name || '')
          }
        })
        textBuffer = res.data.answer
        assistantMessage.references = res.data.references || []
        if (res.data.sessionId) {
          sessionId.value = res.data.sessionId
        }
        assistantMessage.meta = `${res.data.provider} / ${res.data.model}`
        assistantMessage.followUp = res.data.followUp || null
        loading.value = false
        thinkTimer = setTimeout(() => startTyping(assistantMessage), 2000)
      } catch (fallbackError) {
        const msg = getErrorMessage(fallbackError)
        textBuffer = msg
        assistantMessage.meta = ''
        ElMessage.error(msg)
        loading.value = false
        thinkTimer = setTimeout(() => startTyping(assistantMessage), 2000)
      }
    } else {
      const msg = getErrorMessage(error) || '流式输出中断'
      textBuffer += `\n\n注意：${msg}`
      loading.value = false
      if (!isRevealing) {
        thinkTimer = setTimeout(() => startTyping(assistantMessage), 100)
      }
    }
  }

  activeController = null
  loading.value = false
  // 流结束后立即冲刷缓冲：不能等待 2s 延迟计时器，否则 waitTypingComplete 会先清空正文。
  if (thinkTimer) {
    clearTimeout(thinkTimer)
    thinkTimer = null
  }
  if (!textBuffer && !isRevealing) {
    textBuffer = 'AI 未返回内容，请稍后重试。'
  }
  if (textBuffer && !isRevealing) {
    startTyping(assistantMessage)
  }
  await waitTypingComplete()
  await scrollToBottom()

  // 对话完成后刷新会话列表，但不要自动切换到最新会话：
  // 那会用服务端历史覆盖当前内存消息，丢掉流式元信息与引用。
  await loadSessions(false)
  if (isNewSession && !currentSession.value) {
    currentSession.value = sessions.value.find(s => s.sessionKey === sessionId.value) || null
  }
}

function stopGenerating() {
  activeController?.abort()
  activeController = null
  if (typingTimer) {
    clearTimeout(typingTimer)
    typingTimer = null
  }
  if (thinkTimer) {
    clearTimeout(thinkTimer)
    thinkTimer = null
  }
  if (currentAssistantMsg && textBuffer) {
    currentAssistantMsg.content = textBuffer
  }
  isRevealing = false
  currentAssistantMsg = null
  isTyping.value = false
  loading.value = false
  textBuffer = ''
  displayBuffer = ''
}

async function copyMessage(message: ChatMessage) {
  try {
    await navigator.clipboard.writeText(stripCitationMarkup(message.content))
    ElMessage.success('已复制')
  } catch {
    ElMessage.warning('浏览器未授权剪贴板访问')
  }
}

async function regenerate(message: ChatMessage) {
  if (!message.sourceText || loading.value || isTyping.value) return
  const index = messages.value.indexOf(message)
  if (index >= 0) {
    messages.value.splice(index, 1)
  }
  stopTyping()
  await sendText(message.sourceText)
}

function waitTypingComplete(): Promise<void> {
  return new Promise((resolve) => {
    const check = () => {
      if (!isRevealing) {
        textBuffer = ''
        displayBuffer = ''
        currentAssistantMsg = null
        isTyping.value = false
        resolve()
      } else {
        setTimeout(check, 80)
      }
    }
    check()
  })
}

/** 去掉回答正文中的引用标记（含历史消息遗留的 [引用N] 与内联 <sup> 角标），来源统一展示在下方。 */
function stripCitationMarkup(content: string) {
  return content
    .replace(/<sup\b[^>]*>[\s\S]*?<\/sup>/gi, '')
    .replace(/<\/?sup\b[^>]*>/gi, '')
    .replace(/\[引用\s*\d+\]/g, '')
    .replace(/【引用\s*\d+】/g, '')
    .replace(/[ \t]+([，。；：！？、,.!?;:])/g, '$1')
}

function renderMarkdown(content: string) {
  if (!content) return ''
  // 模型只输出自然语言/Markdown，禁用原始 HTML；任何引用标记都在渲染前清除。
  // 流式输出时标记可能只到一半，先隐藏末尾未闭合的引用片段。
  const cleaned = stripCitationMarkup(content)
    .replace(/[\[【]\s*引(?:用(?:\s*\d*)?)?$/, '')
    // 逐字动画可能把角标截断在半途（如 `<sup class="ai-cit`）：隐藏末尾未闭合的片段
    .replace(/<sup\b[^>]*>[\s\S]*$/i, '')
    .replace(/<(?:\/?s(?:u(?:p)?)?)?(?:\s[^>]*)?$/i, '')
  return markdown.render(escapeSpecAsterisks(cleaned))
}

/** 药品规格里的 0.6g*24片 会被 Markdown 当成斜体，渲染前转义数字之间的星号。 */
function escapeSpecAsterisks(content: string) {
  return content.replace(/(\d)\*(\d)/g, '$1\\*$2')
}

function renderPreviewMarkdown(content: string) {
  if (!content) {
    return '<p class="ref-preview-content__empty">暂无预览内容</p>'
  }
  return previewMarkdown.render(content)
}

function getErrorMessage(error: unknown) {
  return error instanceof Error ? error.message : 'AI 调用失败'
}

async function scrollToBottom() {
  await nextTick()
  if (messageListRef.value) {
    messageListRef.value.scrollTop = messageListRef.value.scrollHeight
  }
}

async function openReference(ref: Reference) {
  if (ref.locked) {
    ElMessage.info('该来源需要更高权限，无法预览')
    return
  }
  if (!ref.id) {
    ElMessage.warning('该来源暂无预览')
    return
  }
  try {
    const res = await fetchKnowledgeDocumentPreview(Number(ref.id))
    const data = res.data
    previewTitle.value = data.filename || ref.title || '来源预览'
    previewContent.value = data.content || ''
    previewVisible.value = true
  } catch (error: any) {
    const message = error?.response?.data?.message || error?.message || '来源预览加载失败'
    ElMessage.error(message)
  }
}
</script>

<style scoped>
:global(.ai-chat-drawer) {
  --el-drawer-padding-primary: 0;
  overflow: hidden;
  border-radius: var(--radius-card) 0 0 var(--radius-card);
  box-shadow: var(--shadow-dropdown);
}

.ai-chat-wrapper {
  --ai-surface: var(--bg-card);
  --ai-surface-soft: var(--bg-toolbar);
  --ai-field: var(--bg-page);
  --ai-line: var(--border-light);
  --ai-accent: var(--color-primary);
  --ai-accent-deep: var(--color-primary-dark);
  --ai-accent-soft: var(--color-primary-light);
  --ai-shadow-soft: var(--shadow-card);
  --ai-shadow-lift: var(--shadow-card-hover);
  position: relative;
  display: flex;
  height: 100%;
  overflow: hidden;
  background: var(--ai-field);
}

/* ===== 左侧整合侧边栏（现代医疗风） ===== */
.side-panel {
  position: absolute;
  top: 0;
  bottom: 0;
  left: 0;
  z-index: 6;
  display: flex;
  flex-direction: column;
  width: 280px;
  overflow: hidden;
  background: var(--ai-surface);
  border-right: 1px solid var(--ai-line);
  box-shadow: var(--shadow-dropdown);
  transform: translateX(-100%);
  transition: transform 0.22s ease;
}

.side-panel.open {
  transform: translateX(0);
}

.side-panel__backdrop {
  position: absolute;
  inset: 0;
  z-index: 5;
  background: rgb(15 23 42 / 28%);
}

.side-panel__header {
  display: flex;
  align-items: center;
  gap: var(--space-xs);
  flex-shrink: 0;
  padding: var(--space-md) var(--space-md) var(--space-sm);
}

.side-panel__header .side-panel__tabs {
  flex: 1;
  min-width: 0;
}

.side-panel__close {
  flex-shrink: 0;
  color: var(--text-muted);
}

.side-panel__tabs {
  display: flex;
  gap: 2px;
  padding: 3px;
  background: var(--ai-field);
  border-radius: 9px;
}

.side-panel__tab {
  flex: 1;
  min-width: 0;
  height: 32px;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  padding: 0 var(--space-sm);
  border: none;
  border-radius: 7px;
  font-family: inherit;
  font-size: var(--font-size-sm);
  font-weight: 500;
  color: var(--text-secondary);
  background: transparent;
  cursor: pointer;
  transition: color 0.15s ease, background-color 0.15s ease;
  white-space: nowrap;
}

.side-panel__tab:hover {
  color: var(--text-primary);
  background: var(--ai-surface);
}

.side-panel__tab.active {
  color: var(--ai-accent);
  background: var(--ai-surface);
  box-shadow: var(--ai-shadow-soft);
  font-weight: 600;
}

.side-panel__tab .el-icon {
  font-size: 14px;
}

.side-panel__tab-badge {
  min-width: 15px;
  height: 15px;
  padding: 0 4px;
  border-radius: 8px;
  background: var(--color-danger);
  color: var(--text-inverse);
  font-size: 10px;
  font-weight: 600;
  line-height: 15px;
  text-align: center;
}

.side-panel__body {
  flex: 1;
  overflow-y: auto;
  padding: var(--space-sm) var(--space-md) var(--space-lg);
}

.side-panel__new {
  width: 100%;
  height: 38px;
  margin-bottom: var(--space-md);
  border-radius: var(--radius-button);
  font-size: var(--font-size-sm);
  font-weight: 500;
}

.side-panel__empty {
  display: flex;
  flex-direction: column;
  align-items: center;
  padding: 36px 12px;
  color: var(--text-muted);
  font-size: 12px;
  line-height: 1.6;
  text-align: center;
}

.side-panel__empty-icon {
  width: 34px;
  height: 34px;
  margin-bottom: 10px;
  color: var(--text-placeholder);
  font-size: 18px;
  background: var(--bg-card);
  border-radius: 50%;
}

.side-panel__empty p {
  margin: 0;
  font-size: 13px;
  color: var(--text-secondary);
}

.side-panel__empty span {
  margin-top: 2px;
  color: var(--text-placeholder);
}

.session-item,
.ref-item {
  display: flex;
  align-items: flex-start;
  gap: 10px;
  padding: 9px 10px;
  margin-bottom: 4px;
  border: 1px solid transparent;
  border-radius: var(--radius-button);
  cursor: pointer;
  transition: background-color 0.15s ease, border-color 0.15s ease;
}

.session-item:hover,
.ref-item:hover {
  background: var(--ai-surface);
  border-color: var(--ai-line);
}

.session-item.active {
  background: var(--ai-surface);
  border-color: var(--color-primary);
}

.session-item__icon,
.ref-item__icon {
  width: 28px;
  height: 28px;
  margin-top: 1px;
  display: flex;
  align-items: center;
  justify-content: center;
  border-radius: var(--radius-button);
  color: var(--ai-accent);
  background: var(--ai-accent-soft);
  flex-shrink: 0;
}

.session-item__info,
.ref-item__info {
  flex: 1;
  min-width: 0;
  overflow: hidden;
}

.session-item__title,
.ref-item__title {
  font-size: 13px;
  font-weight: 500;
  color: var(--text-primary);
  line-height: 1.45;
  overflow: hidden;
}

.session-item__title {
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
}

.session-item__time,
.ref-item__icon--locked {
  color: var(--text-muted);
  background: var(--bg-toolbar);
}

.ref-item--locked {
  cursor: not-allowed;
  opacity: 0.75;
}

.ref-item__lock {
  flex-shrink: 0;
  color: var(--text-placeholder);
  font-size: 13px;
}

.ref-item__type {
  font-size: 11px;
  color: var(--text-muted);
  margin-top: 3px;
}

.session-item__delete {
  flex-shrink: 0;
  width: 22px;
  height: 22px;
  display: flex;
  align-items: center;
  justify-content: center;
  border-radius: 5px;
  color: var(--text-muted);
  opacity: 0;
  transition: all 0.2s ease;
}

.session-item:hover .session-item__delete {
  opacity: 1;
}

.session-item__delete:hover {
  color: var(--color-danger);
  background: var(--color-danger-light);
}

/* ===== 中间 AI 聊天面板 ===== */
.ai-chat {
  flex: 1;
  display: flex;
  flex-direction: column;
  min-width: 0;
  background: var(--ai-field);
}

.ai-chat__header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  min-height: 56px;
  padding: var(--space-xs) var(--space-lg);
  background: var(--ai-surface);
  border-bottom: 1px solid var(--ai-line);
}

.ai-chat__brand {
  display: inline-flex;
  align-items: center;
  min-width: 0;
  gap: var(--space-sm);
}

.ai-chat__mark {
  width: 36px;
  height: 36px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
  border-radius: var(--radius-card);
  color: var(--text-inverse);
  background: var(--ai-accent);
}

.ai-chat__title {
  margin: 0;
  font-size: 17px;
  font-weight: 600;
  color: var(--text-primary);
  line-height: 1.3;
}

.ai-chat__header-actions {
  display: flex;
  align-items: center;
  gap: 2px;
}

.ai-chat__header-action {
  height: 30px;
  padding: 0 8px;
  color: var(--text-secondary);
  font-size: var(--font-size-xs);
}

.ai-chat__header-action:hover {
  color: var(--color-primary);
  background: var(--color-primary-light);
}

.ai-chat__close {
  color: var(--text-secondary);
  transition: background 0.2s ease, color 0.2s ease, transform 0.2s ease;
}

.ai-chat__close:hover {
  color: var(--text-primary);
  background: var(--ai-accent-soft);
  transform: rotate(90deg);
}

.ai-chat__messages {
  position: relative;
  flex: 1;
  overflow-y: auto;
  padding: var(--space-lg) var(--space-xl);
  background: var(--bg-page);
}

.ai-chat__message {
  position: relative;
  z-index: 1;
  display: flex;
  width: 100%;
  max-width: 760px;
  margin: 0 auto var(--space-lg);
  gap: var(--space-sm);
  animation: messageIn 0.3s ease;
}

@keyframes messageIn {
  from {
    opacity: 0;
    transform: translateY(10px);
  }
  to {
    opacity: 1;
    transform: translateY(0);
  }
}

.ai-chat__message--user {
  flex-direction: row-reverse;
}

.ai-chat__avatar {
  width: 34px;
  height: 34px;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
  border-radius: var(--radius-circle);
  color: var(--text-inverse);
  background: var(--color-primary);
}

.ai-chat__message--user .ai-chat__avatar {
  background: var(--color-primary-dark);
}

.ai-chat__bubble {
  max-width: 82%;
  padding: 12px 14px;
  border-radius: 12px;
  background: var(--ai-surface);
  border: 1px solid var(--ai-line);
}

.ai-chat__file-tag {
  display: inline-flex;
  align-items: center;
  gap: var(--space-xs);
  margin-bottom: var(--space-sm);
  padding: var(--space-xs) var(--space-sm);
  border-radius: var(--radius-button);
  background: var(--ai-accent-soft);
  color: var(--ai-accent-deep);
  font-size: var(--font-size-xs);
  max-width: 100%;
}

.ai-chat__file-tag span {
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  max-width: 220px;
}

.ai-chat__message--user .ai-chat__file-tag {
  background: color-mix(in srgb, var(--text-inverse) 20%, transparent);
  color: var(--text-inverse);
}

.ai-chat__message--user .ai-chat__bubble {
  color: var(--text-inverse);
  background: linear-gradient(135deg, var(--color-primary) 0%, var(--color-primary-dark) 100%);
  border-color: transparent;
  box-shadow: var(--ai-shadow-lift);
}

.ai-chat__content {
  white-space: pre-wrap;
  line-height: 1.65;
  font-size: var(--font-size-base);
  color: var(--text-primary);
}

.ai-chat__message--user .ai-chat__content {
  color: var(--text-inverse);
}

.ai-chat__content--markdown {
  white-space: normal;
}

.ai-chat__content--markdown :deep(p) {
  margin: 0 0 10px;
}

.ai-chat__content--markdown :deep(p:last-child) {
  margin-bottom: 0;
}

.ai-chat__content--markdown :deep(ol),
.ai-chat__content--markdown :deep(ul) {
  margin: 10px 0;
  padding-left: 22px;
}

.ai-chat__content--markdown :deep(li + li) {
  margin-top: 5px;
}

.ai-chat__content--markdown :deep(strong) {
  font-weight: 700;
  color: var(--text-primary);
}

.ai-chat__message--user .ai-chat__content--markdown :deep(strong) {
  color: var(--text-inverse);
}

.ai-chat__content--markdown :deep(code) {
  padding: 2px 6px;
  border-radius: var(--radius-button);
  color: var(--color-primary);
  background: var(--color-primary-light);
  font-size: 12px;
}

.ai-chat__message--user .ai-chat__content--markdown :deep(code) {
  color: var(--text-inverse);
  background: color-mix(in srgb, var(--text-inverse) 20%, transparent);
}

.ai-chat__content--markdown :deep(blockquote) {
  margin: 10px 0;
  padding: 8px 12px;
  color: var(--text-secondary);
  background: var(--bg-hover);
  border-left: 3px solid var(--color-primary);
  border-radius: 0 var(--radius-button) var(--radius-button) 0;
}

.ai-chat__content--thinking {
  display: inline-flex;
  align-items: center;
  gap: var(--space-xs);
  color: var(--text-secondary);
}

.ai-chat__meta {
  margin-top: 10px;
  color: var(--text-muted);
  font-size: var(--font-size-xs);
}

.ai-chat__refs {
  margin-top: 8px;
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  align-items: center;
}

.ai-chat__refs-label {
  color: var(--text-secondary);
}

.ai-chat__ref-link {
  display: inline-flex;
  align-items: center;
  gap: 3px;
  color: var(--color-primary);
  cursor: pointer;
  text-decoration: none;
  padding: 2px 8px;
  border: none;
  border-radius: var(--radius-tag);
  background: var(--color-primary-light);
  font-size: 12px;
  font-family: inherit;
  transition: all 0.2s ease;
}

.ai-chat__ref-link:focus-visible {
  outline: 2px solid var(--color-primary);
  outline-offset: 2px;
}

.ai-chat__ref-link--locked {
  color: var(--text-muted);
  cursor: not-allowed;
  background: var(--bg-toolbar);
}

.ai-chat__ref-link--locked:hover {
  color: var(--text-muted);
}

.ai-chat__ref-link:hover {
  color: var(--color-primary-dark);
  background: var(--ai-accent-soft);
}

:global(.ref-preview-dialog) {
  display: flex;
  flex-direction: column;
  height: min(76vh, 720px);
  max-height: calc(100vh - 16vh);
  overflow: hidden;
  border-radius: var(--radius-card);
}

:global(.ref-preview-dialog .el-dialog__header) {
  flex-shrink: 0;
  padding: var(--space-lg) var(--space-xl) var(--space-md);
  border-bottom: 1px solid var(--divider-color);
}

:global(.ref-preview-dialog .el-dialog__body) {
  flex: 1;
  min-height: 0;
  overflow: hidden;
  padding: var(--space-md) var(--space-xl);
}

:global(.ref-preview-dialog .el-dialog__footer) {
  flex-shrink: 0;
  padding: var(--space-md) var(--space-xl) var(--space-lg);
  border-top: 1px solid var(--divider-color);
}

.ref-preview-content {
  height: 100%;
  overflow-y: auto;
  padding: var(--space-md);
  line-height: 1.7;
  font-size: var(--font-size-sm);
  color: var(--text-primary);
  background: var(--bg-toolbar);
  border: 1px solid var(--border-light);
  border-radius: var(--radius-card);
}

.ref-preview-content :deep(p) {
  margin: 0 0 var(--space-sm);
}

.ref-preview-content :deep(p:last-child) {
  margin-bottom: 0;
}

.ref-preview-content :deep(h1),
.ref-preview-content :deep(h2),
.ref-preview-content :deep(h3),
.ref-preview-content :deep(h4) {
  margin: var(--space-lg) 0 var(--space-sm);
  line-height: 1.35;
  color: var(--text-primary);
}

.ref-preview-content :deep(h1:first-child),
.ref-preview-content :deep(h2:first-child),
.ref-preview-content :deep(h3:first-child),
.ref-preview-content :deep(h4:first-child) {
  margin-top: 0;
}

.ref-preview-content :deep(h1) {
  font-size: var(--font-size-2xl);
}

.ref-preview-content :deep(h2) {
  font-size: var(--font-size-xl);
}

.ref-preview-content :deep(h3) {
  font-size: var(--font-size-lg);
}

.ref-preview-content :deep(h4) {
  font-size: var(--font-size-md);
}

.ref-preview-content :deep(ul),
.ref-preview-content :deep(ol) {
  margin: var(--space-sm) 0;
  padding-left: var(--space-xl);
}

.ref-preview-content :deep(li + li) {
  margin-top: var(--space-xs);
}

.ref-preview-content :deep(blockquote) {
  margin: var(--space-md) 0;
  padding: var(--space-xs) var(--space-md);
  color: var(--text-secondary);
  background: var(--bg-card);
  border-left: 3px solid var(--color-primary);
  border-radius: var(--radius-button);
}

.ref-preview-content :deep(pre) {
  overflow-x: auto;
  margin: var(--space-md) 0;
  padding: var(--space-md);
  background: var(--bg-card);
  border: 1px solid var(--border-light);
  border-radius: var(--radius-button);
}

.ref-preview-content :deep(code) {
  padding: 2px 5px;
  color: var(--color-primary);
  background: var(--color-primary-light);
  border-radius: var(--radius-button);
}

.ref-preview-content :deep(pre code) {
  padding: 0;
  color: var(--text-primary);
  background: transparent;
  border-radius: 0;
}

.ref-preview-content :deep(table) {
  width: 100%;
  margin: var(--space-md) 0;
  border-collapse: collapse;
  background: var(--bg-card);
}

.ref-preview-content :deep(th),
.ref-preview-content :deep(td) {
  padding: var(--space-sm);
  text-align: left;
  border: 1px solid var(--border-color);
}

.ref-preview-content :deep(th) {
  color: var(--text-secondary);
  background: var(--bg-hover);
  font-weight: 600;
}

.ref-preview-content :deep(a) {
  color: var(--text-link);
  text-decoration: none;
}

.ref-preview-content :deep(a:hover) {
  text-decoration: underline;
}

.ref-preview-content :deep(.ref-preview-content__empty) {
  color: var(--text-muted);
}

.ai-chat__empty {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  max-width: 520px;
  min-height: 100%;
  margin: 0 auto;
  padding: var(--space-2xl) 0;
  text-align: center;
}

.ai-chat__empty-mark {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 56px;
  height: 56px;
  margin-bottom: var(--space-lg);
  color: var(--color-primary);
  background: var(--color-primary-light);
  border-radius: 14px;
}

.ai-chat__empty-title {
  margin: 0;
  font-size: var(--font-size-xl);
  font-weight: 600;
  color: var(--text-primary);
}

.ai-chat__empty-desc {
  max-width: 420px;
  margin: var(--space-sm) 0 0;
  font-size: var(--font-size-sm);
  line-height: 1.7;
  color: var(--text-muted);
}

.ai-chat__reminders {
  width: 100%;
  margin-top: var(--space-xl);
  text-align: left;
}

.ai-chat__reminders-label {
  margin-bottom: 8px;
  font-size: 11px;
  font-weight: 600;
  letter-spacing: 0.08em;
  color: var(--text-muted);
}

.ai-chat__reminder {
  display: flex;
  align-items: center;
  gap: 10px;
  width: 100%;
  padding: 10px 12px;
  margin-bottom: 6px;
  font-family: inherit;
  text-align: left;
  cursor: pointer;
  background: var(--ai-surface);
  border: 1px solid var(--border-color);
  border-radius: var(--radius-card);
  transition: border-color 0.15s ease, background-color 0.15s ease;
}

.ai-chat__reminder:hover {
  background: var(--color-primary-light);
  border-color: var(--color-primary);
}

.ai-chat__reminder-dot {
  width: 7px;
  height: 7px;
  flex-shrink: 0;
  border-radius: 50%;
  background: var(--color-info);
}

.ai-chat__reminder-dot--warning {
  background: var(--color-warning);
}

.ai-chat__reminder-dot--danger {
  background: var(--color-danger);
}

.ai-chat__reminder-body {
  display: flex;
  flex: 1;
  min-width: 0;
  flex-direction: column;
  gap: 1px;
}

.ai-chat__reminder-body strong {
  font-size: var(--font-size-sm);
  font-weight: 600;
  color: var(--text-primary);
}

.ai-chat__reminder-body small {
  overflow: hidden;
  font-size: var(--font-size-xs);
  color: var(--text-muted);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.ai-chat__reminder-action {
  display: inline-flex;
  align-items: center;
  gap: 2px;
  flex-shrink: 0;
  font-size: var(--font-size-xs);
  color: var(--color-primary);
}

.ai-chat__suggestions {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: var(--space-sm);
  width: 100%;
  margin-top: var(--space-xl);
}

.ai-chat__suggestion {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-sm);
  min-height: 56px;
  padding: 10px var(--space-md);
  font-family: inherit;
  font-size: var(--font-size-sm);
  line-height: 1.5;
  color: var(--text-secondary);
  text-align: left;
  cursor: pointer;
  background: var(--ai-surface);
  border: 1px solid var(--border-color);
  border-radius: var(--radius-card);
  transition: border-color 0.15s ease, background-color 0.15s ease, color 0.15s ease;
}

.ai-chat__suggestion span {
  display: -webkit-box;
  overflow: hidden;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
}

.ai-chat__suggestion .el-icon {
  flex-shrink: 0;
  color: var(--text-placeholder);
}

.ai-chat__suggestion:hover {
  color: var(--color-primary);
  background: var(--color-primary-light);
  border-color: var(--color-primary);
}

.ai-chat__suggestion:hover .el-icon {
  color: var(--color-primary);
}

.ai-chat__message-actions {
  display: flex;
  align-items: center;
  gap: var(--space-md);
  margin-top: var(--space-sm);
}

.ai-chat__followup {
  margin-top: var(--space-md);
  padding: var(--space-md) var(--space-lg);
  background: var(--ai-accent-soft);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-card);
}

.ai-chat__followup-question {
  margin: 0 0 var(--space-sm);
  font-size: var(--font-size-sm);
  color: var(--text-primary);
}

.ai-chat__followup-actions {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-sm);
}

.ai-chat__action {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 2px 0;
  font-family: inherit;
  font-size: var(--font-size-xs);
  color: var(--text-muted);
  cursor: pointer;
  background: none;
  border: none;
  transition: color 0.15s ease;
}

.ai-chat__action:hover:not(:disabled) {
  color: var(--color-primary);
}

.ai-chat__action:disabled {
  cursor: not-allowed;
  opacity: 0.5;
}

.ai-chat__footer {
  padding: var(--space-md) var(--space-xl) var(--space-lg);
  background: var(--ai-surface);
  border-top: 1px solid var(--ai-line);
}

.ai-chat__composer {
  max-width: 760px;
  margin: 0 auto;
  padding: 10px 12px 8px;
  background: var(--ai-surface);
  border: 1px solid var(--border-color);
  border-radius: 12px;
  transition: border-color 0.15s ease, box-shadow 0.15s ease;
}

.ai-chat__composer:focus-within {
  border-color: var(--ai-accent);
  box-shadow: 0 0 0 3px var(--ai-accent-soft);
}

.ai-chat__footer :deep(.el-textarea__inner) {
  padding: 2px 4px 8px;
  background: transparent;
  border: none;
  box-shadow: none;
  font-size: var(--font-size-base);
  line-height: 1.6;
}

.ai-chat__footer :deep(.el-textarea__inner:focus) {
  box-shadow: none;
}

.ai-chat__actions {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-md);
  padding-top: 8px;
  margin-top: 2px;
  border-top: 1px solid var(--ai-line);
}

.ai-chat__actions-left {
  display: flex;
  align-items: center;
  gap: var(--space-sm);
}

.ai-chat__actions-left .el-upload {
  display: inline-flex;
}

.ai-chat__upload-btn {
  border-radius: var(--radius-card);
  padding: 0 12px;
  height: 36px;
  font-weight: 500;
  transition: all 0.2s ease;
}

.ai-chat__upload-btn:not(:disabled):hover {
  transform: translateY(-1px);
  box-shadow: var(--ai-shadow-lift);
}

.ai-chat__uploaded-file-bar {
  max-width: 760px;
  margin: 0 auto var(--space-sm);
}

.ai-chat__uploaded-file {
  display: inline-flex;
  align-items: center;
  gap: var(--space-sm);
  padding: var(--space-sm) var(--space-md);
  border-radius: var(--radius-button);
  background: var(--color-primary-light);
  color: var(--color-primary-dark);
  font-size: var(--font-size-sm);
  border: 1px solid var(--ai-accent-soft);
  transition: all 0.2s ease;
}

.ai-chat__uploaded-file--parsing {
  background: var(--bg-hover);
  color: var(--text-secondary);
  border-color: var(--border-color);
}

.ai-chat__uploaded-name {
  max-width: 260px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.ai-chat__uploaded-meta {
  color: var(--text-muted);
  font-size: var(--font-size-xs);
  padding-left: var(--space-xs);
  border-left: 1px solid var(--border-color);
}

.ai-chat__uploaded-close {
  margin-left: var(--space-xs);
  display: inline-flex;
  align-items: center;
  padding: 2px;
  border: none;
  background: transparent;
  color: var(--text-muted);
  cursor: pointer;
  transition: color 0.2s ease;
}

.ai-chat__uploaded-close:hover {
  color: var(--color-danger);
}

.ai-chat__hint {
  color: var(--text-muted);
  font-size: var(--font-size-xs);
}

.ai-chat__actions .el-button {
  height: 32px;
  border-radius: var(--radius-button);
  font-weight: 500;
}

.ai-chat__send,
.ai-chat__stop {
  min-width: 96px;
}

@media (prefers-reduced-motion: reduce) {
  .ai-chat__message,
  .ai-chat__close,
  .ai-chat__bubble,
  .ai-chat__suggestion {
    animation: none;
    transition: none;
  }
}

@media (max-width: 768px) {
  .ai-chat__bubble {
    max-width: 84%;
  }

  .ai-chat__hint {
    display: none;
  }

  .ai-chat__suggestions {
    gap: 8px;
  }

  .ai-chat__header,
  .ai-chat__messages,
  .ai-chat__footer {
    padding-right: var(--space-lg);
    padding-left: var(--space-lg);
  }

  .ai-chat__title {
    font-size: 15px;
  }

  .ai-chat__actions {
    align-items: stretch;
    flex-direction: column;
  }

  .ai-chat__actions-left {
    justify-content: space-between;
  }
}

@media (max-width: 540px) {
  .ai-chat__suggestions {
    grid-template-columns: 1fr;
  }
}


.side-panel__batch {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 0 2px 8px;
  min-height: 28px;
}

.side-panel__batch .el-checkbox {
  margin-left: auto;
  font-size: 12px;
}

.session-item__check {
  flex-shrink: 0;
  margin-top: 3px;
}

.session-item.is-batch {
  cursor: pointer;
}
</style>
