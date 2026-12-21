package com.medicare.service;

import com.medicare.clinical.spi.ClinicalStatsQuery;
import com.medicare.clinical.spi.DeptCount;
import com.medicare.clinical.spi.TrendPoint;
import com.medicare.dto.DashboardStats;
import com.medicare.pharmacy.spi.InventoryInsight;
import com.medicare.pharmacy.spi.LowStockItem;
import com.medicare.reporting.spi.StatsCacheInvalidator;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 仪表盘服务 — 聚合统计数据。
 * <p>
 * 首页统计数据访问频繁，使用 Redis 缓存，过期时间由缓存管理器统一控制（默认 5 分钟）。
 * 涉及业务数据变更时（挂号、处方、库存）由对应服务经 {@link StatsCacheInvalidator} 端口清理该缓存。
 * <p>
 * 统计口径来自 {@link ClinicalStatsQuery}/{@link InventoryInsight} 只读端口，
 * 不直接依赖临床/药房实现。
 */
@Service
@RequiredArgsConstructor
public class DashboardService implements StatsCacheInvalidator {

    public static final String DASHBOARD_STATS_CACHE = "dashboard:stats";

    private final ClinicalStatsQuery clinicalStatsQuery;
    private final InventoryInsight inventoryInsight;
    private final CacheManager cacheManager;

    /**
     * 聚合首页全部统计：基础数字 + 趋势 + 分布 + 低库存。
     * 使用 cacheNames + key 组合，便于业务变更时精确清理。
     */
    @Cacheable(value = DASHBOARD_STATS_CACHE, key = "'current'", unless = "#result == null")
    public DashboardStats getDashboardStats() {
        LocalDate today = LocalDate.now();
        LocalDate weekAgo = today.minusDays(6);

        DashboardStats stats = new DashboardStats();

        // 基础统计数字
        stats.setTodayRegCount(clinicalStatsQuery.todayRegistrationCount());
        stats.setWaitingCount(clinicalStatsQuery.todayWaitingCount());
        stats.setStockAlertCount(inventoryInsight.lowStockCount());
        stats.setCompletedCount(clinicalStatsQuery.todayDispensedCount());
        stats.setPendingDispenseCount(clinicalStatsQuery.todayPendingDispenseCount());

        // === 近7日挂号趋势（没有数据的天补0，日期格式与响应字段不变） ===
        List<TrendPoint> trendPoints = clinicalStatsQuery.registrationTrend(weekAgo);
        List<DashboardStats.RegTrendItem> regTrend = new ArrayList<>();
        for (int i = 6; i >= 0; i--) {
            LocalDate date = today.minusDays(i);
            String dateStr = date.toString();
            long count = trendPoints.stream()
                    .filter(point -> point.date().toString().equals(dateStr))
                    .mapToLong(TrendPoint::count)
                    .findFirst()
                    .orElse(0L);
            DashboardStats.RegTrendItem item = new DashboardStats.RegTrendItem();
            item.setDate(dateStr);
            item.setCount(count);
            regTrend.add(item);
        }
        stats.setRegTrend(regTrend);

        // === 科室挂号分布（null 科室名仍显示「未知科室」） ===
        List<DeptCount> deptRegRaw = clinicalStatsQuery.todayRegistrationsByDept();
        List<DashboardStats.DeptRegItem> deptReg = deptRegRaw.stream()
                .map(row -> {
                    DashboardStats.DeptRegItem item = new DashboardStats.DeptRegItem();
                    item.setDeptName(row.departmentName() != null ? row.departmentName() : "未知科室");
                    item.setCount(row.count());
                    return item;
                })
                .collect(Collectors.toList());
        stats.setDeptRegDistribution(deptReg);

        // === 低库存药品 Top5 ===
        List<LowStockItem> lowStockList = inventoryInsight.lowStockTopN(5);
        List<DashboardStats.LowStockItem> lowStockItems = lowStockList.stream()
                .map(m -> {
                    DashboardStats.LowStockItem item = new DashboardStats.LowStockItem();
                    item.setMedicineId(m.medicineId());
                    item.setName(m.name());
                    item.setStock(m.stock());
                    item.setSafetyStock(m.safetyStock());
                    return item;
                })
                .collect(Collectors.toList());
        stats.setLowStockTopN(lowStockItems);

        return stats;
    }

    /**
     * 统计缓存失效端口实现（clinical/pharmacy 写路径只依赖 {@link StatsCacheInvalidator}）。
     */
    @Override
    public void invalidate() {
        // 立即清理一次，避免非事务调用方与测试看到旧值；
        // 若处于事务中，提交后再清一次：提交前并发读可能把尚未提交的旧数据重新写回缓存。
        evictNow();
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    evictNow();
                }
            });
        }
    }

    private void evictNow() {
        Cache cache = cacheManager.getCache(DASHBOARD_STATS_CACHE);
        if (cache != null) {
            cache.evict("current");
        }
    }

    /**
     * 清理仪表盘统计缓存 — 保留旧方法供现有调用点/测试使用，语义与 {@link #invalidate()} 相同。
     */
    @CacheEvict(value = DASHBOARD_STATS_CACHE, key = "'current'")
    public void clearStatsCache() {
        // 仅用于触发缓存清理
    }
}
