// 路由表：菜单与页面可见性的唯一来源。
//
// 约定：
// - 路径与迁移前 `src/router/index.ts` 完全一致，`main.ts` 继续从 `src/router` 导入兼容层。
// - 每条路由都有 `meta.title`；进入菜单的路由还有 `meta.icon`、`meta.order`。
// - `meta.roles` 是**页面级**可见角色（route boundary）；按钮级能力一律走
//   `src/composables/usePermission.ts` 的 `canXxx`，以服务端 `@PreAuthorize` 为准。
//   这里刻意只做“整页对谁可见”的粗粒度控制，避免把服务端 RBAC 复制成第二套矩阵（F3）。
// - 主管理员（`SysUser.superAdmin`）可见全部菜单；`meta.roles` 只约束非主管理员角色。
// - 角色矩阵依据后端 `@PreAuthorize` 的实际读权限得出，逐条注明出处。
import type { RouteRecordRaw } from 'vue-router'

declare module 'vue-router' {
  interface RouteMeta {
    /** 浏览器标题 / 菜单文案；父级布局路由也必须有，避免守卫取不到标题。 */
    title?: string
    /** Element Plus 图标组件名（全局注册）。 */
    icon?: string
    /** 页面级可见角色；缺省表示所有已登录角色可见。 */
    roles?: string[]
    /** 缺省视为需要登录；仅登录页显式 false。 */
    requiresAuth?: boolean
    /** 不进入侧边菜单（布局壳、登录、403、404）。 */
    hidden?: boolean
    /** 菜单排序，保持迁移前顺序。 */
    order?: number
  }
}

/** 后端存在的三个业务角色。 */
export const ALL_ROLES: string[] = ['admin', 'doctor', 'pharmacist']
/** 临床角色：可进入医生工作站（后端 call/complete 为 ADMIN,DOCTOR）。 */
export const CLINICAL_ROLES: string[] = ['admin', 'doctor']
/** 管理角色：基础数据维护（后端科室/医生/排班写接口均为 ADMIN）。 */
export const ADMIN_ROLES: string[] = ['admin']

export const routes: RouteRecordRaw[] = [
  {
    path: '/login',
    name: 'Login',
    component: () => import('@/views/login/LoginView.vue'),
    meta: { title: '登录', requiresAuth: false, hidden: true },
  },
  {
    path: '/',
    component: () => import('@/views/layout/MainLayout.vue'),
    redirect: '/dashboard',
    meta: { title: 'MediCare', requiresAuth: true, hidden: true },
    children: [
      {
        path: 'dashboard',
        name: 'Dashboard',
        component: () => import('@/views/layout/DashboardView.vue'),
        // 仪表盘：/api/dashboard/** 仅要求登录
        meta: { title: '首页', icon: 'HomeFilled', roles: ALL_ROLES, order: 10 },
      },
      {
        path: 'patients',
        name: 'PatientList',
        component: () => import('@/views/patient/PatientList.vue'),
        // 患者列表：后端读接口 ADMIN,DOCTOR,PHARMACIST；写操作由 can('patient:*') 控制
        meta: { title: '患者管理', icon: 'User', roles: ALL_ROLES, order: 20 },
      },
      {
        path: 'basic-data',
        name: 'BasicData',
        component: () => import('@/views/basic-data/BasicDataView.vue'),
        // 基础数据（科室/医生/排班）：写接口全部 ADMIN，页面只对管理员开放
        meta: { title: '基础数据', icon: 'Folder', roles: ADMIN_ROLES, order: 30 },
      },
      {
        path: 'registration',
        name: 'Registration',
        component: () => import('@/views/registration/RegistrationView.vue'),
        // 挂号列表：读接口三角色；建号/退号 ADMIN（can('registration:create'/'cancel')）
        meta: { title: '挂号预约', icon: 'Calendar', roles: ALL_ROLES, order: 40 },
      },
      {
        path: 'workstation',
        name: 'Workstation',
        component: () => import('@/views/doctor/WorkstationView.vue'),
        // 叫号/完成接诊：ADMIN,DOCTOR；药剂师无工作站职责
        meta: { title: '医生工作站', icon: 'Monitor', roles: CLINICAL_ROLES, order: 50 },
      },
      {
        path: 'medical-records',
        name: 'MedicalRecordList',
        component: () => import('@/views/medical-record/RecordList.vue'),
        // 病历读接口三角色；写接口 ADMIN,DOCTOR（can('medical-record:write')）
        meta: { title: '病历管理', icon: 'Document', roles: ALL_ROLES, order: 60 },
      },
      {
        path: 'pharmacy',
        name: 'Pharmacy',
        component: () => import('@/views/pharmacy/MedicineList.vue'),
        // 药品读接口三角色；维护/出入库 ADMIN,PHARMACIST，删除 ADMIN
        meta: { title: '药品库存', icon: 'FirstAidKit', roles: ALL_ROLES, order: 70 },
      },
      {
        path: 'prescriptions',
        name: 'PrescriptionList',
        component: () => import('@/views/prescription/PrescriptionView.vue'),
        // 处方读接口三角色；开方 ADMIN,DOCTOR，发药/作废 ADMIN,PHARMACIST
        meta: { title: '处方管理', icon: 'Notebook', roles: ALL_ROLES, order: 80 },
      },
      {
        path: 'settings',
        name: 'Settings',
        component: () => import('@/views/settings/SettingsView.vue'),
        // 设置页同时承载“个人账户/改密”，因此所有角色可见；用户管理页签由能力控制
        meta: { title: '系统设置', icon: 'Setting', roles: ALL_ROLES, order: 90 },
      },
      {
        path: 'knowledge-upload',
        name: 'KnowledgeUpload',
        component: () => import('@/views/knowledge-upload/KnowledgeUploadView.vue'),
        // 知识库上传：类级 isAuthenticated()，所有角色可上传自己的文件
        meta: { title: '知识库上传', icon: 'UploadFilled', roles: ALL_ROLES, order: 100 },
      },
      {
        path: 'knowledge-manage',
        name: 'KnowledgeManage',
        component: () => import('@/views/knowledge-manage/KnowledgeManageView.vue'),
        // 知识库管理：KnowledgeController 类级 isAuthenticated + assertKnowledgeAccess 限三种业务角色
        // （读=ADMIN,DOCTOR,PHARMACIST）；文档级归属在按钮层判定，系统文件仅超级管理员。
        meta: { title: '知识库管理', icon: 'Management', roles: ALL_ROLES, order: 110 },
      },
    ],
  },
  {
    path: '/403',
    name: 'Forbidden',
    component: () => import('@/app/views/ForbiddenView.vue'),
    meta: { title: '无权访问', requiresAuth: true, hidden: true },
  },
  {
    // 未匹配兜底（F5）：保留原 URL 以便回跳；放在最后，静态路由优先级更高。
    path: '/:pathMatch(.*)*',
    name: 'NotFound',
    component: () => import('@/app/views/NotFoundView.vue'),
    meta: { title: '页面不存在', requiresAuth: true, hidden: true },
  },
]
