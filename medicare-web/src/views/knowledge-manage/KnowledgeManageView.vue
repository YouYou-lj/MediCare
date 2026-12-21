<template>
  <div class="knowledge-manage">
    <PageHeader title="知识库管理" />

    <el-card shadow="hover" class="data-card">
      <DataToolbar>
        <template #extra>
          <!-- 系统文件清空/批量上传、重建索引：后端仅 hasAuthority('ROLE_SUPER_ADMIN')，无权限不渲染 -->
          <el-button
            v-if="canManageSystemKnowledge"
            :icon="Upload"
            :loading="systemUploading"
            type="warning"
            plain
            @click="handleSystemUploadClick"
          >
            上传系统文件
          </el-button>
          <el-button
            v-if="canManageSystemKnowledge"
            :icon="DeleteFilled"
            :loading="clearingSystem"
            type="danger"
            plain
            @click="handleClearSystem"
          >
            清空系统文件
          </el-button>
          <el-button
            v-if="canReindexKnowledge"
            :icon="Refresh"
            :loading="syncing"
            :disabled="aiDegraded"
            @click="handleSync"
          >
            增量同步
          </el-button>
          <el-button
            v-if="canReindexKnowledge"
            :icon="Refresh"
            :loading="reindexing"
            :disabled="aiDegraded"
            @click="handleReindex"
          >
            重建全部索引
          </el-button>
        </template>
      </DataToolbar>

      <el-alert
        v-if="aiDegraded"
        data-testid="knowledge-degraded-banner"
        :title="`当前为本地降级模式：${aiDegradedReason}。增量同步、重建索引与上传暂不可用。`"
        type="warning"
        show-icon
        :closable="false"
        class="knowledge-manage__alert"
      />

      <el-alert
        v-if="docError"
        data-testid="knowledge-load-error"
        :title="docError"
        type="error"
        show-icon
        :closable="false"
        class="knowledge-manage__alert"
      />

      <div class="knowledge-manage__table-wrap">
        <el-table
          v-loading="loading"
          data-testid="knowledge-table"
          :data="displayDocuments"
          stripe
          border
          height="100%"
          style="width: 100%"
          :row-class-name="rowClassName"
          highlight-current-row
          :default-sort="{ prop: 'id', order: 'ascending' }"
          class="doc-table"
          @row-click="previewDocument"
        >
          <el-table-column label="ID" width="100" align="center" class-name="knowledge-manage__tag-cell">
            <template #default="{ row }">
              <el-tag
                :type="row.isSystem ? 'info' : 'primary'"
                size="small"
                class="doc-tag"
              >
                #{{ row.id }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="filename" label="文件名" show-overflow-tooltip min-width="180" />
          <el-table-column
            prop="sourceType"
            label="类型"
            width="124"
            align="center"
            class-name="knowledge-manage__tag-cell"
          >
            <template #header>
              <div class="table-filter-header">
                <span>类型</span>
                <el-dropdown trigger="click" :hide-on-click="false" popper-class="table-filter-dropdown">
                  <el-icon class="table-filter-icon" :class="{ 'is-active': activeFilters.sourceType.length }"><Filter /></el-icon>
                  <template #dropdown>
                    <el-dropdown-menu>
                      <el-checkbox-group v-model="activeFilters.sourceType" class="table-filter-group">
                        <el-dropdown-item v-for="opt in typeFilters" :key="opt.value">
                          <el-checkbox :label="opt.value">{{ opt.text }}</el-checkbox>
                        </el-dropdown-item>
                      </el-checkbox-group>
                    </el-dropdown-menu>
                  </template>
                </el-dropdown>
              </div>
            </template>
            <template #default="{ row }">
              <el-tag size="small" :effect="row.isSystem ? 'plain' : 'light'">{{ row.sourceType }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="chunkCount" label="分块数" width="80" align="center" />
          <el-table-column prop="status" label="状态" width="100" align="center">
            <template #default="{ row }">
              <el-tag :type="row.status === 1 ? 'success' : 'info'" size="small">
                {{ row.status === 1 ? '已索引' : '待索引' }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="来源" width="120" align="center">
            <template #header>
              <div class="table-filter-header">
                <span>来源</span>
                <el-dropdown trigger="click" :hide-on-click="false" popper-class="table-filter-dropdown">
                  <el-icon class="table-filter-icon" :class="{ 'is-active': activeFilters.isSystem.length }"><Filter /></el-icon>
                  <template #dropdown>
                    <el-dropdown-menu>
                      <el-checkbox-group v-model="activeFilters.isSystem" class="table-filter-group">
                        <el-dropdown-item v-for="opt in sourceFilters" :key="String(opt.value)">
                          <el-checkbox :label="opt.value">{{ opt.text }}</el-checkbox>
                        </el-dropdown-item>
                      </el-checkbox-group>
                    </el-dropdown-menu>
                  </template>
                </el-dropdown>
              </div>
            </template>
            <template #default="{ row }">
              <el-tag v-if="row.isSystem" type="warning" size="small" effect="plain">系统文件</el-tag>
              <el-tag v-else type="success" size="small" effect="plain">用户{{ row.uploadedBy || '-' }}上传</el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="updateTime" label="更新时间" width="220" />
          <el-table-column label="操作" width="240" align="center" fixed="right">
            <template #default="{ row }">
              <div class="action-buttons">
                <el-button size="default" type="success" @click.stop="previewDocument(row)">预览</el-button>
                <template v-if="canManageRow(row)">
                  <el-button size="default" type="warning" @click.stop="editDocument(row)">编辑</el-button>
                  <el-popconfirm title="确定删除该文档？删除后不可恢复" @confirm="deleteDocument(row)">
                    <template #reference><el-button size="default" type="danger" @click.stop>删除</el-button></template>
                  </el-popconfirm>
                </template>
                <!-- 行级无权：渲染但禁用，并用 title 说明原因（H14 可见性规则） -->
                <template v-else>
                  <el-button size="default" disabled :title="manageDeniedReason(row)">编辑</el-button>
                  <el-button size="default" disabled :title="manageDeniedReason(row)">删除</el-button>
                </template>
              </div>
            </template>
          </el-table-column>
        </el-table>
      </div>

      <TablePager
        :page="docPage"
        :size="docSize"
        :total="docTotal"
        :loading="loading"
        test-id="knowledge-pager"
        @update:page="handleDocPage"
        @update:size="handleDocSize"
      />

      <EmptyState
        v-if="!loading && displayDocuments.length === 0"
        icon="Document"
        title="暂无知识库文档"
        description="请前往「知识库上传」页面添加文档，或执行重建索引以扫描系统文件"
      />
    </el-card>

    <!-- 系统文件上传弹窗 -->
    <el-dialog v-model="systemUploadDialogVisible" title="上传系统文件" width="520px" destroy-on-close>
      <el-upload
        ref="systemUploadRef"
        drag
        :auto-upload="false"
        multiple
        directory
        :file-list="systemFileList"
        :on-change="handleSystemFileChange"
        :on-remove="handleSystemFileRemove"
        accept=".pdf,.doc,.docx,.txt,.md,.json"
        class="upload-drop"
      >
        <el-icon class="upload-drop-icon"><Upload /></el-icon>
        <div class="upload-drop-title">拖拽文件/文件夹到这里，或点击选择</div>
        <div class="upload-drop-tip">支持单个/多个文件上传和文件夹批量上传</div>
      </el-upload>
      <template #footer>
        <el-button @click="systemUploadDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="systemUploading" :disabled="systemSelectedFiles.length === 0 || aiDegraded" @click="handleSystemUploadSubmit">上传</el-button>
      </template>
    </el-dialog>

    <!-- 预览弹窗 -->
    <el-dialog
      v-model="previewDialogVisible"
      title="文档预览"
      width="720px"
      destroy-on-close
    >
      <div class="doc-info-bar">
        <el-tag size="small" type="info">{{ currentDoc?.filename }}</el-tag>
        <el-tag size="small" :type="currentDoc?.isSystem ? 'warning' : 'success'">
          {{ currentDoc?.isSystem ? '系统文件 · 只读' : `用户${currentDoc?.uploadedBy || '-'}上传` }}
        </el-tag>
        <el-tag size="small">{{ currentDoc?.chunkCount }} 个分块</el-tag>
      </div>
      <div class="preview-readonly preview-readonly--markdown" v-html="renderedDocContent"></div>
      <template #footer>
        <el-button @click="previewDialogVisible = false">关闭</el-button>
      </template>
    </el-dialog>

    <!-- 编辑弹窗 -->
    <el-dialog
      v-model="editDialogVisible"
      title="编辑文档"
      width="720px"
      destroy-on-close
    >
      <div class="doc-info-bar">
        <el-tag size="small" type="info">{{ currentDoc?.filename }}</el-tag>
        <el-tag size="small" type="success">{{ currentDoc?.sourceType }}</el-tag>
        <el-tag size="small">{{ currentDoc?.chunkCount }} 个分块</el-tag>
      </div>
      <el-input
        v-model="docContent"
        type="textarea"
        :rows="18"
        resize="none"
        placeholder="文档内容..."
      />
      <template #footer>
        <el-button @click="editDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saveLoading" @click="saveDocument">保存并重新检索</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ref, onMounted, computed } from 'vue'
import MarkdownIt from 'markdown-it'
import type { UploadFile, UploadFiles, UploadInstance, UploadRawFile, UploadUserFile } from 'element-plus'
import { ElMessage, ElMessageBox } from 'element-plus'
import { DeleteFilled, Filter, Refresh, Upload } from '@element-plus/icons-vue'
import { createRagReindex, createRagSync } from '../../api/ai'
import {
  fetchAllKnowledgeDocuments,
  fetchKnowledgeDocument,
  fetchKnowledgeDocumentPreview,
  updateKnowledgeDocument,
  deleteKnowledgeDocument,
  clearSystemKnowledgeDocuments,
  uploadSystemKnowledgeDocument
} from '../../api/knowledge'
import type { KnowledgeDocumentResponse } from '../../types'
import { useUserStore } from '../../stores/user'
import PageHeader from '../../components/PageHeader.vue'
import DataToolbar from '../../components/DataToolbar.vue'
import EmptyState from '../../components/EmptyState.vue'
import TablePager from '../../shared/components/TablePager.vue'
import { usePagedList } from '../../shared/composables/usePagedList'
import { useAiMode } from '../../shared/composables/useAiMode'
import { usePermission } from '../../composables/usePermission'

const userStore = useUserStore()
const { isMainAdmin, isAdmin, canManageKnowledgeRow, canManageSystemKnowledge, canReindexKnowledge } = usePermission()
const { aiDegraded, aiDegradedReason, loadAiStatus } = useAiMode()

/** 把 axios 拦截器抛出的错误转成可读文案（拦截器已带出后端 message）。 */
function toErrorText(error: unknown, fallback = '操作失败，请稍后重试'): string {
  if (error instanceof Error && error.message) return error.message
  if (typeof error === 'string' && error) return error
  return fallback
}

const reindexing = ref(false)
const syncing = ref(false)
const clearingSystem = ref(false)
const previewDialogVisible = ref(false)
const editDialogVisible = ref(false)
const currentDoc = ref<KnowledgeDocumentResponse | null>(null)
const docContent = ref('')
const saveLoading = ref(false)

/** 服务端分页（page 0 起、size 20）；表头筛选只作用于当前页。 */
const docState = usePagedList<KnowledgeDocumentResponse>((page, size) =>
  fetchAllKnowledgeDocuments({ page, size }).then((r) => r.data),
)
const documents = docState.rows
const loading = docState.loading
const docPage = docState.page
const docSize = docState.size
const docTotal = docState.total

const markdown = new MarkdownIt({
  html: false,
  linkify: true,
  breaks: true
})

const renderedDocContent = computed(() => {
  if (!docContent.value) return ''
  return markdown.render(docContent.value)
})

const systemUploadDialogVisible = ref(false)
const systemUploadRef = ref<UploadInstance>()
const systemFileList = ref<UploadUserFile[]>([])
const systemSelectedFiles = ref<UploadRawFile[]>([])
const systemUploading = ref(false)

// 表头下拉筛选选项
const sourceFilters = [
  { text: '系统文件', value: true },
  { text: '用户上传', value: false },
]
const typeFilters = computed(() => {
  const types = new Set(documents.value.map(d => d.sourceType).filter(Boolean))
  return Array.from(types).map(t => ({ text: t, value: t }))
})

const activeFilters = ref<{
  sourceType: string[]
  isSystem: boolean[]
}>({
  sourceType: [],
  isSystem: [],
})

const displayDocuments = computed(() => {
  return documents.value.filter(d => {
    if (activeFilters.value.sourceType.length && !activeFilters.value.sourceType.includes(d.sourceType)) {
      return false
    }
    if (activeFilters.value.isSystem.length && !activeFilters.value.isSystem.includes(!!d.isSystem)) {
      return false
    }
    return true
  })
})

function rowClassName({ row }: { row: KnowledgeDocumentResponse }) {
  return row.isSystem && !isMainAdmin.value ? 'system-row' : ''
}

function canManageRow(row: KnowledgeDocumentResponse) {
  return canManageKnowledgeRow(row)
}

/** 行级无权的可读原因（与后端 assertDocumentManageable 的判定对齐）。 */
function manageDeniedReason(row: KnowledgeDocumentResponse): string {
  if (row.isSystem && !isMainAdmin.value) return '系统文件仅主管理员可操作'
  if (!isAdmin.value && !isMainAdmin.value) return '只能编辑或删除自己上传的文档'
  return '当前账号无权操作该文档'
}

const docError = computed(() => (docState.error.value ? `加载文档失败：${toErrorText(docState.error.value)}` : ''))

async function loadDocuments() {
  await docState.load()
  if (docState.error.value) ElMessage.error(`加载文档失败：${toErrorText(docState.error.value)}`)
}

function handleDocPage(value: number) {
  void (async () => {
    await docState.setPage(value)
    if (docState.error.value) ElMessage.error(`加载文档失败：${toErrorText(docState.error.value)}`)
  })()
}

function handleDocSize(value: number) {
  void (async () => {
    await docState.setSize(value)
    if (docState.error.value) ElMessage.error(`加载文档失败：${toErrorText(docState.error.value)}`)
  })()
}

function handleSystemUploadClick() {
  systemUploadDialogVisible.value = true
  systemSelectedFiles.value = []
  systemFileList.value = []
}

function handleSystemFileChange(file: UploadFile, files: UploadFiles) {
  systemFileList.value = files
  systemSelectedFiles.value = files.map(f => f.raw).filter((f): f is UploadRawFile => !!f)
}

function handleSystemFileRemove(file: UploadFile, files: UploadFiles) {
  systemFileList.value = files
  systemSelectedFiles.value = files.map(f => f.raw).filter((f): f is UploadRawFile => !!f)
}

async function handleSystemUploadSubmit() {
  if (systemSelectedFiles.value.length === 0) return
  systemUploading.value = true
  try {
    const data = new FormData()
    systemSelectedFiles.value.forEach(file => {
      data.append('files', file)
    })
    const res = await uploadSystemKnowledgeDocument(data)
    ElMessage.success(res.data.message || '系统文件上传成功')
    systemUploadDialogVisible.value = false
    // 新文档按 updateTime desc 排在第一页：回到第一页让用户看到结果。
    await docState.reset()
  } catch (error) {
    ElMessage.error(`系统文件上传失败：${toErrorText(error)}`)
  }
  systemUploading.value = false
}

// 连续点击不同文档的预览/编辑时，只接受最后一次请求的结果，避免弹窗显示旧文档内容
let docRequestSeq = 0

async function previewDocument(doc: KnowledgeDocumentResponse) {
  const seq = ++docRequestSeq
  try {
    const res = await fetchKnowledgeDocumentPreview(doc.id!)
    if (seq !== docRequestSeq) return
    currentDoc.value = doc
    docContent.value = res.data.content
    previewDialogVisible.value = true
  } catch (error) {
    if (seq === docRequestSeq) ElMessage.error(`加载文档内容失败：${toErrorText(error)}`)
  }
}

async function editDocument(doc: KnowledgeDocumentResponse) {
  if (!canManageRow(doc)) {
    ElMessage.warning('无权编辑该文档')
    return
  }
  const seq = ++docRequestSeq
  try {
    const res = await fetchKnowledgeDocument(doc.id!)
    if (seq !== docRequestSeq) return
    currentDoc.value = doc
    docContent.value = res.data.content
    editDialogVisible.value = true
  } catch (error) {
    if (seq === docRequestSeq) ElMessage.error(`加载文档内容失败：${toErrorText(error)}`)
  }
}

async function saveDocument() {
  if (!currentDoc.value) return
  if (currentDoc.value.isSystem) {
    ElMessage.warning('系统文件不可编辑')
    return
  }
  saveLoading.value = true
  try {
    await updateKnowledgeDocument(currentDoc.value.id!, docContent.value)
    ElMessage.success('文档已保存并重新检索')
    editDialogVisible.value = false
    // 保存会刷新 updateTime，把文档顶到第一页。
    await docState.reset()
  } catch (error) {
    ElMessage.error(`保存失败：${toErrorText(error)}`)
  }
  saveLoading.value = false
}

async function deleteDocument(doc: KnowledgeDocumentResponse) {
  if (!canManageRow(doc)) {
    ElMessage.warning('无权删除该文档')
    return
  }
  try {
    await deleteKnowledgeDocument(doc.id!)
    ElMessage.success('删除成功')
    await loadDocuments()
  } catch (error) {
    ElMessage.error(`删除失败：${toErrorText(error)}`)
  }
}

async function handleSync() {
  syncing.value = true
  try {
    const res = await createRagSync()
    ElMessage.success(
      `增量同步完成：新增/更新 ${res.data.indexed} 份，新嵌入 ${res.data.embeddedChunks} 块，复用 ${res.data.reusedChunks} 块，删除 ${res.data.removed} 份，跳过 ${res.data.skipped} 份`,
    )
    await loadDocuments()
  } catch (error) {
    ElMessage.error(`同步失败：${toErrorText(error)}`)
  } finally {
    syncing.value = false
  }
}

async function handleReindex() {
  reindexing.value = true
  try {
    const res = await createRagReindex()
    ElMessage.success(`知识库已重建：${res.data.documentCount} 份文档，${res.data.chunkCount} 个片段`)
    await loadDocuments()
  } catch (error) {
    ElMessage.error(`重建失败：${toErrorText(error)}`)
  }
  reindexing.value = false
}

async function handleClearSystem() {
  try {
    await ElMessageBox.confirm(
      '确定清空所有系统文件（SYS）及其向量索引吗？用户上传文档不会被删除。',
      '清空系统文件',
      {
        confirmButtonText: '确定清空',
        cancelButtonText: '取消',
        type: 'warning'
      }
    )
  } catch {
    return
  }
  clearingSystem.value = true
  try {
    await clearSystemKnowledgeDocuments()
    ElMessage.success('已清空所有系统文件及向量索引')
    await loadDocuments()
  } catch (error) {
    ElMessage.error(`清空系统文件失败：${toErrorText(error)}`)
  }
  clearingSystem.value = false
}

onMounted(() => {
  void loadAiStatus()
  void loadDocuments()
})
</script>

<style scoped>
.knowledge-manage {
  width: 100%;
  height: max(560px, calc(100vh - var(--header-height) - var(--content-padding) * 2));
  display: flex;
  flex-direction: column;
  box-sizing: border-box;
  min-width: 0;
  min-height: 0;
}

.knowledge-manage :deep(.data-card) {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
  border-radius: var(--radius-lg);
  overflow: hidden;
}

.knowledge-manage :deep(.data-card .el-card__body) {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
  padding: var(--space-lg);
}

.knowledge-manage__alert {
  margin-bottom: var(--space-md);
}

.knowledge-manage__table-wrap {
  flex: 1;
  min-height: 0;
  overflow: hidden;
}

.action-buttons {
  display: flex;
  flex-wrap: nowrap;
  justify-content: center;
  align-items: center;
  gap: 8px;
  white-space: nowrap;
}

.doc-info-bar {
  display: flex;
  gap: 8px;
  margin-bottom: 12px;
  flex-wrap: wrap;
}

.preview-readonly {
  white-space: pre-wrap;
  line-height: 1.6;
  max-height: 480px;
  overflow-y: auto;
  padding: 16px;
  background: var(--bg-light);
  border-radius: 8px;
  font-size: 13px;
  color: var(--text-primary);
  border: 1px solid var(--border-light);
}

.preview-readonly--markdown {
  white-space: normal;
}

.preview-readonly--markdown :deep(h1),
.preview-readonly--markdown :deep(h2),
.preview-readonly--markdown :deep(h3),
.preview-readonly--markdown :deep(h4),
.preview-readonly--markdown :deep(h5),
.preview-readonly--markdown :deep(h6) {
  margin-top: 16px;
  margin-bottom: 12px;
  color: var(--text-primary);
  line-height: 1.4;
}

.preview-readonly--markdown :deep(h1) { font-size: 1.6em; }
.preview-readonly--markdown :deep(h2) { font-size: 1.4em; }
.preview-readonly--markdown :deep(h3) { font-size: 1.2em; }
.preview-readonly--markdown :deep(h4),
.preview-readonly--markdown :deep(h5),
.preview-readonly--markdown :deep(h6) { font-size: 1.1em; }

.preview-readonly--markdown :deep(p) {
  margin: 0 0 12px 0;
  line-height: 1.7;
}

.preview-readonly--markdown :deep(ul),
.preview-readonly--markdown :deep(ol) {
  margin: 0 0 12px 0;
  padding-left: 24px;
}

.preview-readonly--markdown :deep(li) {
  margin-bottom: 4px;
  line-height: 1.7;
}

.preview-readonly--markdown :deep(code) {
  padding: 2px 6px;
  border-radius: 4px;
  background: var(--bg-page);
  font-family: 'Courier New', monospace;
  font-size: 0.9em;
}

.preview-readonly--markdown :deep(pre) {
  margin: 0 0 12px 0;
  padding: 12px;
  border-radius: 8px;
  background: var(--bg-page);
  overflow-x: auto;
}

.preview-readonly--markdown :deep(pre code) {
  padding: 0;
  background: transparent;
}

.preview-readonly--markdown :deep(blockquote) {
  margin: 0 0 12px 0;
  padding: 8px 16px;
  border-left: 4px solid var(--color-primary);
  background: var(--bg-toolbar);
  color: var(--text-secondary);
}

.preview-readonly--markdown :deep(table) {
  width: 100%;
  border-collapse: collapse;
  margin-bottom: 12px;
}

.preview-readonly--markdown :deep(th),
.preview-readonly--markdown :deep(td) {
  padding: 8px 12px;
  border: 1px solid var(--border-light);
  text-align: left;
}

.preview-readonly--markdown :deep(th) {
  background: var(--bg-toolbar);
  font-weight: 600;
}

.preview-readonly--markdown :deep(a) {
  color: var(--color-primary);
  text-decoration: none;
}

.preview-readonly--markdown :deep(a:hover) {
  text-decoration: underline;
}

.preview-readonly--markdown :deep(hr) {
  border: none;
  border-top: 1px solid var(--border-light);
  margin: 16px 0;
}

.preview-readonly--markdown :deep(img) {
  max-width: 100%;
  height: auto;
  border-radius: 4px;
}

.upload-drop :deep(.el-upload-dragger) {
  min-height: 200px;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  border-radius: 8px;
  border-color: var(--border-color);
  background: var(--bg-page);
  transition: border-color 0.2s ease;
}

.upload-drop :deep(.el-upload-dragger:hover) {
  border-color: var(--color-primary);
}

.upload-drop-icon {
  margin-bottom: 12px;
  color: var(--color-primary);
  font-size: 40px;
}

.upload-drop-title {
  color: var(--text-primary);
  font-size: 16px;
  font-weight: 600;
}

.upload-drop-tip {
  margin-top: 6px;
  color: var(--text-muted);
  font-size: 13px;
}

.doc-tag {
  font-family: 'Courier New', monospace;
  font-weight: 700;
  letter-spacing: 0.5px;
}

:deep(.knowledge-manage__tag-cell .cell) {
  overflow: visible;
  text-overflow: clip;
  white-space: nowrap;
}

/* 系统文件行样式 */
:deep(.system-row) {
  background-color: #f5f5f5 !important;
}

:deep(.system-row td) {
  color: #999 !important;
}

:deep(.system-row:hover td) {
  background-color: #eeeeee !important;
}

:deep(.system-row .el-tag) {
  opacity: 0.7;
}

</style>
