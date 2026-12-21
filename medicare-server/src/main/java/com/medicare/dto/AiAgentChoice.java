package com.medicare.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

/**
 * 意图候选选项：AI 在无法确定用户意图时给出的几个可执行方向。
 * 前端固定追加「其他」入口，由用户自行输入。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AiAgentChoice {

    private String actionId;
    private String title;
    private String description;
    /** 前端点击后回传给 /agent/choose 的展示文案（也用于辅助排查）。 */
    private String message;
    private Map<String, Object> params;
}
