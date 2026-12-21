package com.medicare.masterdata.domain;

import java.util.Optional;

/**
 * 医生状态 —— 与 {@code doctor.status} 列一一对应（0=停用 1=在职/可排班）。
 * <p>
 * 「停用后不可再被排班」是排班模块必须遵守的领域不变量，统一由 {@link #isActive(Integer)} 判定，
 * 禁止调用方各自比较字面量 0/1。
 */
public enum DoctorStatus {

    INACTIVE(0),
    ACTIVE(1);

    private final int value;

    DoctorStatus(int value) {
        this.value = value;
    }

    /** 数据库存储值 */
    public int value() {
        return value;
    }

    /** 解析数据库值；非法值返回空（由调用方转成 400） */
    public static Optional<DoctorStatus> from(Integer raw) {
        if (raw == null) {
            return Optional.empty();
        }
        for (DoctorStatus status : values()) {
            if (status.value == raw) {
                return Optional.of(status);
            }
        }
        return Optional.empty();
    }

    /** 是否可被排班；null 视为不可排班（fail-closed） */
    public static boolean isActive(Integer raw) {
        return raw != null && raw == ACTIVE.value;
    }
}
