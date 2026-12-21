package com.medicare.platform.money;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * 金额值对象 —— 全站金额计算的唯一入口（scale=2、HALF_UP）。
 * <p>
 * 设计约束（C5「金额权威」）：
 * <ul>
 *   <li><b>拒绝 double</b>：二进制浮点误差会让账目对不上；只能用 {@link BigDecimal}/{@link String}
 *       构造。{@code Money.of(10.0)} 直接抛异常，属于故意的编译期之外第二道防线；</li>
 *   <li><b>scale 恒定 2</b>：构造即归一化（HALF_UP），所以 {@code equals/hashCode} 与「金额相等」
 *       语义一致（{@code 10}、{@code 10.0}、{@code 10.000} 都等于 {@code 10.00}）；</li>
 *   <li><b>不可变</b>：所有运算返回新实例，杜绝别名修改。</li>
 * </ul>
 * 金额只用于服务端权威计算；对外响应仍以 {@link BigDecimal}（scale=2）输出，避免把值对象
 * 泄漏成 API 契约。
 */
public final class Money implements Comparable<Money> {

    /** 金额统一小数位（与 {@code registration.fee}/{@code medicine.price}/{@code fee_schedule.amount} 一致） */
    public static final int SCALE = 2;

    /** 舍入规则：四舍五入（HALF_UP），负数按远离 0 方向舍入 */
    public static final RoundingMode ROUNDING = RoundingMode.HALF_UP;

    private final BigDecimal amount;

    private Money(BigDecimal amount) {
        this.amount = amount.setScale(SCALE, ROUNDING);
    }

    /** 零元 */
    public static Money zero() {
        return new Money(BigDecimal.ZERO);
    }

    /** 由 {@link BigDecimal} 构造（非 null） */
    public static Money of(BigDecimal amount) {
        Objects.requireNonNull(amount, "金额不能为 null");
        return new Money(amount);
    }

    /** 由十进制字符串构造（如 {@code "12.34"}），避免 double 字面量 */
    public static Money of(String amount) {
        Objects.requireNonNull(amount, "金额不能为 null");
        return new Money(new BigDecimal(amount.trim()));
    }

    /** 由整数元构造（如 {@code 10} → 10.00） */
    public static Money of(long yuan) {
        return new Money(BigDecimal.valueOf(yuan));
    }

    /**
     * 显式拒绝 double。
     *
     * @throws IllegalArgumentException 永远抛出：请改用 {@link #of(BigDecimal)} 或 {@link #of(String)}
     */
    public static Money of(double amount) {
        throw new IllegalArgumentException(
                "Money 不接受 double（浮点精度不可控），请用 BigDecimal/String 传入基准值：" + amount);
    }

    /** 加法 */
    public Money plus(Money other) {
        return new Money(this.amount.add(require(other).amount));
    }

    /** 减法 */
    public Money minus(Money other) {
        return new Money(this.amount.subtract(require(other).amount));
    }

    /**
     * 乘以数量（单价 × 数量）。
     *
     * @throws IllegalArgumentException 数量为负
     */
    public Money times(int quantity) {
        if (quantity < 0) {
            throw new IllegalArgumentException("金额乘数（数量）不能为负数: " + quantity);
        }
        return new Money(this.amount.multiply(BigDecimal.valueOf(quantity)));
    }

    /** 是否为 0.00 */
    public boolean isZero() {
        return amount.signum() == 0;
    }

    /** 是否小于 0.00 */
    public boolean isNegative() {
        return amount.signum() < 0;
    }

    /** 对外数值（scale 恒为 2，可直接写回 {@code decimal(10,2)} 列或响应 DTO） */
    public BigDecimal value() {
        return amount;
    }

    @Override
    public int compareTo(Money other) {
        return this.amount.compareTo(require(other).amount);
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof Money money && amount.compareTo(money.amount) == 0;
    }

    @Override
    public int hashCode() {
        // 与 compareTo 语义对齐：10.00 与 10.0（若以其它 scale 进入）必须同 hash
        return amount.stripTrailingZeros().hashCode();
    }

    @Override
    public String toString() {
        return amount.toPlainString();
    }

    private static Money require(Money other) {
        return Objects.requireNonNull(other, "金额不能为 null");
    }
}
