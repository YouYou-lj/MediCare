package com.medicare.platform.audit;

/**
 * 审计动作与实体类型常量 —— 避免各 service 手写字符串造成拼写漂移。
 * <p>
 * 命名约定：{@code ENTITY_动作}（如 {@code PATIENT_DELETE}），登录类安全事件用 {@code LOGIN}。
 */
public final class AuditActions {

    // ---- 登录 / 用户 ----
    public static final String LOGIN = "LOGIN";
    public static final String USER_CREATE = "USER_CREATE";
    public static final String USER_UPDATE = "USER_UPDATE";
    public static final String USER_DELETE = "USER_DELETE";
    public static final String USER_PASSWORD_CHANGE = "USER_PASSWORD_CHANGE";
    public static final String USER_ROLE_CHANGE = "USER_ROLE_CHANGE";

    // ---- 主数据 ----
    public static final String DEPARTMENT_CREATE = "DEPARTMENT_CREATE";
    public static final String DEPARTMENT_UPDATE = "DEPARTMENT_UPDATE";
    public static final String DEPARTMENT_STATUS = "DEPARTMENT_STATUS";
    public static final String DEPARTMENT_DELETE = "DEPARTMENT_DELETE";

    public static final String DOCTOR_CREATE = "DOCTOR_CREATE";
    public static final String DOCTOR_UPDATE = "DOCTOR_UPDATE";
    public static final String DOCTOR_STATUS = "DOCTOR_STATUS";
    public static final String DOCTOR_ACCOUNT_BIND = "DOCTOR_ACCOUNT_BIND";
    public static final String DOCTOR_ACCOUNT_UNBIND = "DOCTOR_ACCOUNT_UNBIND";

    // ---- 患者 ----
    public static final String PATIENT_CREATE = "PATIENT_CREATE";
    public static final String PATIENT_UPDATE = "PATIENT_UPDATE";
    public static final String PATIENT_DELETE = "PATIENT_DELETE";
    public static final String PATIENT_DELETE_WITH_RELATED = "PATIENT_DELETE_WITH_RELATED";

    // ---- 挂号 ----
    public static final String REGISTRATION_CREATE = "REGISTRATION_CREATE";
    public static final String REGISTRATION_CANCEL = "REGISTRATION_CANCEL";
    public static final String REGISTRATION_CALL = "REGISTRATION_CALL";
    public static final String REGISTRATION_COMPLETE = "REGISTRATION_COMPLETE";

    // ---- 病历 / 处方 ----
    public static final String MEDICAL_RECORD_CREATE = "MEDICAL_RECORD_CREATE";
    public static final String MEDICAL_RECORD_UPDATE = "MEDICAL_RECORD_UPDATE";
    public static final String MEDICAL_RECORD_DELETE = "MEDICAL_RECORD_DELETE";

    public static final String PRESCRIPTION_CREATE = "PRESCRIPTION_CREATE";
    public static final String PRESCRIPTION_VOID = "PRESCRIPTION_VOID";
    public static final String PRESCRIPTION_DISPENSE = "PRESCRIPTION_DISPENSE";
    public static final String PRESCRIPTION_RETURN = "PRESCRIPTION_RETURN";

    // ---- 药品 / 库存 ----
    public static final String MEDICINE_CREATE = "MEDICINE_CREATE";
    public static final String MEDICINE_UPDATE = "MEDICINE_UPDATE";
    public static final String MEDICINE_DELETE = "MEDICINE_DELETE";
    public static final String MEDICINE_STOCK_IN = "MEDICINE_STOCK_IN";
    public static final String MEDICINE_STOCK_OUT = "MEDICINE_STOCK_OUT";

    // ---- 收费价目（金额敏感：改价必须留痕） ----
    public static final String FEE_SCHEDULE_CREATE = "FEE_SCHEDULE_CREATE";
    public static final String FEE_SCHEDULE_UPDATE = "FEE_SCHEDULE_UPDATE";
    public static final String FEE_SCHEDULE_STATUS = "FEE_SCHEDULE_STATUS";
    public static final String FEE_SCHEDULE_DELETE = "FEE_SCHEDULE_DELETE";

    private AuditActions() {
        // 常量类禁止实例化
    }

    /** entity_type 取值（与 {@code audit_event.entity_type} 列约定一致） */
    public static final class EntityType {
        public static final String SYS_USER = "sys_user";
        public static final String DEPARTMENT = "department";
        public static final String DOCTOR = "doctor";
        public static final String PATIENT = "patient";
        public static final String REGISTRATION = "registration";
        public static final String MEDICAL_RECORD = "medical_record";
        public static final String PRESCRIPTION = "prescription";
        public static final String MEDICINE = "medicine";
        public static final String FEE_SCHEDULE = "fee_schedule";

        private EntityType() {
            // 常量类禁止实例化
        }
    }
}
