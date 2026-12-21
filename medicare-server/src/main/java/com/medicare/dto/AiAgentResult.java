package com.medicare.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * AI 查询结果卡片。
 *
 * <p>只读结果直接回显在对话里，不生成可执行计划；{@code found=false} 时由
 * {@link AiAgentPlan#getSuggestion()} 给出「是否新增/补充」的下一步动作。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AiAgentResult {

    private boolean found;
    private String title;
    private String message;
    private List<String> columns;
    private List<List<String>> rows;
    private String route;
}
