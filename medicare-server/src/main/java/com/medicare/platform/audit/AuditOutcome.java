package com.medicare.platform.audit;

/**
 * 审计结果。
 * <ul>
 *   <li>{@link #SUCCESS}：动作成功；</li>
 *   <li>{@link #FAILURE}：动作因业务/凭证原因失败；</li>
 *   <li>{@link #DENIED}：因权限不足被拒绝。</li>
 * </ul>
 */
public enum AuditOutcome {
    SUCCESS,
    FAILURE,
    DENIED
}
