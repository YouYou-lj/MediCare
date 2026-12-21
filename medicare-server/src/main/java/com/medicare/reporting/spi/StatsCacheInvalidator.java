package com.medicare.reporting.spi;

/**
 * 统计缓存失效端口（reporting 方向）。
 * <p>
 * 临床/药房等业务写路径只负责「通知统计缓存失效」，不依赖仪表盘实现；
 * 实现由 {@code service.DashboardService} 提供。
 */
public interface StatsCacheInvalidator {

    /** 使首页统计缓存失效（同步语义：调用返回后缓存已清） */
    void invalidate();
}
