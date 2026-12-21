package com.medicare.masterdata.spi;

import com.medicare.platform.money.Money;

/**
 * 挂号取价的模块间 SPI（B7 冻结债清还 / P2 分包样板）。
 * <p>
 * 边界：{@code com.medicare.service..} 等调用方**只允许**依赖本接口，不得直接依赖
 * {@code com.medicare.masterdata.app..} 的实现类；这样 P2 把 masterdata 拆成独立模块时，
 * 调用方不需要跟着改包。
 * <p>
 * 语义（与实现共同保证，不得在调用方重复实现）：
 * <ol>
 *   <li>先取「医生科室」的启用价目；</li>
 *   <li>没有则回退「全院默认」（department_id=0）的启用价目；</li>
 *   <li>都没有 → 抛 409「未配置该科室的挂号费」，拒绝挂号。</li>
 * </ol>
 * 未来 {@code clinical.spi}/{@code pharmacy.spi} 复用同一形态。
 */
public interface FeeScheduleQuery {

    /** 挂号当前使用的号别（普通号；专家号只预留数据维度，未开放挂号）。 */
    String REGISTRATION_REG_TYPE = "普通";

    /** 挂号号别，供审计明细等场景展示（避免调用方依赖实现层常量）。 */
    default String registrationRegType() {
        return REGISTRATION_REG_TYPE;
    }

    /**
     * 计算某医生的挂号费（服务端权威，客户端不可参与）。
     *
     * @param doctorId 排班上的医生 ID（可为空：排班缺医生时直接走全院默认）
     * @return 本次挂号应收金额
     * @throws com.medicare.exception.BusinessException 409：该科室与全院默认都没有启用价目
     */
    Money requireRegistrationFee(Long doctorId);
}
