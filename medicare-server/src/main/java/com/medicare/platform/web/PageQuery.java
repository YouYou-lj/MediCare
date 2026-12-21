package com.medicare.platform.web;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/**
 * 分页参数：page 从 0 开始，size 默认 20、上限 {@value #MAX_SIZE}。构造时即归一化，
 * 避免 {@code size=1000000} 这类入参打穿数据库。
 */
@Schema(description = "分页查询参数")
public record PageQuery(

        @Schema(description = "页码，从 0 开始", defaultValue = "0")
        int page,

        @Schema(description = "每页条数，默认 20，最大 100", defaultValue = "20")
        int size
) {

    public static final int DEFAULT_PAGE = 0;
    public static final int DEFAULT_SIZE = 20;
    public static final int MAX_SIZE = 100;

    /** 归一化入参，非法值收敛到安全范围 */
    public PageQuery {
        page = Math.max(page, DEFAULT_PAGE);
        size = size <= 0 ? DEFAULT_SIZE : Math.min(size, MAX_SIZE);
    }

    /** 由可空入参构造（Spring MVC 查询参数可能缺省或传 null） */
    public static PageQuery of(Integer page, Integer size) {
        return new PageQuery(
                page == null ? DEFAULT_PAGE : page,
                size == null ? DEFAULT_SIZE : size
        );
    }

    /** 默认分页（第 0 页、每页 20） */
    public static PageQuery defaults() {
        return new PageQuery(DEFAULT_PAGE, DEFAULT_SIZE);
    }

    /** 数据库偏移量 */
    public long offset() {
        return (long) page * size;
    }

    /** 组装分页响应 */
    public <T> PageResponse<T> toResponse(List<T> items, long total) {
        return PageResponse.of(items, page, size, total);
    }
}
