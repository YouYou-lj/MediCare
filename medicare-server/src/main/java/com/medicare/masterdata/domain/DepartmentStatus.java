package com.medicare.masterdata.domain;

import java.util.Optional;

/**
 * 科室状态 —— 与 {@code department.status} 列一一对应（0=停用 1=启用）。
 * <p>
 * 停用只影响新业务（不再可选），历史数据与关联医生仍然可查；因此本枚举只表达状态，
 * 不承担删除语义。
 */
public enum DepartmentStatus {

    DISABLED(0),
    ENABLED(1);

    private final int value;

    DepartmentStatus(int value) {
        this.value = value;
    }

    /** 数据库存储值 */
    public int value() {
        return value;
    }

    /** 解析数据库值；非法值返回空（由调用方转成 400） */
    public static Optional<DepartmentStatus> from(Integer raw) {
        if (raw == null) {
            return Optional.empty();
        }
        for (DepartmentStatus status : values()) {
            if (status.value == raw) {
                return Optional.of(status);
            }
        }
        return Optional.empty();
    }

    /** 是否启用；null 视为未启用（fail-closed） */
    public static boolean isEnabled(Integer raw) {
        return raw != null && raw == ENABLED.value;
    }
}
