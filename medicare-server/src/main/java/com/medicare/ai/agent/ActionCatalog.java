package com.medicare.ai.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.medicare.platform.security.CurrentUser;
import com.medicare.platform.security.Role;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 动作目录：加载并校验 {@code ai/action-catalog.json}。
 *
 * <p>目录是 JSON 驱动的：新增一个系统操作 = 加一条 JSON + 一个执行分支，
 * 不把权限矩阵硬编码进提示词。角色过滤在本类完成，模型永远看不到当前角色不可用的动作。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ActionCatalog {

    private static final String RESOURCE = "ai/action-catalog.json";

    private final ObjectMapper objectMapper;
    private final Map<String, ActionDefinition> actions = new ConcurrentHashMap<>();
    private final List<ActionDefinition> ordered = new ArrayList<>();

    @PostConstruct
    void load() {
        try (InputStream input = new ClassPathResource(RESOURCE).getInputStream()) {
            JsonNode root = objectMapper.readTree(input);
            for (JsonNode node : root.path("actions")) {
                ActionDefinition action = toDefinition(node);
                if (actions.putIfAbsent(action.id(), action) != null) {
                    throw new IllegalStateException("动作目录 id 重复：" + action.id());
                }
                ordered.add(action);
            }
            log.info("AI 动作目录加载完成：{} 个动作", ordered.size());
        } catch (Exception e) {
            throw new IllegalStateException("AI 动作目录加载失败：" + RESOURCE, e);
        }
    }

    public List<ActionDefinition> all() {
        return List.copyOf(ordered);
    }

    public Optional<ActionDefinition> find(String id) {
        return id == null ? Optional.empty() : Optional.ofNullable(actions.get(id.trim()));
    }

    /** 当前用户可使用的动作（按目录顺序）。 */
    public List<ActionDefinition> allowedFor(CurrentUser user) {
        if (user == null) {
            return List.of();
        }
        return ordered.stream().filter(action -> allowed(action, user)).toList();
    }

    public boolean allowed(ActionDefinition action, CurrentUser user) {
        if (action == null || user == null) {
            return false;
        }
        if (action.superAdminOnly() && !user.superAdmin()) {
            return false;
        }
        // 业务角色「管理员」拥有全部动作权限（包含未来新增的动作）
        if (user.role() == Role.ADMIN) {
            return true;
        }
        return action.requiredRoles().contains(user.roleValue());
    }

    /** 供提示词/结果卡片展示的角色文案。 */
    public static String roleLabel(String role) {
        if (role == null) {
            return "未知角色";
        }
        return switch (role.toLowerCase(Locale.ROOT)) {
            case "admin" -> "管理员";
            case "doctor" -> "医生";
            case "pharmacist" -> "药剂师";
            default -> role;
        };
    }

    private ActionDefinition toDefinition(JsonNode node) {
        String id = text(node, "id");
        if (id.isBlank()) {
            throw new IllegalStateException("动作目录存在空 id");
        }
        Set<String> roles = new LinkedHashSet<>();
        node.path("requiredRoles").forEach(role -> roles.add(role.asText()));
        List<ActionDefinition.ActionParam> params = new ArrayList<>();
        node.path("params").forEach(paramNode -> {
            List<ActionDefinition.EnumOption> options = new ArrayList<>();
            paramNode.path("options").forEach(option -> options.add(
                    new ActionDefinition.EnumOption(text(option, "value"), text(option, "label"))));
            List<String> synonyms = new ArrayList<>();
            paramNode.path("synonyms").forEach(item -> synonyms.add(item.asText()));
            params.add(new ActionDefinition.ActionParam(
                    text(paramNode, "name"),
                    text(paramNode, "label"),
                    text(paramNode, "type").isBlank() ? "text" : text(paramNode, "type"),
                    paramNode.path("required").asBoolean(false),
                    text(paramNode, "description"),
                    List.copyOf(synonyms),
                    List.copyOf(options)));
        });
        return new ActionDefinition(
                id,
                text(node, "domain"),
                text(node, "title"),
                text(node, "intent").toUpperCase(Locale.ROOT),
                text(node, "description"),
                textList(node, "aliases"),
                textList(node, "keywords"),
                Set.copyOf(roles),
                node.path("superAdminOnly").asBoolean(false),
                text(node, "targetRoute"),
                text(node, "riskLevel").isBlank() ? "LOW" : text(node, "riskLevel").toUpperCase(Locale.ROOT),
                List.copyOf(params),
                textList(node, "examples"));
    }

    private static String text(JsonNode node, String field) {
        return node.path(field).asText("").trim();
    }

    private static List<String> textList(JsonNode node, String field) {
        List<String> values = new ArrayList<>();
        node.path(field).forEach(item -> values.add(item.asText()));
        return List.copyOf(values);
    }
}
