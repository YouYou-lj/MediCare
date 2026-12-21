<template>
  <div class="patient-list">
    <PageHeader title="患者管理" />

    <el-card shadow="hover" class="patient-list__card">
      <DataToolbar
        v-model:searchModelValue="keyword"
        search-placeholder="搜索姓名/身份证/手机号"
        show-refresh
        :show-add="canManagePatients"
        add-label="新增患者"
        @search="handleSearch"
        @refresh="refreshList"
        @add="openDialog()"
      />

      <div class="patient-list__scope" data-testid="patient-list-scope">{{ scopeLabel }}</div>
      <el-alert
        v-if="actionError"
        data-testid="patient-action-error"
        :title="actionError"
        type="error"
        show-icon
        :closable="false"
        class="patient-list__alert"
      />

      <div class="patient-list__table-wrap">
        <el-table
          v-loading="loading"
          data-testid="patient-table"
          :data="tableData"
          stripe
          border
          height="100%"
          :default-sort="{ prop: 'code', order: 'ascending' }"
        >
          <template #empty>
            <EmptyState
              icon="User"
              title="暂无患者数据"
              description="点击右上角“新增患者”按钮开始建档"
            />
          </template>
          <el-table-column prop="code" label="ID" width="120" align="center" :resizable="false" />
          <el-table-column prop="name" label="姓名" min-width="100" show-overflow-tooltip align="center" :resizable="false" />
          <el-table-column prop="idCard" label="身份证号" min-width="180" align="center" :resizable="false" />
          <el-table-column prop="gender" label="性别" min-width="70" align="center" :resizable="false">
            <template #default="{ row }">{{ ['女','男','其他'][row.gender] || '未知' }}</template>
          </el-table-column>
          <el-table-column prop="birthDate" label="出生日期" min-width="120" align="center" :resizable="false" />
          <el-table-column prop="phone" label="手机号" min-width="130" align="center" :resizable="false" />
          <el-table-column prop="allergyInfo" label="过敏史" min-width="200" show-overflow-tooltip :resizable="false" />
          <el-table-column v-if="canManagePatients || canDeletePatient" label="操作" width="160" align="center" :resizable="false">
            <template #default="{ row }">
              <div class="patient-list__actions">
                <el-button v-if="canManagePatients" size="small" type="primary" @click="openDialog(row)">编辑</el-button>
                <!-- 删除患者仅主管理员（后端 PatientController DELETE 为 hasRole('SUPER_ADMIN')） -->
                <el-popconfirm v-if="canDeletePatient" title="确定删除该患者? 删除后不可恢复" @confirm="handleDelete(row.id)">
                  <template #reference><el-button size="small" type="danger">删除</el-button></template>
                </el-popconfirm>
              </div>
            </template>
          </el-table-column>
        </el-table>
      </div>

      <TablePager
        :page="list.page.value"
        :size="list.size.value"
        :total="list.total.value"
        :loading="list.loading.value"
        test-id="patient-pager"
        @update:page="onPageChange"
        @update:size="onSizeChange"
      />
    </el-card>

    <el-dialog v-model="dialogVisible" :title="isEdit ? '编辑患者' : '新增患者'" width="550px" destroy-on-close>
      <el-alert
        v-if="formError"
        data-testid="patient-form-error"
        :title="formError"
        type="error"
        show-icon
        :closable="false"
        class="patient-list__alert"
      />
      <el-form ref="formRef" :model="form" :rules="rules" label-width="90px">
        <el-divider content-position="left">基本信息</el-divider>
        <el-form-item label="姓名" prop="name"><el-input v-model="form.name" data-testid="patient-name" /></el-form-item>
        <el-form-item label="身份证号" prop="idCard"><el-input v-model="form.idCard" maxlength="18" data-testid="patient-idcard" /></el-form-item>
        <el-form-item label="性别" prop="gender">
          <el-radio-group v-model="form.gender"><el-radio :value="0">女</el-radio><el-radio :value="1">男</el-radio></el-radio-group>
        </el-form-item>
        <el-form-item label="出生日期" prop="birthDate" data-testid="patient-birthdate">
          <el-date-picker v-model="form.birthDate" type="date" value-format="YYYY-MM-DD" />
        </el-form-item>
        <el-divider content-position="left">联系与过敏</el-divider>
        <el-form-item label="手机号" prop="phone"><el-input v-model="form.phone" data-testid="patient-phone" /></el-form-item>
        <el-form-item label="住址"><el-input v-model="form.address" data-testid="patient-address" /></el-form-item>
        <el-form-item label="过敏史"><el-input v-model="form.allergyInfo" type="textarea" :rows="2" data-testid="patient-allergy" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" data-testid="patient-save" :loading="saveLoading" @click="handleSave">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, computed, onMounted, onBeforeUnmount } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import type { FormInstance } from 'element-plus'
import { listPatients, searchPatients, createPatient, updatePatient, deletePatient, deletePatientWithRelated } from '../../api/patient'
import type { Patient, PatientUpsertRequest } from '../../types'
import PageHeader from '../../components/PageHeader.vue'
import DataToolbar from '../../components/DataToolbar.vue'
import EmptyState from '../../components/EmptyState.vue'
import TablePager from '../../shared/components/TablePager.vue'
import { usePagedList } from '../../shared/composables/usePagedList'
import { usePermission } from '../../composables/usePermission'
import { useDataChanged } from '../../composables/useDataChange'

const { canManagePatients, canDeletePatient } = usePermission()
const keyword = ref('')
const dialogVisible = ref(false)
/** 编辑目标 id 与表单分离：表单里没有 id，`id`/`code`/`createTime` 物理上进不了请求体。 */
const editingId = ref<number | null>(null)
const formRef = ref<FormInstance>()
const saveLoading = ref(false)
const actionError = ref('')
const formError = ref('')

const isEdit = computed(() => editingId.value !== null)

/**
 * 服务端分页（page 0 起、size 20）：搜索命中时走后端 `/patients/search`，
 * 关键字由 fetcher 闭包读取，翻页不会丢掉当前筛选条件。
 */
const list = usePagedList<Patient>((page, size) => {
  const value = keyword.value.trim()
  return value
    ? searchPatients(value, { page, size }).then((r) => r.data)
    : listPatients({ page, size }).then((r) => r.data)
})
const tableData = list.rows
const loading = list.loading

/** 分页范围说明：明确当前是第几页/共几条，避免被误读成全量列表。 */
const scopeLabel = computed(() => {
  const k = keyword.value.trim()
  const pages = Math.max(list.totalPages.value, 1)
  const range = k ? `搜索「${k}」` : '患者列表'
  return `${range}：共 ${list.total.value} 条，第 ${list.page.value + 1}/${pages} 页（每页 ${list.size.value} 条）`
})

/** 把 axios 拦截器抛出的错误转成可读文案（拦截器已带出后端 message）。 */
function toErrorText(error: unknown): string {
  if (error instanceof Error && error.message) return error.message
  if (typeof error === 'string' && error) return error
  return '操作失败，请稍后重试'
}

/** 表单只保留可写字段（`PatientUpsertRequest`）；提交前再按白名单显式构造 payload。 */
function defaultForm(): PatientUpsertRequest {
  return { name: '', idCard: '', gender: 1, birthDate: null, phone: '', address: '', allergyInfo: '' }
}
const form = reactive<PatientUpsertRequest>(defaultForm())

const rules = {
  name: [{ required: true, message: '请输入姓名', trigger: 'blur' }],
  idCard: [
    { required: true, message: '请输入身份证号', trigger: 'blur' },
    { pattern: /^\d{17}[\dXx]$/, message: '身份证号须为18位（末位可为X）', trigger: 'blur' },
  ],
  gender: [{ required: true, message: '请选择性别', trigger: 'change' }],
  // 手机号可选：留空允许；填了就必须 11 位（async-validator 对空值会跳过 pattern）。
  phone: [{ pattern: /^1\d{10}$/, message: '手机号须为11位数字', trigger: 'blur' }],
}

async function loadPage() {
  await list.load()
  actionError.value = list.error.value ? toErrorText(list.error.value) : ''
}

let searchTimer: ReturnType<typeof setTimeout> | null = null

/** 输入即搜索（与旧 DataToolbar 行为一致），250ms 防抖避免逐字符打后端。 */
function handleSearch() {
  if (searchTimer) clearTimeout(searchTimer)
  searchTimer = setTimeout(() => {
    void (async () => {
      await list.reset()
      actionError.value = list.error.value ? toErrorText(list.error.value) : ''
    })()
  }, 250)
}

async function refreshList() {
  await loadPage()
}

/** 新建后跳到包含新记录的最后一页（列表按 id 升序，新行在末尾）。 */
async function focusLastPage() {
  if (keyword.value.trim()) return
  const lastPage = Math.floor(list.total.value / list.size.value)
  if (lastPage > list.page.value) await list.setPage(lastPage)
}

function onPageChange(page: number) {
  void (async () => {
    await list.setPage(page)
    actionError.value = list.error.value ? toErrorText(list.error.value) : ''
  })()
}

function onSizeChange(size: number) {
  void (async () => {
    await list.setSize(size)
    actionError.value = list.error.value ? toErrorText(list.error.value) : ''
  })()
}

function openDialog(row?: Patient) {
  editingId.value = row?.id ?? null
  formError.value = ''
  Object.assign(
    form,
    row
      ? {
          idCard: row.idCard,
          name: row.name,
          gender: row.gender,
          birthDate: row.birthDate ?? null,
          phone: row.phone ?? '',
          address: row.address ?? '',
          allergyInfo: row.allergyInfo ?? '',
        }
      : defaultForm(),
  )
  dialogVisible.value = true
}

async function handleSave() {
  const valid = await formRef.value?.validate().catch(() => false)
  if (!valid) return
  const creating = !isEdit.value
  saveLoading.value = true
  formError.value = ''
  try {
    const payload = buildPatientPayload()
    if (isEdit.value && editingId.value) {
      await updatePatient(editingId.value, payload)
    } else {
      await createPatient(payload)
    }
    ElMessage.success('保存成功')
    dialogVisible.value = false
    await refreshList()
    if (creating) await focusLastPage()
  } catch (error) {
    formError.value = toErrorText(error)
  } finally {
    saveLoading.value = false
  }
}

async function handleDelete(id: number) {
  actionError.value = ''
  try {
    await deletePatient(id)
    ElMessage.success('删除成功')
    await refreshList()
    return
  } catch (error) {
    const message = toErrorText(error)
    // 只有“存在关联业务数据”才引导走两段式清理；其它错误直接展示后端文案。
    if (!message.includes('已有挂号/病历/处方记录')) {
      actionError.value = message
      return
    }
  }
  try {
    await ElMessageBox.confirm(
      '该患者已有挂号、病历或处方记录。继续操作将同时清理这些关联业务数据，再删除患者档案。此操作不可恢复，是否继续？',
      '清理关联数据并删除',
      {
        confirmButtonText: '清理并删除',
        cancelButtonText: '取消',
        type: 'warning',
      },
    )
  } catch {
    // 用户取消清理：不是错误，不再提示。
    return
  }
  try {
    await deletePatientWithRelated(id)
    ElMessage.success('关联业务数据已清理，患者已删除')
    await refreshList()
  } catch (error) {
    actionError.value = toErrorText(error)
  }
}

/**
 * 显式白名单构造请求体：只发后端 `PatientRequest` 允许的字段。
 * 空的可选字段省略该 key；`id`/`code`/`createTime` 不由客户端提交。
 */
function buildPatientPayload(): PatientUpsertRequest {
  const payload: PatientUpsertRequest = {
    idCard: form.idCard.trim(),
    name: form.name.trim(),
    gender: form.gender,
  }
  if (form.birthDate) payload.birthDate = form.birthDate
  const phone = (form.phone ?? '').trim()
  if (phone) payload.phone = phone
  const address = (form.address ?? '').trim()
  if (address) payload.address = address
  const allergyInfo = (form.allergyInfo ?? '').trim()
  if (allergyInfo) payload.allergyInfo = allergyInfo
  return payload
}

onBeforeUnmount(() => {
  if (searchTimer) clearTimeout(searchTimer)
})

useDataChanged(() => { void refreshList() }, ['patients'])

onMounted(loadPage)
</script>

<style scoped>
.patient-list {
  height: max(560px, calc(100vh - var(--header-height) - var(--content-padding) * 2));
  display: flex;
  flex-direction: column;
  min-width: 0;
}

.patient-list__scope {
  flex-shrink: 0;
  margin-bottom: var(--space-md);
  color: var(--text-muted);
  font-size: var(--font-size-sm);
}

.patient-list__alert {
  flex-shrink: 0;
  margin-bottom: var(--space-md);
}

.patient-list__card {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
  border-radius: var(--radius-card);
  overflow: hidden;
}

.patient-list__card :deep(.el-card__body) {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
  padding: var(--space-lg);
}

.patient-list__table-wrap {
  flex: 1;
  min-height: 0;
  overflow: hidden;
}

.patient-list__table-wrap :deep(.el-table) {
  width: 100%;
}

.patient-list__actions {
  display: flex;
  flex-wrap: nowrap;
  justify-content: center;
  align-items: center;
  gap: 0;
  white-space: nowrap;
}

@media (max-width: 1180px) {
  .patient-list {
    height: auto;
    min-height: max(560px, calc(100vh - var(--header-height) - var(--content-padding) * 2));
  }

  .patient-list__card {
    min-height: 620px;
  }

  .patient-list__table-wrap {
    flex: none;
    height: clamp(360px, 48vh, 560px);
    min-height: 0;
  }
}

@media (max-width: 768px) {
  .patient-list__card :deep(.el-card__body) {
    padding: var(--space-md);
  }

  .patient-list__table-wrap {
    height: 320px;
  }
}
</style>
