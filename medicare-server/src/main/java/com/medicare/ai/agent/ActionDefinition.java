package com.medicare.ai.agent;

import java.util.List;
import java.util.Set;

/**
 * 可执行动作定义（来自 {@code ai/action-catalog.json}）。
 *
 * <p>字段与权限是 AI 的唯一边界：模型只能选择目录内、且当前角色被允许的动作。
 */
public record ActionDefinition(
        String id,
        String domain,
        String title,
        String intent,
        String description,
        List<String> aliases,
        List<String> keywords,
        Set<String> requiredRoles,
        boolean superAdminOnly,
        String targetRoute,
        String riskLevel,
        List<ActionParam> params,
        List<String> examples
) {

    public boolean isQuery() {
        return "QUERY".equalsIgnoreCase(intent);
    }

    public boolean isAction() {
        return "ACTION".equalsIgnoreCase(intent);
    }

    public ActionParam param(String name) {
        return params.stream().filter(item -> item.name().equals(name)).findFirst().orElse(null);
    }

    /**
     * 动作参数定义。
     *
     * @param type   string / textarea / integer / decimal / date / enum / boolean
     * @param options 枚举选项（type=enum 时使用）
     */
    public record ActionParam(
            String name,
            String label,
            String type,
            boolean required,
            String description,
            List<String> synonyms,
            List<EnumOption> options
    ) {

        public boolean isNumeric() {
            return "integer".equalsIgnoreCase(type) || "decimal".equalsIgnoreCase(type);
        }
    }

    public record EnumOption(String value, String label) {
    }
}
