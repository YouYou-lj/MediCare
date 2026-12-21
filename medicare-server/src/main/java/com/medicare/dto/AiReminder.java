package com.medicare.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Data;

/**
 * AI 助手首页的工作提醒：只包含聚合数字与跳转入口，不携带患者身份信息。
 */
@Data
@Builder
@Schema(description = "AI 助手工作提醒")
public class AiReminder {

    @Schema(description = "提醒编码，用于前端去重")
    private String code;

    @Schema(description = "标题")
    private String title;

    @Schema(description = "补充说明")
    private String detail;

    @Schema(description = "级别：info / warning / danger")
    private String level;

    @Schema(description = "按钮文案")
    private String actionLabel;

    @Schema(description = "点击后跳转的前端路由")
    private String route;
}
