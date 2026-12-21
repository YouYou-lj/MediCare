package com.medicare.platform.web;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/**
 * 统一分页响应。{@code items} 永不为 null；{@code totalPages} 由 total/size 推导，调用方不要自己算。
 */
@Schema(description = "统一分页响应")
public record PageResponse<T>(

        @Schema(description = "当前页数据，空结果为空集合")
        List<T> items,

        @Schema(description = "当前页码，从 0 开始", example = "0")
        int page,

        @Schema(description = "每页条数", example = "20")
        int size,

        @Schema(description = "总条数", example = "0")
        long total,

        @Schema(description = "总页数", example = "0")
        int totalPages
) {

    /** 构造时兜底空集合，保证 {@code items != null} */
    public PageResponse {
        items = items == null ? List.of() : List.copyOf(items);
        page = Math.max(page, PageQuery.DEFAULT_PAGE);
        size = size <= 0 ? PageQuery.DEFAULT_SIZE : size;
        total = Math.max(total, 0L);
        totalPages = total == 0 ? 0 : (int) ((total + size - 1) / size);
    }

    /** 由分页结果组装 */
    public static <T> PageResponse<T> of(List<T> items, int page, int size, long total) {
        return new PageResponse<>(items, page, size, total, 0);
    }

    /** 由查询参数与分页结果组装 */
    public static <T> PageResponse<T> of(PageQuery query, List<T> items, long total) {
        PageQuery q = query == null ? PageQuery.defaults() : query;
        return new PageResponse<>(items, q.page(), q.size(), total, 0);
    }

    /** 空页 */
    public static <T> PageResponse<T> empty(PageQuery query) {
        return of(query, List.of(), 0L);
    }
}
