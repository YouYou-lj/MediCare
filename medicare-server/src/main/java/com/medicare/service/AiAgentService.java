package com.medicare.service;

import com.medicare.ai.agent.ActionCatalog;
import com.medicare.ai.agent.ActionDefinition;
import com.medicare.ai.agent.AiPages;
import com.medicare.ai.agent.AgentActionExecutor;
import com.medicare.ai.agent.AgentConversationMemory;
import com.medicare.ai.agent.AgentIntent;
import com.medicare.ai.agent.AgentIntentResolver;
import com.medicare.ai.agent.AgentPlanStore;
import com.medicare.ai.agent.AgentStepFactory;
import com.medicare.ai.agent.AiEntityIndexService;
import com.medicare.ai.agent.AgentTextUtils;
import com.medicare.ai.agent.MedicineNameMatcher;
import com.medicare.dto.AiAgentExecuteResponse;
import com.medicare.dto.AiAgentChoice;
import com.medicare.dto.AiAgentField;
import com.medicare.dto.AiAgentPlan;
import com.medicare.dto.AiAgentResult;
import com.medicare.dto.AiAgentStep;
import com.medicare.dto.AiAgentSuggestion;
import com.medicare.dto.MedicineCandidate;
import com.medicare.exception.BusinessException;
import com.medicare.clinical.spi.PatientOperationPort;
import com.medicare.clinical.spi.PatientView;
import com.medicare.pharmacy.spi.MedicineOperationPort;
import com.medicare.pharmacy.spi.MedicineView;
import com.medicare.platform.security.CurrentUser;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * AI 受控操作的编排层：意图 → 计划/查询结果 → 用户确认 → 执行。
 *
 * <p>v3 起动作不再写死在提示词里：{@link ActionCatalog} 提供按角色过滤的动作目录，
 * {@link AgentIntentResolver} 负责快路径/检索/结构化规划，{@link AgentActionExecutor} 复用领域服务执行。
 * 查询动作立即返回只读结果卡；写操作返回可编辑表单，执行前服务端重新校验角色与参数。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiAgentService {

    private static final Pattern AFFIRMATIVE = Pattern.compile(
            "^(需要|要|好的?|可以|行|确认|添加|新增|是|嗯+|对|ok|yes|请添加|补充)(.{0,14})[!！。,.，\\s]*$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern NEGATIVE = Pattern.compile(
            "^(不需要|不用|不要|取消|算了|否|no)(.{0,6})[!！。,.，\\s]*$", Pattern.CASE_INSENSITIVE);

    private final ActionCatalog actionCatalog;
    private final AgentIntentResolver intentResolver;
    private final AgentActionExecutor actionExecutor;
    private final AgentPlanStore planStore;
    private final MedicineOperationPort medicineOperationPort;
    private final PatientOperationPort patientOperationPort;
    private final MedicineNameMatcher medicineNameMatcher;
    private final AiChatHistoryService historyService;
    private final AgentConversationMemory conversationMemory;
    private final AiEntityIndexService entityIndexService;

    /**
     * 生成计划或查询结果；不是操作/查询时返回 empty，由调用方回退普通对话。
     */
    public Optional<AiAgentPlan> plan(String message, CurrentUser user, String sessionId) {
        if (user == null || message == null || message.isBlank()) {
            return Optional.empty();
        }
        String pendingKey = AgentPlanStore.pendingKey(user.id(), sessionId);
        List<String> recentUserMessages = conversationMemory.recentUserMessages(user.id(), sessionId, 4);
        conversationMemory.recordUser(user.id(), sessionId, message);
        AgentPlanStore.PendingAction pending = planStore.getPending(pendingKey);
        if (pending != null) {
            if (isAffirmative(message)) {
                planStore.clearPending(pendingKey);
                AiAgentPlan planned = buildActionPlan(pending.actionId(), pending.params(), user, sessionId, null);
                attachPlanContext(planned, user, sessionId);
                saveHistory(planned, message, user, sessionId);
                conversationMemory.recordAction(user.id(), sessionId, pending.actionId(), pending.params());
                return Optional.of(planned);
            }
            if (isNegative(message)) {
                planStore.clearPending(pendingKey);
                AiAgentPlan cancelled = infoPlan("已取消", "好的，未执行该操作。", sessionId);
                saveHistory(cancelled, message, user, sessionId);
                return Optional.of(cancelled);
            }
            planStore.clearPending(pendingKey);
        }

        // 普通回答后的「需要我帮你打开 xx 页面吗？」→ 用户答「需要」直接接管跳转
        AgentPlanStore.PendingFollowUp pendingFollowUp = planStore.getFollowUp(pendingKey);
        if (pendingFollowUp != null) {
            planStore.clearFollowUp(pendingKey);
            if (isAffirmative(message)) {
                AiAgentPlan navigate = followUpNavigatePlan(pendingFollowUp, sessionId);
                saveHistory(navigate, message, user, sessionId);
                return Optional.of(navigate);
            }
            if (isNegative(message)) {
                AiAgentPlan cancelled = infoPlan("已取消", "好的，需要时随时告诉我。", sessionId);
                saveHistory(cancelled, message, user, sessionId);
                return Optional.of(cancelled);
            }
        }

        Optional<AgentIntent> followUp = conversationMemory.followUp(user.id(), sessionId, message);
        if (followUp.isPresent()) {
            AgentIntent intent = followUp.get();
            AiAgentPlan planned;
            if (intent.kind() == AgentIntent.Kind.QUERY) {
                planned = handleQuery(intent, user, sessionId);
            } else {
                planned = buildActionPlan(intent.actionId(), intent.params(), user, sessionId, null);
                attachPlanContext(planned, user, sessionId);
            }
            saveHistory(planned, message, user, sessionId);
            conversationMemory.recordAction(user.id(), sessionId, intent.actionId(), intent.params());
            return Optional.of(planned);
        }

        AgentIntent intent = intentResolver.resolve(message, user, recentUserMessages);
        if (intent.kind() == AgentIntent.Kind.CHAT) {
            return Optional.empty();
        }
        if (intent.kind() == AgentIntent.Kind.CLARIFY) {
            AiAgentPlan clarify = clarifyPlan(intent, sessionId);
            saveHistory(clarify, message, user, sessionId);
            return Optional.of(clarify);
        }
        if (intent.kind() == AgentIntent.Kind.CHOICE) {
            AiAgentPlan choice = choicePlan(intent, sessionId);
            saveHistory(choice, message, user, sessionId);
            return Optional.of(choice);
        }
        if (intent.kind() == AgentIntent.Kind.QUERY) {
            AiAgentPlan result = handleQuery(intent, user, sessionId);
            AgentPlanStore.PendingAction createdPending = planStore.getPending(pendingKey);
            saveHistory(result, message, user, sessionId);
            rekeyPending(user, pendingKey, result, createdPending);
            conversationMemory.recordAction(user.id(), sessionId, intent.actionId(), intent.params());
            return Optional.of(result);
        }
        AiAgentPlan planned = buildActionPlan(intent.actionId(), intent.params(), user, sessionId, null);
        attachPlanContext(planned, user, sessionId);
        AgentPlanStore.PendingAction createdPending = planStore.getPending(pendingKey);
        saveHistory(planned, message, user, sessionId);
        rekeyPending(user, pendingKey, planned, createdPending);
        conversationMemory.recordAction(user.id(), sessionId, intent.actionId(), intent.params());
        return Optional.of(planned);
    }

    /**
     * 建议动作的 pending 上下文要跟着「真实会话 key」走：
     * 新会话第一次请求时前端还没有 sessionId，历史落库后才会生成 chat-xxx；
     * 如果仍挂在 "new" 上，用户点「需要」时换了 sessionId 就找不到待办。
     */
    private void rekeyPending(CurrentUser user, String requestKey, AiAgentPlan plan,
                              AgentPlanStore.PendingAction pending) {
        if (pending == null || plan.getSuggestion() == null) {
            return;
        }
        String actualKey = AgentPlanStore.pendingKey(user.id(), plan.getSessionId());
        planStore.clearPending(requestKey);
        planStore.putPending(actualKey, new AgentPlanStore.PendingAction(pending.actionId(),
                pending.params(), pending.userId(), plan.getSessionId(), pending.reason()));
    }

    /**
     * 用户从相似药品候选中确认一个，沿用同一 planId 转成可执行计划。
     */
    public AiAgentPlan confirmMedicine(String planId, Long medicineId, CurrentUser user) {
        AgentPlanStore.StoredPlan stored = planStore.getPlan(planId);
        if (stored == null) {
            throw new BusinessException(410, "操作计划已过期，请重新发起");
        }
        if (user == null || !user.id().equals(stored.userId())) {
            throw new BusinessException(403, "操作计划不属于当前用户");
        }
        if (stored.candidates() == null || stored.candidates().isEmpty()) {
            throw new BusinessException(400, "当前计划不需要确认药品");
        }
        MedicineCandidate selected = stored.candidates().stream()
                .filter(candidate -> candidate.getId().equals(medicineId))
                .findFirst()
                .orElseThrow(() -> new BusinessException(400, "候选药品不属于该计划"));
        Map<String, Object> params = new LinkedHashMap<>(stored.params());
        params.put("medicineId", selected.getId());
        params.put("medicineName", selected.getName());
        // 先构建新计划（同 planId 覆盖旧计划），构建失败时旧计划仍然可重试
        AiAgentPlan plan = buildActionPlan(stored.actionId(), params, user, stored.sessionId(), planId);
        attachPlanContext(plan, user, stored.sessionId());
        conversationMemory.recordAction(user.id(), stored.sessionId(), stored.actionId(), params);
        try {
            historyService.appendAssistant(stored.userId(), stored.sessionId(),
                    "已确认药品「" + selected.getName() + "」，等待执行。");
        } catch (Exception e) {
            log.warn("确认药品写入对话历史失败：{}", e.getMessage());
        }
        return plan;
    }

    /**
     * 用户从候选选项里选择了一个动作：直接按 actionId + params 生成计划/查询结果，不再让模型猜。
     */
    public AiAgentPlan choose(String actionId, Map<String, Object> params, String message,
                              String sessionId, CurrentUser user) {
        ActionDefinition action = actionCatalog.find(actionId)
                .orElseThrow(() -> new BusinessException(422, "未知操作"));
        if (!actionCatalog.allowed(action, user)) {
            throw new BusinessException(403, "当前角色没有该操作权限");
        }
        String text = message == null || message.isBlank() ? action.title() : message;
        AiAgentPlan plan;
        if (action.isQuery()) {
            plan = handleQuery(AgentIntent.query(action.id(), params == null ? Map.of() : params,
                    List.of(), 1.0, "choice"), user, sessionId);
        } else {
            plan = buildActionPlan(action.id(), params == null ? Map.of() : params, user, sessionId, null);
            attachPlanContext(plan, user, sessionId);
        }
        saveHistory(plan, text, user, sessionId);
        conversationMemory.recordAction(user.id(), sessionId, action.id(),
                params == null ? Map.of() : params);
        return plan;
    }

    /** 业务实体本地向量索引状态（诊断用，不包含任何患者字段）。 */
    public Map<String, Object> entityIndexStatus() {
        return entityIndexService.status();
    }

    /**
     * 执行已确认的计划。同一 planId 的结果会缓存，网络重试不会重复执行。
     */
    public AiAgentExecuteResponse execute(String planId, String mode, CurrentUser user, String sessionId,
                                          Map<String, Object> overrideParams) {
        AgentPlanStore.ExecutionRecord cached = planStore.getResult(planId);
        if (cached != null) {
            if (user == null || !cached.userId().equals(user.id())) {
                throw new BusinessException(403, "操作结果不属于当前用户");
            }
            return cached.response();
        }
        AgentPlanStore.StoredPlan stored = planStore.getPlan(planId);
        if (stored == null) {
            throw new BusinessException(410, "操作计划已过期，请重新发起");
        }
        if (user == null || !user.id().equals(stored.userId())) {
            throw new BusinessException(403, "操作计划不属于当前用户");
        }
        ActionDefinition action = actionCatalog.find(stored.actionId())
                .orElseThrow(() -> new BusinessException(422, "动作已下线，请重新发起"));
        if (!actionCatalog.allowed(action, user)) {
            throw new BusinessException(403, "当前角色没有该操作权限");
        }
        Map<String, Object> params = mergeParams(action, stored.params(), stored.editableParams(), overrideParams);
        List<String> missing = AgentIntentResolver.missingParams(action, params);
        if (!missing.isEmpty()) {
            throw new BusinessException(422, "请补充：" + missingLabels(action, missing));
        }
        if (!planStore.tryClaim(planId)) {
            throw new BusinessException(409, "该操作正在执行，请稍候重试");
        }
        AiAgentExecuteResponse response;
        try {
            // 二次检查：领取前一刻可能已有其他请求执行完成
            AgentPlanStore.ExecutionRecord done = planStore.getResult(planId);
            if (done != null) {
                return done.response();
            }
            response = actionExecutor.execute(action, params, mode, user);
            response.setAffectedDomains(affectedDomains(action.id()));
            planStore.putResult(planId, new AgentPlanStore.ExecutionRecord(user.id(), response));
            planStore.removePlanQuietly(planId);
        } finally {
            planStore.releaseClaim(planId);
        }
        // 写操作后业务实体索引立即增量刷新（本地，不外发）。
        try {
            entityIndexService.refreshNow();
        } catch (Exception e) {
            log.warn("AI 业务实体索引刷新失败：{}", e.getMessage());
        }
        try {
            String targetSession = stored.sessionId() == null || stored.sessionId().isBlank()
                    ? sessionId : stored.sessionId();
            historyService.appendAssistant(user.id(), targetSession, response.getMessage());
        } catch (Exception e) {
            log.warn("AI 操作结果写入对话历史失败：{}", e.getMessage());
        }
        return response;
    }

    /** 兼容旧调用方（无表单覆盖参数）。 */
    public AiAgentExecuteResponse execute(String planId, String mode, CurrentUser user, String sessionId) {
        return execute(planId, mode, user, sessionId, null);
    }

    // ------------------------------------------------------------------ 查询

    private AiAgentPlan handleQuery(AgentIntent intent, CurrentUser user, String sessionId) {
        ActionDefinition action = actionCatalog.find(intent.actionId())
                .orElseThrow(() -> new BusinessException(422, "未知查询动作"));
        AgentActionExecutor.QueryOutcome outcome = actionExecutor.query(action, intent.params(), user);
        AiAgentResult result = outcome.result();
        if (result == null) {
            return clarifyPlan(AgentIntent.clarify(intent.actionId(), intent.params(), List.of(),
                    "请补充查询条件。", "query-empty"), sessionId);
        }
        if (outcome.pendingActionId() != null && outcome.pendingParams() != null) {
            planStore.putPending(AgentPlanStore.pendingKey(user.id(), sessionId),
                    new AgentPlanStore.PendingAction(outcome.pendingActionId(), outcome.pendingParams(),
                            user.id(), sessionId, result.getMessage()));
        }
        return AiAgentPlan.builder()
                .planId(UUID.randomUUID().toString())
                .actionId(action.id())
                .intent("QUERY")
                .taskType(taskType(action.id()))
                .title(result.getTitle())
                .summary(result.getMessage())
                .steps(List.of())
                .result(result)
                .suggestion(outcome.suggestion())
                .targetRoute(result.getRoute() != null ? result.getRoute() : action.targetRoute())
                .allowedModes(List.of())
                .requiredRole(requiredRole(action))
                .riskLevel(action.riskLevel())
                .sessionId(sessionId)
                .build();
    }

    private AiAgentPlan choicePlan(AgentIntent intent, String sessionId) {
        List<AiAgentChoice> choices = intent.choices().stream()
                .map(option -> AiAgentChoice.builder()
                        .actionId(option.actionId())
                        .title(option.title())
                        .description(option.description())
                        .message(option.message())
                        .params(option.params())
                        .build())
                .toList();
        return AiAgentPlan.builder()
                .planId(UUID.randomUUID().toString())
                .intent("CHOICE")
                .taskType("CHOICE")
                .title("请选择操作")
                .summary("我还不确定你想做什么，请选择一个方向；如果都不是，在「其他」里直接输入。")
                .steps(List.of())
                .choices(choices)
                .allowCustom(true)
                .allowedModes(List.of())
                .sessionId(sessionId)
                .build();
    }

    private AiAgentPlan clarifyPlan(AgentIntent intent, String sessionId) {
        ActionDefinition action = actionCatalog.find(intent.actionId()).orElse(null);
        String question = intent.question() == null || intent.question().isBlank()
                ? "请补充更完整的信息后再试。"
                : intent.question();
        return AiAgentPlan.builder()
                .planId(UUID.randomUUID().toString())
                .actionId(intent.actionId())
                .intent("CLARIFY")
                .taskType(action == null ? "CLARIFY" : taskType(action.id()))
                .title("需要补充信息")
                .summary(question)
                .question(question)
                .steps(List.of())
                .allowedModes(List.of())
                .requiredRole(action == null ? null : requiredRole(action))
                .targetRoute(action == null ? null : action.targetRoute())
                .sessionId(sessionId)
                .build();
    }

    private AiAgentPlan infoPlan(String title, String summary, String sessionId) {
        return AiAgentPlan.builder()
                .planId(UUID.randomUUID().toString())
                .intent("INFO")
                .taskType("INFO")
                .title(title)
                .summary(summary)
                .steps(List.of())
                .allowedModes(List.of())
                .sessionId(sessionId)
                .build();
    }

    /** 用户同意 AI 的下一步建议：生成免确认的页面跳转计划，由前端直接接管导航。 */
    private AiAgentPlan followUpNavigatePlan(AgentPlanStore.PendingFollowUp followUp, String sessionId) {
        String pageTitle = AiPages.byRoute(followUp.route())
                .map(AiPages.Page::title)
                .orElse(followUp.title());
        return AiAgentPlan.builder()
                .planId(UUID.randomUUID().toString())
                .actionId("system.navigate")
                .intent("NAVIGATE")
                .taskType("NAVIGATE")
                .title("正在前往「" + pageTitle + "」")
                .summary("好的，正在为您打开「" + pageTitle + "」页面。")
                .steps(List.of())
                .targetRoute(followUp.route())
                .autoNavigate(true)
                .allowedModes(List.of())
                .riskLevel("LOW")
                .sessionId(sessionId)
                .build();
    }

    // ------------------------------------------------------------------ 写操作计划

    private AiAgentPlan buildActionPlan(String actionId, Map<String, Object> inputParams,
                                        CurrentUser user, String sessionId, String forcedPlanId) {
        ActionDefinition action = actionCatalog.find(actionId)
                .orElseThrow(() -> new BusinessException(422, "暂不支持该操作"));
        if (!actionCatalog.allowed(action, user)) {
            throw new BusinessException(403, "当前角色没有该操作权限");
        }
        Map<String, Object> params = sanitizeParams(action, inputParams);

        return switch (action.id()) {
            case "medicine.stock.in", "medicine.stock.out" -> buildStockPlan(action, params, user, sessionId, forcedPlanId);
            case "medicine.update" -> buildMedicineUpdatePlan(action, params, user, sessionId, forcedPlanId);
            case "medicine.delete" -> buildMedicineDeletePlan(action, params, sessionId, forcedPlanId);
            case "medicine.create", "medicine.create_and_stock_in" ->
                    buildCreatePlan(action, params, sessionId, forcedPlanId);
            case "patient.create", "patient.update" -> buildPatientPlan(action, params, sessionId, forcedPlanId);
            case "prescription.dispense", "prescription.return", "prescription.cancel" ->
                    buildPrescriptionPlan(action, params, sessionId, forcedPlanId);
            case "registration.call_next" -> buildCallNextPlan(action, sessionId, forcedPlanId);
            case "registration.complete", "registration.cancel" ->
                    buildRegistrationPlan(action, params, sessionId, forcedPlanId);
            default -> genericActionPlan(action, params, sessionId, forcedPlanId);
        };
    }

    private AiAgentPlan buildStockPlan(ActionDefinition action, Map<String, Object> params,
                                       CurrentUser user, String sessionId, String forcedPlanId) {
        String name = stringValue(params.get("medicineName"));
        if (name.isBlank()) {
            return missingFieldPlan(action, params, "请填写药品名称", sessionId, forcedPlanId);
        }
        MedicineResolution resolution = resolveMedicine(params);
        if (resolution.medicine() == null && !resolution.candidates().isEmpty()) {
            return candidatePlan(action, params, resolution.candidates(), sessionId, forcedPlanId);
        }
        if (resolution.medicine() == null) {
            if ("medicine.stock.in".equals(action.id())) {
                Map<String, Object> suggestionParams = new LinkedHashMap<>();
                suggestionParams.put("name", name);
                if (params.get("spec") != null) suggestionParams.put("spec", params.get("spec"));
                if (params.get("quantity") != null) suggestionParams.put("quantity", params.get("quantity"));
                if (params.get("unit") != null) suggestionParams.put("unit", params.get("unit"));
                return suggestionPlan("未找到药品",
                        "库存中没有「" + name + "」。需要我帮你新增该药品并完成首次入库吗？",
                        "medicine.create_and_stock_in", "新增并入库", "需要新增该药品",
                        suggestionParams, sessionId, user);
            }
            throw new BusinessException(404, "未找到药品「" + name + "」");
        }
        MedicineView medicine = resolution.medicine();
        boolean stockIn = "medicine.stock.in".equals(action.id());
        Integer quantity = intValue(params.get("quantity"));
        String unit = stringValue(params.get("unit"));
        if (unit.isBlank()) {
            unit = medicine.unit() == null || medicine.unit().isBlank() ? "盒" : medicine.unit();
        }
        List<AiAgentField> fields = new ArrayList<>();
        fields.add(readonlyField("medicineName", "药品", "text", medicine.name()));
        fields.add(hiddenField("medicineId", medicine.id()));
        fields.add(field("quantity", stockIn ? "入库数量" : "出库数量", "integer",
                params.get("quantity") == null ? "" : String.valueOf(params.get("quantity")), true, ""));
        fields.add(field("unit", "单位", "text", unit, false, ""));
        fields.add(field("batchNo", "批号", "text", stringValue(params.get("batchNo")), false, "采购入库可选"));
        fields.add(field("expiryDate", "有效期", "date", stringValue(params.get("expiryDate")), false, "yyyy-MM-dd"));
        fields.add(field("remark", "备注", "text", stringValue(params.get("remark")), false, ""));
        List<String> missing = new ArrayList<>();
        if (quantity == null || quantity <= 0) {
            missing.add("quantity");
        }
        String actionText = stockIn ? "入库" : "出库";
        String summary = "将为「" + medicine.name() + "」办理" + actionText
                + (quantity == null ? "，请在表单填写数量" : " " + quantity + " " + unit)
                + "，当前库存 " + medicine.stock() + " " + unit + "。";
        if (!missing.isEmpty()) {
            summary += " 待补充：" + missingLabels(action, missing) + "。";
        }
        Map<String, Object> stored = new LinkedHashMap<>(params);
        stored.put("medicineId", medicine.id());
        stored.put("medicineName", medicine.name());
        return actionPlan(action, stored, summary, fields, missing,
                medicine.name(), medicine.name(), medicine.spec(), unit, quantity, unit, medicine.stock(),
                sessionId, forcedPlanId);
    }

    private AiAgentPlan buildMedicineUpdatePlan(ActionDefinition action, Map<String, Object> params,
                                                CurrentUser user, String sessionId, String forcedPlanId) {
        String name = stringValue(params.get("medicineName"));
        if (name.isBlank() && longValue(params.get("medicineId")) == null) {
            return missingFieldPlan(action, params, "请选择或填写要修改的药品", sessionId, forcedPlanId);
        }
        MedicineResolution resolution = resolveMedicine(params);
        if (resolution.medicine() == null && !resolution.candidates().isEmpty()) {
            return candidatePlan(action, params, resolution.candidates(), sessionId, forcedPlanId);
        }
        if (resolution.medicine() == null) {
            Map<String, Object> suggestionParams = new LinkedHashMap<>();
            suggestionParams.put("name", name);
            if (params.get("spec") != null) {
                suggestionParams.put("spec", params.get("spec"));
            }
            return suggestionPlan("未找到药品",
                    "没有找到药品「" + name + "」。需要我帮你新增该药品吗？",
                    "medicine.create", "新增该药品", "需要新增该药品", suggestionParams, sessionId, user);
        }
        MedicineView medicine = resolution.medicine();
        List<AiAgentField> fields = new ArrayList<>();
        fields.add(readonlyField("medicineName", "药品", "text", medicine.name()));
        List<MedicineView> sameName = resolution.sameNameOptions();
        if (sameName.size() > 1) {
            List<AiAgentField.Option> options = sameName.stream()
                    .map(item -> AiAgentField.Option.builder()
                            .value(String.valueOf(item.id()))
                            .label(item.name() + (item.spec() == null ? "（无规格）" : " " + item.spec()))
                            .build())
                    .toList();
            fields.add(AiAgentField.builder().name("medicineId").label("目标药品").type("enum")
                    .value(String.valueOf(medicine.id())).required(true).editable(true)
                    .options(options).help("同名药品存在多个规格，请选择要修改的记录").build());
        } else {
            fields.add(hiddenField("medicineId", medicine.id()));
        }
        fields.add(field("spec", "规格", "text", valueOr(params.get("spec"), medicine.spec()), false, "留空表示不修改"));
        fields.add(field("unit", "单位", "text", valueOr(params.get("unit"), medicine.unit()), false, "留空表示不修改"));
        fields.add(field("price", "零售价", "decimal", valueOr(params.get("price"), medicine.price()), false, "留空表示不修改"));
        fields.add(field("safetyStock", "安全库存", "integer", valueOr(params.get("safetyStock"), medicine.safetyStock()), false, ""));
        fields.add(field("pinyinCode", "拼音码", "text", valueOr(params.get("pinyinCode"), medicine.pinyinCode()), false, ""));
        fields.add(field("manufacturer", "生产厂家", "text", valueOr(params.get("manufacturer"), medicine.manufacturer()), false, ""));
        fields.add(enumField("status", "状态", valueOr(params.get("status"), medicine.status()),
                List.of(option("1", "启用"), option("0", "停用"))));

        List<String> changes = changeSummary(medicine, params);
        String summary = changes.isEmpty()
                ? "请核对并修改「" + medicine.name() + "」的信息。"
                : "将修改「" + medicine.name() + "」：" + String.join("；", changes) + "。";
        Map<String, Object> stored = new LinkedHashMap<>(params);
        stored.put("medicineId", medicine.id());
        stored.put("medicineName", medicine.name());
        return actionPlan(action, stored, summary, fields, List.of(),
                medicine.name(), medicine.name(), medicine.spec(), medicine.unit(), null, null,
                medicine.stock(), sessionId, forcedPlanId);
    }

    private AiAgentPlan buildMedicineDeletePlan(ActionDefinition action, Map<String, Object> params,
                                                String sessionId, String forcedPlanId) {
        MedicineResolution resolution = resolveMedicine(params);
        if (resolution.medicine() == null && !resolution.candidates().isEmpty()) {
            return candidatePlan(action, params, resolution.candidates(), sessionId, forcedPlanId);
        }
        if (resolution.medicine() == null) {
            throw new BusinessException(404, "未找到药品「" + stringValue(params.get("medicineName")) + "」");
        }
        MedicineView medicine = resolution.medicine();
        List<AiAgentField> fields = List.of(readonlyField("medicineName", "药品", "text", medicine.name()),
                hiddenField("medicineId", medicine.id()));
        Map<String, Object> stored = new LinkedHashMap<>();
        stored.put("medicineId", medicine.id());
        stored.put("medicineName", medicine.name());
        return actionPlan(action, stored, "将删除药品「" + medicine.name() + "」（有处方引用时会被拒绝）。",
                fields, List.of(), medicine.name(), medicine.name(), medicine.spec(), medicine.unit(),
                null, null, medicine.stock(), sessionId, forcedPlanId);
    }

    private AiAgentPlan buildCreatePlan(ActionDefinition action, Map<String, Object> params,
                                        String sessionId, String forcedPlanId) {
        List<AiAgentField> fields = new ArrayList<>();
        fields.add(field("name", "药品名称", "text", stringValue(params.get("name")), true, ""));
        fields.add(field("spec", "规格", "text", stringValue(params.get("spec")), false, "如 0.6g*24片"));
        fields.add(field("unit", "单位", "text", valueOr(params.get("unit"), "盒"), false, ""));
        if ("medicine.create_and_stock_in".equals(action.id())) {
            fields.add(field("quantity", "入库数量", "integer", stringValue(params.get("quantity")), true, ""));
        }
        fields.add(field("price", "零售价", "decimal", stringValue(params.get("price")), false, ""));
        fields.add(field("safetyStock", "安全库存", "integer", stringValue(params.get("safetyStock")), false, "默认 10"));
        fields.add(field("pinyinCode", "拼音码", "text", stringValue(params.get("pinyinCode")), false, ""));
        fields.add(field("manufacturer", "生产厂家", "text", stringValue(params.get("manufacturer")), false, ""));
        List<String> missing = new ArrayList<>();
        if (stringValue(params.get("name")).isBlank()) {
            missing.add("name");
        }
        if ("medicine.create_and_stock_in".equals(action.id()) && intValue(params.get("quantity")) == null) {
            missing.add("quantity");
        }
        String summary = "将新增药品「" + stringValue(params.get("name")) + "」"
                + (stringValue(params.get("spec")).isBlank() ? "" : "，规格 " + stringValue(params.get("spec")))
                + ("medicine.create_and_stock_in".equals(action.id())
                ? "，并首次入库 " + stringValue(params.get("quantity")) + " " + valueOr(params.get("unit"), "盒") : "")
                + "。";
        if (!missing.isEmpty()) {
            summary += " 待补充：" + missingLabels(action, missing) + "。";
        }
        return actionPlan(action, new LinkedHashMap<>(params), summary, fields, missing,
                stringValue(params.get("name")), stringValue(params.get("name")), stringValue(params.get("spec")),
                valueOr(params.get("unit"), "盒"), intValue(params.get("quantity")),
                valueOr(params.get("unit"), "盒"), null, sessionId, forcedPlanId);
    }

    private AiAgentPlan buildPatientPlan(ActionDefinition action, Map<String, Object> params,
                                         String sessionId, String forcedPlanId) {
        boolean update = "patient.update".equals(action.id());
        PatientView existing = update ? resolvePatient(params) : null;
        List<AiAgentField> fields = new ArrayList<>();
        if (update) {
            String patientName = existing != null ? existing.name() : stringValue(params.get("patientName"));
            if (patientName.isBlank() && stringValue(params.get("idCard")).isBlank()) {
                return missingFieldPlan(action, params, "请填写患者姓名或身份证号", sessionId, forcedPlanId);
            }
            fields.add(readonlyField("patientName", "患者", "text", patientName));
            if (existing != null) {
                fields.add(hiddenField("patientId", existing.id()));
            }
        } else {
            fields.add(field("name", "患者姓名", "text", stringValue(params.get("name")), true, ""));
        }
        fields.add(field("idCard", "身份证号", "text",
                valueOr(params.get("idCard"), existing == null ? null : existing.idCard()),
                !update, update ? "留空表示不修改" : ""));
        fields.add(enumField("gender", "性别",
                valueOr(params.get("gender"), existing == null ? null : existing.gender()),
                List.of(option("1", "男"), option("2", "女"))));
        fields.add(field("birthDate", "出生日期", "date",
                valueOr(params.get("birthDate"), existing == null ? null : existing.birthDate()), false, "yyyy-MM-dd"));
        fields.add(field("phone", "手机号", "text",
                valueOr(params.get("phone"), existing == null ? null : existing.phone()), false, ""));
        fields.add(field("address", "地址", "text",
                valueOr(params.get("address"), existing == null ? null : existing.address()), false, ""));
        fields.add(field("allergyInfo", "过敏史", "text",
                valueOr(params.get("allergyInfo"), existing == null ? null : existing.allergyInfo()), false, ""));
        List<String> missing = new ArrayList<>();
        if (!update) {
            if (stringValue(params.get("name")).isBlank()) missing.add("name");
            if (stringValue(params.get("idCard")).isBlank()) missing.add("idCard");
            if (stringValue(params.get("gender")).isBlank()) missing.add("gender");
        }
        String patientLabel = existing != null ? existing.name()
                : valueOr(params.get("patientName"), params.get("idCard"));
        String summary = update
                ? "将修改患者「" + patientLabel + "」的档案。"
                : "将为患者「" + stringValue(params.get("name")) + "」建档。";
        if (!missing.isEmpty()) {
            summary += " 待补充：" + missingLabels(action, missing) + "。";
        }
        Map<String, Object> stored = new LinkedHashMap<>(params);
        if (existing != null) {
            stored.put("patientId", existing.id());
            if (!stored.containsKey("patientName")) {
                stored.put("patientName", existing.name());
            }
        }
        return actionPlan(action, stored, summary, fields, missing,
                stringValue(params.get("name")), null, null, null, null, null, null,
                sessionId, forcedPlanId);
    }

    /** 患者修改的目标解析：优先 id，其次姓名/身份证精确匹配。 */
    private PatientView resolvePatient(Map<String, Object> params) {
        Long id = longValue(params.get("patientId"));
        if (id != null) {
            return patientOperationPort.findById(id);
        }
        String name = stringValue(params.get("patientName"));
        String idCard = stringValue(params.get("idCard"));
        String keyword = !name.isBlank() ? name : idCard;
        if (keyword.isBlank()) {
            return null;
        }
        List<PatientView> candidates = patientOperationPort.search(keyword, 10);
        return candidates.stream()
                .filter(item -> (!name.isBlank() && name.equals(item.name()))
                        || (!idCard.isBlank() && idCard.equals(item.idCard())))
                .findFirst()
                .orElse(null);
    }

    private AiAgentPlan buildPrescriptionPlan(ActionDefinition action, Map<String, Object> params,
                                              String sessionId, String forcedPlanId) {
        Long id = longValue(params.get("prescriptionId"));
        if (id == null) {
            return missingFieldPlan(action, params, "请填写处方 id", sessionId, forcedPlanId);
        }
        String actionText = switch (action.id()) {
            case "prescription.dispense" -> "发药";
            case "prescription.return" -> "退药";
            default -> "作废";
        };
        List<AiAgentField> fields = List.of(readonlyField("prescriptionId", "处方 id", "integer", String.valueOf(id)));
        return actionPlan(action, params, "将为处方 #" + id + " 办理" + actionText + "。",
                fields, List.of(), "处方 #" + id, "处方 #" + id, null, null, null, null, null,
                sessionId, forcedPlanId);
    }

    private AiAgentPlan buildCallNextPlan(ActionDefinition action, String sessionId, String forcedPlanId) {
        return actionPlan(action, Map.of(), "将呼叫当前候诊队列中的下一位患者。",
                List.of(), List.of(), "候诊队列下一位", null, null, null, null, null, null,
                sessionId, forcedPlanId);
    }

    private AiAgentPlan buildRegistrationPlan(ActionDefinition action, Map<String, Object> params,
                                              String sessionId, String forcedPlanId) {
        Long id = longValue(params.get("registrationId"));
        if (id == null) {
            return missingFieldPlan(action, params, "请填写挂号 id", sessionId, forcedPlanId);
        }
        String actionText = "registration.complete".equals(action.id()) ? "完成接诊" : "退号";
        List<AiAgentField> fields = List.of(readonlyField("registrationId", "挂号 id", "integer", String.valueOf(id)));
        return actionPlan(action, params, "将为挂号 #" + id + " 办理" + actionText + "。",
                fields, List.of(), "挂号 #" + id, null, null, null, null, null, null,
                sessionId, forcedPlanId);
    }

    private AiAgentPlan genericActionPlan(ActionDefinition action, Map<String, Object> params,
                                          String sessionId, String forcedPlanId) {
        List<AiAgentField> fields = new ArrayList<>();
        for (ActionDefinition.ActionParam param : action.params()) {
            fields.add(field(param, params.get(param.name())));
        }
        List<String> missing = new ArrayList<>();
        for (ActionDefinition.ActionParam param : action.params()) {
            if (param.required() && isBlank(params.get(param.name()))) {
                missing.add(param.name());
            }
        }
        return actionPlan(action, new LinkedHashMap<>(params), "将执行「" + action.title() + "」。",
                fields, missing, action.title(), null, null, null, null, null, null,
                sessionId, forcedPlanId);
    }

    // ------------------------------------------------------------------ 计划组装

    private AiAgentPlan actionPlan(ActionDefinition action, Map<String, Object> storedParams,
                                   String summary, List<AiAgentField> fields, List<String> missing,
                                   String targetName, String medicineName, String medicineSpec,
                                   String medicineUnit, Integer quantity, String quantityUnit,
                                   Integer currentStock, String sessionId, String forcedPlanId) {
        String planId = forcedPlanId == null ? UUID.randomUUID().toString() : forcedPlanId;
        List<String> allowedModes = missing.isEmpty() ? List.of("visible", "silent") : List.of("visible");
        AiAgentPlan plan = AiAgentPlan.builder()
                .planId(planId)
                .actionId(action.id())
                .intent("ACTION")
                .taskType(taskType(action.id()))
                .title(action.title())
                .summary(summary)
                .steps(AgentStepFactory.pending(action.id()))
                .fields(fields)
                .targetName(targetName)
                .medicineName(medicineName)
                .medicineSpec(medicineSpec)
                .medicineUnit(medicineUnit)
                .quantity(quantity)
                .quantityUnit(quantityUnit)
                .currentStock(currentStock)
                .targetRoute(action.targetRoute())
                .createNewMedicine("medicine.create".equals(action.id())
                        || "medicine.create_and_stock_in".equals(action.id()))
                .allowedModes(allowedModes)
                .requiredRole(requiredRole(action))
                .riskLevel(action.riskLevel())
                .sessionId(sessionId)
                .build();
        Set<String> editable = new LinkedHashSet<>();
        for (AiAgentField f : fields) {
            if (f.isEditable() && !"hidden".equals(f.getType())) {
                editable.add(f.getName());
            }
        }
        planStore.putPlan(new AgentPlanStore.StoredPlan(planId, action.id(), plan.getTaskType(),
                null, sessionId, storedParams, missing, summary, List.of(), editable));
        return plan;
    }

    private AiAgentPlan candidatePlan(ActionDefinition action, Map<String, Object> params,
                                      List<MedicineView> candidates, String sessionId, String forcedPlanId) {
        String planId = forcedPlanId == null ? UUID.randomUUID().toString() : forcedPlanId;
        List<MedicineCandidate> dtos = candidates.stream()
                .map(candidate -> new MedicineCandidate(candidate.id(), candidate.name(),
                        candidate.spec(), candidate.unit(), candidate.stock()))
                .toList();
        AiAgentPlan plan = AiAgentPlan.builder()
                .planId(planId)
                .actionId(action.id())
                .intent("CONFIRM")
                .taskType("CONFIRM_MEDICINE")
                .title("确认药品")
                .summary("没有找到精确的「" + stringValue(params.get("medicineName"))
                        + "」，您是指下列药品吗？")
                .steps(List.of())
                .candidates(dtos)
                .allowedModes(List.of())
                .requiredRole(requiredRole(action))
                .targetRoute(action.targetRoute())
                .riskLevel(action.riskLevel())
                .sessionId(sessionId)
                .build();
        planStore.putPlan(new AgentPlanStore.StoredPlan(planId, action.id(), "CONFIRM_MEDICINE",
                null, sessionId, new LinkedHashMap<>(params), List.of(), plan.getSummary(), dtos, Set.of()));
        return plan;
    }

    private AiAgentPlan suggestionPlan(String title, String summary, String actionId, String label,
                                       String message, Map<String, Object> params, String sessionId,
                                       CurrentUser user) {
        AiAgentPlan plan = AiAgentPlan.builder()
                .planId(UUID.randomUUID().toString())
                .actionId(actionId)
                .intent("SUGGEST")
                .taskType("SUGGEST_ACTION")
                .title(title)
                .summary(summary)
                .steps(List.of())
                .suggestion(AiAgentSuggestion.builder()
                        .actionId(actionId)
                        .label(label)
                        .message(message)
                        .params(params)
                        .build())
                .allowedModes(List.of())
                .targetRoute("/pharmacy")
                .sessionId(sessionId)
                .build();
        planStore.putPending(AgentPlanStore.pendingKey(user.id(), sessionId),
                new AgentPlanStore.PendingAction(actionId, params, user.id(), sessionId, summary));
        return plan;
    }

    private AiAgentPlan missingFieldPlan(ActionDefinition action, Map<String, Object> params,
                                         String question, String sessionId, String forcedPlanId) {
        String planId = forcedPlanId == null ? UUID.randomUUID().toString() : forcedPlanId;
        List<AiAgentField> fields = new ArrayList<>();
        for (ActionDefinition.ActionParam param : action.params()) {
            fields.add(field(param, params.get(param.name())));
        }
        AiAgentPlan plan = AiAgentPlan.builder()
                .planId(planId)
                .actionId(action.id())
                .intent("ACTION")
                .taskType(taskType(action.id()))
                .title(action.title())
                .summary(question)
                .question(question)
                .steps(AgentStepFactory.pending(action.id()))
                .fields(fields)
                .allowedModes(List.of("visible"))
                .requiredRole(requiredRole(action))
                .riskLevel(action.riskLevel())
                .targetRoute(action.targetRoute())
                .sessionId(sessionId)
                .build();
        Set<String> editable = new LinkedHashSet<>();
        for (ActionDefinition.ActionParam param : action.params()) {
            editable.add(param.name());
        }
        planStore.putPlan(new AgentPlanStore.StoredPlan(planId, action.id(), plan.getTaskType(),
                null, sessionId, new LinkedHashMap<>(params), List.of(), question, List.of(), editable));
        return plan;
    }

    private void attachPlanContext(AiAgentPlan plan, CurrentUser user, String sessionId) {
        if (plan == null || plan.getPlanId() == null) {
            return;
        }
        AgentPlanStore.StoredPlan stored = planStore.getPlan(plan.getPlanId());
        if (stored == null) {
            return;
        }
        planStore.removePlanQuietly(plan.getPlanId());
        planStore.putPlan(new AgentPlanStore.StoredPlan(stored.planId(), stored.actionId(), stored.taskType(),
                user.id(), sessionId, stored.params(), stored.missing(), stored.summary(), stored.candidates(),
                stored.editableParams()));
    }

    // ------------------------------------------------------------------ 药品解析

    private MedicineResolution resolveMedicine(Map<String, Object> params) {
        Long id = longValue(params.get("medicineId"));
        List<MedicineView> active = medicineOperationPort.listActive();
        if (id != null) {
            MedicineView byId = medicineNameMatcher.byId(id, active).orElse(null);
            if (byId != null) {
                return new MedicineResolution(byId, List.of(), sameName(active, byId.name()));
            }
        }
        String name = stringValue(params.get("medicineName"));
        if (name.isBlank()) {
            name = stringValue(params.get("name"));
        }
        if (name.isBlank()) {
            return new MedicineResolution(null, List.of(), List.of());
        }
        Optional<MedicineView> exact = medicineNameMatcher.exact(name, active);
        if (exact.isPresent()) {
            return new MedicineResolution(exact.get(), List.of(), sameName(active, exact.get().name()));
        }
        List<MedicineView> candidates = medicineNameMatcher.candidates(name, active);
        if (!candidates.isEmpty()) {
            return new MedicineResolution(null, candidates, List.of());
        }
        return new MedicineResolution(null, List.of(), List.of());
    }

    private static List<MedicineView> sameName(List<MedicineView> active, String name) {
        String normalized = AgentTextUtils.normalize(name);
        return active.stream()
                .filter(item -> AgentTextUtils.normalize(item.name()).equals(normalized))
                .toList();
    }

    private record MedicineResolution(MedicineView medicine, List<MedicineView> candidates,
                                      List<MedicineView> sameNameOptions) {
    }

    // ------------------------------------------------------------------ 字段辅助

    private static AiAgentField field(ActionDefinition.ActionParam param, Object value) {
        return AiAgentField.builder()
                .name(param.name())
                .label(param.label())
                .type(param.type())
                .value(value == null ? "" : String.valueOf(value))
                .required(param.required())
                .editable(true)
                .options(param.options().stream()
                        .map(option -> option(option.value(), option.label()))
                        .toList())
                .help(param.description())
                .build();
    }

    private static AiAgentField field(String name, String label, String type, String value,
                                      boolean required, String help) {
        return AiAgentField.builder()
                .name(name).label(label).type(type).value(value == null ? "" : value)
                .required(required).editable(true).help(help)
                .build();
    }

    private static AiAgentField readonlyField(String name, String label, String type, String value) {
        return AiAgentField.builder()
                .name(name).label(label).type(type).value(value == null ? "" : value)
                .required(true).editable(false).build();
    }

    private static AiAgentField hiddenField(String name, Object value) {
        return AiAgentField.builder()
                .name(name).label(name).type("hidden")
                .value(value == null ? "" : String.valueOf(value))
                .editable(false).build();
    }

    private static AiAgentField enumField(String name, String label, String value,
                                          List<AiAgentField.Option> options) {
        return AiAgentField.builder()
                .name(name).label(label).type("enum").value(value == null ? "" : value)
                .options(options).editable(true).build();
    }

    private static AiAgentField.Option option(String value, String label) {
        return AiAgentField.Option.builder().value(value).label(label).build();
    }

    private static String valueOr(Object value, Object fallback) {
        if (value == null) {
            return fallback == null ? "" : String.valueOf(fallback);
        }
        String text = String.valueOf(value);
        return text.isBlank() ? (fallback == null ? "" : String.valueOf(fallback)) : text;
    }

    private static List<String> changeSummary(MedicineView medicine, Map<String, Object> params) {
        List<String> changes = new ArrayList<>();
        addChange(changes, "规格", medicine.spec(), params.get("spec"));
        addChange(changes, "单位", medicine.unit(), params.get("unit"));
        addChange(changes, "零售价", medicine.price(), params.get("price"));
        addChange(changes, "安全库存", medicine.safetyStock(), params.get("safetyStock"));
        addChange(changes, "拼音码", medicine.pinyinCode(), params.get("pinyinCode"));
        addChange(changes, "厂家", medicine.manufacturer(), params.get("manufacturer"));
        addChange(changes, "状态", medicine.status(), params.get("status"));
        return changes;
    }

    private static void addChange(List<String> changes, String label, Object before, Object after) {
        if (after == null) {
            return;
        }
        String left = before == null ? "无" : String.valueOf(before);
        if (!left.equals(String.valueOf(after))) {
            changes.add(label + " " + left + " → " + after);
        }
    }

    // ------------------------------------------------------------------ 参数/工具

    private static Map<String, Object> sanitizeParams(ActionDefinition action, Map<String, Object> input) {
        Map<String, Object> result = new LinkedHashMap<>();
        if (input == null) {
            return result;
        }
        for (ActionDefinition.ActionParam param : action.params()) {
            if (input.containsKey(param.name())) {
                Object value = input.get(param.name());
                if (value instanceof String stringValue && stringValue.isBlank()) {
                    continue;
                }
                if (value != null) {
                    result.put(param.name(), value);
                }
            }
        }
        return result;
    }

    private static Map<String, Object> mergeParams(ActionDefinition action, Map<String, Object> stored,
                                                   Set<String> editableParams, Map<String, Object> override) {
        Map<String, Object> merged = new LinkedHashMap<>();
        if (stored != null) {
            merged.putAll(sanitizeParams(action, stored));
        }
        if (override != null && editableParams != null) {
            Map<String, Object> editableOverride = new LinkedHashMap<>();
            for (Map.Entry<String, Object> entry : sanitizeParams(action, override).entrySet()) {
                if (editableParams.contains(entry.getKey())) {
                    editableOverride.put(entry.getKey(), entry.getValue());
                }
            }
            merged.putAll(editableOverride);
        }
        return merged;
    }

    private static String missingLabels(ActionDefinition action, List<String> missing) {
        List<String> labels = new ArrayList<>();
        for (String name : missing) {
            ActionDefinition.ActionParam param = action.param(name);
            labels.add(param == null ? name : param.label());
        }
        return String.join("、", labels);
    }

    private static String taskType(String actionId) {
        return switch (actionId) {
            case "medicine.stock.in" -> "STOCK_IN";
            case "medicine.stock.out" -> "STOCK_OUT";
            case "medicine.create_and_stock_in" -> "NEW_STOCK_IN";
            case "registration.call_next" -> "CALL_NEXT";
            case "prescription.dispense" -> "DISPENSE";
            default -> actionId.toUpperCase(Locale.ROOT).replace('.', '_');
        };
    }

    private static String requiredRole(ActionDefinition action) {
        return action.requiredRoles().stream()
                .map(ActionCatalog::roleLabel)
                .reduce((left, right) -> left + "/" + right)
                .orElseGet(() -> "更高权限角色");
    }

    private static String stringValue(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    private static Long longValue(Object value) {
        if (value == null) return null;
        if (value instanceof Number number) return number.longValue();
        String text = String.valueOf(value).trim();
        if (text.isEmpty()) return null;
        try {
            return Long.parseLong(text);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Integer intValue(Object value) {
        Long result = longValue(value);
        return result == null ? null : result.intValue();
    }

    private static boolean isBlank(Object value) {
        return value == null || (value instanceof String text && text.isBlank());
    }

    private static boolean isAffirmative(String message) {
        return AFFIRMATIVE.matcher(message.trim()).matches();
    }

    private static boolean isNegative(String message) {
        return NEGATIVE.matcher(message.trim()).matches();
    }

    /** 写操作影响的前端业务域，用于执行后实时刷新对应列表。 */
    private static List<String> affectedDomains(String actionId) {
        if (actionId == null) {
            return List.of();
        }
        if (actionId.startsWith("medicine.")) {
            return actionId.startsWith("medicine.stock") || actionId.startsWith("medicine.create")
                    || actionId.startsWith("medicine.update") || actionId.startsWith("medicine.delete")
                    ? List.of("pharmacy", "dashboard")
                    : List.of("pharmacy");
        }
        if (actionId.startsWith("patient.")) {
            return List.of("patients");
        }
        if (actionId.startsWith("prescription.")) {
            return List.of("prescriptions", "pharmacy", "dashboard");
        }
        if (actionId.startsWith("registration.")) {
            return List.of("registration", "workstation", "dashboard");
        }
        return List.of();
    }

    private void saveHistory(AiAgentPlan plan, String message, CurrentUser user, String sessionId) {
        try {
            String key = historyService.saveExchange(user.id(), sessionId, message, planText(plan), List.of());
            plan.setSessionId(key);
            if (plan.getPlanId() != null) {
                AgentPlanStore.StoredPlan stored = planStore.getPlan(plan.getPlanId());
                if (stored != null) {
                    planStore.removePlanQuietly(plan.getPlanId());
                    planStore.putPlan(new AgentPlanStore.StoredPlan(stored.planId(), stored.actionId(),
                            stored.taskType(), user.id(), key, stored.params(), stored.missing(),
                            stored.summary(), stored.candidates(), stored.editableParams()));
                }
            }
        } catch (Exception e) {
            log.warn("AI 操作计划写入对话历史失败：{}", e.getMessage());
        }
    }

    private String planText(AiAgentPlan plan) {
        StringBuilder text = new StringBuilder();
        if (plan.getSummary() != null) {
            text.append(plan.getSummary());
        }
        if (plan.getSteps() != null) {
            for (int i = 0; i < plan.getSteps().size(); i++) {
                text.append('\n').append(i + 1).append(". ").append(plan.getSteps().get(i).getTitle());
            }
        }
        if (plan.getResult() != null && plan.getResult().getRows() != null
                && !plan.getResult().getRows().isEmpty()) {
            text.append("\n查询到 ").append(plan.getResult().getRows().size()).append(" 条记录。");
        }
        if (plan.getCandidates() != null && !plan.getCandidates().isEmpty()) {
            text.append("\n请确认是：");
            text.append(plan.getCandidates().stream().map(MedicineCandidate::getName)
                    .reduce((left, right) -> left + " / " + right).orElse(""));
        }
        if (plan.getSuggestion() != null) {
            text.append("\n下一步：").append(plan.getSuggestion().getLabel());
        }
        return text.toString();
    }
}
