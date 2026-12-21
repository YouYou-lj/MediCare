package com.medicare.pharmacy.infra;

import com.medicare.pharmacy.domain.Medicine;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface MedicineRepository extends JpaRepository<Medicine, Long> {

    /** 启用药品分页（count 由派生查询自动生成；排序由 Pageable 指定） */
    Page<Medicine> findByStatus(Integer status, Pageable pageable);

    List<Medicine> findByStatus(Integer status);

    /**
     * 安全扣减库存 — WHERE stock >= :qty 防止库存负数
     * @return 影响行数，0 表示库存不足
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE Medicine m SET m.stock = m.stock - :qty WHERE m.id = :id AND m.stock >= :qty")
    int safeDecrementStock(@Param("id") Long id, @Param("qty") Integer qty);

    /**
     * 原子增加库存（退药回补）—— 不做「查-改-写」，避免并发丢失更新。
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE Medicine m SET m.stock = m.stock + :qty WHERE m.id = :id")
    int increaseStock(@Param("id") Long id, @Param("qty") Integer qty);

    /**
     * 原子入库：库存增量与最近入库时间在同一条 UPDATE 内完成，不做「查-改-写」，避免并发丢失更新。
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE Medicine m SET m.stock = m.stock + :qty, m.lastStockInTime = :now WHERE m.id = :id")
    int stockIn(@Param("id") Long id, @Param("qty") Integer qty,
                @Param("now") java.time.LocalDateTime now);

    /**
     * 低库存预警分页（count 由 JPQL 派生）
     */
    @Query("SELECT m FROM Medicine m WHERE m.stock <= m.safetyStock AND m.status = 1")
    Page<Medicine> findLowStockMedicines(Pageable pageable);

    /**
     * 低库存总数（AI 业务上下文统计用，避免为了拿个数把全表查回来）
     */
    @Query("SELECT COUNT(m) FROM Medicine m WHERE m.stock <= m.safetyStock AND m.status = 1")
    long countLowStockMedicines();

    /**
     * 低库存药品 TopN（按库存缺口排序）—— 通过 Pageable 真正限制行数。
     */
    @Query("SELECT m FROM Medicine m WHERE m.stock <= m.safetyStock AND m.status = 1 ORDER BY (m.safetyStock - m.stock) DESC")
    List<Medicine> findLowStockTopN(Pageable pageable);

    /**
     * 按关键字搜索（名称/拼音码），分页（count 由 JPQL 派生）
     */
    @Query("SELECT m FROM Medicine m WHERE m.status = 1 AND (m.name LIKE %:keyword% OR m.pinyinCode LIKE %:keyword%)")
    Page<Medicine> searchByKeyword(@Param("keyword") String keyword, Pageable pageable);

    boolean existsByNameAndSpec(String name, String spec);
    boolean existsByNameAndSpecAndIdNot(String name, String spec, Long id);
}
