package com.medicare.ai.agent;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 操作型检索（Operational RAG）：按用户原话检索最相关的动作，而不是把整份动作目录塞进提示词。
 *
 * <p>为什么不用向量检索：
 * <ul>
 *   <li>动作目录只有几十条，中文药品/患者指令很短，词法匹配（别名/关键词/字段同义词）比
 *       通用 embedding 更可解释，也不需要为一次操作规划额外调用 embedding 模型；</li>
 *   <li>工具检索的事实标准（RAG-MCP / ToolRet）指出通用检索模型对工具描述并不敏感，
 *       混合词法 + 结构化字段往往更稳；本实现保留 {@code topK} 截断，后续可替换为混合召回。</li>
 * </ul>
 *
 * <p>评分规则（可解释、可单测）：
 * <ol>
 *   <li>完整别名出现在原话中：每个 +6；</li>
 *   <li>关键词命中：每个 +2；</li>
 *   <li>标题/描述/参数标签的双字重叠：每个 +0.4；</li>
 *   <li>动作 id / domain 命中：+1；</li>
 *   <li>意图为 ACTION 时，命中写动词再加 +1（避免「怎么入库」被误判成执行）。</li>
 * </ol>
 */
@Component
public class ActionRetriever {

    private static final Set<String> WRITE_VERBS = Set.of(
            "新增", "添加", "创建", "新建", "修改", "更改", "更新", "设置", "补充", "删除", "删掉",
            "移除", "入库", "出库", "发药", "退药", "作废", "叫号", "叫下一位", "完成", "退号");

    public List<ScoredAction> retrieve(String message, List<ActionDefinition> actions, int topK) {
        if (message == null || message.isBlank() || actions == null || actions.isEmpty()) {
            return List.of();
        }
        String normalized = normalize(message);
        Set<String> messageTokens = tokens(normalized);
        boolean hasWriteVerb = WRITE_VERBS.stream().anyMatch(normalized::contains);

        List<ScoredAction> scored = new ArrayList<>();
        for (ActionDefinition action : actions) {
            double score = 0;
            Set<String> matched = new LinkedHashSet<>();
            for (String alias : action.aliases()) {
                String normalizedAlias = normalize(alias);
                if (!normalizedAlias.isEmpty() && normalized.contains(normalizedAlias)) {
                    score += 6;
                    matched.add(alias);
                }
            }
            for (String keyword : action.keywords()) {
                String normalizedKeyword = normalize(keyword);
                if (!normalizedKeyword.isEmpty() && normalized.contains(normalizedKeyword)) {
                    score += 2;
                    matched.add(keyword);
                }
            }
            Set<String> titleTokens = tokens(normalize(action.title()));
            for (String token : titleTokens) {
                if (messageTokens.contains(token)) {
                    score += 0.4;
                }
            }
            Set<String> descTokens = tokens(normalize(action.description()));
            for (String token : descTokens) {
                if (messageTokens.contains(token)) {
                    score += 0.12;
                }
            }
            for (ActionDefinition.ActionParam param : action.params()) {
                for (String label : paramLabels(param)) {
                    if (!label.isEmpty() && normalized.contains(normalize(label))) {
                        score += 0.5;
                    }
                }
            }
            if (normalized.contains(normalize(action.id())) || normalized.contains(normalize(action.domain()))) {
                score += 1;
            }
            if (action.isAction() && hasWriteVerb) {
                score += 1;
            }
            if (score > 0) {
                scored.add(new ScoredAction(action, score, List.copyOf(matched)));
            }
        }
        scored.sort(Comparator.comparingDouble(ScoredAction::score).reversed()
                .thenComparing(item -> item.action().id()));
        return scored.size() <= topK ? List.copyOf(scored) : List.copyOf(scored.subList(0, topK));
    }

    /** 是否包含明确的写操作动词（用于「医生提修改」这类越权提示）。 */
    public boolean hasWriteVerb(String message) {
        String normalized = normalize(message);
        return WRITE_VERBS.stream().anyMatch(normalized::contains);
    }

    private static List<String> paramLabels(ActionDefinition.ActionParam param) {
        List<String> labels = new ArrayList<>();
        labels.add(param.label());
        labels.add(param.name());
        labels.addAll(param.synonyms());
        return labels;
    }

    static String normalize(String text) {
        if (text == null) {
            return "";
        }
        return text.toLowerCase(Locale.ROOT)
                .replace('×', 'x')
                .replace('＊', '*')
                .replaceAll("[\\s\\p{Punct}（）()【】\\[\\]「」『』<>《》，。；：！？、“”‘’·]", "");
    }

    /** 中文按双字切分、英文/数字按词切分；短文本保留单字兜底。 */
    static Set<String> tokens(String normalized) {
        Set<String> tokens = new LinkedHashSet<>();
        if (normalized == null || normalized.isEmpty()) {
            return tokens;
        }
        StringBuilder latin = new StringBuilder();
        for (int i = 0; i < normalized.length(); i++) {
            char c = normalized.charAt(i);
            if (Character.isLetterOrDigit(c) && c < 128) {
                latin.append(c);
            } else {
                if (latin.length() >= 2) {
                    tokens.add(latin.toString());
                }
                latin.setLength(0);
            }
        }
        if (latin.length() >= 2) {
            tokens.add(latin.toString());
        }
        String cjk = normalized.replaceAll("[^\\u4e00-\\u9fa5]", "");
        for (int i = 0; i + 1 < cjk.length(); i++) {
            tokens.add(cjk.substring(i, i + 2));
        }
        if (cjk.length() == 1) {
            tokens.add(cjk);
        }
        return tokens;
    }

    public record ScoredAction(ActionDefinition action, double score, List<String> matchedTerms) {
    }
}
