package com.medicare.pharmacy.domain;

import jakarta.persistence.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 药品实体
 */
@Data
@Entity
@Table(name = "medicine")
public class Medicine {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(length = 32, unique = true)
    private String code;

    @Column(nullable = false, length = 100)
    private String name;

    @Column(length = 100)
    private String spec;

    @Column(length = 20)
    private String unit;

    @Column(nullable = false)
    private Integer stock = 0;

    @Column(name = "safety_stock", nullable = false)
    private Integer safetyStock = 10;

    @Column(name = "expiry_date")
    private LocalDate expiryDate;

    @Column(name = "batch_no", length = 50)
    private String batchNo;

    /**
     * 最近一次采购入库时间。
     * <p>只在 {@code MedicineService.stockIn} 写入；退药回补（库存增加）不覆盖采购入库时间，
     * 避免「退药」被误认为最近一次采购入库。列表/详情/AI 查询直接读取本列，不再聚合流水。
     */
    @Column(name = "last_stock_in_time")
    private LocalDateTime lastStockInTime;

    @Column(name = "pinyin_code", length = 50)
    private String pinyinCode;

    @Column(precision = 10, scale = 2)
    private BigDecimal price = BigDecimal.ZERO;

    @Column(length = 200)
    private String manufacturer;

    @Column(nullable = false)
    private Integer status = 1;

    @Column(name = "create_time", updatable = false, insertable = false)
    private LocalDateTime createTime;

    @Column(name = "update_time", insertable = false, updatable = false)
    private LocalDateTime updateTime;
}
