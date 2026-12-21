package com.medicare.ai.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.medicare.exception.BusinessException;
import com.medicare.pharmacy.spi.MedicineOperationPort;
import com.medicare.pharmacy.spi.MedicineView;
import com.medicare.platform.security.CurrentUser;
import com.medicare.service.AiJsonService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 意图识别：把用户一句话转换成受控动作。
 *
 * <p>三级策略，优先用便宜且确定的路径：
 * <ol>
 *   <li><b>确定性快速路径</b>：药品规格查询/修改、库存预警/流水、出入库、叫号、常见处方动作、
 *       今日统计、角色能力清单。命中即返回，不调用模型；</li>
 *   <li><b>操作型检索</b>：用词法检索从「当前角色可用动作」里取 Top-K，低分直接判定为
 *       知识问答（交给 RAG），避免每句聊天都多一次模型调用；</li>
 *   <li><b>结构化模型规划</b>：只把 Top-K 动作的 JSON Schema 交给模型，输出
 *       {@code {intent,actionId,params,confidence}}，服务端再校验动作/角色/参数。</li>
 * </ol>
 *
 * <p>越权写操作在这里直接 403（例如医生要求入库），并在提示里说明所需角色；
 * 模型永远拿不到当前角色不可用的动作。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AgentIntentResolver {

    private static final int TOP_K = 6;
    private static final double MIN_ACTION_SCORE = 2.0;
    private static final Set<String> COMMAND_PREFIXES = Set.of(
            "帮我", "请", "给我", "把", "将", "麻烦", "帮忙", "我要", "我需要", "现在", "马上", "立刻");
    private static final List<String> KNOWLEDGE_WORDS = List.of(
            "怎么", "如何", "流程", "步骤", "为什么", "是什么", "介绍", "说明", "哪些页面", "在哪里",
            "能不能", "可不可以", "是否支持", "怎么操作", "如何操作", "有什么作用", "注意事项");

    private static final Pattern CAPABILITY = Pattern.compile(
            "你能做什么|你可以做什么|能帮我做什么|系统能做什么|有什么功能|有哪些功能|有哪些操作|我的权限|当前角色能做什么|角色能做什么|怎么用|使用说明");
    private static final Pattern GENDER = Pattern.compile("性别\\s*[:：]?\\s*(男|女)|([男女])(?:性|患者|病人|，|,|。|\\s|$)");
    private static final Pattern ID_CARD = Pattern.compile("(\\d{17}[\\dXx])");
    private static final Pattern PATIENT_NAME = Pattern.compile("患者[：:\\s]*([\\u4e00-\\u9fa5]{2,4})");
    private static final Pattern PHONE = Pattern.compile("(1[3-9]\\d{9})");
    private static final Pattern PRESCRIPTION_ID = Pattern.compile("(?:处方|prescription)\\s*#?(\\d{1,10})");
    private static final Pattern REGISTRATION_ID = Pattern.compile("(?:挂号|登记|记录)\\s*#?(\\d{1,10})");
    private static final Pattern WRITE_COMMAND = Pattern.compile(
            "新增|添加|创建|新建|新开|修改|更改|更新|删除|建档|入库|出库|发药|退药|作废|叫号|"
                    + "开(?:一个|个|张|两|三)?处方|开药|挂号");
    private static final Pattern CALL_NEXT = Pattern.compile("(叫|呼叫|请叫).*(下一位|下个|候诊|号)|叫号");
    private static final Pattern LOW_STOCK = Pattern.compile("库存预警|低库存|库存不足|库存不够|库存偏低|缺货|补货提醒|安全库存预警");
    private static final Pattern INVENTORY_LOGS = Pattern.compile("库存流水|出入库记录|入库记录|出库记录|药品流水");
    private static final Pattern DASHBOARD = Pattern.compile(
            "^(今天|今日|当前|现在).*(挂号|候诊|待发药|低库存|库存|门诊).*(多少|几|数量|统计|情况)|^(今天|今日).*(统计|概览)");
    private static final Pattern DISPENSE = Pattern.compile(
            "处方\\s*#?(\\d+).*(发药|取药)|(?:发药|取药).*处方\\s*#?(\\d+)");
    private static final Pattern RETURN_MEDICINE = Pattern.compile(
            "处方\\s*#?(\\d+).*退药|退药.*处方\\s*#?(\\d+)");
    private static final Pattern CANCEL_PRESCRIPTION = Pattern.compile(
            "(?:作废|取消).*处方\\s*#?(\\d+)|处方\\s*#?(\\d+).*(?:作废|取消)");
    private static final Pattern PRESCRIPTION_QUERY = Pattern.compile("处方\\s*#?(\\d+)");
    private static final Pattern PATIENT_QUERY = Pattern.compile(
            "(?:查一下|查询|查|找|看看|看一下)?\\s*(?:患者|病人)\\s*[：:]?\\s*([\\u4e00-\\u9fa5A-Za-z0-9·]{2,20}?)(?:的(?:信息|资料|档案|手机号|电话|详情))?$");
    private static final Pattern PERSON_INFO = Pattern.compile(
            "([\\u4e00-\\u9fa5]{2,4})的(?:信息|资料|档案|手机号|电话|详情)");
    private static final Pattern PERSON_REGISTRATION = Pattern.compile(
            "([\\u4e00-\\u9fa5]{2,4})的(?:挂号记录|挂号|预约记录|就诊记录)");
    private static final Pattern PERSON_PRESCRIPTION = Pattern.compile(
            "([\\u4e00-\\u9fa5]{2,4})的(?:处方|取药记录)");
    private static final Pattern PERSON_RECORD = Pattern.compile(
            "([\\u4e00-\\u9fa5]{2,4})的(?:病历|病历记录|诊断记录)");
    private static final Pattern SCHEDULE_QUERY = Pattern.compile(
            "(?:今天|今日)?\\s*([\\u4e00-\\u9fa5]{2,6})(?:还有|有)号(?:吗|么)?");
    private static final Pattern NAVIGATE_START = Pattern.compile(
            "^(?:请|麻烦)?(?:帮我|请)?(?:直接)?(?:打开|进入|跳转到|跳转|转到|前往|去|带我去|切换到|切到|回到|返回)(?:一下)?");
    private static final Pattern LIST_WORDS = Pattern.compile(
            "有哪些|哪些|所有|全部|清单|列表|列出|名单|多少|几种|几个|几张|几位|多少条|情况");
    /** 列表类问句里若同时出现这些动词，说明是写操作而非查询，交给后续写路径处理。 */
    private static final Pattern LIST_EXCLUDE = Pattern.compile(
            "新增|添加|创建|新建|新开|修改|更改|更新|删除|建档|入库|出库|发药|退药|作废|叫号|开(?:一个|个|张|两|三)?处方|开药");

    private final ActionCatalog actionCatalog;
    private final ActionRetriever actionRetriever;
    private final AiJsonService aiJsonService;
    private final ObjectMapper objectMapper;
    private final MedicineOperationPort medicineOperationPort;

    public AgentIntent resolve(String message, CurrentUser user) {
        return resolve(message, user, List.of());
    }

    /** @param recentUserMessages 最近几轮用户原话，用于指代消解；为空时等价于单轮。 */
    public AgentIntent resolve(String message, CurrentUser user, List<String> recentUserMessages) {
        if (message == null || message.isBlank() || user == null) {
            return AgentIntent.chat("empty");
        }
        String text = message.trim();
        List<ActionDefinition> allowed = actionCatalog.allowedFor(user);
        if (allowed.isEmpty()) {
            return AgentIntent.chat("no-action-for-role");
        }

        String compact = ActionRetriever.normalize(text);
        if (CAPABILITY.matcher(compact).find()) {
            return AgentIntent.query("system.capabilities", Map.of(), List.of(), 1.0, "rule");
        }

        boolean knowledge = isKnowledgeQuestion(text) && !hasCommandPrefix(text);
        if (knowledge) {
            return AgentIntent.chat("knowledge-question");
        }
        AgentIntent navigate = fastNavigate(compact, user);
        if (navigate != null) {
            return navigate;
        }

        if (LOW_STOCK.matcher(compact).find()) {
            return requireAllowed("medicine.low_stock", Map.of("limit", 10), user, "库存预警查询");
        }
        if (INVENTORY_LOGS.matcher(compact).find()) {
            Map<String, Object> params = new LinkedHashMap<>();
            params.put("limit", 10);
            try {
                AgentTextUtils.findKnownMedicine(text, medicineOperationPort.listActive())
                        .map(MedicineView::name)
                        .ifPresent(name -> params.put("medicineName", name));
            } catch (Exception ignored) {
                // 药品清单不可用时仍可查询全部流水。
            }
            return requireAllowed("medicine.inventory_logs", params, user, "库存流水查询");
        }
        AgentIntent fast = fastPatientQuery(text, user);
        if (fast != null) {
            return fast;
        }
        fast = fastRegistrationQuery(text, user);
        if (fast != null) {
            return fast;
        }
        fast = fastClinicalQuery(text, user);
        if (fast != null) {
            return fast;
        }
        fast = fastStock(text, user, allowed);
        if (fast != null) {
            return fast;
        }
        fast = fastMedicine(text, user, allowed);
        if (fast != null) {
            return fast;
        }
        if (CALL_NEXT.matcher(compact).find()) {
            return requireAllowed("registration.call_next", Map.of(), user, "叫号");
        }
        fast = fastPrescription(text, user);
        if (fast != null) {
            return fast;
        }
        fast = fastListQuery(text, user);
        if (fast != null) {
            return fast;
        }
        if (DASHBOARD.matcher(compact).find()) {
            return requireAllowed("dashboard.stats", Map.of(), user, "统计查询");
        }
        AgentIntent alias = fastAliasQuery(compact, allowed, user);
        if (alias != null) {
            return alias;
        }

        List<ActionRetriever.ScoredAction> candidates =
                actionRetriever.retrieve(text, allowed, TOP_K);
        double bestScore = candidates.isEmpty() ? 0 : candidates.get(0).score();
        boolean writeVerb = actionRetriever.hasWriteVerb(text);

        if (writeVerb) {
            assertWritePermission(text, allowed, user);
        }
        if (bestScore >= 1.2) {
            AgentIntent choices = maybeChoices(text, candidates);
            if (choices != null) {
                return choices;
            }
        }
        if (bestScore < MIN_ACTION_SCORE) {
            return AgentIntent.chat("low-relevance");
        }

        AgentIntent llm = askModel(text, user, candidates, recentUserMessages);
        if (llm != null) {
            return llm;
        }
        return AgentIntent.chat("llm-chat");
    }

    // ------------------------------------------------------------------ 快速路径

    private AgentIntent fastMedicine(String text, CurrentUser user, List<ActionDefinition> allowed) {
        String compact = ActionRetriever.normalize(text);
        boolean updateVerb = AgentTextUtils.containsUpdateVerb(text);
        boolean stockVerb = AgentTextUtils.containsStockVerb(text);
        if (stockVerb && !updateVerb) {
            return null;
        }

        List<MedicineView> medicines;
        try {
            medicines = medicineOperationPort.listActive();
        } catch (Exception e) {
            log.debug("读取药品清单失败，跳过药品快速路径：{}", e.getMessage());
            medicines = List.of();
        }
        Optional<MedicineView> known = AgentTextUtils.findKnownMedicine(text, medicines);
        Optional<String> spec = AgentTextUtils.extractSpec(text);
        String medicineName = known.map(MedicineView::name)
                .or(() -> AgentTextUtils.extractMedicineName(text)).orElse("");

        if (updateVerb) {
            Map<String, Object> params = new LinkedHashMap<>();
            if (!medicineName.isBlank()) {
                params.put("medicineName", medicineName);
            }
            spec.ifPresent(value -> params.put("spec", value));
            AgentTextUtils.extractPrice(text).ifPresent(value -> params.put("price", value));
            AgentTextUtils.extractUnit(text).ifPresent(value -> params.put("unit", value));
            AgentTextUtils.extractSafetyStock(text).ifPresent(value -> params.put("safetyStock", value));
            AgentTextUtils.extractManufacturer(text).ifPresent(value -> params.put("manufacturer", value));
            AgentTextUtils.extractPinyinCode(text).ifPresent(value -> params.put("pinyinCode", value));
            boolean hasField = params.size() > (medicineName.isBlank() ? 0 : 1);
            if (hasField && (!medicineName.isBlank() || compact.contains("药品"))) {
                return requireAllowed("medicine.update", params, user, "修改药品");
            }
        }

        if (!updateVerb && !stockVerb && !INVENTORY_LOGS.matcher(compact).find()
                && known.isPresent() && !WRITE_COMMAND.matcher(text).find()) {
            boolean onlyName = compact.length() <= ActionRetriever.normalize(known.get().name()).length() + 2;
            boolean asksData = spec.isPresent() || AgentTextUtils.hasQueryHint(text);
            if (!asksData || onlyName) {
                return medicineChoices(known.get(), text, user);
            }
        }

        if (!updateVerb && !stockVerb && !INVENTORY_LOGS.matcher(compact).find()) {
            boolean onlyName = known.isPresent() && compact.length() <= ActionRetriever.normalize(known.get().name()).length() + 2;
            if (!medicineName.isBlank() && (spec.isPresent() || AgentTextUtils.hasQueryHint(text) || onlyName)) {
                Map<String, Object> params = new LinkedHashMap<>();
                params.put("medicineName", medicineName);
                spec.ifPresent(value -> params.put("spec", value));
                return requireAllowed("medicine.query", params, user, "查询药品");
            }
        }
        return null;
    }

    /** 只看到药品名、没有明确动词时，给「查询 / 修改 / 入库」几个方向 + 前端「其他」。 */
    private AgentIntent medicineChoices(MedicineView medicine, String text, CurrentUser user) {
        List<AgentIntent.ChoiceOption> choices = new ArrayList<>();
        String name = medicine.name();
        addChoice(choices, "medicine.query", "查询药品", "查询「" + name + "」的规格、库存和入库时间",
                "查询" + name + "的规格和库存", Map.of("medicineName", name), user);
        addChoice(choices, "medicine.update", "修改药品信息", "修改「" + name + "」的规格/价格/厂家",
                "修改" + name + "的规格", Map.of("medicineName", name), user);
        addChoice(choices, "medicine.stock.in", "药品入库", "为「" + name + "」办理入库",
                "给" + name + "入库", Map.of("medicineName", name), user);
        addChoice(choices, "medicine.stock.out", "药品出库", "为「" + name + "」办理出库",
                "给" + name + "出库", Map.of("medicineName", name), user);
        if (choices.size() >= 2) {
            return AgentIntent.choice(choices, "medicine-entity-without-verb");
        }
        if (choices.size() == 1) {
            AgentIntent.ChoiceOption only = choices.get(0);
            return AgentIntent.query(only.actionId(), only.params(), List.of(), 0.8, "medicine-single-choice");
        }
        return AgentIntent.chat("medicine-entity-no-choice");
    }

    private void addChoice(List<AgentIntent.ChoiceOption> choices, String actionId, String title,
                           String description, String message, Map<String, Object> params, CurrentUser user) {
        actionCatalog.find(actionId)
                .filter(action -> actionCatalog.allowed(action, user))
                .ifPresent(action -> choices.add(new AgentIntent.ChoiceOption(action.id(), title,
                        description, message, params)));
    }

    /** 患者查询快路径：查一下患者孙悦的信息 / 孙悦的档案。 */
    private AgentIntent fastPatientQuery(String text, CurrentUser user) {
        String compact = ActionRetriever.normalize(text);
        if (!compact.contains("患者") && !compact.contains("病人")
                && !(compact.contains("信息") || compact.contains("档案") || compact.contains("手机号"))) {
            return null;
        }
        Matcher matcher = PATIENT_QUERY.matcher(text);
        String name = matcher.find() ? cleanupName(matcher.group(1)) : "";
        if (name.isBlank()) {
            matcher = PERSON_INFO.matcher(text);
            name = matcher.find() ? matcher.group(1) : "";
        }
        if (name.isBlank() || name.contains("管理") || name.contains("列表")) {
            return null;
        }
        return requireAllowed("patient.query", Map.of("keyword", name), user, "患者查询");
    }

    /** 挂号查询快路径：今天挂号记录 / 孙悦的挂号记录。 */
    private AgentIntent fastRegistrationQuery(String text, CurrentUser user) {
        String compact = ActionRetriever.normalize(text);
        if (compact.contains("挂号记录") || compact.contains("挂号列表")
                || compact.contains("候诊列表") || compact.contains("挂号情况")) {
            Map<String, Object> params = new LinkedHashMap<>();
            params.put("date", "今天");
            Matcher person = PERSON_REGISTRATION.matcher(text);
            String personName = person.find() ? personName(person.group(1)) : "";
            if (!personName.isBlank()) {
                params.put("patientName", personName);
            }
            if (compact.contains("候诊")) {
                params.put("status", "0");
            }
            return requireAllowed("registration.query", params, user, "挂号查询");
        }
        Matcher person = PERSON_REGISTRATION.matcher(text);
        String registrationPerson = person.find() ? personName(person.group(1)) : "";
        if (!registrationPerson.isBlank()) {
            return requireAllowed("registration.query", Map.of("patientName", registrationPerson),
                    user, "挂号查询");
        }
        return null;
    }

    /** 处方/病历/排班查询快路径。 */
    private AgentIntent fastClinicalQuery(String text, CurrentUser user) {
        Matcher person = PERSON_PRESCRIPTION.matcher(text);
        String prescriptionPerson = person.find() ? personName(person.group(1)) : "";
        if (!prescriptionPerson.isBlank()) {
            return requireAllowed("prescription.query", Map.of("patientName", prescriptionPerson),
                    user, "处方查询");
        }
        person = PERSON_RECORD.matcher(text);
        String recordPerson = person.find() ? personName(person.group(1)) : "";
        if (!recordPerson.isBlank()) {
            return requireAllowed("medical_record.query", Map.of("keyword", recordPerson),
                    user, "病历查询");
        }
        if (text.contains("排班") || text.contains("号源") || text.contains("还有号")) {
            Map<String, Object> params = new LinkedHashMap<>();
            if (text.contains("今天") || text.contains("今日")) {
                params.put("date", "今天");
            }
            Matcher schedule = SCHEDULE_QUERY.matcher(text);
            if (schedule.find()) {
                params.put("departmentName", schedule.group(1));
            }
            return requireAllowed("schedule.query", params, user, "排班查询");
        }
        return null;
    }

    /** 无必填参数的查询动作：完整别名命中直接执行，避免为「有哪些科室」调模型。 */
    private AgentIntent fastAliasQuery(String compact, List<ActionDefinition> allowed, CurrentUser user) {
        for (ActionDefinition action : allowed) {
            if (!action.isQuery()) {
                continue;
            }
            boolean requiresParam = action.params().stream().anyMatch(ActionDefinition.ActionParam::required);
            if (requiresParam) {
                continue;
            }
            for (String alias : action.aliases()) {
                String normalizedAlias = ActionRetriever.normalize(alias);
                if (normalizedAlias.length() >= 3 && compact.contains(normalizedAlias)) {
                    return requireAllowed(action.id(), Map.of(), user, action.title());
                }
            }
        }
        return null;
    }

    /** 候选动作分差很小/模型置信度低时，给用户 2-3 个方向 + 前端「其他」。 */
    private AgentIntent maybeChoices(String text, List<ActionRetriever.ScoredAction> candidates) {
        if (candidates == null || candidates.size() < 2) {
            return null;
        }
        // 有明确动词/查询意图时，让检索或模型给出唯一动作；候选只用于「只报了个实体」的模糊输入。
        if (WRITE_COMMAND.matcher(text).find() || AgentTextUtils.hasQueryHint(text)) {
            return null;
        }
        double first = candidates.get(0).score();
        double second = candidates.get(1).score();
        if (first >= 6 || first - second >= 2.0) {
            return null;
        }
        List<AgentIntent.ChoiceOption> choices = new ArrayList<>();
        Set<String> seen = new java.util.LinkedHashSet<>();
        for (ActionRetriever.ScoredAction candidate : candidates) {
            if (choices.size() >= 3) {
                break;
            }
            ActionDefinition action = candidate.action();
            if (!seen.add(action.id())) {
                continue;
            }
            choices.add(new AgentIntent.ChoiceOption(action.id(), action.title(),
                    action.description(), "按「" + action.title() + "」处理：" + text, Map.of()));
        }
        if (choices.size() < 2) {
            return null;
        }
        return AgentIntent.choice(choices, "ambiguous");
    }

    /** 从「X的挂号」里抽人名：过滤掉「查一下今天」这类前缀，剩下的时间词/空串返回空。 */
    private static String personName(String raw) {
        String value = raw == null ? "" : raw.trim();
        while (value.startsWith("一下") || value.startsWith("查") || value.startsWith("看")) {
            value = value.substring(value.startsWith("一下") ? 2 : 1);
        }
        if (value.isBlank() || java.util.Set.of("今天", "今日", "明天", "昨日", "昨天", "本周", "最近", "近期")
                .contains(value)) {
            return "";
        }
        return value;
    }

    private static String cleanupName(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.trim().replaceAll("^[「“\"']+|[」”\"']+$", "");
    }

    private AgentIntent fastStock(String text, CurrentUser user, List<ActionDefinition> allowed) {
        boolean out = text.contains("出库") || text.contains("扣减") || text.contains("减少库存") || text.contains("领用");
        boolean explicitStockVerb = out || text.contains("入库") || text.contains("补货") || text.contains("进货")
                || text.contains("增加库存") || text.contains("添加") || text.contains("新增库存");
        if (!explicitStockVerb) {
            return null;
        }
        Optional<Integer> quantity = AgentTextUtils.extractQuantity(text);
        if (quantity.isEmpty()) {
            return null;
        }
        List<MedicineView> medicines;
        try {
            medicines = medicineOperationPort.listActive();
        } catch (Exception e) {
            medicines = List.of();
        }
        // 先保留用户原话里的药名（可能多字/错字，需要在计划阶段给候选），
        // 抽不出来时才退回已知药品名。
        List<MedicineView> activeMedicines = medicines;
        String medicineName = AgentTextUtils.extractStockMedicineName(text)
                .or(() -> AgentTextUtils.findKnownMedicine(text, activeMedicines).map(MedicineView::name))
                .orElse("");
        if (medicineName.isBlank()) {
            return null;
        }
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("medicineName", medicineName);
        params.put("quantity", quantity.get());
        AgentTextUtils.extractQuantityUnit(text).ifPresent(value -> params.put("unit", value));
        String actionId = out ? "medicine.stock.out" : "medicine.stock.in";
        return requireAllowed(actionId, params, user, out ? "药品出库" : "药品入库");
    }

    private AgentIntent fastPrescription(String text, CurrentUser user) {
        Matcher matcher = DISPENSE.matcher(text);
        if (matcher.find()) {
            String id = matcher.group(1) != null ? matcher.group(1) : matcher.group(2);
            return requireAllowed("prescription.dispense", Map.of("prescriptionId", id), user, "处方发药");
        }
        matcher = RETURN_MEDICINE.matcher(text);
        if (matcher.find()) {
            String id = matcher.group(1) != null ? matcher.group(1) : matcher.group(2);
            return requireAllowed("prescription.return", Map.of("prescriptionId", id), user, "处方退药");
        }
        matcher = CANCEL_PRESCRIPTION.matcher(text);
        if (matcher.find()) {
            String id = matcher.group(1) != null ? matcher.group(1) : matcher.group(2);
            return requireAllowed("prescription.cancel", Map.of("prescriptionId", id), user, "作废处方");
        }
        matcher = PRESCRIPTION_QUERY.matcher(text);
        if (matcher.find() && (compact(text).contains("状态") || compact(text).contains("查")
                || compact(text).contains("信息") || compact(text).contains("详情"))) {
            return requireAllowed("prescription.query", Map.of("prescriptionId", matcher.group(1)),
                    user, "处方查询");
        }
        return null;
    }

    /** 「打开处方管理」「带我去药房」等显式页面导航：匹配页面目录并按角色校验页面访问权限。 */
    private AgentIntent fastNavigate(String compact, CurrentUser user) {
        if (!NAVIGATE_START.matcher(compact).find()) {
            return null;
        }
        String target = compact.replaceFirst(NAVIGATE_START.pattern(), "")
                .replaceFirst("(?:这个|该)?(?:页面|界面|页|吧|一下|看看|看看吧|去|谢谢|好吗|可以吗|吗|呢)+$", "");
        if (target.isBlank()) {
            return null;
        }
        java.util.Optional<AiPages.Page> matched = AiPages.match(target);
        if (matched.isEmpty()) {
            return null;
        }
        AiPages.Page page = matched.get();
        if (!AiPages.canAccess(page, user)) {
            throw new BusinessException(403, "当前角色（" + ActionCatalog.roleLabel(user.roleValue())
                    + "）无权访问「" + page.title() + "」页面。");
        }
        return requireAllowed("system.navigate",
                Map.of("route", page.route(), "title", page.title()), user, "打开" + page.title());
    }

    /**
     * 全量列表类问句（「当前库房中有哪些药」「所有患者」「今天的处方」「库房有多少种药」）。
     * 明确要求列出/询问数量时不应先追问名称或对象，直接查询全部并输出给前端。
     */
    private AgentIntent fastListQuery(String text, CurrentUser user) {
        String compact = compact(text);
        if (!LIST_WORDS.matcher(compact).find() || LIST_EXCLUDE.matcher(compact).find()) {
            return null;
        }
        boolean today = compact.contains("今天") || compact.contains("今日");
        if (compact.contains("处方")) {
            Map<String, Object> params = new LinkedHashMap<>();
            if (today) {
                params.put("today", true);
            }
            return requireAllowed("prescription.query", params, user, "处方查询");
        }
        if (compact.contains("药")) {
            return requireAllowed("medicine.query", Map.of(), user, "药品查询");
        }
        if (compact.contains("患者") || compact.contains("病人")) {
            return requireAllowed("patient.query", Map.of(), user, "患者查询");
        }
        if (compact.contains("挂号") || compact.contains("预约")) {
            if (today) {
                return requireAllowed("registration.query", Map.of("date", "今天"), user, "挂号记录查询");
            }
            return requireAllowed("registration.query", Map.of(), user, "挂号记录查询");
        }
        return null;
    }

    private AgentIntent requireAllowed(String actionId, Map<String, Object> params,
                                       CurrentUser user, String description) {
        ActionDefinition action = actionCatalog.find(actionId)
                .orElseThrow(() -> new IllegalStateException("动作目录缺少 " + actionId));
        if (!actionCatalog.allowed(action, user)) {
            throw forbidden(action, user, description);
        }
        return new AgentIntent(action.isQuery() ? AgentIntent.Kind.QUERY : AgentIntent.Kind.ACTION,
                actionId, params, List.of(), 1.0, "fast-path", null, List.of());
    }

    // ------------------------------------------------------------------ 越权提示

    private void assertWritePermission(String text, List<ActionDefinition> allowed, CurrentUser user) {
        List<ActionRetriever.ScoredAction> full = actionRetriever.retrieve(text, actionCatalog.all(), 5);
        boolean hasAllowedAction = full.stream().anyMatch(item -> item.action().isAction()
                && allowed.contains(item.action()));
        if (hasAllowedAction) {
            return;
        }
        for (ActionRetriever.ScoredAction item : full) {
            if (!item.action().isAction() || item.score() < 2.5) {
                continue;
            }
            if (!actionCatalog.allowed(item.action(), user)) {
                throw forbidden(item.action(), user, item.action().title());
            }
            return;
        }
    }

    private BusinessException forbidden(ActionDefinition action, CurrentUser user, String description) {
        String roles = action.requiredRoles().stream()
                .map(ActionCatalog::roleLabel)
                .reduce((left, right) -> left + "/" + right)
                .orElse("更高权限角色");
        return new BusinessException(403, "当前角色（" + ActionCatalog.roleLabel(user.roleValue())
                + "）没有该操作权限：「" + description + "」需要" + roles + "权限。");
    }

    // ------------------------------------------------------------------ 模型规划

    private AgentIntent askModel(String text, CurrentUser user,
                                 List<ActionRetriever.ScoredAction> candidates,
                                 List<String> recentUserMessages) {
        List<Map<String, Object>> schemas = new ArrayList<>();
        for (ActionRetriever.ScoredAction candidate : candidates) {
            ActionDefinition action = candidate.action();
            Map<String, Object> schema = new LinkedHashMap<>();
            schema.put("id", action.id());
            schema.put("title", action.title());
            schema.put("intent", action.intent());
            List<Map<String, Object>> params = new ArrayList<>();
            for (ActionDefinition.ActionParam param : action.params()) {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("name", param.name());
                item.put("label", param.label());
                item.put("type", param.type());
                item.put("required", param.required());
                params.add(item);
            }
            schema.put("params", params);
            schemas.add(schema);
        }
        String history = recentUserMessages == null || recentUserMessages.isEmpty()
                ? "（无）"
                : String.join("\n", recentUserMessages.stream()
                        .map(item -> "- " + item).toList());
        String systemPrompt = """
                你是 MediCare 门诊系统的意图识别与操作规划器。只输出一个 JSON 对象，不要 Markdown、解释或多余文本。

                当前角色：%s（%s）
                最近几轮用户原话（用于理解「它/这个/刚才」等指代，不要重复执行）：
                %s
                可用动作（只能从中选择，按相关度排序）：
                %s

                输出格式：
                {"intent":"ACTION|QUERY|CHAT","actionId":"动作 id 或 null","params":{},"confidence":0.0}

                规则：
                1. 只能选择上面列出的 actionId；不要发明动作或参数；
                2. 用户只是询问系统知识、流程、页面说明、寒暄 → CHAT，actionId 为 null；
                3. 用户在确认/查询数据 → QUERY；用户要求新增/修改/删除/入库/出库/发药/叫号等 → ACTION；
                4. 缺少必填参数不要编造，params 留空即可（ACTION 会打开操作表单让用户补全；QUERY 会追问）；
                5. 药品名、患者名保留用户原话，不要自行纠正错别字；id 必须出现在用户原话中；
                6. 多步操作只选第一步，不要输出执行计划之外的步骤。
                """.formatted(ActionCatalog.roleLabel(user.roleValue()), user.roleValue(), history,
                toJson(schemas));
        String userPrompt = "用户输入：" + text;
        try {
            String json = aiJsonService.completeJson(systemPrompt, userPrompt, 320);
            return parseModelResult(json, text, user, candidates);
        } catch (BusinessException e) {
            log.warn("AI 结构化规划不可用，回退普通对话：{}", e.getMessage());
            return null;
        } catch (Exception e) {
            log.warn("AI 结构化规划失败，回退普通对话：{}", e.getMessage());
            return null;
        }
    }

    private AgentIntent parseModelResult(String json, String text, CurrentUser user,
                                         List<ActionRetriever.ScoredAction> candidates) throws Exception {
        JsonNode root = objectMapper.readTree(json);
        String intent = root.path("intent").asText("CHAT").toUpperCase(Locale.ROOT);
        if ("CHAT".equals(intent)) {
            return AgentIntent.chat("llm-chat");
        }
        String actionId = root.path("actionId").asText("").trim();
        if (actionId.isEmpty() || "NULL".equalsIgnoreCase(actionId)) {
            return AgentIntent.chat("llm-no-action");
        }
        ActionDefinition action = actionCatalog.find(actionId)
                .filter(item -> actionCatalog.allowed(item, user))
                .orElse(null);
        if (action == null) {
            return AgentIntent.chat("llm-unknown-action");
        }
        Map<String, Object> params = new LinkedHashMap<>();
        JsonNode paramsNode = root.path("params");
        if (paramsNode.isObject()) {
            for (ActionDefinition.ActionParam param : action.params()) {
                JsonNode value = paramsNode.path(param.name());
                if (value.isMissingNode() || value.isNull()) {
                    continue;
                }
                Object converted = objectMapper.convertValue(value, Object.class);
                if (converted instanceof String stringValue) {
                    converted = stringValue.trim();
                    if (((String) converted).isEmpty()) {
                        continue;
                    }
                }
                params.put(param.name(), converted);
            }
        }
        enrichParams(action, text, params);
        List<String> missing = missingParams(action, params);
        double confidence = root.path("confidence").asDouble(0.6);
        if (confidence < 0.45 && candidates.size() >= 2) {
            List<AgentIntent.ChoiceOption> choices = new ArrayList<>();
            java.util.Set<String> seen = new java.util.LinkedHashSet<>();
            for (ActionRetriever.ScoredAction candidate : candidates) {
                if (choices.size() >= 3) break;
                if (seen.add(candidate.action().id())) {
                    choices.add(new AgentIntent.ChoiceOption(candidate.action().id(),
                            candidate.action().title(), candidate.action().description(),
                            "按「" + candidate.action().title() + "」处理：" + text, params));
                }
            }
            if (choices.size() >= 2) {
                return AgentIntent.choice(choices, "llm-low-confidence");
            }
        }
        if (action.isQuery()) {
            if (!missing.isEmpty()) {
                if (!hasExplicitQueryHint(text)) {
                    return AgentIntent.chat("llm-query-missing-slots");
                }
                return AgentIntent.clarify(action.id(), params, missing,
                        "请补充：" + String.join("、", missing), "llm");
            }
            return AgentIntent.query(action.id(), params, List.of(), confidence, "llm");
        }
        return AgentIntent.action(action.id(), params, missing, confidence, "llm");
    }

    // ------------------------------------------------------------------ 工具方法

    /** 模型漏抽的固定槽位用确定性规则补齐，减少多轮追问（仅限格式明确的字段）。 */
    private void enrichParams(ActionDefinition action, String text, Map<String, Object> params) {
        String actionId = action.id();
        if ("patient.create".equals(actionId) || "patient.update".equals(actionId)) {
            if (!params.containsKey("gender")) {
                Matcher gender = GENDER.matcher(text);
                if (gender.find()) {
                    String value = gender.group(1) != null ? gender.group(1) : gender.group(2);
                    params.put("gender", "男".equals(value) ? "1" : "2");
                }
            }
            if (!params.containsKey("idCard")) {
                Matcher idCard = ID_CARD.matcher(text);
                if (idCard.find()) params.put("idCard", idCard.group(1));
            }
            if (!params.containsKey("name")) {
                Matcher name = PATIENT_NAME.matcher(text);
                if (name.find()) params.put("name", name.group(1));
            }
            if (!params.containsKey("phone")) {
                Matcher phone = PHONE.matcher(text);
                if (phone.find()) params.put("phone", phone.group(1));
            }
        }
        if (actionId.startsWith("prescription.")) {
            if (!params.containsKey("prescriptionId")) {
                Matcher id = PRESCRIPTION_ID.matcher(text);
                if (id.find()) params.put("prescriptionId", id.group(1));
            }
        }
        if ("registration.complete".equals(actionId) || "registration.cancel".equals(actionId)) {
            if (!params.containsKey("registrationId")) {
                Matcher id = REGISTRATION_ID.matcher(text);
                if (id.find()) params.put("registrationId", id.group(1));
            }
        }
    }

    private static boolean hasExplicitQueryHint(String text) {
        String compact = ActionRetriever.normalize(text);
        return java.util.List.of("规格", "库存", "查询", "查一下", "查查", "有没有", "是否有", "多少",
                "信息", "详情", "记录", "列表", "是什么", "状态").stream().anyMatch(compact::contains);
    }

    public static List<String> missingParams(ActionDefinition action, Map<String, Object> params) {
        List<String> missing = new ArrayList<>();
        for (ActionDefinition.ActionParam param : action.params()) {
            if (!param.required()) {
                continue;
            }
            Object value = params.get(param.name());
            if (value == null || (value instanceof String stringValue && stringValue.isBlank())) {
                missing.add(param.label());
            }
        }
        return List.copyOf(missing);
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            return "[]";
        }
    }

    private static String compact(String text) {
        return ActionRetriever.normalize(text);
    }

    private static boolean hasCommandPrefix(String text) {
        return COMMAND_PREFIXES.stream().anyMatch(text::contains);
    }

    private static boolean isKnowledgeQuestion(String text) {
        String compact = ActionRetriever.normalize(text);
        boolean hasKnowledgeWord = KNOWLEDGE_WORDS.stream().anyMatch(compact::contains);
        if (!hasKnowledgeWord) {
            return false;
        }
        // 「碳酸钙D3片的规格是什么」是数据查询，不是知识问答：带明确业务对象+查询谓词时走查询。
        boolean asksAboutData = compact.contains("规格") && (compact.contains("为") || compact.contains("是")
                || compact.contains("多少") || compact.contains("有没有"));
        return !asksAboutData;
    }
}
