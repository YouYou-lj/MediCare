package com.medicare.ai.agent;

import com.medicare.pharmacy.spi.MedicineView;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 中文指令的确定性槽位抽取（快速路径用）。
 *
 * <p>只处理高置信、格式固定的表达（「X的规格为Y」「把X的规格改成Y」），
 * 复杂/口语化指令交给结构化模型规划器；两者最终都走同一套服务端校验与执行器。
 */
public final class AgentTextUtils {

    private static final List<String> STOCK_VERBS = List.of("入库", "出库", "补货", "进货", "添加库存", "增加库存", "扣减库存", "减少库存", "领用");
    private static final List<String> UPDATE_VERBS = List.of("修改", "更改", "更新", "设置", "补充", "调整", "改为", "改成", "修改为", "设置为");
    private static final List<String> QUERY_HINTS = List.of(
            "规格", "库存", "有没有", "是否有", "查询", "查一下", "查查", "看看", "是什么", "多少", "信息", "详情", "资料", "存在");

    private static final Pattern SPEC_AFTER_KEYWORD = Pattern.compile(
            "规格\\s*(?:修改为|改为|改成|设置为|补充为|调整为|为|是|：|:)?\\s*([0-9A-Za-z.μµ×*xX/\\u4e00-\\u9fa5]{1,30})");
    private static final Pattern SPEC_TOKEN = Pattern.compile(
            "([0-9]+(?:\\.[0-9]+)?\\s*(?:mg|g|μg|ug|ml|mL|IU|iu|万单位)\\s*[*x×]?\\s*[0-9]*\\s*(?:片|粒|袋|支|瓶|丸|包|贴|喷|滴)?)");
    // 片/粒 不作为独立的数量单位：药品名里天然带「D3片」「24粒」，会把数字误当数量。
    private static final Pattern QUANTITY_WITH_UNIT = Pattern.compile(
            "([0-9]{1,5})\\s*(盒|瓶|支|袋|件|包)");
    private static final Pattern QUANTITY_AFTER_STAR = Pattern.compile(
            "[*x×]\\s*([0-9]{1,5})\\s*(盒|瓶|支|袋|片|粒|包|件)?");
    private static final Pattern QUANTITY_AFTER_CONTEXT = Pattern.compile(
            "(?:数量|入库|出库|补货|进货|领用|添加)\\s*(?:数量)?\\s*(?:为|是|：|:)?\\s*([0-9]{1,5})\\s*(盒|瓶|支|袋|片|粒|包|件)?");
    private static final Pattern QUANTITY_AFTER_VERB = Pattern.compile(
            "(?:数量|入库|出库|补货|领用)\\s*(?:为|是|：|:)?\\s*([0-9]{1,5})");
    private static final Pattern MONEY = Pattern.compile(
            "(?:零售价|售价|价格|单价)\\s*(?:修改为|改为|改成|设置为|调整为|为|是|：|:)?\\s*([0-9]+(?:\\.[0-9]+)?)\\s*元?");
    private static final Pattern SAFETY_STOCK = Pattern.compile(
            "安全库存\\s*(?:修改为|改为|改成|设置为|为|是|：|:)?\\s*([0-9]{1,5})");
    private static final Pattern UNIT = Pattern.compile(
            "单位\\s*(?:修改为|改为|改成|设置为|为|是|：|:)?\\s*([盒瓶支袋片粒包])");
    private static final Pattern MANUFACTURER = Pattern.compile(
            "(?:生产厂家|厂家|厂商)\\s*(?:修改为|改为|改成|设置为|为|是|：|:)?\\s*([^，。；,;\\s]{2,40})");
    private static final Pattern PINYIN = Pattern.compile(
            "拼音码\\s*(?:修改为|改为|改成|设置为|为|是|：|:)?\\s*([A-Za-z0-9]{2,50})");
    private static final Pattern NAME_BEFORE_SPEC = Pattern.compile(
            "([\\u4e00-\\u9fa5A-Za-z0-9·\\-]{2,30}?)的?规格");
    private static final Pattern NAME_AFTER_KEYWORD = Pattern.compile(
            "(?:药品|药名)[「“\"']?([\\u4e00-\\u9fa5A-Za-z0-9·\\-]{2,30})");
    private static final Pattern STOCK_NAME_AFTER_VERB = Pattern.compile(
            "(?:添加|新增|入库|出库|补货|进货|领用|扣减|减少|增加)([^0-9*，。；,;\\s]{2,30}?)[*x×]?\\s*[0-9]");
    private static final Pattern STOCK_NAME_BEFORE_VERB = Pattern.compile(
            "([\\u4e00-\\u9fa5A-Za-z0-9·\\-]{2,30}?)(?:入库|出库|补货|领用)\\s*(?:数量)?\\s*[0-9]");

    private AgentTextUtils() {
    }

    public static String normalize(String text) {
        return ActionRetriever.normalize(text);
    }

    /** 规格归一化：全角/×/空格/大小写统一，便于「0.6g*24片」与「0.6g×24片」比较。 */
    public static String normalizeSpec(String spec) {
        if (spec == null) {
            return "";
        }
        return spec.toLowerCase(Locale.ROOT)
                .replace('×', '*')
                .replace('x', '*')
                .replace('＊', '*')
                .replaceAll("[\\s（）()【】\\[\\]「」『』]", "");
    }

    public static boolean containsStockVerb(String text) {
        String normalized = normalize(text);
        return STOCK_VERBS.stream().anyMatch(normalized::contains);
    }

    public static boolean containsUpdateVerb(String text) {
        String normalized = normalize(text);
        return UPDATE_VERBS.stream().anyMatch(normalized::contains);
    }

    public static boolean hasQueryHint(String text) {
        String normalized = normalize(text);
        return QUERY_HINTS.stream().anyMatch(normalized::contains);
    }

    /** 在原话中找已存在的药品名（取最长匹配，避免「碳酸钙D3」吃掉「碳酸钙D3片」）。 */
    public static Optional<MedicineView> findKnownMedicine(String message, List<MedicineView> medicines) {
        String normalized = normalize(message);
        MedicineView best = null;
        for (MedicineView medicine : medicines) {
            String name = normalize(medicine.name());
            if (name.length() >= 2 && normalized.contains(name)) {
                if (best == null || name.length() > normalize(best.name()).length()) {
                    best = medicine;
                }
            }
        }
        return Optional.ofNullable(best);
    }

    /** 抽取规格：优先取「规格…」后面的值，否则找形如 0.25g*24片 的独立规格 token。 */
    public static Optional<String> extractSpec(String message) {
        Matcher after = SPEC_AFTER_KEYWORD.matcher(message);
        if (after.find()) {
            String spec = cleanupSpec(after.group(1));
            // 「规格是什么/有哪些」不是具体规格；规格必须带数字（如 0.6g*24片、100ml）。
            if (!spec.isBlank() && spec.matches(".*[0-9].*")) {
                return Optional.of(spec);
            }
        }
        Matcher token = SPEC_TOKEN.matcher(message);
        if (token.find()) {
            String spec = cleanupSpec(token.group(1));
            if (!spec.isBlank()) {
                return Optional.of(spec);
            }
        }
        return Optional.empty();
    }

    /** 抽取药品名：优先「X的规格」，其次「药品X」。 */
    public static Optional<String> extractMedicineName(String message) {
        Matcher before = NAME_BEFORE_SPEC.matcher(message);
        if (before.find()) {
            String name = cleanupName(before.group(1));
            if (!name.isBlank()) {
                return Optional.of(name);
            }
        }
        Matcher after = NAME_AFTER_KEYWORD.matcher(message);
        if (after.find()) {
            String name = cleanupName(after.group(1));
            if (!name.isBlank()) {
                return Optional.of(name);
            }
        }
        return Optional.empty();
    }

    public static Optional<Integer> extractQuantity(String message) {
        for (Pattern pattern : List.of(QUANTITY_AFTER_STAR, QUANTITY_AFTER_CONTEXT, QUANTITY_WITH_UNIT, QUANTITY_AFTER_VERB)) {
            Matcher matcher = pattern.matcher(message);
            if (matcher.find()) {
                return Optional.of(Integer.parseInt(matcher.group(1)));
            }
        }
        return Optional.empty();
    }

    public static Optional<String> extractQuantityUnit(String message) {
        for (Pattern pattern : List.of(QUANTITY_AFTER_STAR, QUANTITY_AFTER_CONTEXT, QUANTITY_WITH_UNIT)) {
            Matcher matcher = pattern.matcher(message);
            if (matcher.find()) {
                String unit = matcher.group(2);
                if (unit != null && !unit.isBlank()) {
                    return Optional.of(unit);
                }
            }
        }
        return Optional.empty();
    }

    /** 出入库指令里的药品名（「添加X*2盒」「给X入库2盒」）。 */
    public static Optional<String> extractStockMedicineName(String message) {
        Matcher after = STOCK_NAME_AFTER_VERB.matcher(message);
        if (after.find()) {
            String name = cleanupName(after.group(1));
            if (!name.isBlank()) {
                return Optional.of(name);
            }
        }
        Matcher before = STOCK_NAME_BEFORE_VERB.matcher(message);
        if (before.find()) {
            String name = cleanupName(before.group(1));
            if (!name.isBlank()) {
                return Optional.of(name);
            }
        }
        return Optional.empty();
    }

    public static Optional<BigDecimal> extractPrice(String message) {
        Matcher matcher = MONEY.matcher(message);
        return matcher.find() ? Optional.of(new BigDecimal(matcher.group(1))) : Optional.empty();
    }

    public static Optional<Integer> extractSafetyStock(String message) {
        Matcher matcher = SAFETY_STOCK.matcher(message);
        return matcher.find() ? Optional.of(Integer.parseInt(matcher.group(1))) : Optional.empty();
    }

    public static Optional<String> extractUnit(String message) {
        Matcher matcher = UNIT.matcher(message);
        return matcher.find() ? Optional.of(matcher.group(1)) : Optional.empty();
    }

    public static Optional<String> extractManufacturer(String message) {
        Matcher matcher = MANUFACTURER.matcher(message);
        if (!matcher.find()) {
            return Optional.empty();
        }
        String value = matcher.group(1).trim();
        return value.isBlank() ? Optional.empty() : Optional.of(value);
    }

    public static Optional<String> extractPinyinCode(String message) {
        Matcher matcher = PINYIN.matcher(message);
        return matcher.find() ? Optional.of(matcher.group(1)) : Optional.empty();
    }

    private static String cleanupSpec(String raw) {
        if (raw == null) {
            return "";
        }
        String spec = raw.trim()
                .replaceAll("^(?:修改为|改为|改成|设置为|补充为|调整为|为|是|：|:)+", "")
                .replaceAll("[，。；,;、\\s]+$", "");
        return spec.length() > 50 ? spec.substring(0, 50) : spec;
    }

    private static String cleanupName(String raw) {
        if (raw == null) {
            return "";
        }
        String name = raw.trim()
                .replaceAll("^(?:帮我|请|麻烦|给我|把|将|查一下|查询|查查|看看|是否|有没有|添加|新增|修改|更新|设置|补充|调整|给)+", "")
                .replaceAll("^[「“\"']+|[」”\"']+$", "")
                .trim();
        return name.length() > 50 ? name.substring(0, 50) : name;
    }
}
