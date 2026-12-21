package com.medicare.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 普通回答完成后的意图建议：前端据此在回答下方展示「需要 / 不需要」。
 * 用户回答「需要」时由后端直接生成跳转计划，接管并导航到目标页面。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "AI 回答后的下一步意图建议")
public class AiFollowUp {

    @Schema(description = "目标页面名称")
    private String title;

    @Schema(description = "询问用户是否需要办理的建议问题")
    private String question;

    @Schema(description = "用户同意后跳转的前端路由")
    private String route;
}
