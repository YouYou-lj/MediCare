// ========== 通用响应 ==========
export interface Result<T> {
  code: number
  message: string
  data: T
}

/** 平台统一分页信封（后端 PageResponse<T>）；items 永不为 null。 */
export interface PageResponse<T> {
  items: T[]
  page: number
  size: number
  total: number
  totalPages: number
}

/** 分页请求参数：page 从 0 起（后端契约），size 默认 20、上限 100。 */
export interface PageParams {
  page?: number
  size?: number
}

// ========== 用户与认证 ==========
export interface SysUser {
  id: number
  code?: string
  username: string
  password?: string
  realName: string
  role: 'admin' | 'doctor' | 'pharmacist'
  status: number
  /** 特权标志位（后端 `sys_user.super_admin`）；特权判断一律用它，不用 id===1 或用户名。 */
  superAdmin?: boolean
  doctorId?: number | null
  createTime?: string
  updateTime?: string
}

export interface LoginRequest {
  username: string
  password: string
}

export interface LoginResponse {
  user: SysUser
  token?: string
}

// ========== 科室 ==========
export interface Department {
  id?: number
  code?: string
  name: string
  location?: string
  phone?: string
  /** 0=停用 1=启用；只在写接口之外返回，改状态走 `PATCH /{id}/status`。 */
  status?: number
  createTime?: string
  updateTime?: string
}

// ========== 医生 ==========
export interface Doctor {
  id?: number
  code?: string
  name: string
  departmentId: number
  title?: string
  status: number
  departmentName?: string
  createTime?: string
  updateTime?: string
}

// ========== 患者 ==========
export interface Patient {
  id?: number
  code?: string
  idCard: string
  name: string
  gender: number
  birthDate?: string | null
  phone?: string
  address?: string
  allergyInfo?: string
  createTime?: string
  updateTime?: string
}

// ========== 排班 ==========
export interface Schedule {
  id?: number
  code?: string
  doctorId: number
  workDate: string
  timeSlot: string
  totalSlots: number
  remainSlots: number
  doctorName?: string
  departmentName?: string
  createTime?: string
  updateTime?: string
}

// ========== 挂号 ==========
export interface Registration {
  id?: number
  code?: string
  patientId: number
  scheduleId: number
  doctorId?: number
  regTime?: string
  status: number
  seqNo?: number
  fee?: number
  patientName?: string
  doctorName?: string
  departmentName?: string
  timeSlot?: string
  createTime?: string
  updateTime?: string
}

// ========== 病历 ==========
export interface MedicalRecord {
  id?: number
  code?: string
  registrationId: number
  patientId: number
  doctorId: number
  chiefComplaint?: string
  presentIllness?: string
  pastHistory?: string
  physicalExam?: string
  diagnosis?: string
  advice?: string
  patientName?: string
  doctorName?: string
  createTime?: string
  updateTime?: string
}

// ========== 药品 ==========
export interface Medicine {
  id?: number
  code?: string
  name: string
  spec?: string
  unit?: string
  stock: number
  safetyStock: number
  expiryDate?: string
  batchNo?: string
  /** 最近一次采购入库时间（后端 Medicine.lastStockInTime；只读）。 */
  lastStockInTime?: string | null
  pinyinCode?: string
  price?: number
  manufacturer?: string
  status: number
  createTime?: string
  updateTime?: string
}

// ========== 处方 ==========
export interface Prescription {
  id?: number
  code?: string
  recordId: number
  patientId: number
  doctorId: number
  totalAmount?: number
  status: number
  patientName?: string
  doctorName?: string
  items?: PrescriptionItem[]
  createTime?: string
  updateTime?: string
}

/** 处方明细（响应）：unitPrice/amount 由服务端按药品价计算后返回，前端只读展示。 */
export interface PrescriptionItem {
  id?: number
  code?: string
  prescriptionId?: number
  medicineId: number
  quantity: number
  dosage?: string
  usageDesc?: string
  unitPrice?: number
  amount?: number
  medicineName?: string
  medicineSpec?: string
  medicineUnit?: string
  medicineCode?: string
}

/**
 * 处方创建请求明细（POST /api/prescriptions）。
 *
 * 契约（P0 收敛）：客户端只提交药品与数量/用法，**不得**携带 unitPrice/amount ——
 * 后端严格 JSON 会把未知字段判 400，金额由服务端按 `medicine.price` 计算。
 */
export interface PrescriptionItemCreate {
  medicineId: number
  quantity: number
  dosage?: string
  usageDesc?: string
}

/** 处方创建请求体；主表同样只允许 recordId/patientId/doctorId（无 status/totalAmount）。 */
export interface PrescriptionCreateRequest {
  prescription: {
    recordId: number
    patientId: number
    doctorId: number
  }
  items: PrescriptionItemCreate[]
}

// ========== 库存日志 ==========
export interface InventoryLog {
  id?: number
  medicineId: number
  type: number
  quantity: number
  batchNo?: string
  expiryDate?: string
  operator?: string
  remark?: string
  logTime?: string
  medicineName?: string
}

// ========== 仪表盘 ==========
export interface DashboardStats {
  todayRegCount: number
  waitingCount: number
  stockAlertCount: number
}

// ========== 请求参数 ==========
export interface StockRequest {
  quantity: number
  batchNo?: string
  expiryDate?: string
  operator?: string
  remark?: string
}

// ========== AI 助手 ==========
export interface AiChatContext {
  route?: string
  routeName?: string
  [key: string]: unknown
}

export interface AiChatRequest {
  message: string
  sessionId?: string
  context?: AiChatContext
  fileSourcePath?: string
}

export interface AiReference {
  type?: string
  id?: string
  title?: string
  sourcePath?: string
  content?: string
  locked?: boolean
  sensitivity?: string
}

export interface AiReminder {
  code?: string
  title?: string
  detail?: string
  level?: 'info' | 'warning' | 'danger'
  actionLabel?: string
  route?: string
}

export interface AiAgentStep {
  key: string
  title: string
  status: 'pending' | 'running' | 'done' | 'failed'
}

export interface MedicineCandidate {
  id: number
  name: string
  spec?: string
  unit?: string
  stock: number
}

export interface AiAgentFieldOption {
  value: string
  label: string
}

/** AI 操作表单字段（后端 AiAgentField）；执行时可回传修改后的值。 */
export interface AiAgentField {
  name: string
  label: string
  /** text / textarea / integer / decimal / date / enum / boolean / hidden */
  type: string
  value: string
  required: boolean
  editable: boolean
  options?: AiAgentFieldOption[]
  placeholder?: string
  help?: string
}

/** AI 只读查询结果卡（后端 AiAgentResult）。 */
export interface AiAgentResult {
  found: boolean
  title: string
  message: string
  columns?: string[]
  rows?: string[][]
  route?: string
}

/** AI 意图候选：用户点选后按 actionId 生成计划/查询结果；前端固定追加「其他」。 */
export interface AiAgentChoice {
  actionId: string
  title: string
  description: string
  message: string
  params?: Record<string, unknown>
}

/** 查询无结果时的下一步建议（例：是否新增该规格）。 */
export interface AiAgentSuggestion {
  actionId: string
  label: string
  message: string
  params?: Record<string, unknown>
}

export interface AiAgentPlan {
  planId: string
  /** 动作目录 id，如 medicine.update；查询/提示计划可能为空。 */
  actionId?: string
  /** QUERY / ACTION / INFO / CLARIFY / CONFIRM / SUGGEST */
  intent?: string
  taskType: string
  title: string
  summary: string
  steps: AiAgentStep[]
  /** ACTION 的可编辑表单字段。 */
  fields?: AiAgentField[]
  /** QUERY 的只读结果。 */
  result?: AiAgentResult
  /** 无结果/下一步建议。 */
  suggestion?: AiAgentSuggestion
  /** 意图候选（AI 无法确定时）。 */
  choices?: AiAgentChoice[]
  allowCustom?: boolean
  question?: string
  medicineId?: number
  medicineName?: string
  medicineSpec?: string
  medicineUnit?: string
  quantity?: number
  quantityUnit?: string
  currentStock?: number
  targetName?: string
  targetRoute?: string
  referenceId?: number
  createNewMedicine?: boolean
  candidates?: MedicineCandidate[]
  sessionId?: string
  allowedModes: string[]
  requiredRole?: string
  riskLevel?: string
  /** 免确认的页面跳转计划（用户同意 AI 的下一步建议后返回），前端收到即直接导航。 */
  autoNavigate?: boolean
}

export interface AiAgentExecuteResult {
  executed: boolean
  message: string
  mode: string
  stockBefore?: number
  stockAfter?: number
  steps: AiAgentStep[]
  result?: AiAgentResult
  /** 受影响业务域，用于实时刷新对应列表。 */
  affectedDomains?: string[]
}

export interface AiAction {
  label?: string
  type?: string
  target?: string
}

/** 普通回答完成后的下一步意图建议（用户回答“需要”后直接接管跳转）。 */
export interface AiFollowUp {
  title: string
  question: string
  route: string
}

export interface AiChatResponse {
  answer: string
  sessionId?: string
  provider: string
  model: string
  references: AiReference[]
  actions: AiAction[]
  followUp?: AiFollowUp | null
}

export interface AiChatSession {
  id: number
  sessionKey: string
  title: string
  createTime?: string
  updateTime?: string
}

export interface AiChatMessage {
  id: number
  role: 'user' | 'assistant'
  content: string
  references?: AiReference[]
  createTime?: string
}

export interface RagQueryRequest {
  question: string
  topK?: number
}

export interface RagSyncResponse {
  scanned: number
  indexed: number
  skipped: number
  removed: number
  chunkCount: number
  embeddedChunks: number
  reusedChunks: number
  message: string
}

export interface RagReindexResponse {
  documentCount: number
  chunkCount: number
  message: string
}

export interface KnowledgeUploadResponse {
  filename: string
  sourcePath: string
  sourceType: string
  chunkCount: number
  message: string
}

export interface KnowledgeSystemUploadBatchResponse {
  totalCount: number
  successCount: number
  failCount: number
  totalChunkCount: number
  message: string
  files: KnowledgeUploadResponse[]
}

export interface KnowledgeDocumentResponse {
  id: number
  filename: string
  sourcePath: string
  sourceType: string
  chunkCount: number
  status: number
  isSystem?: boolean
  uploadedBy?: number | null
  createTime?: string
  updateTime?: string
}

// ========== 写请求契约（与后端请求 DTO 一一对应） ==========
//
// B10 起后端对写接口开启严格 JSON（`fail-on-unknown-properties=true`）：请求体里
// **多一个字段就 400**。因此：表单回填可以用响应实体，但**提交必须只发下面这些字段**，
// 不要 `{...row}` / `{...form}` 直传——那会把 `id`/`code`/`createTime`/`status` 等
// 只读字段带上去（历史上就是这批 400 的根因）。
//
// 约定：可选字段缺省时**省略该 key**，不要显式传 `undefined` 之外的脏值；也不要传 `id`。

/** `POST/PUT /api/departments` —— 状态走 `PATCH /{id}/status`，不在编辑表单里透传。 */
export interface DepartmentUpsertRequest {
  name: string
  location?: string
  phone?: string
}

/** `POST/PUT /api/doctors` —— 工号由服务端生成，状态走 `PATCH /{id}/status`。 */
export interface DoctorUpsertRequest {
  name: string
  departmentId: number
  title?: string
}

/** `POST/PUT /api/schedules` —— `remainSlots` 由服务端派生（创建=totalSlots，更新按差额平移）。 */
export interface ScheduleUpsertRequest {
  doctorId: number
  workDate: string
  timeSlot: string
  totalSlots: number
}

/** `POST/PUT /api/patients`。 */
export interface PatientUpsertRequest {
  idCard: string
  name: string
  gender: number
  birthDate?: string | null
  phone?: string
  address?: string
  allergyInfo?: string
}

/** `POST/PUT /api/medicines` —— 库存变更只走 `/stock-in`、`/stock-out`。 */
export interface MedicineUpsertRequest {
  name: string
  spec?: string
  unit?: string
  stock?: number
  safetyStock?: number
  expiryDate?: string | null
  batchNo?: string
  pinyinCode?: string
  price?: number
  manufacturer?: string
  status?: number
}

/** `POST/PUT /api/medical-records` —— PUT 也必须带三个外键（服务端校验归属）。 */
export interface MedicalRecordUpsertRequest {
  registrationId: number
  patientId: number
  doctorId: number
  chiefComplaint?: string
  presentIllness?: string
  pastHistory?: string
  physicalExam?: string
  diagnosis?: string
  advice?: string
}

/** `POST /api/users` —— 创建时 `superAdmin` 恒由服务端置 false，客户端无法指定。 */
export interface UserCreateRequest {
  username: string
  password: string
  realName?: string
  role?: string
  status?: number
  doctorId?: number | null
}

/** `PUT /api/users/{id}` —— **不含 password**（改密走 `PUT /{id}/password`）。 */
export interface UserUpdateRequest {
  username: string
  realName?: string
  role?: string
  status?: number
  doctorId?: number | null
}
