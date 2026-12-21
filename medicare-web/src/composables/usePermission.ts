import { computed } from 'vue'
import { useUserStore } from '../stores/user'

/**
 * 前端能力计算。
 *
 * 三层一致：路由 `meta.roles`（整页）→ 本文件（按钮可见性）→ 后端 `@PreAuthorize`（真正边界）。
 * 本文件**只用于隐藏/渲染入口**，绝不能当作安全边界：越权请求仍由后端 403，
 * 页面统一把后端 message 显示给用户（axios 拦截器 + 各页错误提示）。
 *
 * 可见性规则：
 *   - 功能级无权（整页/页签/菜单/新增入口）→ 不渲染（`v-if`）；
 *   - 行级无权（同一列表里某一行可见但不可操作，如受保护的主管理员、系统知识库文件）
 *     → 渲染但 `disabled`，并用 `title`/tooltip 说明原因，不做沉默缺席。
 *
 * 特权判断一律用服务端下发的 `SysUser.superAdmin` 标志位（`sys_user.super_admin`），
 * 不再使用 `id === 1` 或 `username === 'admin'`（B10 约定）。
 * 每个能力后面标注对应的后端注解，便于授权矩阵变更时同步。
 */
export interface KnowledgeRow {
  isSystem?: boolean
  uploadedBy?: number | null
}

/** 可被权限判定的目标用户形状：普通管理员的边界依赖目标角色与 superAdmin 标志。 */
export interface ManageableUser {
  id?: number
  role?: string
  superAdmin?: boolean
}

export function usePermission() {
  const userStore = useUserStore()

  const user = computed(() => userStore.currentUser)
  const role = computed(() => userStore.currentUser?.role || '')
  const userId = computed(() => userStore.currentUser?.id)

  /** 主管理员：服务端 `super_admin` 标志位，而不是 id===1 / 用户名。 */
  const isSuperAdmin = computed(() => user.value?.superAdmin === true)
  /** 主管理员别名。 */
  const isMainAdmin = isSuperAdmin
  const isAdmin = computed(() => role.value === 'admin')
  const isDoctor = computed(() => role.value === 'doctor')
  const isPharmacist = computed(() => role.value === 'pharmacist')
  const isLoggedIn = computed(() => !!user.value)

  // ========== 用户管理 ==========
  /** 用户列表/建/改/删：`UserController` 写接口 `@PreAuthorize("hasRole('ADMIN')")`；
   *  普通管理员与主管理员的差异在方法体内判定（不能管理主管理员/其他管理员）。 */
  const canManageUsers = computed(() => isAdmin.value)

  /** 编辑目标用户：与 `UserController.checkUserEditPermission` 对齐 ——
   *  主管理员（superAdmin）可改任意人；普通管理员不能改主管理员、不能改其他管理员。 */
  function canEditUser(target?: ManageableUser | null): boolean {
    if (!target?.id) return false
    if (isSuperAdmin.value) return true
    if (!isAdmin.value) return false
    if (target.superAdmin) return false
    return target.role !== 'admin'
  }

  /** 删除目标用户：与 `UserController.checkUserDeletePermission` 对齐（同上；自删主管理员由服务层再拦）。 */
  const canDeleteUser = canEditUser

  // ========== 基础数据 ==========
  /** 科室/医生维护：`DepartmentController`/`DoctorController` 写接口
   *  `@PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")`。 */
  const canManageBasicData = computed(() => isAdmin.value || isSuperAdmin.value)

  /** 排班维护：`ScheduleController` 写接口只认 `@PreAuthorize("hasRole('ADMIN')")`。 */
  const canManageSchedules = computed(() => isAdmin.value)

  // ========== 患者 ==========
  /** 患者建档/编辑：`PatientController` 写接口 `@PreAuthorize("hasAnyRole('ADMIN','DOCTOR')")`。 */
  const canManagePatients = computed(() => isAdmin.value || isDoctor.value)

  /** 删除患者：`PatientController` DELETE `@PreAuthorize("hasRole('SUPER_ADMIN')")`（仅主管理员）。 */
  const canDeletePatient = computed(() => isSuperAdmin.value)

  // ========== 挂号 / 工作站 ==========
  /** 挂号/退号：`RegistrationController` POST、DELETE `@PreAuthorize("hasRole('ADMIN')")`。 */
  const canManageRegistration = computed(() => isAdmin.value)

  /** 叫号/完成接诊：`RegistrationController` PUT `@PreAuthorize("hasAnyRole('ADMIN','DOCTOR')")`。 */
  const canCallRegistration = computed(() => isAdmin.value || isDoctor.value)

  /** 医生工作站（叫号+接诊+写病历）：同 `canCallRegistration`。 */
  const canUseWorkstation = computed(() => isAdmin.value || isDoctor.value)

  // ========== 病历 ==========
  /** 病历查看：`MedicalRecordController` 读接口 `@PreAuthorize("hasAnyRole('ADMIN','DOCTOR','PHARMACIST')")`。 */
  const canViewRecords = computed(() => isLoggedIn.value)

  /** 病历新建/编辑/删除：`MedicalRecordController` 写接口 `@PreAuthorize("hasAnyRole('ADMIN','DOCTOR')")`。 */
  const canManageMedicalRecords = computed(() => isAdmin.value || isDoctor.value)

  // ========== 药品 / 库存 ==========
  /** 药品维护/入库/出库：`MedicineController` 写接口 `@PreAuthorize("hasAnyRole('ADMIN','PHARMACIST')")`。 */
  const canManagePharmacy = computed(() => isAdmin.value || isPharmacist.value)

  /** 删除药品：`MedicineController` DELETE `@PreAuthorize("hasRole('ADMIN')")`。 */
  const canDeleteMedicine = computed(() => isAdmin.value)

  // ========== 处方 ==========
  /** 开方：`PrescriptionController` POST `@PreAuthorize("hasAnyRole('ADMIN','DOCTOR')")`。 */
  const canCreatePrescription = computed(() => isAdmin.value || isDoctor.value)

  /** 发药：`PrescriptionController` PUT `/{id}/dispense` `@PreAuthorize("hasAnyRole('ADMIN','PHARMACIST')")`。 */
  const canDispense = computed(() => isAdmin.value || isPharmacist.value)

  /** 作废处方：`PrescriptionController` PUT `/{id}/cancel` `@PreAuthorize("hasAnyRole('ADMIN','PHARMACIST')")`。 */
  const canCancelPrescription = computed(() => isAdmin.value || isPharmacist.value)

  /** 库存流水：`PrescriptionController` GET `/inventory-logs` `@PreAuthorize("hasAnyRole('ADMIN','PHARMACIST')")`。 */
  const canViewInventoryLogs = computed(() => isAdmin.value || isPharmacist.value)

  // ========== 知识库 ==========
  /** 知识库访问/上传/编辑/删除：`KnowledgeController` 类级 `@PreAuthorize("isAuthenticated()")`
   *  且 `assertKnowledgeAccess` 限定三种业务角色；文档级归属另行校验（见下）。 */
  const canUploadKnowledge = computed(() => isLoggedIn.value)
  const canManageKnowledge = computed(() => isLoggedIn.value)

  /** 文档级管理权：与 `KnowledgeController.assertDocumentManageable` 对齐 ——
   *  主管理员全量；管理员可管非系统文档；医生/药剂师只能管自己上传的非系统文档。 */
  function canManageKnowledgeRow(row?: KnowledgeRow): boolean {
    if (!row) return false
    if (isSuperAdmin.value) return true
    if (row.isSystem) return false
    if (isAdmin.value) return true
    if (!isDoctor.value && !isPharmacist.value) return false
    return row.uploadedBy != null && row.uploadedBy === userId.value
  }

  /** 系统文件清空/批量上传：`KnowledgeController` `@PreAuthorize("hasAuthority('ROLE_SUPER_ADMIN')")`。 */
  const canManageSystemKnowledge = computed(() => isSuperAdmin.value)

  /** 重建全部索引：`AiController` POST `/rag/reindex` `@PreAuthorize("hasAuthority('ROLE_SUPER_ADMIN')")`。 */
  const canReindexKnowledge = computed(() => isSuperAdmin.value)

  return {
    user,
    role,
    userId,
    isSuperAdmin,
    isMainAdmin,
    isAdmin,
    isDoctor,
    isPharmacist,
    canManageUsers,
    canEditUser,
    canDeleteUser,
    canManageBasicData,
    canManageSchedules,
    canManagePatients,
    canDeletePatient,
    canManageRegistration,
    canCallRegistration,
    canUseWorkstation,
    canViewRecords,
    canManageMedicalRecords,
    canManagePharmacy,
    canDeleteMedicine,
    canCreatePrescription,
    canDispense,
    canCancelPrescription,
    canViewInventoryLogs,
    canUploadKnowledge,
    canManageKnowledge,
    canManageKnowledgeRow,
    canManageSystemKnowledge,
    canReindexKnowledge,
  }
}
