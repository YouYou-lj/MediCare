package com.medicare.dto;

import lombok.Builder;
import lombok.Data;

import java.util.List;

@Data
@Builder
public class AiAgentExecuteResponse {
    private boolean executed;
    private String message;
    private String mode;
    private Integer stockBefore;
    private Integer stockAfter;
    private List<AiAgentStep> steps;
    /** 执行后的回显（例如修改后的药品字段），可选。 */
    private AiAgentResult result;

    /** 受影响的业务域，前端据此实时刷新对应列表（pharmacy/patients/...）。 */
    private List<String> affectedDomains;
}
