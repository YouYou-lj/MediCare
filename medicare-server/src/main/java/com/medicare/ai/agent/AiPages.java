package com.medicare.ai.agent;

import com.medicare.platform.security.CurrentUser;
import com.medicare.platform.security.Role;

import java.util.List;
import java.util.Optional;

/**
 * AI 助手可跳转的业务页面目录与可见性规则。
 * <p>路由与角色约束和前端 {@code medicare-web/src/app/router/routes.ts} 保持一致；
 * 主管理员（superAdmin）可见全部页面，其余角色按页面 meta.roles 放行。
 */
public final class AiPages {

    public record Page(String title, String route, List<String> keywords) {
    }

    private static final List<Page> PAGES = List.of(
            new Page("首页", "/dashboard", List.of("首页", "仪表盘", "门诊概览", "工作台")),
            new Page("患者管理", "/patients", List.of("患者管理", "患者列表", "患者", "病人", "建档")),
            new Page("基础数据", "/basic-data", List.of("基础数据", "科室", "医生档案", "医生信息")),
            new Page("挂号预约", "/registration", List.of("挂号预约", "挂号", "预约", "号源", "候诊")),
            new Page("医生工作站", "/workstation", List.of("医生工作站", "工作站", "接诊", "叫号")),
            new Page("病历管理", "/medical-records", List.of("病历管理", "病历", "就诊记录", "诊断记录")),
            new Page("药品库存", "/pharmacy", List.of("药品库存", "药品", "药房", "库房", "库存")),
            new Page("处方管理", "/prescriptions", List.of("处方管理", "处方", "取药", "发药", "退药")),
            new Page("系统设置", "/settings", List.of("系统设置", "设置", "账号管理", "用户管理", "账号")),
            new Page("知识库上传", "/knowledge-upload", List.of("知识库上传")),
            new Page("知识库管理", "/knowledge-manage", List.of("知识库管理", "知识库"))
    );

    private AiPages() {
    }

    public static Optional<Page> byRoute(String route) {
        if (route == null || route.isBlank()) {
            return Optional.empty();
        }
        return PAGES.stream().filter(page -> page.route().equals(route.trim())).findFirst();
    }

    /** 在文本中匹配页面：命中关键词最长者优先，同长按目录顺序。 */
    public static Optional<Page> match(String text) {
        if (text == null || text.isBlank()) {
            return Optional.empty();
        }
        Page best = null;
        int bestLength = 0;
        for (Page page : PAGES) {
            for (String keyword : page.keywords()) {
                if (text.contains(keyword) && keyword.length() > bestLength) {
                    best = page;
                    bestLength = keyword.length();
                }
            }
        }
        return Optional.ofNullable(best);
    }

    /** 当前用户能否访问该页面（与前端路由守卫一致）。 */
    public static boolean canAccess(Page page, CurrentUser user) {
        if (page == null || user == null || user.role() == null) {
            return false;
        }
        if (user.superAdmin()) {
            return true;
        }
        return switch (page.route()) {
            case "/basic-data" -> user.role() == Role.ADMIN;
            case "/workstation" -> user.role() == Role.ADMIN || user.role() == Role.DOCTOR;
            default -> true;
        };
    }

    public static boolean canAccess(String route, CurrentUser user) {
        return byRoute(route).map(page -> canAccess(page, user)).orElse(false);
    }
}
