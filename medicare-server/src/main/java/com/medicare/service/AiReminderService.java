package com.medicare.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.medicare.clinical.spi.ClinicalStatsQuery;
import com.medicare.dto.AiReminder;
import com.medicare.exception.BusinessException;
import com.medicare.pharmacy.spi.InventoryInsight;
import com.medicare.platform.security.CurrentUser;
import com.medicare.platform.security.Role;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 角色化 AI 工作提醒。
 *
 * <p>定时把系统的聚合数字（不含患者身份）交给模型，由模型生成 JSON 提醒，服务端校验
 * 字段和跳转路由后缓存到 Redis。模型不可用时退回同一份聚合规则，保证助手不空白。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiReminderService {

    private static final String CACHE_PREFIX = "ai:reminders:v1:";
    private static final Duration CACHE_TTL = Duration.ofMinutes(20);
    private static final Set<String> ALLOWED_ROUTES = Set.of(
            "/pharmacy", "/prescriptions", "/workstation", "/registration");
    private static final Set<String> ALLOWED_LEVELS = Set.of("info", "warning", "danger");

    private static final String SYSTEM_PROMPT = """
            你是 MediCare 门诊系统的运营提醒生成器。
            只根据用户给的聚合数字生成提醒，不得编造数字、患者姓名或诊断。
            只输出 JSON 对象，不要 Markdown 或解释。
            格式：
            {"admin":[{"code":"low-stock","title":"药品库存预警","detail":"3 种药品低于安全库存","level":"warning","actionLabel":"查看库存","route":"/pharmacy"}],"doctor":[],"pharmacist":[]}
            每个角色最多 3 条；没有可提醒内容时输出空数组。
            level 只能是 info、warning、danger。
            route 只能是 /pharmacy、/prescriptions、/workstation、/registration。
            detail 不超过 60 个汉字，必须包含具体数字。
            """;

    private final ClinicalStatsQuery clinicalStatsQuery;
    private final InventoryInsight inventoryInsight;
    private final AiJsonService aiJsonClient;
    private final StringRedisTemplate stringRedisTemplate;
    private final ObjectMapper objectMapper;

    private final Cache<String, List<AiReminder>> localCache = Caffeine.newBuilder()
            .maximumSize(10)
            .expireAfterWrite(CACHE_TTL)
            .build();

    /**
     * 优先返回定时生成并缓存的 AI 提醒；缓存缺失时同步生成一次，仍失败则本地兜底。
     */
    public List<AiReminder> remindersFor(CurrentUser user) {
        if (user == null || user.role() == null) {
            return List.of();
        }
        String key = CACHE_PREFIX + user.role().value();
        List<AiReminder> local = localCache.getIfPresent(key);
        if (local != null) {
            return local;
        }
        try {
            String cached = stringRedisTemplate.opsForValue().get(key);
            if (cached != null) {
                return remember(key, parseRole(cached));
            }
            refreshAll();
            String generated = stringRedisTemplate.opsForValue().get(key);
            if (generated != null) {
                return remember(key, parseRole(generated));
            }
        } catch (Exception e) {
            log.warn("读取 AI 提醒缓存失败：{}", e.getMessage());
        }
        return fallback(user.role());
    }

    /**
     * 定时任务入口：一次模型调用生成三个角色的提醒，写入 Redis。
     */
    public synchronized void refreshAll() {
        Map<String, Object> snapshot = buildSnapshot();
        try {
            String prompt = "系统聚合数据（JSON）：\n" + objectMapper.writeValueAsString(snapshot)
                    + "\n请为 admin、doctor、pharmacist 三个角色分别生成提醒。";
            String json = aiJsonClient.completeJson(SYSTEM_PROMPT, prompt, 900);
            JsonNode root = objectMapper.readTree(json);
            for (Role role : Role.values()) {
                List<AiReminder> reminders = parseReminders(root.path(role.value()));
                if (reminders.isEmpty() && !root.has(role.value())) {
                    reminders = fallback(role);
                }
                cache(role, reminders);
            }
            log.info("AI 工作提醒已刷新");
        } catch (BusinessException e) {
            log.warn("AI 提醒生成降级：{}", e.getMessage());
            cacheFallbackAll();
        } catch (Exception e) {
            log.warn("AI 提醒生成失败，使用本地兜底：{}", e.getMessage());
            cacheFallbackAll();
        }
    }

    private Map<String, Object> buildSnapshot() {
        int lowStock = inventoryInsight.lowStockTopN(8).size();
        int waiting = clinicalStatsQuery.todayWaitingCount();
        int pendingDispense = clinicalStatsQuery.todayPendingDispenseCount();
        int registrations = clinicalStatsQuery.todayRegistrationCount();
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("admin", Map.of("lowStock", lowStock, "waiting", waiting,
                "pendingDispense", pendingDispense, "registrations", registrations));
        snapshot.put("doctor", Map.of("waiting", waiting, "registrations", registrations));
        snapshot.put("pharmacist", Map.of("pendingDispense", pendingDispense, "lowStock", lowStock));
        return snapshot;
    }

    private List<AiReminder> parseReminders(JsonNode array) {
        List<AiReminder> reminders = new ArrayList<>();
        if (array == null || !array.isArray()) {
            return reminders;
        }
        for (JsonNode node : array) {
            String code = text(node, "code");
            String title = text(node, "title");
            String detail = text(node, "detail");
            String level = text(node, "level");
            String actionLabel = text(node, "actionLabel");
            String route = text(node, "route");
            if (code.isBlank() || title.isBlank() || detail.isBlank() || !ALLOWED_ROUTES.contains(route)) {
                continue;
            }
            reminders.add(AiReminder.builder()
                    .code(code.substring(0, Math.min(code.length(), 40)))
                    .title(title.substring(0, Math.min(title.length(), 30)))
                    .detail(detail.substring(0, Math.min(detail.length(), 80)))
                    .level(ALLOWED_LEVELS.contains(level) ? level : "info")
                    .actionLabel(actionLabel.isBlank() ? "查看" : actionLabel)
                    .route(route)
                    .build());
            if (reminders.size() == 3) {
                break;
            }
        }
        return reminders;
    }

    private String text(JsonNode node, String field) {
        return node.path(field).asText("").trim();
    }

    private void cache(Role role, List<AiReminder> reminders) {
        try {
            String key = CACHE_PREFIX + role.value();
            stringRedisTemplate.opsForValue().set(key, objectMapper.writeValueAsString(reminders), CACHE_TTL);
            localCache.put(key, List.copyOf(reminders));
        } catch (Exception e) {
            log.warn("写入 AI 提醒缓存失败：{}", e.getMessage());
        }
    }

    private void cacheFallbackAll() {
        for (Role role : Role.values()) {
            cache(role, fallback(role));
        }
    }

    private List<AiReminder> remember(String key, List<AiReminder> reminders) {
        if (!reminders.isEmpty()) {
            localCache.put(key, List.copyOf(reminders));
        }
        return reminders;
    }

    private List<AiReminder> parseRole(String json) {
        try {
            return parseReminders(objectMapper.readTree(json));
        } catch (Exception e) {
            return List.of();
        }
    }

    private List<AiReminder> fallback(Role role) {
        int lowStock = inventoryInsight.lowStockTopN(8).size();
        int waiting = clinicalStatsQuery.todayWaitingCount();
        int pendingDispense = clinicalStatsQuery.todayPendingDispenseCount();
        int registrations = clinicalStatsQuery.todayRegistrationCount();
        List<AiReminder> reminders = new ArrayList<>();
        switch (role) {
            case ADMIN -> {
                if (lowStock > 0) {
                    reminders.add(reminder("low-stock", "药品库存预警",
                            lowStock + " 种药品低于安全库存", "warning", "查看库存", "/pharmacy"));
                }
                if (pendingDispense > 0) {
                    reminders.add(reminder("pending-dispense", "待发药处方",
                            pendingDispense + " 张处方等待发药", "info", "去处方", "/prescriptions"));
                }
                reminders.add(reminder("today-registration", "今日挂号",
                        registrations + " 条挂号记录", "info", "查看挂号", "/registration"));
            }
            case DOCTOR -> {
                if (waiting > 0) {
                    reminders.add(reminder("waiting", "候诊患者",
                            waiting + " 位患者等待叫号", "warning", "进入工作站", "/workstation"));
                }
                reminders.add(reminder("today-registration", "今日挂号",
                        registrations + " 条挂号记录", "info", "查看挂号", "/registration"));
            }
            case PHARMACIST -> {
                if (pendingDispense > 0) {
                    reminders.add(reminder("pending-dispense", "待发药处方",
                            pendingDispense + " 张处方等待发药", "warning", "去处方", "/prescriptions"));
                }
                if (lowStock > 0) {
                    reminders.add(reminder("low-stock", "药品库存预警",
                            lowStock + " 种药品低于安全库存", "info", "查看库存", "/pharmacy"));
                }
            }
        }
        return reminders;
    }

    private AiReminder reminder(String code, String title, String detail,
                                String level, String actionLabel, String route) {
        return AiReminder.builder()
                .code(code)
                .title(title)
                .detail(detail)
                .level(level)
                .actionLabel(actionLabel)
                .route(route)
                .build();
    }
}
