package com.medicare.ai.agent;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 多轮操作上下文记忆（按用户 + 会话隔离，30 分钟过期）。
 *
 * <p>目的有两个：
 * <ol>
 *   <li><b>省钱省时</b>：像「改成 0.5g*12片」「那就入库 5 盒」这种补充句直接沿用上一轮动作，不再调模型；</li>
 *   <li><b>理解指代</b>：最近几轮用户原话会随结构化规划提示词一起传给模型，让「它/这个/刚才那个」有落点。</li>
 * </ol>
 * 记忆只在进程内、按用户隔离，不写日志、不外发；进程重启即清空。
 */
@Component
public class AgentConversationMemory {

    private static final int MAX_MESSAGES = 8;
    private static final int MAX_MESSAGE_CHARS = 200;
    private static final Pattern FOLLOW_UP = Pattern.compile(
            "^(?:那就|那就把|把它|改成|改为|换成|设置为|调整为|补充为|用)\\s*(.+)$");
    private static final Pattern BARE_SPEC = Pattern.compile(
            "^(?:规格)?\\s*([0-9]+(?:\\.[0-9]+)?\\s*(?:mg|g|μg|ug|ml|mL|IU|iu|万单位)\\s*[*x×]?\\s*[0-9]*\\s*(?:片|粒|袋|支|瓶|丸|包|贴|喷|滴)?)$");
    private static final Pattern PHONE = Pattern.compile("^(1[3-9]\\d{9})$");

    private final Cache<String, Conversation> conversations = Caffeine.newBuilder()
            .maximumSize(500)
            .expireAfterAccess(Duration.ofMinutes(30))
            .build();

    public void recordUser(Long userId, String sessionId, String message) {
        if (message == null || message.isBlank()) {
            return;
        }
        Conversation conversation = conversation(userId, sessionId);
        conversation.messages.add(truncate(message.trim()));
        while (conversation.messages.size() > MAX_MESSAGES) {
            conversation.messages.remove(0);
        }
    }

    public void recordAction(Long userId, String sessionId, String actionId, Map<String, Object> params) {
        Conversation conversation = conversation(userId, sessionId);
        conversation.lastActionId = actionId;
        conversation.lastParams = params == null ? Map.of() : new LinkedHashMap<>(params);
    }

    /** 最近几轮用户原话（给结构化规划提示词做指代消解）。 */
    public List<String> recentUserMessages(Long userId, String sessionId, int limit) {
        Conversation conversation = conversations.getIfPresent(key(userId, sessionId));
        if (conversation == null || conversation.messages.isEmpty()) {
            return List.of();
        }
        int from = Math.max(0, conversation.messages.size() - Math.max(1, limit));
        return List.copyOf(conversation.messages.subList(from, conversation.messages.size()));
    }

    /**
     * 尝试把补充句接在上一轮动作上；接不上返回 empty，由正常意图识别处理。
     */
    public Optional<AgentIntent> followUp(Long userId, String sessionId, String message) {
        Conversation conversation = conversations.getIfPresent(key(userId, sessionId));
        if (conversation == null || conversation.lastActionId == null || message == null) {
            return Optional.empty();
        }
        String text = message.trim();
        if (text.isEmpty() || text.length() > 40) {
            return Optional.empty();
        }
        // 「它的库存/规格」：沿用上一轮查询到的实体，不重新让模型猜。
        if (("medicine.query".equals(conversation.lastActionId)
                || "medicine.update".equals(conversation.lastActionId))
                && conversation.lastParams.get("medicineName") != null
                && isPronounQuery(text)) {
            Map<String, Object> params = new LinkedHashMap<>(conversation.lastParams);
            return Optional.of(AgentIntent.query("medicine.query", params, List.of(), 0.9, "memory-pronoun"));
        }
        if ("patient.query".equals(conversation.lastActionId)
                && conversation.lastParams.get("keyword") != null && isPronounQuery(text)) {
            return Optional.of(AgentIntent.query("patient.query",
                    Map.of("keyword", conversation.lastParams.get("keyword")), List.of(), 0.9, "memory-pronoun"));
        }
        String value = extractValue(text);
        if (value == null || value.isBlank()) {
            return Optional.empty();
        }
        Map<String, Object> params = new LinkedHashMap<>(conversation.lastParams);
        String actionId = conversation.lastActionId;
        if ("medicine.update".equals(actionId)) {
            String field = detectUpdateField(value);
            params.put(field, normalizeValue(field, value));
            return Optional.of(AgentIntent.action(actionId, params, List.of(), 0.9, "memory-follow-up"));
        }
        if ("medicine.stock.in".equals(actionId) || "medicine.stock.out".equals(actionId)) {
            Integer quantity = firstInt(value);
            if (quantity != null) {
                params.put("quantity", quantity);
                return Optional.of(AgentIntent.action(actionId, params, List.of(), 0.9, "memory-follow-up"));
            }
        }
        if ("medicine.query".equals(actionId) && params.get("medicineName") != null) {
            // 「碳酸钙D3片的规格…」后接「改成 0.5g*12片」：从查询自然转成修改。
            params.put("spec", value);
            params.put("medicineName", params.get("medicineName"));
            return Optional.of(AgentIntent.action("medicine.update", params, List.of(), 0.85, "memory-follow-up"));
        }
        if ("patient.query".equals(actionId) && params.get("keyword") != null
                && PHONE.matcher(value).matches()) {
            return Optional.of(AgentIntent.action("patient.update",
                    Map.of("patientName", params.get("keyword"), "phone", value),
                    List.of(), 0.85, "memory-follow-up"));
        }
        return Optional.empty();
    }

    public void clear(Long userId, String sessionId) {
        conversations.invalidate(key(userId, sessionId));
    }

    private Conversation conversation(Long userId, String sessionId) {
        return conversations.get(key(userId, sessionId), ignored -> new Conversation());
    }

    private String key(Long userId, String sessionId) {
        return (userId == null ? "anonymous" : userId) + ":"
                + (sessionId == null || sessionId.isBlank() ? "new" : sessionId);
    }

    private static boolean isPronounQuery(String text) {
        return (text.contains("它") || text.contains("这个") || text.contains("该药")
                || text.contains("这个药") || text.contains("他") || text.contains("她"))
                && (text.contains("库存") || text.contains("规格") || text.contains("价格")
                || text.contains("厂家") || text.contains("信息") || text.contains("电话")
                || text.contains("资料") || text.contains("档案"));
    }

    private static String extractValue(String text) {
        Matcher follow = FOLLOW_UP.matcher(text);
        if (follow.matches()) {
            return follow.group(1).trim();
        }
        Matcher spec = BARE_SPEC.matcher(text);
        if (spec.matches()) {
            return spec.group(1).trim();
        }
        Matcher phone = PHONE.matcher(text);
        if (phone.matches()) {
            return phone.group(1);
        }
        // 只有明确的补充句才续接上一轮；普通问题交给正常意图识别，避免把整句当参数值。
        return null;
    }

    private static String detectUpdateField(String value) {
        if (PHONE.matcher(value).matches()) {
            return "phone";
        }
        if (value.contains("元") || value.matches("^[0-9]+(\\.[0-9]+)?$")) {
            return "price";
        }
        if (value.contains("厂家") || value.contains("制药") || value.contains("药业")) {
            return "manufacturer";
        }
        return "spec";
    }

    private static Object normalizeValue(String field, String value) {
        if ("price".equals(field)) {
            return value.replace("元", "").trim();
        }
        return value;
    }

    private static Integer firstInt(String value) {
        Matcher matcher = Pattern.compile("([0-9]{1,5})").matcher(value);
        return matcher.find() ? Integer.parseInt(matcher.group(1)) : null;
    }

    private static String truncate(String value) {
        String normalized = value.replaceAll("[\\r\\n]+", " ");
        return normalized.length() > MAX_MESSAGE_CHARS ? normalized.substring(0, MAX_MESSAGE_CHARS) : normalized;
    }

    private static final class Conversation {
        private final List<String> messages = new ArrayList<>();
        private String lastActionId;
        private Map<String, Object> lastParams = Map.of();
    }
}
