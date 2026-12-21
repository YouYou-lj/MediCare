<template>
  <div class="registration-view">
    <PageHeader title="挂号预约" />

    <div class="registration-view__workspace">
      <el-card shadow="hover" class="registration-view__panel">
        <el-tabs v-model="activeTab" class="registration-view__tabs" type="border-card">
          <el-tab-pane label="号源列表" name="schedules">
            <div class="registration-view__tab-content">
              <div class="registration-view__toolbar">
                <el-date-picker
                  v-model="queryDate"
                  type="date"
                  value-format="YYYY-MM-DD"
                  class="registration-view__date"
                  @change="handleDateChange"
                />
                <el-select
                  v-model="queryDeptId"
                  placeholder="筛选科室"
                  clearable
                  class="registration-view__select"
                  @change="handleDeptChange"
                >
                  <el-option v-for="d in deptList" :key="d.id" :label="d.name" :value="d.id" />
                </el-select>
                <el-button :icon="Refresh" :loading="schedLoading" @click="loadSchedules"
                  >刷新</el-button
                >
              </div>

              <div class="registration-view__table-wrap">
                <el-table
                  v-loading="schedLoading"
                  :data="schedList"
                  stripe
                  border
                  highlight-current-row
                  height="100%"
                  data-testid="registration-schedule-table"
                  :default-sort="{ prop: 'code', order: 'ascending' }"
                  :row-class-name="scheduleRowClassName"
                  @row-click="handleSelectSchedule"
                >
                  <template #empty>
                    <EmptyState icon="Calendar" title="暂无可挂号源" description="请切换日期或科室查看" />
                  </template>
                  <el-table-column
                    prop="code"
                    label="号源编号"
                    width="200"
                    align="center"
                    show-overflow-tooltip
                    :resizable="false"
                  />
                  <el-table-column
                    prop="doctorName"
                    label="医生"
                    min-width="100"
                    show-overflow-tooltip
                    :resizable="false"
                    align="center"
                  />
                  <el-table-column
                    prop="departmentName"
                    label="科室"
                    min-width="120"
                    :resizable="false"
                    align="center"
                  />
                  <el-table-column
                    prop="workDate"
                    label="日期"
                    min-width="120"
                    :resizable="false"
                    align="center"
                  />
                  <el-table-column
                    prop="timeSlot"
                    label="时段"
                    min-width="100"
                    :resizable="false"
                    align="center"
                  />
                  <el-table-column
                    prop="remainSlots"
                    label="剩余号源"
                    min-width="110"
                    :resizable="false"
                    align="center"
                  >
                    <template #default="{ row }">
                      <StatusTag
                        :type="row.remainSlots > 0 ? 'success' : 'danger'"
                        :label="String(row.remainSlots)"
                      />
                    </template>
                  </el-table-column>
                  <el-table-column label="操作" width="116" align="center" :resizable="false">
                    <template #default="{ row }">
                      <el-button
                        size="small"
                        type="primary"
                        link
                        @click.stop="handleSelectSchedule(row)"
                        >选择</el-button
                      >
                    </template>
                  </el-table-column>
                </el-table>
              </div>

              <el-alert
                v-if="schedError"
                data-testid="registration-schedule-error"
                :title="schedError"
                type="error"
                show-icon
                :closable="false"
                class="registration-view__alert"
              />

              <TablePager
                :page="schedPage"
                :size="schedSize"
                :total="schedTotal"
                :loading="schedLoading"
                test-id="registration-schedule-pager"
                @update:page="(value: number) => handleSchedPage(value)"
                @update:size="(value: number) => handleSchedSize(value)"
              />

              <div class="registration-view__footer">
                <div
                  class="registration-view__selection"
                  :class="{ 'registration-view__selection--empty': !selectedSchedule }"
                >
                  <template v-if="selectedSchedule">
                    <span>{{ selectedSchedule.departmentName || '-' }}</span>
                    <span>{{ selectedSchedule.doctorName || '-' }}</span>
                    <span>{{ selectedSchedule.workDate }}</span>
                    <span>{{ selectedSchedule.timeSlot }}</span>
                  </template>
                  <template v-else>请选择一条号源</template>
                </div>
                <!-- 挂号/退号：后端 RegistrationController 为 hasRole('ADMIN')，无权限不渲染 -->
                <el-button
                  v-if="canManageRegistration"
                  type="primary"
                  :disabled="!selectedSchedule"
                  :icon="Plus"
                  data-testid="registration-open-dialog"
                  @click="openRegDialog"
                  >挂号</el-button
                >
              </div>
            </div>
          </el-tab-pane>

          <el-tab-pane label="挂号记录" name="records">
            <div class="registration-view__tab-content">
              <div class="registration-view__toolbar">
                <el-radio-group
                  v-model="queryStatus"
                  class="registration-view__status-filter"
                  @change="handleStatusChange"
                >
                  <el-radio-button :value="undefined">全部</el-radio-button>
                  <el-radio-button :value="0">候诊</el-radio-button>
                  <el-radio-button :value="1">就诊中</el-radio-button>
                  <el-radio-button :value="2">已完成</el-radio-button>
                  <el-radio-button :value="3">已取消</el-radio-button>
                </el-radio-group>
                <el-button :icon="Refresh" :loading="regLoading" @click="loadRegs">刷新</el-button>
              </div>

              <div class="registration-view__table-wrap">
                <el-table
                  v-loading="regLoading"
                  :data="regList"
                  stripe
                  border
                  height="100%"
                  data-testid="registration-records-table"
                  :default-sort="{ prop: 'code', order: 'ascending' }"
                >
                  <template #empty>
                    <EmptyState icon="Document" title="暂无挂号记录" description="选择号源并点击挂号" />
                  </template>
                  <el-table-column
                    prop="code"
                    label="号源编号"
                    width="200"
                    align="center"
                    show-overflow-tooltip
                    :resizable="false"
                  />
                  <el-table-column
                    prop="seqNo"
                    label="排队号"
                    width="76"
                    :resizable="false"
                    align="center"
                  />
                  <el-table-column
                    prop="patientName"
                    label="患者"
                    min-width="110"
                    :resizable="false"
                    align="center"
                  />
                  <el-table-column
                    prop="doctorName"
                    label="医生"
                    min-width="110"
                    :resizable="false"
                    align="center"
                  />
                  <el-table-column
                    prop="departmentName"
                    label="科室"
                    min-width="120"
                    :resizable="false"
                    align="center"
                  />
                  <el-table-column
                    prop="timeSlot"
                    label="时段"
                    min-width="90"
                    :resizable="false"
                    align="center"
                  />
                  <el-table-column
                    prop="fee"
                    label="费用"
                    min-width="90"
                    :resizable="false"
                    align="center"
                  >
                    <template #default="{ row }">{{ formatFee(row.fee) }}</template>
                  </el-table-column>
                  <el-table-column
                    prop="status"
                    label="状态"
                    min-width="100"
                    :resizable="false"
                    align="center"
                  >
                    <template #default="{ row }">
                      <StatusTag :type="statusType(row.status)" :label="statusText(row.status)" />
                    </template>
                  </el-table-column>
                  <el-table-column label="操作" width="116" align="center" :resizable="false">
                    <template #default="{ row }">
                      <div class="registration-view__actions" v-if="row.status === 0">
                        <el-popconfirm
                          v-if="canManageRegistration"
                          title="确定取消该挂号? 取消后号源将释放"
                          @confirm="handleCancel(row.id)"
                        >
                          <template #reference
                            ><el-button size="small" type="danger">取消</el-button></template
                          >
                        </el-popconfirm>
                        <span v-else class="registration-view__muted">-</span>
                      </div>
                      <span v-else class="registration-view__muted">-</span>
                    </template>
                  </el-table-column>
                </el-table>
              </div>

              <el-alert
                v-if="regError"
                data-testid="registration-records-error"
                :title="regError"
                type="error"
                show-icon
                :closable="false"
                class="registration-view__alert"
              />

              <TablePager
                :page="regPage"
                :size="regSize"
                :total="regTotal"
                :loading="regLoading"
                test-id="registration-records-pager"
                @update:page="(value: number) => handleRegPage(value)"
                @update:size="(value: number) => handleRegSize(value)"
              />
            </div>
          </el-tab-pane>
        </el-tabs>
      </el-card>
    </div>

    <el-dialog v-model="regDialogVisible" title="选择患者" width="700px" destroy-on-close>
      <el-input
        v-model="patientKw"
        placeholder="搜索患者姓名/身份证/手机号"
        class="registration-view__patient-search"
        clearable
        data-testid="registration-patient-search"
        @input="handleSearchPatients"
      />
      <el-table
        v-loading="patientLoading"
        :data="patientList"
        stripe
        border
        highlight-current-row
        height="360"
        data-testid="registration-patient-table"
        :default-sort="{ prop: 'code', order: 'ascending' }"
        @row-click="handleSelectPatient"
      >
        <template #empty>
          <EmptyState icon="User" title="未找到患者" description="请先在患者管理中建档" />
        </template>
        <el-table-column prop="code" label="ID" width="120" align="center" />
        <el-table-column prop="name" label="姓名" width="80" align="center" />
        <el-table-column prop="idCard" label="身份证号" width="170" />
        <el-table-column prop="phone" label="手机号" width="120" align="center" />
        <el-table-column prop="allergyInfo" label="过敏史" />
      </el-table>
      <el-alert
        v-if="patientError"
        :title="patientError"
        type="error"
        show-icon
        :closable="false"
        class="registration-view__alert"
      />
      <TablePager
        :page="patientPage"
        :size="patientSize"
        :total="patientTotal"
        :loading="patientLoading"
        layout="total, prev, pager, next"
        test-id="registration-patient-pager"
        @update:page="(value: number) => handlePatientPage(value)"
        @update:size="(value: number) => handlePatientSize(value)"
      />
      <template #footer>
        <el-button @click="regDialogVisible = false">取消</el-button>
        <el-button
          type="primary"
          :loading="regBtnLoading"
          :disabled="!selectedPatient"
          data-testid="registration-submit"
          @click="handleRegister"
          >确认挂号</el-button
        >
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ref, onMounted, onBeforeUnmount } from 'vue'
import dayjs from 'dayjs'
import { ElMessage } from 'element-plus'
import { Plus, Refresh } from '@element-plus/icons-vue'
import { listDepartments } from '../../api/department'
import { getAvailableSchedules } from '../../api/schedule'
import { listRegistrations, register, cancelRegistration } from '../../api/registration'
import { listPatients, searchPatients } from '../../api/patient'
import type { Department, Schedule, Registration, Patient } from '../../types'
import PageHeader from '../../components/PageHeader.vue'
import EmptyState from '../../components/EmptyState.vue'
import StatusTag from '../../components/StatusTag.vue'
import TablePager from '../../shared/components/TablePager.vue'
import { usePagedList } from '../../shared/composables/usePagedList'
import { usePermission } from '../../composables/usePermission'
import { useDataChanged } from '../../composables/useDataChange'

const { canManageRegistration } = usePermission()

const deptList = ref<Department[]>([])
// 本地日期（toISOString 是 UTC，上海 00:00–08:00 会退一天）
const queryDate = ref(dayjs().format('YYYY-MM-DD'))
const queryDeptId = ref<number>()
const queryStatus = ref<number | undefined>()
const activeTab = ref('schedules')
const selectedSchedule = ref<Schedule | null>(null)
const regDialogVisible = ref(false)
const patientKw = ref('')
const selectedPatient = ref<Patient | null>(null)
const schedError = ref('')
const regError = ref('')
const patientError = ref('')
const regBtnLoading = ref(false)
/**
 * 幂等键（一次「提交尝试」一把）：双击/失败重试复用同一把，成功后才清空。
 * 换患者/号源或重新打开弹窗视为新的一笔，重置 key。
 */
const registrationKey = ref<string>()

function toErrorText(error: unknown): string {
  if (error instanceof Error && error.message) return error.message
  if (typeof error === 'string' && error) return error
  return '操作失败，请稍后重试'
}

const statusText = (s: number) => ['候诊', '就诊中', '已完成', '已取消'][s] || '未知'
const statusType = (s: number): any =>
  (['warning', 'primary', 'success', 'info'] as const)[s] || 'default'
const formatFee = (fee?: number) => (fee == null ? '-' : `¥${Number(fee).toFixed(2)}`)

/* ===== 号源（服务端分页） ===== */
const schedState = usePagedList<Schedule>((page, size) =>
  getAvailableSchedules({
    date: queryDate.value,
    deptId: queryDeptId.value,
    page,
    size,
  }).then((r) => r.data),
)
const schedList = schedState.rows
const schedLoading = schedState.loading
const schedPage = schedState.page
const schedSize = schedState.size
const schedTotal = schedState.total

/* ===== 挂号记录（服务端分页；状态筛选走服务端） ===== */
const regState = usePagedList<Registration>((page, size) =>
  listRegistrations({
    date: queryDate.value,
    status: queryStatus.value,
    page,
    size,
  }).then((r) => r.data),
)
const regList = regState.rows
const regLoading = regState.loading
const regPage = regState.page
const regSize = regState.size
const regTotal = regState.total

/* ===== 患者选择（服务端分页 + 关键字搜索） ===== */
const patientState = usePagedList<Patient>((page, size) => {
  const keyword = patientKw.value.trim()
  return keyword
    ? searchPatients(keyword, { page, size }).then((r) => r.data)
    : listPatients({ page, size }).then((r) => r.data)
})
const patientList = patientState.rows
const patientLoading = patientState.loading
const patientPage = patientState.page
const patientSize = patientState.size
const patientTotal = patientState.total

async function loadSchedules(resetPage = false) {
  schedError.value = ''
  await (resetPage ? schedState.reset() : schedState.load())
  if (schedState.error.value) schedError.value = toErrorText(schedState.error.value)
  if (
    selectedSchedule.value &&
    !schedList.value.some((item) => item.id === selectedSchedule.value?.id)
  ) {
    selectedSchedule.value = null
  }
}

async function loadRegs(resetPage = false) {
  regError.value = ''
  await (resetPage ? regState.reset() : regState.load())
  if (regState.error.value) regError.value = toErrorText(regState.error.value)
}

function handleSchedPage(value: number) {
  void (async () => {
    await schedState.setPage(value)
    if (schedState.error.value) schedError.value = toErrorText(schedState.error.value)
  })()
}

function handleSchedSize(value: number) {
  void (async () => {
    await schedState.setSize(value)
    if (schedState.error.value) schedError.value = toErrorText(schedState.error.value)
  })()
}

function handleRegPage(value: number) {
  void (async () => {
    await regState.setPage(value)
    if (regState.error.value) regError.value = toErrorText(regState.error.value)
  })()
}

function handleRegSize(value: number) {
  void (async () => {
    await regState.setSize(value)
    if (regState.error.value) regError.value = toErrorText(regState.error.value)
  })()
}

function clearSelectedPatient() {
  selectedPatient.value = null
  registrationKey.value = undefined
}

function handlePatientPage(value: number) {
  clearSelectedPatient()
  void (async () => {
    await patientState.setPage(value)
    if (patientState.error.value) patientError.value = toErrorText(patientState.error.value)
  })()
}

function handlePatientSize(value: number) {
  clearSelectedPatient()
  void (async () => {
    await patientState.setSize(value)
    if (patientState.error.value) patientError.value = toErrorText(patientState.error.value)
  })()
}

function handleSelectSchedule(row: Schedule) {
  if (selectedSchedule.value?.id !== row.id) registrationKey.value = undefined
  selectedSchedule.value = row
}

function scheduleRowClassName({ row }: { row: Schedule }) {
  return row.id === selectedSchedule.value?.id ? 'registration-view__selected-row' : ''
}

function handleDateChange() {
  selectedSchedule.value = null
  void loadSchedules(true)
  void loadRegs(true)
}

function handleStatusChange() {
  void loadRegs(true)
}

function handleDeptChange() {
  void loadSchedules(true)
}

let patientSearchTimer: ReturnType<typeof setTimeout> | null = null

async function openRegDialog() {
  registrationKey.value = undefined
  regDialogVisible.value = true
  patientKw.value = ''
  selectedPatient.value = null
  patientError.value = ''
  await patientState.reset()
  if (patientState.error.value) patientError.value = toErrorText(patientState.error.value)
}

/** 输入即搜索，250ms 防抖（患者搜索走后端 /patients/search）。 */
function handleSearchPatients() {
  if (patientSearchTimer) clearTimeout(patientSearchTimer)
  patientSearchTimer = setTimeout(() => {
    void (async () => {
      patientError.value = ''
      clearSelectedPatient()
      await patientState.reset()
      if (patientState.error.value) patientError.value = toErrorText(patientState.error.value)
    })()
  }, 250)
}

function handleSelectPatient(row: Patient) {
  if (selectedPatient.value?.id !== row.id) registrationKey.value = undefined
  selectedPatient.value = row
}

async function handleRegister() {
  if (!selectedSchedule.value || !selectedPatient.value || regBtnLoading.value) return
  // 搜索结果或翻页后，已选患者可能已不在当前列表：必须重新确认，避免给隐藏的旧患者挂号
  if (!patientList.value.some((patient) => patient.id === selectedPatient.value?.id)) {
    ElMessage.warning('所选患者不在当前列表中，请重新选择')
    clearSelectedPatient()
    return
  }
  // 同一次提交尝试复用同一把 key：按钮 loading 防抖只挡住 UI 双击，
  // 网络超时重试/快速双请求则由后端 (user, endpoint, key) 唯一键真正去重。
  if (!registrationKey.value) registrationKey.value = crypto.randomUUID()
  regBtnLoading.value = true
  try {
    await register(
      { patientId: selectedPatient.value.id!, scheduleId: selectedSchedule.value.id! },
      registrationKey.value,
    )
    ElMessage.success('挂号成功')
    // 成功才换新 key：下一次挂号是新的一笔。
    registrationKey.value = undefined
    regDialogVisible.value = false
    selectedSchedule.value = null
    void loadSchedules()
    await loadRegs(true)
  } catch {
    // 失败保留 key：用户对同一笔重试会命中幂等（首次若已落库则重放首次结果），不会多挂号。
  } finally {
    regBtnLoading.value = false
  }
}

async function handleCancel(id: number) {
  try {
    await cancelRegistration(id)
    ElMessage.success('取消成功')
    await loadRegs()
    void loadSchedules()
  } catch {
    // 拦截器已展示后端文案；保留当前页由用户重试。
  }
}

onBeforeUnmount(() => {
  if (patientSearchTimer) clearTimeout(patientSearchTimer)
})

useDataChanged(() => {
  void loadSchedules()
  void loadRegs()
}, ['registration'])

onMounted(async () => {
  try {
    const r = await listDepartments({ size: 100 })
    deptList.value = r.data.items
  } catch {
    deptList.value = []
  }
  void loadSchedules()
  void loadRegs()
})
</script>

<style scoped>
.registration-view {
  height: max(560px, calc(100vh - var(--header-height) - var(--content-padding) * 2));
  display: flex;
  flex-direction: column;
  min-width: 0;
}

.registration-view__workspace {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
}

.registration-view__panel {
  min-width: 0;
  height: 100%;
  display: flex;
  flex-direction: column;
  border-radius: var(--radius-card);
  overflow: hidden;
}

.registration-view__panel :deep(.el-card__body) {
  flex: 1;
  display: flex;
  flex-direction: column;
  min-height: 0;
  padding: 0;
}

.registration-view__tabs {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
}

.registration-view__tabs :deep(.el-tabs__header) {
  flex-shrink: 0;
  margin-bottom: 0;
}

.registration-view__tabs :deep(.el-tabs__content) {
  flex: 1;
  min-height: 0;
  overflow: hidden;
}

.registration-view__tabs :deep(.el-tab-pane) {
  height: 100%;
  min-height: 0;
}

.registration-view__tab-content {
  height: 100%;
  min-height: 0;
  display: flex;
  flex-direction: column;
  padding: var(--space-lg);
  box-sizing: border-box;
}

.registration-view__toolbar {
  display: flex;
  align-items: center;
  gap: var(--space-md);
  flex-wrap: wrap;
  margin-bottom: var(--space-lg);
}

.registration-view__toolbar :deep(.registration-view__date) {
  width: 150px !important;
  flex: 0 0 150px;
}

.registration-view__toolbar :deep(.registration-view__select) {
  width: 180px;
  flex: 0 0 180px;
}

.registration-view__status-filter {
  flex: 1;
  min-width: 0;
}

.registration-view__table-wrap {
  position: relative;
  flex: 1;
  min-height: 0;
  overflow: hidden;
}

.registration-view__table-wrap :deep(.el-table) {
  width: 100%;
}

.registration-view__table-wrap :deep(.registration-view__selected-row > td) {
  background-color: var(--color-primary-light) !important;
}

.registration-view__actions {
  display: flex;
  flex-wrap: nowrap;
  justify-content: center;
  align-items: center;
  gap: 0;
  white-space: nowrap;
}

.registration-view__footer {
  flex-shrink: 0;
  margin-top: var(--space-lg);
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-md);
}

.registration-view__alert {
  flex-shrink: 0;
  margin-bottom: var(--space-md);
}

.registration-view__selection {
  min-width: 0;
  display: flex;
  align-items: center;
  gap: var(--space-sm);
  color: var(--text-secondary);
  font-size: var(--font-size-sm);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.registration-view__selection span {
  flex-shrink: 0;
}

.registration-view__selection--empty,
.registration-view__muted {
  color: var(--text-muted);
}

.registration-view__patient-search {
  margin-bottom: var(--space-md);
}

@media (max-width: 1180px) {
  .registration-view {
    height: auto;
    min-height: max(560px, calc(100vh - var(--header-height) - var(--content-padding) * 2));
  }

  .registration-view__workspace {
    height: auto;
  }

  .registration-view__panel {
    height: auto;
    min-height: 520px;
  }

  .registration-view__tabs {
    height: auto;
  }

  .registration-view__tabs :deep(.el-tabs__content) {
    height: auto;
    overflow: visible;
  }

  .registration-view__tabs :deep(.el-tab-pane) {
    height: auto;
  }

  .registration-view__tab-content {
    height: auto;
  }

  .registration-view__table-wrap {
    flex: none;
    height: clamp(360px, 46vh, 520px);
    min-height: 0;
  }
}

@media (max-width: 768px) {
  .registration-view__toolbar {
    align-items: stretch;
  }

  .registration-view__table-wrap {
    height: 320px;
  }

  .registration-view__toolbar :deep(.registration-view__date),
  .registration-view__toolbar :deep(.registration-view__select),
  .registration-view__toolbar :deep(.el-button) {
    width: 100%;
  }

  .registration-view__footer {
    align-items: stretch;
    flex-direction: column;
  }

  .registration-view__footer :deep(.el-button) {
    width: 100%;
  }
}
</style>
