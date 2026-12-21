package com.medicare.pharmacy.infra;

import com.medicare.pharmacy.domain.InventoryLog;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface InventoryLogRepository extends JpaRepository<InventoryLog, Long> {

    List<InventoryLog> findByMedicineIdOrderByLogTimeDesc(Long medicineId);

    List<InventoryLog> findAllByOrderByLogTimeDesc();

    /** 分页版本：id 倒序做稳定兜底，避免同一 log_time 的流水翻页重复/漏行 */
    Page<InventoryLog> findAllByOrderByLogTimeDescIdDesc(Pageable pageable);

    Page<InventoryLog> findByMedicineIdOrderByLogTimeDescIdDesc(Long medicineId, Pageable pageable);
}
