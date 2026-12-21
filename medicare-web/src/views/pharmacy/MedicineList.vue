<template>
  <div class="medicine-list">
    <PageHeader title="药品库存" />

    <div class="medicine-list__workspace">
      <el-card shadow="hover" class="medicine-list__panel">
        <template #header>
          <div class="medicine-list__panel-header">
            <div class="medicine-list__panel-title">
              <el-icon><FirstAidKit /></el-icon>
              <span>药品列表</span>
            </div>
            <span class="medicine-list__panel-meta">共 {{ listTotal }} 条记录</span>
          </div>
        </template>

        <DataToolbar
          v-model:searchModelValue="keyword"
          search-placeholder="搜索药品名称/拼音码"
          show-refresh
          :show-add="canManagePharmacy"
          add-label="新增药品"
          @search="handleSearch"
          @refresh="refreshList"
          @add="openMedDialog()"
        >
          <template #extra>
            <el-button v-if="canViewInventoryLogs" :icon="Tickets" @click="openLogDrawer()">库存流水</el-button>
            <el-button type="warning" :icon="Warning" @click="showLowStock">库存预警</el-button>
          </template>
        </DataToolbar>

        <el-alert
          v-if="actionError"
          data-testid="medicine-action-error"
          :title="actionError"
          type="error"
          show-icon
          :closable="false"
          class="medicine-list__alert"
        />

        <el-alert
          v-if="loadError"
          data-testid="medicine-load-error"
          :title="loadError"
          type="error"
          show-icon
          :closable="false"
          class="medicine-list__alert"
        />

        <div class="medicine-list__table-wrap">
          <el-table
            v-loading="loading"
            data-testid="medicine-table"
            :data="tableData"
            stripe
            border
            height="100%"
            row-key="id"
            highlight-current-row
            :default-sort="{ prop: 'code', order: 'ascending' }"
            @row-click="openPreview"
          >
            <template #empty>
              <EmptyState
                icon="Box"
                title="暂无药品数据"
                description="点击右上角“新增药品”按钮添加"
              />
            </template>
            <el-table-column label="药品" min-width="154" :resizable="false">
              <template #default="{ row }">
                <div class="medicine-list__name">{{ row.name }}</div>
                <div class="medicine-list__code">{{ row.code }}</div>
              </template>
            </el-table-column>
            <el-table-column prop="spec" label="规格" min-width="100" show-overflow-tooltip :resizable="false" align="center" />
            <el-table-column prop="unit" label="单位" width="54" :resizable="false" align="center" />
            <el-table-column prop="stock" label="库存" width="92" align="center" class-name="medicine-list__tag-cell" :resizable="false">
              <template #default="{ row }">
                <StatusTag :type="stockStatusType(row)" :label="stockStatusLabel(row)" />
              </template>
            </el-table-column>
            <el-table-column prop="safetyStock" label="安全库存" width="82" :resizable="false" align="center" />
            <!-- 最近一次采购入库时间：后端 Medicine.lastStockInTime（只读，null 显示 -）。 -->
            <el-table-column label="入库时间" width="140" :resizable="false" align="center">
              <template #default="{ row }">{{ formatDateTime(lastStockInTime(row)) }}</template>
            </el-table-column>
            <el-table-column prop="price" label="零售价" width="84" :resizable="false" align="center">
              <template #default="{ row }">{{ formatMoney(row.price) }}</template>
            </el-table-column>
            <el-table-column prop="expiryDate" label="有效期" width="96" :resizable="false" align="center">
              <template #default="{ row }">{{ displayText(row.expiryDate) }}</template>
            </el-table-column>
            <el-table-column prop="batchNo" label="批号" width="92" show-overflow-tooltip :resizable="false" align="center">
              <template #default="{ row }">{{ displayText(row.batchNo) }}</template>
            </el-table-column>
            <el-table-column prop="manufacturer" label="厂家" min-width="150" show-overflow-tooltip :resizable="false" />
            <!-- 操作列固定右侧：窄屏横向滚动时 4 个按钮仍完整可见。 -->
            <el-table-column label="操作" width="144" align="center" fixed="right" :resizable="false">
              <template #default="{ row }">
                <div class="medicine-list__actions">
                  <el-button v-if="canManagePharmacy" size="small" type="success" @click.stop="openStockDialog(row, 'in')">入库</el-button>
                  <el-button v-if="canManagePharmacy" size="small" type="warning" @click.stop="openStockDialog(row, 'out')">出库</el-button>
                  <el-button v-if="canManagePharmacy" size="small" type="primary" @click.stop="openMedDialog(row)">编辑</el-button>
                  <!-- 删除药品仅管理员（后端 MedicineController DELETE 为 hasRole('ADMIN')） -->
                  <el-popconfirm v-if="canDeleteMedicine" title="确定删除该药品? 删除后不可恢复" @confirm="handleDelete(row.id)">
                    <template #reference>
                      <el-button size="small" type="danger" @click.stop>删除</el-button>
                    </template>
                  </el-popconfirm>
                </div>
              </template>
            </el-table-column>
          </el-table>
        </div>

        <TablePager
          :page="listPage"
          :size="listSize"
          :total="listTotal"
          :loading="loading"
          test-id="medicine-pager"
          @update:page="handlePageChange"
          @update:size="handleSizeChange"
        />
      </el-card>
    </div>

    <el-dialog
      v-model="previewVisible"
      title="药品详情预览"
      width="720px"
      align-center
      class="medicine-list__preview-dialog"
      destroy-on-close
    >
      <template v-if="previewMedicine">
        <div class="medicine-list__preview-scroll">
          <div class="medicine-list__preview-header">
            <div class="medicine-list__medicine-card">
              <div class="medicine-list__avatar">
                <el-icon><FirstAidKit /></el-icon>
              </div>
              <div class="medicine-list__medicine-info">
                <strong>{{ previewMedicine.name }}</strong>
                <span>{{ displayText(previewMedicine.spec) }} · {{ displayText(previewMedicine.manufacturer) }}</span>
              </div>
            </div>

            <div class="medicine-list__stock-overview">
              <div class="medicine-list__stock-number">
                <span>当前库存</span>
                <strong>{{ previewMedicine.stock }}</strong>
              </div>
              <StatusTag :type="stockStatusType(previewMedicine)" :label="stockStatusLabel(previewMedicine)" />
            </div>

            <el-progress
              :percentage="stockPercentage(previewMedicine)"
              :status="stockProgressStatus(previewMedicine)"
              :stroke-width="10"
              class="medicine-list__progress"
            />

            <el-descriptions :column="2" border class="medicine-list__preview-summary">
              <el-descriptions-item label="安全库存">{{ previewMedicine.safetyStock }}</el-descriptions-item>
              <el-descriptions-item label="库存缺口">{{ stockGap(previewMedicine) }}</el-descriptions-item>
              <el-descriptions-item label="零售价">{{ formatMoney(previewMedicine.price) }}</el-descriptions-item>
              <el-descriptions-item label="有效期">{{ displayText(previewMedicine.expiryDate) }}</el-descriptions-item>
              <el-descriptions-item label="批号">{{ displayText(previewMedicine.batchNo) }}</el-descriptions-item>
              <el-descriptions-item label="拼音码">{{ displayText(previewMedicine.pinyinCode) }}</el-descriptions-item>
              <el-descriptions-item label="最近入库时间">{{ formatDateTime(lastStockInTime(previewMedicine)) }}</el-descriptions-item>
            </el-descriptions>
          </div>

          <div class="medicine-list__preview-body">
            <section v-for="item in previewMedicineSections" :key="item.label" class="medicine-list__section">
              <span>{{ item.label }}</span>
              <p>{{ displayText(item.value) }}</p>
            </section>
          </div>
        </div>
      </template>
      <template #footer>
        <el-button @click="previewVisible = false">关闭</el-button>
        <el-button
          v-if="canViewInventoryLogs && previewMedicine"
          type="primary"
          :icon="Tickets"
          @click="openLogDrawer(previewMedicine)"
        >
          库存流水
        </el-button>
      </template>
    </el-dialog>

    <!-- 药品编辑弹窗 -->
    <el-dialog v-model="medDialogVisible" :title="medIsEdit ? '编辑药品' : '新增药品'" width="600px" destroy-on-close>
      <el-alert
        v-if="formError"
        data-testid="medicine-form-error"
        :title="formError"
        type="error"
        show-icon
        :closable="false"
        class="medicine-list__alert"
      />
      <el-form ref="medFormRef" :model="medForm" :rules="medRules" label-width="90px">
        <el-divider content-position="left">基本信息</el-divider>
        <el-form-item label="药品名称" prop="name"><el-input v-model="medForm.name" data-testid="medicine-name" /></el-form-item>
        <el-form-item label="规格"><el-input v-model="medForm.spec" data-testid="medicine-spec" /></el-form-item>
        <el-form-item label="单位"><el-input v-model="medForm.unit" class="medicine-list__unit-input" data-testid="medicine-unit" /></el-form-item>
        <el-divider content-position="left">库存与价格</el-divider>
        <el-form-item label="零售价"><el-input-number v-model="medForm.price" :precision="2" :min="0" data-testid="medicine-price" /></el-form-item>
        <!-- 库存数量不在这里编辑：只能走 /stock-in、/stock-out，避免绕过库存流水。 -->
        <el-form-item label="安全库存"><el-input-number v-model="medForm.safetyStock" :min="0" data-testid="medicine-safety-stock" /></el-form-item>
        <el-divider content-position="left">其他</el-divider>
        <el-form-item label="拼音码"><el-input v-model="medForm.pinyinCode" data-testid="medicine-pinyin" /></el-form-item>
        <el-form-item label="生产厂家"><el-input v-model="medForm.manufacturer" data-testid="medicine-manufacturer" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="medDialogVisible = false">取消</el-button>
        <el-button type="primary" data-testid="medicine-save" :loading="medSaveLoading" @click="saveMed">保存</el-button>
      </template>
    </el-dialog>

    <!-- 出入库弹窗 -->
    <el-dialog v-model="stockDialogVisible" :title="stockType === 'in' ? '入库' : '出库'" width="450px" destroy-on-close>
      <el-alert
        v-if="stockError"
        data-testid="medicine-stock-error"
        :title="stockError"
        type="error"
        show-icon
        :closable="false"
        class="medicine-list__alert"
      />
      <el-form ref="stockFormRef" :model="stockForm" :rules="stockRules" label-width="90px">
        <el-form-item label="药品"><el-input :model-value="stockMedicine?.name" disabled /></el-form-item>
        <el-form-item label="当前库存"><el-input :model-value="stockMedicine?.stock" disabled /></el-form-item>
        <!-- 入库时间由服务端在 stockIn 时写入 last_stock_in_time，表单只读展示，防止手工改时间绕过流水。 -->
        <el-form-item label="入库时间">
          <el-input
            :model-value="stockType === 'in' ? '确认入库时自动记录' : displayText(stockMedicine?.lastStockInTime)"
            disabled
          />
        </el-form-item>
        <el-form-item label="数量" prop="quantity">
          <el-input-number v-model="stockForm.quantity" :min="1" data-testid="medicine-stock-quantity" />
        </el-form-item>
        <el-form-item v-if="stockType === 'in'" label="批号">
          <el-input v-model="stockForm.batchNo" data-testid="medicine-stock-batchno" />
        </el-form-item>
        <el-form-item v-if="stockType === 'in'" label="有效期">
          <el-date-picker v-model="stockForm.expiryDate" type="date" value-format="YYYY-MM-DD" class="medicine-list__form-control" />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="stockForm.remark" data-testid="medicine-stock-remark" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="stockDialogVisible = false">取消</el-button>
        <el-button type="primary" data-testid="medicine-stock-save" :loading="stockSaveLoading" @click="doStock">确认</el-button>
      </template>
    </el-dialog>

    <!-- 库存流水抽屉：全部药品或单药品（从预览弹窗进入）。 -->
    <el-drawer
      v-model="logDrawerVisible"
      :title="logMedicine ? `库存流水 · ${logMedicine.name}` : '库存流水'"
      size="min(1040px, 96vw)"
      class="medicine-list__log-drawer"
      destroy-on-close
    >
      <div class="medicine-list__log-body">
        <div class="medicine-list__log-toolbar">
          <span class="medicine-list__log-hint">
            {{ logMedicine ? `仅显示「${logMedicine.name}」的库存变动` : '显示全部药品的库存变动' }}
          </span>
          <div class="medicine-list__log-actions">
            <el-button v-if="logMedicine" text type="primary" @click="showAllLogs">查看全部药品</el-button>
            <el-button :icon="Refresh" :loading="logLoading" @click="reloadLogs">刷新</el-button>
          </div>
        </div>

        <el-alert
          v-if="logError"
          :title="logError"
          type="error"
          show-icon
          :closable="false"
          class="medicine-list__alert"
        />

        <div class="medicine-list__log-table-wrap">
          <el-table
            v-loading="logLoading"
            :data="logRows"
            stripe
            border
            height="100%"
            row-key="id"
            data-testid="inventory-log-table"
          >
            <template #empty>
              <EmptyState icon="Tickets" title="暂无库存流水" description="药品入库/出库后会在此显示" />
            </template>
            <!-- 后端 logTime 是该笔库存变动时间：入库/出库/退药统一展示，标签用「变动时间」避免误解。 -->
            <el-table-column label="变动时间" width="140" align="center" :resizable="false">
              <template #default="{ row }">{{ formatDateTime(row.logTime) }}</template>
            </el-table-column>
            <el-table-column
              v-if="!logMedicine"
              prop="medicineName"
              label="药品"
              min-width="140"
              show-overflow-tooltip
              :resizable="false"
            />
            <el-table-column label="类型" width="92" align="center" :resizable="false">
              <template #default="{ row }">
                <StatusTag :type="inventoryLogType(row.type).type" :label="inventoryLogType(row.type).label" />
              </template>
            </el-table-column>
            <el-table-column prop="quantity" label="数量" width="72" align="center" :resizable="false" />
            <el-table-column prop="batchNo" label="批号" width="100" show-overflow-tooltip align="center" :resizable="false">
              <template #default="{ row }">{{ displayText(row.batchNo) }}</template>
            </el-table-column>
            <el-table-column prop="expiryDate" label="有效期" width="100" align="center" :resizable="false">
              <template #default="{ row }">{{ displayText(row.expiryDate) }}</template>
            </el-table-column>
            <el-table-column prop="operator" label="操作人" width="90" align="center" :resizable="false">
              <template #default="{ row }">{{ displayText(row.operator) }}</template>
            </el-table-column>
            <el-table-column prop="remark" label="备注" min-width="150" show-overflow-tooltip :resizable="false">
              <template #default="{ row }">{{ displayText(row.remark) }}</template>
            </el-table-column>
          </el-table>
        </div>

        <TablePager
          :page="logPage"
          :size="logSize"
          :total="logTotal"
          :loading="logLoading"
          test-id="inventory-log-pager"
          @update:page="handleLogPageChange"
          @update:size="handleLogSizeChange"
        />
      </div>
    </el-drawer>
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, onMounted, computed, onBeforeUnmount } from 'vue'
import { ElMessage } from 'element-plus'
import type { FormInstance } from 'element-plus'
import { FirstAidKit, Warning, Tickets, Refresh } from '@element-plus/icons-vue'
import dayjs from 'dayjs'
import { listMedicines, listLowStock, createMedicine, updateMedicine, deleteMedicine, stockIn, stockOut } from '../../api/medicine'
import { listInventoryLogs } from '../../api/prescription'
import type { Medicine, MedicineUpsertRequest, InventoryLog, StockRequest } from '../../types'
import PageHeader from '../../components/PageHeader.vue'
import DataToolbar from '../../components/DataToolbar.vue'
import EmptyState from '../../components/EmptyState.vue'
import StatusTag from '../../components/StatusTag.vue'
import TablePager from '../../shared/components/TablePager.vue'
import { usePagedList } from '../../shared/composables/usePagedList'
import { useIdempotencyKey } from '../../shared/api/idempotency'
import { usePermission } from '../../composables/usePermission'
import { useDataChanged } from '../../composables/useDataChange'

const { canManagePharmacy, canDeleteMedicine, canViewInventoryLogs } = usePermission()

/**
 * 后端 `Medicine` 新增的只读字段 `lastStockInTime`（ISO datetime 或 null）。
 * 类型定义在 `src/types/**`（本任务不改该目录），这里用局部扩展保证类型安全；
 * Lead 在 types 层补上该字段后，可删除此扩展。
 */
type MedicineWithStockInTime = Medicine & { lastStockInTime?: string | null }

function lastStockInTime(medicine: Medicine): string | null | undefined {
  return (medicine as MedicineWithStockInTime).lastStockInTime
}

/**
 * 编辑表单状态：刻意不含 `id/code/createTime/updateTime/stock`。
 * 库存变更只能走 `/stock-in`、`/stock-out`；只读字段永远进不了请求体。
 */
interface MedicineFormState {
  name: string
  spec: string
  unit: string
  price: number
  safetyStock: number
  pinyinCode: string
  manufacturer: string
  status: number
}

const keyword = ref('')
const actionError = ref('')
const loadError = ref('')
/** all=启用药品列表；low=低库存预警。两种视图都走服务端分页。 */
const listMode = ref<'all' | 'low'>('all')
const previewVisible = ref(false)
const previewMedicine = ref<Medicine | null>(null)
const medDialogVisible = ref(false)
/** 编辑目标 id 与表单分离：新增时不会残留上一次编辑的 id。 */
const medEditingId = ref<number | null>(null)
const medIsEdit = computed(() => medEditingId.value !== null)
const medFormRef = ref<FormInstance>()
const medSaveLoading = ref(false)
const formError = ref('')
const medForm = reactive<MedicineFormState>({
  name: '',
  spec: '',
  unit: '盒',
  price: 0,
  safetyStock: 10,
  pinyinCode: '',
  manufacturer: '',
  status: 1,
})
const medRules = { name: [{ required: true, message: '请输入药品名称', trigger: 'blur' }] }

const stockDialogVisible = ref(false)
const stockType = ref<'in'|'out'>('in')
const stockMedicine = ref<Medicine | null>(null)
const stockFormRef = ref<FormInstance>()
const stockSaveLoading = ref(false)
const stockError = ref('')
const stockForm = reactive<StockRequest>({ quantity: 1, batchNo: '', expiryDate: '', remark: '' })
const stockRules = { quantity: [{ required: true, message: '请输入数量', trigger: 'blur' }] }

/** 药品列表（服务端分页；关键字/模式变化时由 fetcher 闭包读取）。 */
const medicineState = usePagedList<Medicine>((page, size) => {
  if (listMode.value === 'low') {
    return listLowStock({ page, size }).then((r) => r.data)
  }
  const value = keyword.value.trim()
  return listMedicines({ keyword: value || undefined, page, size }).then((r) => r.data)
})
const tableData = medicineState.rows
const loading = medicineState.loading
const listPage = medicineState.page
const listSize = medicineState.size
const listTotal = medicineState.total

/** 库存流水抽屉：null=全部药品；否则只看预览中选中的药品。 */
const logDrawerVisible = ref(false)
const logMedicine = ref<Medicine | null>(null)
const logError = ref('')
const logState = usePagedList<InventoryLog>((page, size) =>
  listInventoryLogs({ medicineId: logMedicine.value?.id, page, size }).then((r) => r.data),
)
const logRows = logState.rows
const logLoading = logState.loading
const logPage = logState.page
const logSize = logState.size
const logTotal = logState.total

/** 库存流水类型文案/配色（后端 type：1入库 2出库 3盘盈 4盘亏 5退药）。 */
type LogTagType = 'success' | 'warning' | 'danger' | 'info'
const INVENTORY_LOG_TYPES: Record<number, { label: string; type: LogTagType }> = {
  1: { label: '入库', type: 'success' },
  2: { label: '出库', type: 'danger' },
  3: { label: '盘盈', type: 'info' },
  4: { label: '盘亏', type: 'warning' },
  5: { label: '退药', type: 'info' },
}

function inventoryLogType(type?: number): { label: string; type: LogTagType } {
  return INVENTORY_LOG_TYPES[type ?? -1] ?? { label: '其他', type: 'info' }
}

/** 出入库幂等键：同一药品 + 同一请求体复用；换药品/改数量/成功提交后换新 Key。 */
const stockIdem = useIdempotencyKey(() => ({
  medicineId: stockMedicine.value?.id ?? null,
  type: stockType.value,
  payload: buildStockPayload(),
}))

/** 把 axios 拦截器抛出的错误转成可读文案（拦截器已带出后端 message）。 */
function toErrorText(error: unknown): string {
  if (error instanceof Error && error.message) return error.message
  if (typeof error === 'string' && error) return error
  return '操作失败，请稍后重试'
}

const previewMedicineSections = computed(() => {
  const medicine = previewMedicine.value
  if (!medicine) return []
  return [
    { label: '规格', value: medicine.spec },
    { label: '单位', value: medicine.unit },
    { label: '生产厂家', value: medicine.manufacturer },
  ]
})

async function reloadCurrent() {
  loadError.value = ''
  await medicineState.load()
  if (medicineState.error.value) loadError.value = toErrorText(medicineState.error.value)
}

/** 搜索：切回普通列表并回到第一页（服务端 keyword）。 */
async function loadData() {
  listMode.value = 'all'
  loadError.value = ''
  await medicineState.reset()
  if (medicineState.error.value) loadError.value = toErrorText(medicineState.error.value)
}

async function showLowStock() {
  // 库存预警列表不接受关键字：清空输入框，避免看起来在按关键字过滤
  if (searchTimer) clearTimeout(searchTimer)
  keyword.value = ''
  listMode.value = 'low'
  loadError.value = ''
  await medicineState.reset()
  if (medicineState.error.value) loadError.value = toErrorText(medicineState.error.value)
}

async function refreshList() {
  // 保存/出入库/删除之后刷新：保持当前视图（普通列表或库存预警）与页码。
  await reloadCurrent()
}

/** 打开库存流水抽屉：传药品=只看该药品，不传=全部药品。 */
async function openLogDrawer(medicine?: Medicine) {
  logMedicine.value = medicine ?? null
  logError.value = ''
  logDrawerVisible.value = true
  await logState.reset()
  if (logState.error.value) logError.value = toErrorText(logState.error.value)
}

/** 抽屉内切回全部药品流水。 */
async function showAllLogs() {
  logMedicine.value = null
  await reloadLogs()
}

async function reloadLogs() {
  logError.value = ''
  await logState.load()
  if (logState.error.value) logError.value = toErrorText(logState.error.value)
}

function handleLogPageChange(value: number) {
  void (async () => {
    await logState.setPage(value)
    if (logState.error.value) logError.value = toErrorText(logState.error.value)
  })()
}

function handleLogSizeChange(value: number) {
  void (async () => {
    await logState.setSize(value)
    if (logState.error.value) logError.value = toErrorText(logState.error.value)
  })()
}

let searchTimer: ReturnType<typeof setTimeout> | null = null

/** 输入即搜索（250ms 防抖）。 */
function handleSearch() {
  if (searchTimer) clearTimeout(searchTimer)
  searchTimer = setTimeout(() => void loadData(), 250)
}

function handlePageChange(value: number) {
  void (async () => {
    await medicineState.setPage(value)
    if (medicineState.error.value) loadError.value = toErrorText(medicineState.error.value)
  })()
}

function handleSizeChange(value: number) {
  void (async () => {
    await medicineState.setSize(value)
    if (medicineState.error.value) loadError.value = toErrorText(medicineState.error.value)
  })()
}

/** 新建后跳到包含新记录的最后一页（列表按 id 升序）。 */
async function focusLastPage() {
  if (listMode.value !== 'all' || keyword.value.trim()) return
  const lastPage = Math.floor(listTotal.value / listSize.value)
  if (lastPage > listPage.value) await medicineState.setPage(lastPage)
}

function openMedDialog(row?: Medicine) {
  medEditingId.value = row?.id ?? null
  formError.value = ''
  medForm.name = row?.name ?? ''
  medForm.spec = row?.spec ?? ''
  medForm.unit = row?.unit ?? '盒'
  medForm.price = row?.price ?? 0
  medForm.safetyStock = row?.safetyStock ?? 10
  medForm.pinyinCode = row?.pinyinCode ?? ''
  medForm.manufacturer = row?.manufacturer ?? ''
  medForm.status = row?.status ?? 1
  medDialogVisible.value = true
}

function openPreview(row: Medicine) {
  previewMedicine.value = row
  previewVisible.value = true
}

async function saveMed() {
  const valid = await medFormRef.value?.validate().catch(() => false)
  if (!valid) return
  const creating = !medEditingId.value
  medSaveLoading.value = true
  formError.value = ''
  try {
    const payload = buildMedicinePayload()
    if (medEditingId.value) await updateMedicine(medEditingId.value, payload)
    else await createMedicine(payload)
    ElMessage.success('保存成功')
    medDialogVisible.value = false
    await refreshList()
    if (creating) await focusLastPage()
  } catch (error) {
    formError.value = toErrorText(error)
  } finally {
    medSaveLoading.value = false
  }
}

async function handleDelete(id?: number) {
  if (!id) return
  actionError.value = ''
  try {
    await deleteMedicine(id)
    ElMessage.success('删除成功')
    await refreshList()
  } catch (error) {
    actionError.value = toErrorText(error)
  }
}

function openStockDialog(row: Medicine, type: 'in'|'out') {
  stockType.value = type
  stockMedicine.value = row
  stockError.value = ''
  Object.assign(stockForm, { quantity: 1, batchNo: '', expiryDate: '', remark: '' })
  // 打开弹窗视为新的一次尝试：即使上一次失败留下同 Key，也不复用旧请求体。
  stockIdem.rotate()
  stockDialogVisible.value = true
}

/** 出入库请求体显式白名单（`StockRequest`）：`operator` 由服务端按当前会话注入。 */
function buildStockPayload(): StockRequest {
  const payload: StockRequest = { quantity: stockForm.quantity }
  const batchNo = (stockForm.batchNo ?? '').trim()
  if (batchNo) payload.batchNo = batchNo
  if (stockForm.expiryDate) payload.expiryDate = stockForm.expiryDate
  const remark = (stockForm.remark ?? '').trim()
  if (remark) payload.remark = remark
  return payload
}

async function doStock() {
  const valid = await stockFormRef.value?.validate().catch(() => false)
  if (!valid || !stockMedicine.value?.id) return
  stockSaveLoading.value = true
  stockError.value = ''
  try {
    const payload = buildStockPayload()
    const idempotencyKey = stockIdem.current()
    if (stockType.value === 'in') await stockIn(stockMedicine.value.id, payload, idempotencyKey)
    else await stockOut(stockMedicine.value.id, payload, idempotencyKey)
    ElMessage.success(stockType.value === 'in' ? '入库成功' : '出库成功')
    // 成功即完成一次业务尝试：下一次出入库使用新 Key。
    stockIdem.rotate()
    stockDialogVisible.value = false
    await refreshList()
  } catch (error) {
    // 失败保留 Key：同一笔超时重试会命中服务端幂等，不会重复扣/补库存。
    stockError.value = toErrorText(error)
  } finally {
    stockSaveLoading.value = false
  }
}

/**
 * 显式白名单构造请求体：只发后端 `MedicineRequest` 允许的字段。
 * 不含 `stock`（库存只能走出入库）与 `id/code/createTime/updateTime`；
 * `status` 必须回传：后端 update 用请求值覆盖状态，缺省会用实体默认值 1 把停用药品重新启用。
 */
function buildMedicinePayload(): MedicineUpsertRequest {
  const payload: MedicineUpsertRequest = {
    name: medForm.name.trim(),
    price: medForm.price,
    safetyStock: medForm.safetyStock,
    status: medForm.status,
  }
  const spec = medForm.spec.trim()
  if (spec) payload.spec = spec
  const unit = medForm.unit.trim()
  if (unit) payload.unit = unit
  const pinyinCode = medForm.pinyinCode.trim()
  if (pinyinCode) payload.pinyinCode = pinyinCode
  const manufacturer = medForm.manufacturer.trim()
  if (manufacturer) payload.manufacturer = manufacturer
  return payload
}

function isLowStock(medicine: Medicine) {
  return (medicine.stock || 0) <= (medicine.safetyStock || 0)
}

function stockGap(medicine: Medicine) {
  return Math.max((medicine.safetyStock || 0) - (medicine.stock || 0), 0)
}

function stockPercentage(medicine: Medicine) {
  if (!medicine.safetyStock) return 100
  return Math.min(Math.round((medicine.stock / medicine.safetyStock) * 100), 100)
}

function stockProgressStatus(medicine: Medicine) {
  return isLowStock(medicine) ? 'exception' : 'success'
}

function stockStatusType(medicine: Medicine) {
  return isLowStock(medicine) ? 'danger' : 'success'
}

function stockStatusLabel(medicine: Medicine) {
  return `${medicine.stock || 0}${medicine.unit || ''}`
}

function formatMoney(value?: number) {
  return `¥${(value || 0).toFixed(2)}`
}

/** 统一时间展示：入库时间/流水时间精确到分钟，空值显示 -。 */
function formatDateTime(value?: string | null) {
  if (value === undefined || value === null || value === '') return '-'
  const time = dayjs(value)
  return time.isValid() ? time.format('YYYY-MM-DD HH:mm') : value
}

function displayText(value?: string | number | null) {
  if (value === undefined || value === null || value === '') return '-'
  return String(value)
}

onBeforeUnmount(() => {
  if (searchTimer) clearTimeout(searchTimer)
})

useDataChanged(() => { void refreshList() }, ['pharmacy'])

onMounted(loadData)
</script>

<style scoped>
.medicine-list {
  height: max(560px, calc(100vh - var(--header-height) - var(--content-padding) * 2));
  display: flex;
  flex-direction: column;
  min-width: 0;
}

.medicine-list__workspace {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
}

.medicine-list__panel {
  min-width: 0;
  height: 100%;
  display: flex;
  flex-direction: column;
  border-radius: var(--radius-card);
  overflow: hidden;
}

.medicine-list__panel :deep(.el-card__header) {
  flex-shrink: 0;
}

.medicine-list__panel :deep(.el-card__body) {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
  padding: var(--space-lg);
}

.medicine-list__panel-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-md);
}

.medicine-list__panel-title {
  display: inline-flex;
  align-items: center;
  gap: var(--space-sm);
  color: var(--text-primary);
  font-weight: 600;
}

.medicine-list__panel-meta {
  color: var(--text-muted);
  font-size: var(--font-size-sm);
  white-space: nowrap;
}

.medicine-list__alert {
  flex-shrink: 0;
  margin-bottom: var(--space-md);
}



.medicine-list__table-wrap {
  flex: 1;
  min-height: 0;
  overflow: hidden;
}

.medicine-list__table-wrap :deep(.el-table) {
  width: 100%;
}

/* 库存流水抽屉：头部工具条 + 可滚动表格 + 分页，撑满抽屉高度 */
.medicine-list__log-drawer :deep(.el-drawer__body) {
  display: flex;
  flex-direction: column;
  min-height: 0;
  padding: var(--space-lg);
  overflow: hidden;
}

.medicine-list__log-body {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
}

.medicine-list__log-toolbar {
  flex-shrink: 0;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-md);
  margin-bottom: var(--space-md);
}

.medicine-list__log-hint {
  min-width: 0;
  overflow: hidden;
  color: var(--text-muted);
  font-size: var(--font-size-sm);
  white-space: nowrap;
  text-overflow: ellipsis;
}

.medicine-list__log-actions {
  flex-shrink: 0;
  display: flex;
  align-items: center;
  gap: var(--space-sm);
}

.medicine-list__log-table-wrap {
  flex: 1;
  min-height: 0;
  overflow: hidden;
}

.medicine-list__log-table-wrap :deep(.el-table) {
  width: 100%;
}

.medicine-list__actions {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 2px 8px;
  align-items: center;
  justify-items: center;
}

/* Element Plus 会给相邻按钮加 margin-left，网格内会破坏两列对齐 */
.medicine-list__actions :deep(.el-button + .el-button) {
  margin-left: 0;
}

.medicine-list__name {
  font-weight: 500;
  color: var(--text-primary);
}

.medicine-list__code {
  font-size: var(--font-size-xs);
  color: var(--text-muted);
}

.medicine-list :deep(.medicine-list__tag-cell .cell) {
  overflow: visible;
  text-overflow: clip;
  white-space: nowrap;
}

:global(.medicine-list__preview-dialog .el-dialog) {
  height: 520px;
  max-height: 80vh;
  margin-top: auto !important;
  margin-bottom: auto !important;
  display: flex;
  flex-direction: column;
}

:global(.medicine-list__preview-dialog .el-dialog__body) {
  flex: 1;
  padding: 0;
  overflow: hidden;
}

.medicine-list__preview-scroll {
  height: 100%;
  padding: var(--space-lg);
  overflow-y: auto;
  box-sizing: border-box;
}

.medicine-list__preview-header {
  padding-bottom: var(--space-lg);
  border-bottom: 1px solid var(--border-light);
}

.medicine-list__preview-body {
  padding-top: var(--space-lg);
  display: grid;
  gap: var(--space-md);
}

.medicine-list__preview-summary {
  margin-top: var(--space-lg);
}

.medicine-list__medicine-card {
  flex-shrink: 0;
  display: flex;
  align-items: center;
  gap: var(--space-md);
  padding: var(--space-md);
  margin-bottom: var(--space-lg);
  border: 1px solid var(--border-light);
  border-radius: var(--radius-table);
  background: var(--bg-toolbar);
}

.medicine-list__avatar {
  flex: 0 0 44px;
  width: 44px;
  height: 44px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  border-radius: var(--radius-table);
  color: var(--color-primary);
  background: var(--color-primary-light);
  font-size: var(--font-size-xl);
}

.medicine-list__medicine-info {
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: var(--space-xs);
}

.medicine-list__medicine-info strong {
  color: var(--text-primary);
  font-size: var(--font-size-lg);
  line-height: 1.3;
}

.medicine-list__medicine-info span {
  color: var(--text-muted);
  font-size: var(--font-size-sm);
  line-height: 1.4;
  word-break: break-word;
}

.medicine-list__stock-overview {
  flex-shrink: 0;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-md);
  margin-bottom: var(--space-md);
}

.medicine-list__stock-number span {
  display: block;
  margin-bottom: var(--space-xs);
  color: var(--text-muted);
  font-size: var(--font-size-xs);
}

.medicine-list__stock-number strong {
  color: var(--text-primary);
  font-size: var(--font-size-4xl);
  line-height: 1;
}

.medicine-list__progress {
  flex-shrink: 0;
  margin-bottom: var(--space-lg);
}

.medicine-list__identity {
  flex-shrink: 0;
  margin-bottom: var(--space-lg);
}

.medicine-list__section {
  min-width: 0;
  padding: var(--space-md);
  border: 1px solid var(--border-light);
  border-radius: var(--radius-table);
  background: var(--bg-card);
}

.medicine-list__section span {
  display: block;
  margin-bottom: var(--space-xs);
  color: var(--text-muted);
  font-size: var(--font-size-xs);
}

.medicine-list__section p {
  margin: 0;
  color: var(--text-primary);
  font-size: var(--font-size-sm);
  line-height: 1.7;
  word-break: break-word;
}

.medicine-list__unit-input {
  width: 120px;
}

.medicine-list :deep(.medicine-list__form-control) {
  width: 100%;
}

@media (max-width: 1180px) {
  .medicine-list {
    height: auto;
    min-height: max(560px, calc(100vh - var(--header-height) - var(--content-padding) * 2));
  }

  .medicine-list__workspace {
    height: auto;
  }

  .medicine-list__panel {
    min-height: 620px;
  }

  .medicine-list__table-wrap {
    flex: none;
    height: clamp(360px, 48vh, 560px);
    min-height: 0;
  }

  :global(.medicine-list__preview-dialog .el-dialog) {
    height: 480px;
  }
}

@media (max-width: 768px) {
  .medicine-list__table-wrap {
    height: 320px;
  }

  .medicine-list__panel :deep(.el-card__body) {
    padding: var(--space-md);
  }
}
</style>
