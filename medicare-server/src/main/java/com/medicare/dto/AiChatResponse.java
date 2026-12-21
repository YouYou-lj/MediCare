package com.medicare.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Data;

import java.util.Collections;
import java.util.List;

@Data
@Builder
@Schema(description = "AI 助手对话响应")
public class AiChatResponse {

    @Schema(description = "AI 回复内容")
    private String answer;

    @Schema(description = "会话标识，新建会话时后端返回")
    private String sessionId;

    @Schema(description = "模型供应商")
    private String provider;

    @Schema(description = "模型名称")
    private String model;

    @Builder.Default
    @Schema(description = "检索到的知识库引用来源")
    private List<AiReference> references = Collections.emptyList();

    @Builder.Default
    @Schema(description = "前端可执行动作，Step 7 暂为空，Agent 阶段补充")
    private List<AiAction> actions = Collections.emptyList();

    @Schema(description = "回答后的下一步意图建议（可空）：用户同意后前端直接接管跳转")
    private AiFollowUp followUp;

    @Data
    @Builder
    @Schema(description = "AI 回复引用")
    public static class AiReference {
        private String type;
        private String id;
        private String title;
        private String sourcePath;
        private String content;
        @Schema(description = "是否因权限不足被锁定（仅返回元数据，不含内容）")
        private Boolean locked;
        @Schema(description = "敏感级：NORMAL / RESTRICTED")
        private String sensitivity;
    }

    @Data
    @Builder
    @Schema(description = "AI 建议动作")
    public static class AiAction {
        private String label;
        private String type;
        private String target;
    }
}
