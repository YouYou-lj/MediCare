package com.medicare.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * AI 操作表单字段。
 *
 * <p>前端按 {@code type} 渲染输入控件，用户可修改后随执行请求回传；
 * 服务端执行前仍会按动作目录重新校验类型、必填和权限（前端不是安全边界）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AiAgentField {

    private String name;
    private String label;
    /** text / textarea / integer / decimal / date / enum / boolean / hidden */
    private String type;
    private String value;
    private boolean required;
    private boolean editable;
    private List<Option> options;
    private String placeholder;
    /** 字段说明，显示在输入框下方（例如「留空表示不修改」）。 */
    private String help;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Option {
        private String value;
        private String label;
    }
}
