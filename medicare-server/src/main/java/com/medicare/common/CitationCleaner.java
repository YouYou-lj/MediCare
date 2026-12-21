package com.medicare.common;

import java.util.regex.Pattern;

/**
 * 去掉模型回答正文里的引用角标（[引用N]、【引用N】、<sup class="ai-citation">…</sup>）。
 * 回答只保留自然语言，参考来源由接口的 references 字段单独返回、由前端统一展示。
 */
public final class CitationCleaner {

    private static final Pattern SUP_BLOCK = Pattern.compile("<sup\\b[^>]*>[\\s\\S]*?</sup>", Pattern.CASE_INSENSITIVE);
    private static final Pattern SUP_TAG = Pattern.compile("</?sup\\b[^>]*>", Pattern.CASE_INSENSITIVE);
    private static final Pattern BRACKET_CITATION = Pattern.compile("(?:\\[|【)\\s*引用\\s*\\d+\\s*(?:\\]|】)");

    private CitationCleaner() {
    }

    public static String clean(String text) {
        if (text == null || text.isBlank()) {
            return text;
        }
        String cleaned = SUP_BLOCK.matcher(text).replaceAll("");
        cleaned = SUP_TAG.matcher(cleaned).replaceAll("");
        cleaned = BRACKET_CITATION.matcher(cleaned).replaceAll("");
        cleaned = cleaned.replaceAll("[ \\t]+([，。；：！？、,.!?;:])", "$1")
                .replaceAll("[ \\t]+(\\r?\\n)", "$1")
                .replaceAll("(\\r?\\n){3,}", "\n\n");
        return cleaned.trim();
    }
}
