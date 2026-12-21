<template>
  <div class="prescription-view">
    <PageHeader title="处方管理" />

    <div class="prescription-view__workspace">
      <el-card shadow="hover" class="prescription-view__panel">
        <template #header>
          <div class="prescription-view__panel-header">
            <div class="prescription-view__panel-title">
              <el-icon><User /></el-icon>
              <span>已就诊患者</span>
            </div>
            <span class="prescription-view__panel-meta">共 {{ regTotal }} 位</span>
          </div>
        </template>

        <div class="prescription-view__toolbar">
          <el-button :icon="Refresh" :loading="regLoading" @click="loadRegs">刷新</el-button>
        </div>

        <div class="prescription-view__table-wrap">
          <el-table
            v-loading="regLoading"
            :data="displayCompletedRegs"
            stripe
            border
            highlight-current-row
            height="100%"
            :default-sort="{ prop: 'code', order: 'ascending' }"
            :row-class-name="patientRowClassName"
            @row-click="handleSelectPatient"
          >
            <template #empty>
              <EmptyState icon="User" title="暂无已就诊患者" description="医生完成就诊后此处显示" />
            </template>
            <el-table-column prop="code" label="ID" width="120" align="center" />
            <el-table-column prop="seqNo" label="排队号" width="76" align="center" />
            <el-table-column prop="patientName" label="患者" min-width="120" align="center" />
            <el-table-column prop="doctorName" label="医生" min-width="120" align="center">
              <template #header>
                <div class="table-filter-header">
                  <span>医生</span>
                  <el-dropdown trigger="click" :hide-on-click="false" popper-class="table-filter-dropdown">
                    <el-icon class="table-filter-icon" :class="{ 'is-active': activeFiltersReg.doctorName.length }"><Filter /></el-icon>
                    <template #dropdown>
                      <el-dropdown-menu>
                        <el-checkbox-group v-model="activeFiltersReg.doctorName" class="table-filter-group">
                          <el-dropdown-item v-for="opt in doctorFilters" :key="opt.value">
                            <el-checkbox :label="opt.value">{{ opt.text }}</el-checkbox>
                          </el-dropdown-item>
                        </el-checkbox-group>
                      </el-dropdown-menu>
                    </template>
                  </el-dropdown>
                </div>
              </template>
            </el-table-column>
            <el-table-column prop="departmentName" label="科室" min-width="120" align="center">
              <template #header>
                <div class="table-filter-header">
                  <span>科室</span>
                  <el-dropdown trigger="click" :hide-on-click="false" popper-class="table-filter-dropdown">
                    <el-icon class="table-filter-icon" :class="{ 'is-active': activeFiltersReg.departmentName.length }"><Filter /></el-icon>
                    <template #dropdown>
                      <el-dropdown-menu>
                        <el-checkbox-group v-model="activeFiltersReg.departmentName" class="table-filter-group">
                          <el-dropdown-item v-for="opt in deptFilters" :key="opt.value">
                            <el-checkbox :label="opt.value">{{ opt.text }}</el-checkbox>
                          </el-dropdown-item>
                        </el-checkbox-group>
                      </el-dropdown-menu>
                    </template>
                  </el-dropdown>
                </div>
              </template>
            </el-table-column>
            <el-table-column prop="timeSlot" label="时段" min-width="90" align="center">
              <template #header>
                <div class="table-filter-header">
                  <span>时段</span>
                  <el-dropdown trigger="click" :hide-on-click="false" popper-class="table-filter-dropdown">
                    <el-icon class="table-filter-icon" :class="{ 'is-active': activeFiltersReg.timeSlot.length }"><Filter /></el-icon>
                    <template #dropdown>
                      <el-dropdown-menu>
                        <el-checkbox-group v-model="activeFiltersReg.timeSlot" class="table-filter-group">
                          <el-dropdown-item v-for="opt in timeSlotFilters" :key="opt.value">
                            <el-checkbox :label="opt.value">{{ opt.text }}</el-checkbox>
                          </el-dropdown-item>
                        </el-checkbox-group>
                      </el-dropdown-menu>
                    </template>
                  </el-dropdown>
                </div>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="116" fixed="right" align="center">
              <template #default="{ row }">
                <el-button size="small" type="primary" text @click.stop="handleSelectPatient(row)">选择</el-button>
              </template>
            </el-table-column>
          </el-table>
        </div>

        <el-alert
          v-if="leftError"
          data-testid="prescription-left-error"
          :title="leftError"
          type="error"
          show-icon
          :closable="false"
          class="prescription-view__alert"
        />

        <TablePager
          :page="regPage"
          :size="regSize"
          :total="regTotal"
          :loading="regLoading"
          test-id="prescription-reg-pager"
          @update:page="handleRegPage"
          @update:size="handleRegSize"
        />
      </el-card>

      <el-card shadow="hover" class="prescription-view__panel">
        <template #header>
          <div class="prescription-view__panel-header">
            <div class="prescription-view__panel-title">
              <el-icon><Goods /></el-icon>
              <span>处方编辑</span>
            </div>
            <span class="prescription-view__panel-meta">
              {{ existingPrescription ? prescStatusText(existingPrescription.status) : selectedReg ? '待开立' : '未选择患者' }}
            </span>
          </div>
        </template>

        <div class="prescription-view__editor-wrap">
          <template v-if="selectedReg">
            <div class="prescription-view__patient-strip">
              <span>患者: {{ selectedReg.patientName || '-' }}</span>
              <span>医生: {{ selectedReg.doctorName || '-' }}</span>
            </div>

            <div v-if="!existingPrescription && canCreatePrescription" class="prescription-view__editor-section">
              <div class="prescription-view__medicine-toolbar">
                <el-input
                  v-model="medKw"
                  placeholder="搜索药品"
                  clearable
                  :prefix-icon="Search"
                  class="prescription-view__medicine-keyword"
                  @keyup.enter="searchMeds"
                />
                <el-select v-model="selectedMedId" placeholder="选择药品" filterable class="prescription-view__medicine-select">
                  <el-option v-for="m in medResults" :key="m.id" :label="`${m.name} (${m.spec}) ¥${m.price}`" :value="m.id" />
                </el-select>
                <el-input-number v-model="itemQty" :min="1" :max="999" class="prescription-view__quantity-input" />
                <el-input v-model="itemUsage" placeholder="用法用量" class="prescription-view__usage-input" />
                <el-button :icon="Search" @click="searchMeds">搜索</el-button>
                <el-button type="primary" :icon="Plus" @click="addItem">添加</el-button>
              </div>

              <TablePager
                :page="medPage"
                :size="medSize"
                :total="medTotal"
                :loading="medLoading"
                layout="total, prev, pager, next"
                test-id="prescription-med-pager"
                class="prescription-view__medicine-pager"
                @update:page="handleMedPage"
                @update:size="handleMedSize"
              />

              <div class="prescription-view__items-wrap">
                <el-table
                  :data="displaySortedItems"
                  stripe
                  border
                  height="100%"
                  :default-sort="{ prop: 'medicineId', order: 'ascending' }"
                >
                  <template #empty>
                    <EmptyState icon="Goods" title="暂无处方明细" description="搜索药品后添加到处方" />
                  </template>
                  <el-table-column prop="medicineCode" label="ID" width="120" align="center" />
                  <el-table-column prop="medicineName" label="药品" min-width="150">
                    <template #header>
                      <div class="table-filter-header">
                        <span>药品</span>
                        <el-dropdown trigger="click" :hide-on-click="false" popper-class="table-filter-dropdown">
                          <el-icon class="table-filter-icon" :class="{ 'is-active': activeFiltersItems.medicineName.length }"><Filter /></el-icon>
                          <template #dropdown>
                            <el-dropdown-menu>
                              <el-checkbox-group v-model="activeFiltersItems.medicineName" class="table-filter-group">
                                <el-dropdown-item v-for="opt in itemNameFilters" :key="opt.value">
                                  <el-checkbox :label="opt.value">{{ opt.text }}</el-checkbox>
                                </el-dropdown-item>
                              </el-checkbox-group>
                            </el-dropdown-menu>
                          </template>
                        </el-dropdown>
                      </div>
                    </template>
                  </el-table-column>
                  <el-table-column prop="medicineSpec" label="规格" min-width="110" align="center" />
                  <el-table-column prop="quantity" label="数量" width="76" align="center" />
                  <el-table-column label="单价（预估）" width="100" align="center">
                    <template #default="{ row }">{{ formatMoney(row.previewUnitPrice) }}</template>
                  </el-table-column>
                  <el-table-column label="金额（预估）" width="100" align="center">
                    <template #default="{ row }">{{ formatMoney((row.previewUnitPrice || 0) * row.quantity) }}</template>
                  </el-table-column>
                  <el-table-column prop="usageDesc" label="用法" min-width="160" />
                  <el-table-column label="操作" width="96" fixed="right" align="center">
                    <template #default="{ $index }">
                      <el-popconfirm title="确定移除该药品?" @confirm="removeItem($index)">
                        <template #reference><el-button size="small" type="danger" :icon="Delete">移除</el-button></template>
                      </el-popconfirm>
                    </template>
                  </el-table-column>
                </el-table>
              </div>

              <div class="prescription-view__editor-footer">
                <el-text>
                  预估总金额: <strong>¥{{ previewTotalAmount.toFixed(2) }}</strong>
                  <span class="prescription-view__amount-hint">（最终金额以服务端返回为准）</span>
                </el-text>
                <el-button type="primary" :icon="DocumentChecked" :loading="saveLoading" :disabled="items.length === 0" @click="savePrescription">保存处方</el-button>
              </div>
            </div>

            <div v-else-if="existingPrescription" class="prescription-view__editor-section">
              <div class="prescription-view__items-wrap">
                <el-table
                  :data="displaySortedExistingItems"
                  stripe
                  border
                  height="100%"
                  :default-sort="{ prop: 'medicineId', order: 'ascending' }"
                >
                  <template #empty>
                    <EmptyState icon="Goods" title="暂无处方明细" />
                  </template>
                  <el-table-column prop="code" label="ID" width="120" align="center" />
                  <el-table-column prop="medicineName" label="药品" min-width="150">
                    <template #header>
                      <div class="table-filter-header">
                        <span>药品</span>
                        <el-dropdown trigger="click" :hide-on-click="false" popper-class="table-filter-dropdown">
                          <el-icon class="table-filter-icon" :class="{ 'is-active': activeFiltersExisting.medicineName.length }"><Filter /></el-icon>
                          <template #dropdown>
                            <el-dropdown-menu>
                              <el-checkbox-group v-model="activeFiltersExisting.medicineName" class="table-filter-group">
                                <el-dropdown-item v-for="opt in existingItemNameFilters" :key="opt.value">
                                  <el-checkbox :label="opt.value">{{ opt.text }}</el-checkbox>
                                </el-dropdown-item>
                              </el-checkbox-group>
                            </el-dropdown-menu>
                          </template>
                        </el-dropdown>
                      </div>
                    </template>
                  </el-table-column>
                  <el-table-column prop="medicineSpec" label="规格" min-width="110" align="center" />
                  <el-table-column prop="quantity" label="数量" width="76" align="center" />
                  <el-table-column prop="unitPrice" label="单价" width="90" align="center">
                    <template #default="{ row }">{{ formatMoney(row.unitPrice) }}</template>
                  </el-table-column>
                  <el-table-column prop="usageDesc" label="用法" min-width="160" />
                  <el-table-column prop="amount" label="金额" width="90" fixed="right" align="center">
                    <template #default="{ row }">{{ formatMoney(row.amount) }}</template>
                  </el-table-column>
                </el-table>
              </div>

              <div class="prescription-view__editor-footer">
                <el-text>总金额: <strong>¥{{ (existingPrescription.totalAmount || 0).toFixed(2) }}</strong></el-text>
                <div class="prescription-view__editor-actions">
                  <!-- 发药/退药/作废：后端 PrescriptionController 均为 hasAnyRole('ADMIN','PHARMACIST') -->
                  <el-button v-if="existingPrescription.status === 0 && canDispense" type="success" :icon="CircleCheck" :loading="dispenseLoading" @click="handleDispense">确认取药</el-button>
                  <!-- 退药：仅「已取药」(status=2) 可退；PUT /prescriptions/{id}/return，权限同发药 -->
                  <el-button v-if="existingPrescription.status === 2 && canDispense" type="warning" :icon="RefreshLeft" :loading="returnLoading" @click="handleReturn">退药</el-button>
                  <el-button v-if="existingPrescription.status === 0 && canCancelPrescription" type="danger" :icon="Delete" :loading="cancelLoading" @click="handleCancel">作废处方</el-button>
                </div>
              </div>
            </div>

            <div v-else class="prescription-view__editor-empty">
              <EmptyState icon="Lock" title="当前账号无开方权限" description="药剂师负责审方、发药与库存；开方请由医生完成" />
            </div>
          </template>

          <div v-else class="prescription-view__editor-empty">
            <EmptyState icon="Document" title="请先选择患者" description="在左侧点击已就诊患者开始开立处方" />
          </div>
        </div>
      </el-card>
    </div>
  </div>
</template>

<script setup lang="ts">
import { ref, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { CircleCheck, Delete, DocumentChecked, Filter, Goods, Plus, Refresh, RefreshLeft, Search, User } from '@element-plus/icons-vue'
import { listRegistrations } from '../../api/registration'
import { listMedicines } from '../../api/medicine'
import {
  getByRecord,
  createPrescription,
  dispensePrescription,
  cancelPrescription,
  returnPrescription,
} from '../../api/prescription'
import { listMedicalRecords } from '../../api/medical-record'
import type { Registration, Medicine, Prescription, PrescriptionCreateRequest, PrescriptionItemCreate } from '../../types'
import PageHeader from '../../components/PageHeader.vue'
import EmptyState from '../../components/EmptyState.vue'
import TablePager from '../../shared/components/TablePager.vue'
import { usePagedList } from '../../shared/composables/usePagedList'
import { useIdempotencyKey } from '../../shared/api/idempotency'
import { usePermission } from '../../composables/usePermission'
import { useDataChanged } from '../../composables/useDataChange'

const { canCreatePrescription, canDispense, canCancelPrescription } = usePermission()

/**
 * 编辑中的处方明细草稿：仅在本地做“预估金额”展示，提交时必须收敛为
 * `PrescriptionItemCreate`（medicineId/quantity/dosage/usageDesc），不发送任何金额字段。
 */
interface PrescriptionItemDraft extends PrescriptionItemCreate {
  medicineName?: string
  medicineSpec?: string
  medicineUnit?: string
  medicineCode?: string
  previewUnitPrice?: number
}

const selectedReg = ref<Registration | null>(null)
const existingPrescription = ref<Prescription | null>(null)
const medKw = ref('')
const selectedMedId = ref<number>()
const itemQty = ref(1)
const itemUsage = ref('遵医嘱')
const items = ref<PrescriptionItemDraft[]>([])
const saveLoading = ref(false)
const dispenseLoading = ref(false)
const cancelLoading = ref(false)
const returnLoading = ref(false)
const leftError = ref('')

/** 幂等键的「请求体签名」：只有实际提交时才写入最终 payload。 */
const pendingPrescription = ref<PrescriptionCreateRequest | null>(null)
const prescriptionIdem = useIdempotencyKey(() => pendingPrescription.value)

function toErrorText(error: unknown): string {
  if (error instanceof Error && error.message) return error.message
  if (typeof error === 'string' && error) return error
  return '操作失败，请稍后重试'
}

/* ===== 已就诊患者（status=2，服务端过滤 + 分页） ===== */
const regState = usePagedList<Registration>((page, size) =>
  listRegistrations({ status: 2, page, size }).then((r) => r.data),
)
const completedRegs = regState.rows
const regLoading = regState.loading
const regPage = regState.page
const regSize = regState.size
const regTotal = regState.total

/* ===== 药品选择（服务端分页 + 关键字搜索） ===== */
const medState = usePagedList<Medicine>((page, size) => {
  const value = medKw.value.trim()
  return listMedicines({ keyword: value || undefined, page, size }).then((r) => r.data)
})
const medResults = medState.rows
const medLoading = medState.loading
const medPage = medState.page
const medSize = medState.size
const medTotal = medState.total

const prescStatusText = (s: number) =>
  ['待缴费', '已缴费', '已取药', '已作废', '已退药'][s] || '未知'
// 0 待缴费=warning / 1 已缴费=primary / 2 已取药=success / 3 已作废=info / 4 已退药=info（灰）
const previewTotalAmount = computed(() =>
  items.value.reduce((sum, i) => sum + (i.previewUnitPrice || 0) * i.quantity, 0)
)
const formatMoney = (amount?: number) => `¥${Number(amount || 0).toFixed(2)}`

// 按 medicineId 升序展示处方明细
const sortedItems = computed(() =>
  [...items.value].sort((a, b) => (a.medicineId ?? 0) - (b.medicineId ?? 0))
)
const sortedExistingItems = computed(() =>
  [...(existingPrescription.value?.items || [])].sort((a, b) => (a.medicineId ?? 0) - (b.medicineId ?? 0))
)

function uniqueOptions<T extends Record<string, any>>(list: T[], key: keyof T) {
  const values = Array.from(new Set(list.map(item => item[key]).filter(v => v !== undefined && v !== null && v !== '')))
  return values.map(v => ({ text: String(v), value: v }))
}

const deptFilters = computed(() => uniqueOptions(completedRegs.value, 'departmentName'))
const doctorFilters = computed(() => uniqueOptions(completedRegs.value, 'doctorName'))
const timeSlotFilters = computed(() => uniqueOptions(completedRegs.value, 'timeSlot'))
const itemNameFilters = computed(() => uniqueOptions(items.value, 'medicineName'))
const existingItemNameFilters = computed(() => uniqueOptions(existingPrescription.value?.items || [], 'medicineName'))

const activeFiltersReg = ref({
  doctorName: [] as string[],
  departmentName: [] as string[],
  timeSlot: [] as string[],
})
const activeFiltersItems = ref({
  medicineName: [] as string[],
})
const activeFiltersExisting = ref({
  medicineName: [] as string[],
})

/** 表头筛选是「当前页」筛选：后端列表没有这些过滤参数，不为此拉全量。 */
const displayCompletedRegs = computed(() => {
  return completedRegs.value.filter(row => {
    if (activeFiltersReg.value.doctorName.length && !activeFiltersReg.value.doctorName.includes(row.doctorName || '')) return false
    if (activeFiltersReg.value.departmentName.length && !activeFiltersReg.value.departmentName.includes(row.departmentName || '')) return false
    if (activeFiltersReg.value.timeSlot.length && !activeFiltersReg.value.timeSlot.includes(row.timeSlot || '')) return false
    return true
  })
})
const displaySortedItems = computed(() => {
  return sortedItems.value.filter(row => {
    if (activeFiltersItems.value.medicineName.length && !activeFiltersItems.value.medicineName.includes(row.medicineName || '')) return false
    return true
  })
})
const displaySortedExistingItems = computed(() => {
  return sortedExistingItems.value.filter(row => {
    if (activeFiltersExisting.value.medicineName.length && !activeFiltersExisting.value.medicineName.includes(row.medicineName || '')) return false
    return true
  })
})

async function loadRegs() {
  leftError.value = ''
  await regState.load()
  if (regState.error.value) leftError.value = toErrorText(regState.error.value)
  if (selectedReg.value && !completedRegs.value.some(reg => reg.id === selectedReg.value?.id)) {
    selectedReg.value = null
    existingPrescription.value = null
    items.value = []
  }
}

function handleRegPage(value: number) {
  void (async () => {
    await regState.setPage(value)
    if (regState.error.value) leftError.value = toErrorText(regState.error.value)
  })()
}

function handleRegSize(value: number) {
  void (async () => {
    await regState.setSize(value)
    if (regState.error.value) leftError.value = toErrorText(regState.error.value)
  })()
}

// 递增令牌：快速切换患者时，只有最后一次选择对应的响应才能写入页面，避免串患者
let selectionSeq = 0

async function handleSelectPatient(row: Registration) {
  const seq = ++selectionSeq
  selectedReg.value = row
  items.value = []
  existingPrescription.value = null
  pendingPrescription.value = null
  medKw.value = ''
  selectedMedId.value = undefined
  itemQty.value = 1
  itemUsage.value = '遵医嘱'
  await medState.reset()
  if (seq !== selectionSeq) return
  try {
    const recs = await listMedicalRecords({
      patientId: row.patientId,
      registrationId: row.id,
      page: 0,
      size: 20,
    })
    if (seq !== selectionSeq) return
    const rec = recs.data.items[0]
    if (rec?.id) {
      try {
        const pr = await getByRecord(rec.id)
        if (seq !== selectionSeq) return
        existingPrescription.value = pr.data
      } catch {
        // 该病历尚未开方：保持空状态，属正常分支。
      }
    }
  } catch {
    // 拦截器已展示后端文案；没拿到病历则保存时会再次校验并提示。
  }
}

async function searchMeds() {
  await medState.reset()
}

function handleMedPage(value: number) {
  void medState.setPage(value)
}

function handleMedSize(value: number) {
  void medState.setSize(value)
}

function addItem() {
  const med = medResults.value.find(m => m.id === selectedMedId.value)
  if (!med) { ElMessage.warning('请选择药品'); return }
  if (items.value.find(i => i.medicineId === med.id)) { ElMessage.warning('该药品已添加'); return }
  items.value.push({
    medicineId: med.id!, quantity: itemQty.value, usageDesc: itemUsage.value || '遵医嘱',
    previewUnitPrice: med.price,
    medicineName: med.name, medicineSpec: med.spec, medicineUnit: med.unit, medicineCode: med.code,
  })
  pendingPrescription.value = null
  medKw.value = ''; selectedMedId.value = undefined; itemQty.value = 1; itemUsage.value = '遵医嘱'
}

function removeItem(index: number) {
  items.value.splice(index, 1)
  pendingPrescription.value = null
}

function patientRowClassName({ row }: { row: Registration }) {
  return row.id === selectedReg.value?.id ? 'prescription-view__selected-row' : ''
}

async function savePrescription() {
  if (!selectedReg.value || items.value.length === 0) return
  const currentReg = selectedReg.value
  saveLoading.value = true
  try {
    const recs = await listMedicalRecords({
      patientId: currentReg.patientId,
      registrationId: currentReg.id,
      page: 0,
      size: 20,
    })
    const rec = recs.data.items[0]
    if (!rec?.id) { ElMessage.error('未找到病历记录'); return }
    if (!currentReg.doctorId) { ElMessage.error('缺少医生信息'); return }
    // 只提交服务端契约允许的字段：金额由服务端按 medicine.price 计算，客户端不传。
    const payload: PrescriptionCreateRequest = {
      prescription: {
        recordId: rec.id,
        patientId: currentReg.patientId,
        doctorId: currentReg.doctorId,
      },
      items: items.value.map(({ medicineId, quantity, dosage, usageDesc }) => ({
        medicineId,
        quantity,
        dosage,
        usageDesc,
      })),
    }
    pendingPrescription.value = payload
    // 同一份 payload 重试复用同一把 Key；改动明细后 current() 会自动换新 Key。
    const idempotencyKey = prescriptionIdem.current()
    await createPrescription(payload, idempotencyKey)
    ElMessage.success('处方开立成功')
    prescriptionIdem.rotate()
    // 提交期间用户若已切到别的患者，不要清空新患者正在编辑的明细
    if (selectedReg.value?.id === currentReg.id) {
      pendingPrescription.value = null
      items.value = []
      await handleSelectPatient(currentReg)
    }
  } catch {
    // 失败保留 Key：用户对同一笔重试会命中服务端幂等（已落库则重放首次结果）。
  } finally {
    saveLoading.value = false
  }
}

async function handleDispense() {
  if (!existingPrescription.value) return
  const currentReg = selectedReg.value
  dispenseLoading.value = true
  try {
    await dispensePrescription(existingPrescription.value.id!)
    ElMessage.success('取药成功')
    if (currentReg && selectedReg.value?.id === currentReg.id) await handleSelectPatient(currentReg)
  } catch {
    // 拦截器已展示后端文案。
  } finally {
    dispenseLoading.value = false
  }
}

async function handleCancel() {
  if (!existingPrescription.value) return
  const currentReg = selectedReg.value
  cancelLoading.value = true
  try {
    await cancelPrescription(existingPrescription.value.id!)
    ElMessage.success('处方已作废')
    if (currentReg && selectedReg.value?.id === currentReg.id) await handleSelectPatient(currentReg)
  } catch {
    // 拦截器已展示后端文案。
  } finally {
    cancelLoading.value = false
  }
}

async function handleReturn() {
  if (!existingPrescription.value) return
  const currentReg = selectedReg.value
  try {
    await ElMessageBox.confirm(
      '退药后库存将按处方明细回补，处方变为「已退药」且不可再发药。是否继续？',
      '确认退药',
      { type: 'warning', confirmButtonText: '确认退药', cancelButtonText: '取消' },
    )
  } catch {
    return // 用户取消：不调用接口、不提示错误
  }
  returnLoading.value = true
  try {
    await returnPrescription(existingPrescription.value.id!)
    ElMessage.success('退药成功，库存已回补')
    if (currentReg && selectedReg.value?.id === currentReg.id) await handleSelectPatient(currentReg)
  } catch {
    // 失败（如 409「处方已退药」）由 api/index.ts 响应拦截器统一展示后端 message，不静默
  } finally {
    returnLoading.value = false
  }
}

useDataChanged(() => { void loadRegs() }, ['prescriptions', 'pharmacy'])

onMounted(loadRegs)
</script>

<style scoped>
.prescription-view {
  height: max(560px, calc(100vh - var(--header-height) - var(--content-padding) * 2));
  display: flex;
  flex-direction: column;
  min-width: 0;
}

.prescription-view__workspace {
  flex: 1;
  min-height: 0;
  display: grid;
  grid-template-columns: minmax(360px, 0.9fr) minmax(0, 1.1fr);
  gap: var(--space-xl);
}

.prescription-view__panel {
  min-width: 0;
  height: 100%;
  display: flex;
  flex-direction: column;
  border-radius: var(--radius-card);
  overflow: hidden;
}

.prescription-view__panel :deep(.el-card__header) {
  flex-shrink: 0;
}

.prescription-view__panel :deep(.el-card__body) {
  flex: 1;
  display: flex;
  flex-direction: column;
  min-height: 0;
  padding: var(--space-lg);
}

.prescription-view__panel-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-md);
}

.prescription-view__panel-title {
  display: inline-flex;
  align-items: center;
  gap: var(--space-sm);
  font-weight: 600;
  color: var(--text-primary);
}

.prescription-view__panel-meta {
  color: var(--text-muted);
  font-size: var(--font-size-sm);
  white-space: nowrap;
}

.prescription-view__toolbar,
.prescription-view__medicine-toolbar {
  display: flex;
  align-items: center;
  gap: var(--space-md);
  flex-wrap: wrap;
  margin-bottom: var(--space-lg);
}

.prescription-view__table-wrap,
.prescription-view__items-wrap {
  flex: 1;
  min-height: 0;
  overflow: hidden;
}

.prescription-view__table-wrap :deep(.el-table),
.prescription-view__items-wrap :deep(.el-table) {
  width: 100%;
}

.prescription-view__table-wrap :deep(.prescription-view__selected-row > td) {
  background-color: var(--color-primary-light) !important;
}


.prescription-view__amount-hint {
  margin-left: var(--space-xs);
  color: var(--text-muted);
  font-size: var(--font-size-xs);
}



.prescription-view__editor-wrap,
.prescription-view__editor-section {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
}

.prescription-view__editor-empty {
  min-height: 100%;
  display: flex;
  align-items: center;
}

.prescription-view__patient-strip {
  flex-shrink: 0;
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-md);
  color: var(--text-secondary);
  font-size: var(--font-size-sm);
  margin-bottom: var(--space-md);
}


.prescription-view__medicine-toolbar :deep(.prescription-view__medicine-keyword) {
  width: 170px;
  flex: 0 0 170px;
}

.prescription-view__medicine-toolbar :deep(.prescription-view__medicine-select) {
  width: 220px;
  flex: 0 0 220px;
}

.prescription-view__medicine-toolbar :deep(.prescription-view__quantity-input) {
  width: 120px;
  flex: 0 0 120px;
}

.prescription-view__medicine-toolbar :deep(.prescription-view__usage-input) {
  width: 150px;
  flex: 0 0 150px;
}

.prescription-view__editor-actions {
  display: flex;
  align-items: center;
  gap: var(--space-sm);
}

@media (max-width: 1180px) {
  .prescription-view {
    height: auto;
    min-height: max(560px, calc(100vh - var(--header-height) - var(--content-padding) * 2));
  }

  .prescription-view__workspace {
    grid-template-columns: 1fr;
    height: auto;
  }

  .prescription-view__panel {
    height: auto;
    min-height: 520px;
  }

  .prescription-view__table-wrap,
  .prescription-view__items-wrap {
    flex: none;
    height: clamp(360px, 46vh, 560px);
    min-height: 0;
  }
}

@media (max-width: 768px) {
  .prescription-view__toolbar,
  .prescription-view__medicine-toolbar,
  .prescription-view__editor-footer,
  .prescription-view__editor-actions {
    align-items: stretch;
    flex-direction: column;
  }

  .prescription-view__table-wrap,
  .prescription-view__items-wrap {
    height: 320px;
  }

  .prescription-view__medicine-toolbar :deep(.prescription-view__medicine-keyword),
  .prescription-view__medicine-toolbar :deep(.prescription-view__medicine-select),
  .prescription-view__medicine-toolbar :deep(.prescription-view__quantity-input),
  .prescription-view__medicine-toolbar :deep(.prescription-view__usage-input),
  .prescription-view__toolbar :deep(.el-button),
  .prescription-view__medicine-toolbar :deep(.el-button),
  .prescription-view__editor-footer :deep(.el-button) {
    width: 100%;
  }
}
</style>
