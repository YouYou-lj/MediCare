<template>
  <div class="basic-data">
    <PageHeader title="基础数据管理" />

    <el-card shadow="hover" class="basic-data__card">
      <el-tabs v-model="activeTab" type="border-card" class="basic-data__tabs">
        <el-tab-pane label="科室管理" name="dept">
          <div class="basic-data__pane">
            <DataToolbar show-refresh :show-add="canManageBasicData" add-label="新增科室" @refresh="loadDepts" @add="openDeptDialog()">
              <template #filters>
                <el-input v-model="deptKeyword" placeholder="搜索科室名称" clearable class="basic-data__filter-input" @input="handleDeptSearch" />
              </template>
            </DataToolbar>
            <el-alert v-if="deptActionError" :title="deptActionError" type="error" show-icon :closable="false" class="basic-data__alert" />
            <div class="basic-data__table-wrap">
              <el-table data-testid="dept-table" v-loading="deptLoading" :data="deptList" stripe border height="100%" :default-sort="{ prop: 'code', order: 'ascending' }">
                <template #empty>
                  <EmptyState icon="OfficeBuilding" title="暂无科室数据" description="点击右上角“新增科室”按钮添加" />
                </template>
                <el-table-column prop="code" label="ID" width="120" align="center" fixed="left" />
                <el-table-column prop="name" label="科室名称" min-width="150" fixed="left" />
                <el-table-column prop="location" label="位置" min-width="180" />
                <el-table-column prop="phone" label="电话" min-width="140" align="center" />
                <el-table-column prop="status" label="状态" width="100" align="center">
                  <template #default="{ row }">
                    <StatusTag :type="row.status === 1 ? 'success' : 'danger'" :label="row.status === 1 ? '启用' : '停用'" />
                  </template>
                </el-table-column>
                <el-table-column label="操作" width="230" align="center" fixed="right">
                  <template #default="{ row }">
                    <div class="basic-data__actions">
                      <el-button v-if="canManageBasicData" size="small" type="primary" @click="openDeptDialog(row)">编辑</el-button>
                      <el-button v-if="canManageBasicData" size="small" :type="row.status === 1 ? 'warning' : 'success'" @click="toggleDeptStatus(row)">{{ row.status === 1 ? '停用' : '启用' }}</el-button>
                      <el-popconfirm v-if="canManageBasicData" title="确定删除该科室? 关联医生和排班将失效" @confirm="handleDeleteDept(row.id)">
                        <template #reference><el-button size="small" type="danger">删除</el-button></template>
                      </el-popconfirm>
                    </div>
                  </template>
                </el-table-column>
              </el-table>
            </div>

            <TablePager
              :page="deptPage"
              :size="deptSize"
              :total="deptTotal"
              :loading="deptLoading"
              test-id="dept-pager"
              @update:page="handleDeptPage"
              @update:size="handleDeptSize"
            />
          </div>
        </el-tab-pane>

        <el-tab-pane label="医生管理" name="doctor">
          <div class="basic-data__pane">
            <DataToolbar show-refresh :show-add="canManageBasicData" add-label="新增医生" @refresh="loadDoctors" @add="openDoctorDialog()">
              <template #filters>
                <el-select v-model="deptFilter" placeholder="筛选科室" clearable class="basic-data__filter-select" @change="handleDoctorFilterChange">
                  <el-option v-for="d in deptOptions" :key="d.id" :label="d.name" :value="d.id" />
                </el-select>
              </template>
            </DataToolbar>
            <el-alert v-if="doctorActionError" :title="doctorActionError" type="error" show-icon :closable="false" class="basic-data__alert" />
            <div class="basic-data__table-wrap">
              <el-table data-testid="doctor-table" v-loading="doctorLoading" :data="doctorList" stripe border height="100%" :default-sort="{ prop: 'code', order: 'ascending' }">
                <template #empty>
                  <EmptyState icon="FirstAidKit" title="暂无医生数据" description="点击右上角“新增医生”按钮添加" />
                </template>
                <el-table-column prop="code" label="ID" width="120" align="center" fixed="left" />
                <el-table-column prop="name" label="姓名" min-width="120" fixed="left" align="center" />
                <el-table-column prop="departmentName" label="科室" min-width="130" align="center" />
                <el-table-column prop="title" label="职称" min-width="140" align="center" />
                <el-table-column prop="status" label="状态" min-width="110" align="center">
                  <template #default="{ row }">
                    <StatusTag :type="row.status === 1 ? 'success' : 'danger'" :label="row.status === 1 ? '在职' : '停用'" />
                  </template>
                </el-table-column>
                <el-table-column label="操作" width="170" align="center" fixed="right">
                  <template #default="{ row }">
                    <div class="basic-data__actions">
                      <el-button v-if="canManageBasicData" size="small" type="primary" @click="openDoctorDialog(row)">编辑</el-button>
                      <!-- 后端刻意不提供 DELETE /api/doctors/{id}：离职用停用表达，状态走 PATCH /{id}/status -->
                      <el-button v-if="canManageBasicData" size="small" :type="row.status === 1 ? 'warning' : 'success'" @click="toggleDoctorStatus(row)">{{ row.status === 1 ? '停用' : '启用' }}</el-button>
                    </div>
                  </template>
                </el-table-column>
              </el-table>
            </div>

            <TablePager
              :page="doctorPage"
              :size="doctorSize"
              :total="doctorTotal"
              :loading="doctorLoading"
              test-id="doctor-pager"
              @update:page="handleDoctorPage"
              @update:size="handleDoctorSize"
            />
          </div>
        </el-tab-pane>

        <el-tab-pane label="排班管理" name="schedule">
          <div class="basic-data__pane">
            <DataToolbar show-refresh :show-add="canManageSchedules" add-label="新增排班" @refresh="loadSchedules" @add="openSchedDialog()">
              <template #filters>
                <el-date-picker data-testid="schedule-filter-date" v-model="schedDate" type="date" value-format="YYYY-MM-DD" placeholder="选择日期" class="basic-data__filter-date" @change="handleSchedFilterChange" />
                <el-select v-model="schedDeptFilter" placeholder="筛选科室" clearable class="basic-data__filter-select" @change="handleSchedFilterChange">
                  <el-option v-for="d in deptOptions" :key="d.id" :label="d.name" :value="d.id" />
                </el-select>
              </template>
            </DataToolbar>
            <el-alert v-if="schedActionError" :title="schedActionError" type="error" show-icon :closable="false" class="basic-data__alert" />
            <div class="basic-data__table-wrap">
              <el-table data-testid="schedule-table" v-loading="schedLoading" :data="schedList" stripe border height="100%" :default-sort="{ prop: 'code', order: 'ascending' }">
                <template #empty>
                  <EmptyState icon="Calendar" title="暂无排班数据" description="点击右上角“新增排班”按钮添加" />
                </template>
                <el-table-column prop="code" label="ID" width="120" align="center" fixed="left" />
                <el-table-column prop="doctorName" label="医生" min-width="120" fixed="left" align="center" />
                <el-table-column prop="departmentName" label="科室" min-width="130" align="center" />
                <el-table-column prop="workDate" label="日期" min-width="130" align="center" />
                <el-table-column prop="timeSlot" label="时段" min-width="100" align="center" />
                <el-table-column prop="totalSlots" label="总号源" min-width="100" align="center" />
                <el-table-column prop="remainSlots" label="剩余号源" min-width="110" align="center">
                  <template #default="{ row }">
                    <StatusTag :type="row.remainSlots > 0 ? 'success' : 'danger'" :label="String(row.remainSlots)" />
                  </template>
                </el-table-column>
                <el-table-column label="操作" width="160" align="center" fixed="right">
                  <template #default="{ row }">
                    <div class="basic-data__actions">
                      <el-button v-if="canManageSchedules" size="small" type="primary" @click="openSchedDialog(row)">编辑</el-button>
                      <el-popconfirm v-if="canManageSchedules" title="确定删除该排班?" @confirm="handleDeleteSched(row.id)">
                        <template #reference><el-button size="small" type="danger">删除</el-button></template>
                      </el-popconfirm>
                    </div>
                  </template>
                </el-table-column>
              </el-table>
            </div>

            <TablePager
              :page="schedPage"
              :size="schedSize"
              :total="schedTotal"
              :loading="schedLoading"
              test-id="schedule-pager"
              @update:page="handleSchedPage"
              @update:size="handleSchedSize"
            />
          </div>
        </el-tab-pane>
      </el-tabs>

      <!-- 科室弹窗 -->
      <el-dialog v-model="deptDialogVisible" :title="deptIsEdit ? '编辑科室' : '新增科室'" width="450px" destroy-on-close>
        <el-alert v-if="deptFormError" :title="deptFormError" type="error" show-icon :closable="false" class="basic-data__alert" />
        <el-form ref="deptFormRef" :model="deptForm" :rules="deptRules" label-width="80px">
          <el-form-item label="名称" prop="name"><el-input v-model="deptForm.name" data-testid="dept-name" /></el-form-item>
          <el-form-item label="位置"><el-input v-model="deptForm.location" data-testid="dept-location" /></el-form-item>
          <el-form-item label="电话"><el-input v-model="deptForm.phone" data-testid="dept-phone" /></el-form-item>
        </el-form>
        <template #footer>
          <el-button @click="deptDialogVisible = false">取消</el-button>
          <el-button type="primary" data-testid="dept-save" :loading="deptSaveLoading" @click="saveDept">保存</el-button>
        </template>
      </el-dialog>

      <!-- 医生弹窗 -->
      <el-dialog v-model="doctorDialogVisible" :title="doctorIsEdit ? '编辑医生' : '新增医生'" width="500px" destroy-on-close>
        <el-alert v-if="doctorFormError" :title="doctorFormError" type="error" show-icon :closable="false" class="basic-data__alert" />
        <el-form ref="doctorFormRef" :model="doctorForm" :rules="doctorRules" label-width="80px">
          <el-form-item label="姓名" prop="name"><el-input v-model="doctorForm.name" data-testid="doctor-name" /></el-form-item>
          <el-form-item label="科室" prop="departmentId">
            <el-select v-model="doctorForm.departmentId" placeholder="请选择科室" data-testid="doctor-department" class="basic-data__form-control"><el-option v-for="d in deptOptions" :key="d.id" :label="d.name" :value="d.id" /></el-select>
          </el-form-item>
          <el-form-item label="职称"><el-input v-model="doctorForm.title" data-testid="doctor-title" /></el-form-item>
          <el-form-item label="状态">
            <el-radio-group v-model="doctorForm.status" data-testid="doctor-status"><el-radio :value="1">在职</el-radio><el-radio :value="0">停用</el-radio></el-radio-group>
            <div v-if="doctorIsEdit && doctorForm.status !== doctorOriginalStatus" class="basic-data__hint">状态变更将在保存后单独生效</div>
          </el-form-item>
        </el-form>
        <template #footer>
          <el-button @click="doctorDialogVisible = false">取消</el-button>
          <el-button type="primary" data-testid="doctor-save" :loading="doctorSaveLoading" @click="saveDoctor">保存</el-button>
        </template>
      </el-dialog>

      <!-- 排班弹窗 -->
      <el-dialog v-model="schedDialogVisible" :title="schedIsEdit ? '编辑排班' : '新增排班'" width="500px" destroy-on-close>
        <el-alert v-if="schedFormError" :title="schedFormError" type="error" show-icon :closable="false" class="basic-data__alert" />
        <el-form ref="schedFormRef" :model="schedForm" :rules="schedRules" label-width="80px">
          <el-form-item label="医生" prop="doctorId">
            <el-select v-model="schedForm.doctorId" placeholder="请选择医生" data-testid="schedule-doctor" class="basic-data__form-control"><el-option v-for="d in doctorOptions" :key="d.id" :label="`${d.name} (${d.departmentName})`" :value="d.id" /></el-select>
          </el-form-item>
          <el-form-item label="日期" prop="workDate"><el-date-picker v-model="schedForm.workDate" type="date" value-format="YYYY-MM-DD" placeholder="选择日期" data-testid="schedule-date" class="basic-data__form-control" /></el-form-item>
          <el-form-item label="时段" prop="timeSlot">
            <el-select v-model="schedForm.timeSlot" placeholder="请选择时段" data-testid="schedule-slot" class="basic-data__form-control"><el-option label="上午" value="上午" /><el-option label="下午" value="下午" /><el-option label="晚上" value="晚上" /></el-select>
          </el-form-item>
          <el-form-item label="总号源" prop="totalSlots"><el-input-number v-model="schedForm.totalSlots" :min="1" data-testid="schedule-total" /></el-form-item>
          <!-- 剩余号源由服务端派生：这里只读展示派生预览，不提交（后端 DTO 没有该字段，传了就是 400）。 -->
          <el-form-item label="剩余号源">
            <el-input :model-value="String(schedRemainPreview)" disabled data-testid="schedule-remain" />
            <div class="basic-data__hint">{{ schedRemainHint }}</div>
          </el-form-item>
        </el-form>
        <template #footer>
          <el-button @click="schedDialogVisible = false">取消</el-button>
          <el-button type="primary" data-testid="schedule-save" :loading="schedSaveLoading" @click="saveSched">保存</el-button>
        </template>
      </el-dialog>
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, onMounted, computed, onBeforeUnmount } from 'vue'
import dayjs from 'dayjs'
import { ElMessage } from 'element-plus'
import type { FormInstance } from 'element-plus'
import {
  listDepartments,
  createDepartment,
  updateDepartment,
  updateDepartmentStatus,
  deleteDepartment,
} from '../../api/department'
import { listDoctors, createDoctor, updateDoctor, updateDoctorStatus } from '../../api/doctor'
import { listSchedules, createSchedule, updateSchedule, deleteSchedule } from '../../api/schedule'
import type {
  Department,
  DepartmentUpsertRequest,
  Doctor,
  DoctorUpsertRequest,
  Schedule,
  ScheduleUpsertRequest,
} from '../../types'
import PageHeader from '../../components/PageHeader.vue'
import DataToolbar from '../../components/DataToolbar.vue'
import EmptyState from '../../components/EmptyState.vue'
import StatusTag from '../../components/StatusTag.vue'
import TablePager from '../../shared/components/TablePager.vue'
import { usePagedList } from '../../shared/composables/usePagedList'
import { usePermission } from '../../composables/usePermission'

const { canManageBasicData, canManageSchedules } = usePermission()

const activeTab = ref('dept')

/** 把 axios 拦截器抛出的错误转成可读文案（拦截器已带出后端 message）。 */
function toErrorText(error: unknown): string {
  if (error instanceof Error && error.message) return error.message
  if (typeof error === 'string' && error) return error
  return '操作失败，请稍后重试'
}

/** 下拉选项全集（科室/医生数量小，取上限 100 条；列表本身仍按页请求）。 */
const deptOptions = ref<Department[]>([])
const doctorOptions = ref<Doctor[]>([])

async function loadDeptOptions() {
  try {
    deptOptions.value = (await listDepartments({ page: 0, size: 100 })).data.items
  } catch {
    deptOptions.value = []
  }
}

async function loadDoctorOptions() {
  try {
    doctorOptions.value = (await listDoctors({ page: 0, size: 100, status: 1 })).data.items
  } catch {
    doctorOptions.value = []
  }
}

// ===== 科室 =====
const deptKeyword = ref('')
const deptDialogVisible = ref(false)
const deptIsEdit = ref(false)
const deptEditingId = ref<number | null>(null)
const deptFormRef = ref<FormInstance>()
const deptSaveLoading = ref(false)
const deptFormError = ref('')
const deptActionError = ref('')
const deptForm = reactive<DepartmentUpsertRequest>({ name: '', location: '', phone: '' })
const deptRules = { name: [{ required: true, message: '请输入科室名称', trigger: 'blur' }] }

const deptState = usePagedList<Department>((page, size) =>
  listDepartments({ keyword: deptKeyword.value.trim() || undefined, page, size }).then((r) => r.data),
)
const deptList = deptState.rows
const deptLoading = deptState.loading
const deptPage = deptState.page
const deptSize = deptState.size
const deptTotal = deptState.total

let deptSearchTimer: ReturnType<typeof setTimeout> | null = null

function handleDeptSearch() {
  if (deptSearchTimer) clearTimeout(deptSearchTimer)
  deptSearchTimer = setTimeout(() => {
    void (async () => {
      await deptState.reset()
      deptActionError.value = deptState.error.value ? toErrorText(deptState.error.value) : ''
    })()
  }, 250)
}

function handleDeptPage(value: number) {
  void (async () => {
    await deptState.setPage(value)
    deptActionError.value = deptState.error.value ? toErrorText(deptState.error.value) : ''
  })()
}

function handleDeptSize(value: number) {
  void (async () => {
    await deptState.setSize(value)
    deptActionError.value = deptState.error.value ? toErrorText(deptState.error.value) : ''
  })()
}

async function loadDepts() {
  deptActionError.value = ''
  await deptState.load()
  if (deptState.error.value) deptActionError.value = toErrorText(deptState.error.value)
}

/** 新建后跳到包含新记录的最后一页（列表按 id 升序）。 */
async function focusDeptLastPage() {
  if (deptKeyword.value.trim()) return
  const lastPage = Math.floor(deptTotal.value / deptSize.value)
  if (lastPage > deptPage.value) await deptState.setPage(lastPage)
}

function openDeptDialog(row?: Department) {
  deptIsEdit.value = !!row
  deptEditingId.value = row?.id ?? null
  deptFormError.value = ''
  deptForm.name = row?.name ?? ''
  deptForm.location = row?.location ?? ''
  deptForm.phone = row?.phone ?? ''
  deptDialogVisible.value = true
}

/** 显式白名单构造请求体：只发后端 DTO 允许的字段，绝不展开表单/行对象。 */
function buildDeptPayload(): DepartmentUpsertRequest {
  const payload: DepartmentUpsertRequest = { name: deptForm.name.trim() }
  const location = (deptForm.location ?? '').trim()
  const phone = (deptForm.phone ?? '').trim()
  if (location) payload.location = location
  if (phone) payload.phone = phone
  return payload
}

async function saveDept() {
  const valid = await deptFormRef.value?.validate().catch(() => false)
  if (!valid) return
  const creating = !deptIsEdit.value
  deptSaveLoading.value = true
  deptFormError.value = ''
  try {
    const payload = buildDeptPayload()
    if (deptIsEdit.value && deptEditingId.value) {
      await updateDepartment(deptEditingId.value, payload)
    } else {
      await createDepartment(payload)
    }
    ElMessage.success('保存成功')
    deptDialogVisible.value = false
    await loadDepts()
    await loadDeptOptions()
    if (creating) await focusDeptLastPage()
  } catch (error) {
    deptFormError.value = toErrorText(error)
  } finally {
    deptSaveLoading.value = false
  }
}

async function toggleDeptStatus(row: Department) {
  if (!row.id) return
  const nextStatus = row.status === 1 ? 0 : 1
  deptActionError.value = ''
  try {
    await updateDepartmentStatus(row.id, nextStatus)
    ElMessage.success(nextStatus === 1 ? '科室已启用' : '科室已停用')
    await loadDepts()
  } catch (error) {
    deptActionError.value = toErrorText(error)
  }
}

async function handleDeleteDept(id?: number) {
  if (!id) return
  deptActionError.value = ''
  try {
    await deleteDepartment(id)
    ElMessage.success('删除成功')
    await loadDepts()
    await loadDeptOptions()
  } catch (error) {
    deptActionError.value = toErrorText(error)
  }
}

// ===== 医生 =====

/** 表单状态：提交时只把 `name/departmentId/title` 写进请求体，`status` 走 PATCH。 */
interface DoctorFormState {
  name: string
  departmentId: number | null
  title: string
  status: number
}

const deptFilter = ref<number>()
const doctorDialogVisible = ref(false)
const doctorIsEdit = ref(false)
const doctorEditingId = ref<number | null>(null)
const doctorOriginalStatus = ref(1)
const doctorFormRef = ref<FormInstance>()
const doctorSaveLoading = ref(false)
const doctorFormError = ref('')
const doctorActionError = ref('')
const doctorForm = reactive<DoctorFormState>({ name: '', departmentId: null, title: '', status: 1 })
const doctorRules = { name: [{ required: true, message: '请输入姓名', trigger: 'blur' }], departmentId: [{ required: true, message: '请选择科室', trigger: 'change' }] }

const doctorState = usePagedList<Doctor>((page, size) =>
  listDoctors({ deptId: deptFilter.value, page, size }).then((r) => r.data),
)
const doctorList = doctorState.rows
const doctorLoading = doctorState.loading
const doctorPage = doctorState.page
const doctorSize = doctorState.size
const doctorTotal = doctorState.total

async function loadDoctors() {
  doctorActionError.value = ''
  await doctorState.load()
  if (doctorState.error.value) doctorActionError.value = toErrorText(doctorState.error.value)
}

function handleDoctorFilterChange() {
  void (async () => {
    await doctorState.reset()
    doctorActionError.value = doctorState.error.value ? toErrorText(doctorState.error.value) : ''
  })()
}

function handleDoctorPage(value: number) {
  void (async () => {
    await doctorState.setPage(value)
    doctorActionError.value = doctorState.error.value ? toErrorText(doctorState.error.value) : ''
  })()
}

function handleDoctorSize(value: number) {
  void (async () => {
    await doctorState.setSize(value)
    doctorActionError.value = doctorState.error.value ? toErrorText(doctorState.error.value) : ''
  })()
}

async function focusDoctorLastPage() {
  if (deptFilter.value) return
  // 页码从 0 开始：总数 20、每页 10 时最后一页是 1 而不是 2
  const lastPage = Math.max(0, Math.ceil(doctorTotal.value / doctorSize.value) - 1)
  if (lastPage > doctorPage.value) await doctorState.setPage(lastPage)
}

function openDoctorDialog(row?: Doctor) {
  const fallbackDepartmentId = deptOptions.value[0]?.id ?? null
  doctorIsEdit.value = !!row
  doctorEditingId.value = row?.id ?? null
  doctorOriginalStatus.value = row?.status ?? 1
  doctorFormError.value = ''
  doctorForm.name = row?.name ?? ''
  doctorForm.departmentId = row?.departmentId ?? fallbackDepartmentId
  doctorForm.title = row?.title ?? ''
  doctorForm.status = row?.status ?? 1
  doctorDialogVisible.value = true
}

/** 只发 `name/departmentId/title`；工号、状态、审计字段一律不提交。 */
function buildDoctorPayload(): DoctorUpsertRequest {
  const payload: DoctorUpsertRequest = {
    name: doctorForm.name.trim(),
    departmentId: doctorForm.departmentId as number,
  }
  const title = doctorForm.title.trim()
  if (title) payload.title = title
  return payload
}

async function saveDoctor() {
  const valid = await doctorFormRef.value?.validate().catch(() => false)
  if (!valid) return
  if (!doctorForm.departmentId) {
    ElMessage.warning('请选择所属科室')
    return
  }
  const creating = !doctorIsEdit.value
  doctorSaveLoading.value = true
  doctorFormError.value = ''
  try {
    const payload = buildDoctorPayload()
    let doctorId = doctorEditingId.value
    let createdId: number | null = null
    if (doctorIsEdit.value && doctorId) {
      await updateDoctor(doctorId, payload)
    } else {
      const created = await createDoctor(payload)
      doctorId = created.data?.id ?? null
      if (!doctorId) throw new Error('创建医生成功但未返回医生 ID，请刷新列表确认')
      // 建档成功即刻切到编辑态：后续状态更新失败重试时走更新而非再次新建，避免重复建档
      doctorEditingId.value = doctorId
      doctorIsEdit.value = true
      createdId = doctorId
    }
    // 状态不属于 create/update 契约：变更一律走 PATCH /{id}/status（新建后停用也一样）。
    const targetStatus = doctorForm.status === 1 ? 1 : 0
    if (doctorId && targetStatus !== doctorOriginalStatus.value) {
      await updateDoctorStatus(doctorId, targetStatus)
    }
    doctorOriginalStatus.value = targetStatus
    ElMessage.success(createdId ? '医生已创建' : '保存成功')
    doctorDialogVisible.value = false
    await loadDoctors()
    await loadDoctorOptions()
    if (creating) await focusDoctorLastPage()
  } catch (error) {
    doctorFormError.value = toErrorText(error)
  } finally {
    doctorSaveLoading.value = false
  }
}

async function toggleDoctorStatus(row: Doctor) {
  if (!row.id) return
  const nextStatus = row.status === 1 ? 0 : 1
  doctorActionError.value = ''
  try {
    await updateDoctorStatus(row.id, nextStatus)
    ElMessage.success(nextStatus === 1 ? '医生已启用' : '医生已停用')
    await loadDoctors()
  } catch (error) {
    doctorActionError.value = toErrorText(error)
  }
}

// ===== 排班 =====

/** 表单状态：`remainSlots` 是服务端派生字段，刻意不在表单里。 */
interface ScheduleFormState {
  doctorId: number | null
  workDate: string
  timeSlot: string
  totalSlots: number
}

// 本地日期（toISOString 是 UTC，上海 00:00–08:00 会退一天）
const schedDate = ref(dayjs().format('YYYY-MM-DD'))
const schedDeptFilter = ref<number>()
const schedDialogVisible = ref(false)
const schedIsEdit = ref(false)
const schedEditingId = ref<number | null>(null)
const schedOriginalTotal = ref(0)
const schedOriginalRemain = ref(0)
const schedFormRef = ref<FormInstance>()
const schedSaveLoading = ref(false)
const schedFormError = ref('')
const schedActionError = ref('')
const schedForm = reactive<ScheduleFormState>({ doctorId: null, workDate: '', timeSlot: '上午', totalSlots: 20 })
const schedRules = { doctorId: [{ required: true, message: '请选择医生', trigger: 'change' }], workDate: [{ required: true, message: '请选择日期', trigger: 'change' }], timeSlot: [{ required: true, message: '请选择时段', trigger: 'change' }] }

const schedState = usePagedList<Schedule>((page, size) =>
  listSchedules({
    date: schedDate.value || undefined,
    deptId: schedDeptFilter.value,
    page,
    size,
  }).then((r) => r.data),
)
const schedList = schedState.rows
const schedLoading = schedState.loading
const schedPage = schedState.page
const schedSize = schedState.size
const schedTotal = schedState.total

/**
 * 剩余号源预览 —— 与服务端同一条派生规则：
 * 新建 = totalSlots；编辑 = 原剩余 + (新总数 - 原总数)（已用号数不变）。
 * 仅用于展示，提交时绝不带该字段。
 */
const schedRemainPreview = computed(() => {
  const total = Number(schedForm.totalSlots)
  if (!Number.isFinite(total)) return 0
  if (!schedIsEdit.value) return Math.max(0, total)
  return Math.max(0, schedOriginalRemain.value + (total - schedOriginalTotal.value))
})

const schedRemainHint = computed(() => {
  if (!schedIsEdit.value) return '由服务端派生：新建排班的剩余号源等于总号源'
  return `由服务端派生：已用 ${Math.max(0, schedOriginalTotal.value - schedOriginalRemain.value)} 个号，保存后以列表刷新值为准`
})

async function loadSchedules() {
  schedActionError.value = ''
  await schedState.load()
  if (schedState.error.value) schedActionError.value = toErrorText(schedState.error.value)
}

function handleSchedFilterChange() {
  void (async () => {
    await schedState.reset()
    schedActionError.value = schedState.error.value ? toErrorText(schedState.error.value) : ''
  })()
}

function handleSchedPage(value: number) {
  void (async () => {
    await schedState.setPage(value)
    schedActionError.value = schedState.error.value ? toErrorText(schedState.error.value) : ''
  })()
}

function handleSchedSize(value: number) {
  void (async () => {
    await schedState.setSize(value)
    schedActionError.value = schedState.error.value ? toErrorText(schedState.error.value) : ''
  })()
}

function openSchedDialog(row?: Schedule) {
  schedIsEdit.value = !!row
  schedEditingId.value = row?.id ?? null
  schedOriginalTotal.value = row?.totalSlots ?? 0
  schedOriginalRemain.value = row?.remainSlots ?? 0
  schedFormError.value = ''
  schedForm.doctorId = row?.doctorId ?? doctorOptions.value[0]?.id ?? null
  schedForm.workDate = row?.workDate ?? schedDate.value
  schedForm.timeSlot = row?.timeSlot ?? '上午'
  schedForm.totalSlots = row?.totalSlots ?? 20
  schedDialogVisible.value = true
}

/** 只发 `doctorId/workDate/timeSlot/totalSlots`；`remainSlots` 由服务端维护。 */
function buildSchedPayload(): ScheduleUpsertRequest {
  return {
    doctorId: schedForm.doctorId as number,
    workDate: schedForm.workDate,
    timeSlot: schedForm.timeSlot,
    totalSlots: Number(schedForm.totalSlots),
  }
}

async function saveSched() {
  const valid = await schedFormRef.value?.validate().catch(() => false)
  if (!valid) return
  schedSaveLoading.value = true
  schedFormError.value = ''
  try {
    const payload = buildSchedPayload()
    if (schedIsEdit.value && schedEditingId.value) {
      await updateSchedule(schedEditingId.value, payload)
    } else {
      await createSchedule(payload)
    }
    ElMessage.success('保存成功')
    schedDialogVisible.value = false
    await loadSchedules()
  } catch (error) {
    schedFormError.value = toErrorText(error)
  } finally {
    schedSaveLoading.value = false
  }
}

async function handleDeleteSched(id?: number) {
  if (!id) return
  schedActionError.value = ''
  try {
    await deleteSchedule(id)
    ElMessage.success('删除成功')
    await loadSchedules()
  } catch (error) {
    schedActionError.value = toErrorText(error)
  }
}

onBeforeUnmount(() => {
  if (deptSearchTimer) clearTimeout(deptSearchTimer)
})

onMounted(async () => {
  await Promise.all([loadDeptOptions(), loadDoctorOptions()])
  await Promise.all([loadDepts(), loadDoctors(), loadSchedules()])
})
</script>

<style scoped>
.basic-data {
  height: max(560px, calc(100vh - var(--header-height) - var(--content-padding) * 2));
  display: flex;
  flex-direction: column;
  min-width: 0;
}

.basic-data__card {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
  border-radius: var(--radius-card);
  overflow: hidden;
}

.basic-data__card :deep(.el-card__body) {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
  padding: 0;
}

.basic-data__tabs {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
  border: none;
  box-shadow: none;
}

.basic-data__tabs :deep(.el-tabs__header) {
  flex-shrink: 0;
}

.basic-data__tabs :deep(.el-tabs__content) {
  flex: 1;
  min-height: 0;
  padding: var(--space-lg);
  overflow: hidden;
}

.basic-data__tabs :deep(.el-tab-pane) {
  height: 100%;
  min-height: 0;
}

.basic-data__pane {
  height: 100%;
  min-height: 0;
  display: flex;
  flex-direction: column;
}

.basic-data__alert {
  margin-bottom: var(--space-md);
}

.basic-data__hint {
  width: 100%;
  margin-top: 4px;
  font-size: var(--font-size-xs);
  color: var(--text-muted);
  line-height: 1.5;
}

.basic-data__table-wrap {
  flex: 1;
  min-height: 0;
  overflow: hidden;
}

.basic-data__table-wrap :deep(.el-table) {
  width: 100%;
}

.basic-data__actions {
  display: flex;
  flex-wrap: nowrap;
  justify-content: center;
  align-items: center;
  gap: 0;
  white-space: nowrap;
}

.basic-data__filter-input,
.basic-data :deep(.basic-data__filter-select),
.basic-data :deep(.basic-data__filter-date) {
  width: 200px;
  flex: 0 0 200px;
}

.basic-data :deep(.basic-data__filter-select) {
  width: 180px;
  flex-basis: 180px;
}

.basic-data :deep(.basic-data__form-control) {
  width: 100%;
}

@media (max-width: 1180px) {
  .basic-data {
    height: auto;
    min-height: max(560px, calc(100vh - var(--header-height) - var(--content-padding) * 2));
  }

  .basic-data__card {
    min-height: 620px;
  }

  .basic-data__table-wrap {
    flex: none;
    height: clamp(360px, 48vh, 560px);
    min-height: 0;
  }
}

@media (max-width: 768px) {
  .basic-data__tabs :deep(.el-tabs__content) {
    padding: var(--space-md);
  }

  .basic-data__table-wrap {
    height: 320px;
  }

  .basic-data__filter-input,
  .basic-data :deep(.basic-data__filter-select),
  .basic-data :deep(.basic-data__filter-date) {
    width: 100%;
    flex-basis: auto;
  }
}
</style>
