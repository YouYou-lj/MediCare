package com.medicare.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Data;

import java.util.List;

@Data
@Builder
@Schema(description = "AI 受控操作计划 / 查询结果")
public class AiAgentPlan {

    private String planId;

    /** 动作目录中的稳定 id，如 medicine.update；查询/提示类计划也可能为空。 */
    private String actionId;

    /** QUERY / ACTION / INFO / CLARIFY */
    private String intent;

    /**
     * 兼容旧前端的任务类型：STOCK_IN、STOCK_OUT、NEW_STOCK_IN、CALL_NEXT、DISPENSE、
     * CONFIRM_MEDICINE，以及新增动作的大写 id（如 MEDICINE_QUERY）。
     */
    private String taskType;

    private String title;
    private String summary;

    /** 可执行计划的操作步骤；查询结果计划为空列表。 */
    private List<AiAgentStep> steps;

    /** 操作表单字段（ACTION）；前端按 type 渲染，可编辑后随执行请求回传。 */
    private List<AiAgentField> fields;

    /** 查询结果（QUERY）；只读，不生成执行按钮。 */
    private AiAgentResult result;

    /** 查询无结果时的下一步建议（是否新增/补充），前端渲染为按钮。 */
    private AiAgentSuggestion suggestion;

    /** 澄清问题（CLARIFY），例如缺少患者姓名时。 */
    private String question;

    /** 意图候选（AI 无法确定时的几个方向）；前端固定追加「其他」。 */
    private List<AiAgentChoice> choices;

    /** 候选列表是否允许用户输入「其他」。 */
    private Boolean allowCustom;

    private Long medicineId;
    private String medicineName;
    private String medicineSpec;
    private String medicineUnit;
    private Integer quantity;
    private String quantityUnit;
    private Integer currentStock;
    private String targetName;
    private String targetRoute;
    private Long referenceId;
    private Boolean createNewMedicine;
    private List<MedicineCandidate> candidates;
    private String sessionId;
    private List<String> allowedModes;
    private String requiredRole;
    private String riskLevel;
    /** 无需确认、前端收到后直接关闭抽屉并跳转到 targetRoute（如用户同意 AI 的下一步建议）。 */
    private Boolean autoNavigate;
}
