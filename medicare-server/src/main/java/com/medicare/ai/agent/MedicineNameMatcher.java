package com.medicare.ai.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.medicare.pharmacy.spi.MedicineView;
import com.medicare.service.AiJsonService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * 药品名称匹配：精确 → 编辑距离 → 模型语义（只在启用药品清单内选）。
 *
 * <p>写操作前必须收敛到唯一药品；候选不唯一时前端先让操作员选。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MedicineNameMatcher {

    private static final int MAX_CANDIDATES = 3;
    private static final double SIMILARITY_THRESHOLD = 0.58;
    private static final String MATCH_SYSTEM_PROMPT = """
            你是药品名称匹配器。只输出 JSON：{"match":"药品清单中的原名"}。
            如果用户说的药品与清单中某个名称语义相同（包括错别字、少字、多字、常用别名），输出清单中的原名；
            如果没有可靠匹配，输出 {"match":"NONE"}。不允许输出清单以外的名称。
            """;

    private final AiJsonService aiJsonService;
    private final ObjectMapper objectMapper;
    private final AiEntityIndexService entityIndexService;

    public Optional<MedicineView> exact(String raw, List<MedicineView> medicines) {
        String target = normalized(raw);
        if (target.isEmpty()) {
            return Optional.empty();
        }
        return medicines.stream().filter(item -> normalized(item.name()).equals(target)).findFirst();
    }

    public Optional<MedicineView> byId(Long id, List<MedicineView> medicines) {
        return medicines.stream().filter(item -> item.id().equals(id)).findFirst();
    }

    public List<MedicineView> candidates(String raw, List<MedicineView> active) {
        List<MedicineView> fuzzy = fuzzy(raw, active);
        if (!fuzzy.isEmpty()) {
            return fuzzy;
        }
        // 本地向量索引兜底（不发外部 embedding）：只在高相似度时采用，拿不准再交给模型语义匹配。
        try {
            List<MedicineView> vector = entityIndexService.searchMedicines(raw, MAX_CANDIDATES, 0.35);
            if (!vector.isEmpty()) {
                return vector;
            }
        } catch (Exception e) {
            log.debug("本地药品向量索引检索失败：{}", e.getMessage());
        }
        return semantic(raw, active);
    }

    private List<MedicineView> fuzzy(String raw, List<MedicineView> active) {
        String target = normalized(raw);
        if (target.isEmpty()) {
            return List.of();
        }
        return active.stream()
                .map(medicine -> new Similarity(medicine, similarity(target, normalized(medicine.name()))))
                .filter(item -> item.score() >= SIMILARITY_THRESHOLD)
                .sorted(Comparator.comparingDouble(Similarity::score).reversed())
                .limit(MAX_CANDIDATES)
                .map(Similarity::medicine)
                .toList();
    }

    private List<MedicineView> semantic(String raw, List<MedicineView> active) {
        if (active.isEmpty()) {
            return List.of();
        }
        try {
            List<String> names = active.stream().map(MedicineView::name).limit(200).toList();
            String prompt = "用户输入的药品名：" + raw + "\n药品清单：" + objectMapper.writeValueAsString(names);
            String json = aiJsonService.completeJson(MATCH_SYSTEM_PROMPT, prompt, 100);
            String matched = objectMapper.readTree(json).path("match").asText("NONE");
            if ("NONE".equalsIgnoreCase(matched)) {
                return List.of();
            }
            return active.stream()
                    .filter(medicine -> normalized(medicine.name()).equals(normalized(matched)))
                    .limit(MAX_CANDIDATES)
                    .toList();
        } catch (Exception e) {
            log.warn("药品语义匹配失败：{}", e.getMessage());
            return List.of();
        }
    }

    private double similarity(String left, String right) {
        if (left.equals(right)) return 1;
        if (left.contains(right) || right.contains(left)) return 0.95;
        int distance = levenshtein(left, right);
        return 1.0 - (double) distance / Math.max(left.length(), right.length());
    }

    private int levenshtein(String left, String right) {
        int[] previous = new int[right.length() + 1];
        int[] current = new int[right.length() + 1];
        for (int j = 0; j <= right.length(); j++) previous[j] = j;
        for (int i = 1; i <= left.length(); i++) {
            current[0] = i;
            for (int j = 1; j <= right.length(); j++) {
                int cost = left.charAt(i - 1) == right.charAt(j - 1) ? 0 : 1;
                current[j] = Math.min(Math.min(current[j - 1] + 1, previous[j] + 1), previous[j - 1] + cost);
            }
            int[] swap = previous;
            previous = current;
            current = swap;
        }
        return previous[right.length()];
    }

    private String normalized(String name) {
        if (name == null) return "";
        return name.toLowerCase(Locale.ROOT)
                .replaceAll("[\\s\\p{Punct}（）()【】\\[\\]「」『』]", "");
    }

    private record Similarity(MedicineView medicine, double score) {
    }
}
