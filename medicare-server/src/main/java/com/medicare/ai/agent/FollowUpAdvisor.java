package com.medicare.ai.agent;

import com.medicare.dto.AiFollowUp;
import com.medicare.platform.security.CurrentUser;
import com.medicare.platform.security.Role;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

/**
 * 普通回答完成后的意图猜测：找到问题里最早出现、最具业务指向性的关键词，
 * 推荐当前用户有权访问的对应页面。纯本地规则、零模型开销，不会阻塞回答返回。
 */
@Component
public class FollowUpAdvisor {

    private record Topic(String name, String route, List<String> keywords) {
    }

    private static final List<Topic> TOPICS = List.of(
            new Topic("处方与取药", "/prescriptions",
                    List.of("取药", "发药", "退药", "处方", "用药", "服药", "吃药", "疗程", "领药")),
            new Topic("挂号预约", "/registration", List.of("挂号", "预约", "号源", "候诊", "排队")),
            new Topic("医生接诊", "/workstation", List.of("工作站", "叫号", "接诊", "开处方", "开药", "就诊")),
            new Topic("药品库存", "/pharmacy",
                    List.of("药品", "药物", "库房", "药房", "库存", "入库", "出库", "补货", "低库存")),
            new Topic("患者管理", "/patients", List.of("患者", "病人", "建档", "过敏史")),
            new Topic("病历管理", "/medical-records", List.of("病历", "病史", "主诉", "诊断")),
            new Topic("基础数据", "/basic-data", List.of("科室", "医生信息", "医生档案")),
            new Topic("系统设置", "/settings", List.of("账号", "用户管理", "角色权限", "权限管理")),
            new Topic("知识库管理", "/knowledge-manage", List.of("知识库", "知识文档")),
            new Topic("首页", "/dashboard", List.of("统计", "概览", "门诊量", "工作量"))
    );

    private static final String SMALL_TALK = "(你好|您好|谢谢|感谢|再见|拜拜|早上好|上午好|下午好|晚上好)[!！,，。.~～]*";

    public Optional<AiFollowUp> suggest(String message, CurrentUser user) {
        if (message == null || user == null || user.role() == null) {
            return Optional.empty();
        }
        String text = message.replaceAll("\\s+", "");
        if (text.isEmpty() || text.matches(SMALL_TALK)) {
            return Optional.empty();
        }
        Topic best = null;
        int bestPos = Integer.MAX_VALUE;
        int bestLength = 0;
        for (Topic topic : TOPICS) {
            if (!AiPages.canAccess(topic.route(), user)) {
                continue;
            }
            // 账号/权限类建议只对管理员有意义，其他角色不推荐系统设置
            if ("/settings".equals(topic.route()) && user.role() != Role.ADMIN) {
                continue;
            }
            for (String keyword : topic.keywords()) {
                int pos = text.indexOf(keyword);
                if (pos < 0) {
                    continue;
                }
                if (pos < bestPos || (pos == bestPos && keyword.length() > bestLength)) {
                    best = topic;
                    bestPos = pos;
                    bestLength = keyword.length();
                }
            }
        }
        if (best == null) {
            return Optional.empty();
        }
        String pageTitle = AiPages.byRoute(best.route()).map(AiPages.Page::title).orElse(best.name());
        String question = "猜你想办理「" + best.name() + "」相关业务。需要我直接带你前往「" + pageTitle + "」页面吗？";
        return Optional.of(AiFollowUp.builder()
                .title(pageTitle)
                .route(best.route())
                .question(question)
                .build());
    }
}
