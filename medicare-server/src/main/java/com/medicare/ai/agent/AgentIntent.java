package com.medicare.ai.agent;

import java.util.List;
import java.util.Map;

/**
 * 意图识别结果。
 *
 * @param kind       QUERY（只读查询）/ ACTION（写操作）/ CHAT（知识问答，交给 RAG）/ CLARIFY（缺参数追问）
 * @param actionId   动作目录 id；CHAT 时为 null
 * @param params     已抽取的参数（未做业务校验）
 * @param missing    缺失的必填参数
 * @param confidence 模型/规则置信度（仅用于观测，不作为安全边界）
 * @param reason     识别来源：fast-path / llm / rule
 * @param question   CLARIFY 时给用户的问题
 */
public record AgentIntent(
        Kind kind,
        String actionId,
        Map<String, Object> params,
        List<String> missing,
        double confidence,
        String reason,
        String question,
        List<ChoiceOption> choices
) {

    public enum Kind {
        QUERY, ACTION, CHAT, CLARIFY, CHOICE
    }

    /** 候选动作（前端渲染为按钮，固定追加「其他」）。 */
    public record ChoiceOption(
            String actionId,
            String title,
            String description,
            String message,
            Map<String, Object> params
    ) {
    }

    public static AgentIntent chat(String reason) {
        return new AgentIntent(Kind.CHAT, null, Map.of(), List.of(), 0, reason, null, List.of());
    }

    public static AgentIntent query(String actionId, Map<String, Object> params, List<String> missing,
                                    double confidence, String reason) {
        if (!missing.isEmpty()) {
            return new AgentIntent(Kind.CLARIFY, actionId, params, missing, confidence, reason,
                    "请补充：" + String.join("、", missing), List.of());
        }
        return new AgentIntent(Kind.QUERY, actionId, params, List.of(), confidence, reason, null, List.of());
    }

    public static AgentIntent action(String actionId, Map<String, Object> params, List<String> missing,
                                     double confidence, String reason) {
        return new AgentIntent(Kind.ACTION, actionId, params, missing, confidence, reason, null, List.of());
    }

    public static AgentIntent clarify(String actionId, Map<String, Object> params, List<String> missing,
                                      String question, String reason) {
        return new AgentIntent(Kind.CLARIFY, actionId, params, missing, 0.5, reason, question, List.of());
    }

    public static AgentIntent choice(List<ChoiceOption> choices, String reason) {
        return new AgentIntent(Kind.CHOICE, null, Map.of(), List.of(), 0.3, reason, null, choices);
    }
}
