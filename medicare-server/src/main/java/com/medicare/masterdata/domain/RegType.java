package com.medicare.masterdata.domain;

import java.util.Locale;
import java.util.Optional;

/**
 * 号别 —— 与 {@code fee_schedule.reg_type} 一一对应。
 * <p>
 * 当前 {@code schedule} 表没有号别字段，挂号只按 {@link #NORMAL} 取价；
 * {@link #EXPERT} 是价目表的预留维度（V5 种子里有专家价），等 schedule 支持号别后
 * 直接启用，不需要再改表结构。
 */
public enum RegType {

    /** 普通号（当前唯一被挂号使用的号别） */
    NORMAL("普通"),

    /** 专家号（预留，暂无调用方；不要为它造挂号 UI/接口） */
    EXPERT("专家");

    private final String value;

    RegType(String value) {
        this.value = value;
    }

    /** 数据库存储值（中文，与 V5 种子一致） */
    public String value() {
        return value;
    }

    /** 按存储值解析；未知值返回空（由调用方转成 400） */
    public static Optional<RegType> from(String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        String normalized = raw.trim().toLowerCase(Locale.ROOT);
        for (RegType type : values()) {
            if (type.value.toLowerCase(Locale.ROOT).equals(normalized)) {
                return Optional.of(type);
            }
        }
        return Optional.empty();
    }
}
