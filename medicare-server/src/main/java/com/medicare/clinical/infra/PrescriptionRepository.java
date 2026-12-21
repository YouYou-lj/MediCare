package com.medicare.clinical.infra;

import com.medicare.clinical.api.PrescriptionListVO;
import com.medicare.clinical.api.PrescriptionVO;
import com.medicare.clinical.domain.Prescription;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface PrescriptionRepository extends JpaRepository<Prescription, Long> {

    long countByPatientId(Long patientId);

    /**
     * 按病历取**最近一张**处方（id 最大）。
     * <p>
     * 一个病历可有多张处方（复诊/历史），旧的 {@code Optional<Prescription> findByRecordId}
     * 命中多条会抛 500，已删除；本方法保证单条。
     */
    Optional<Prescription> findTopByRecordIdOrderByIdDesc(Long recordId);

    /** 病历是否已关联处方（删除病历时 409 守卫；多条处方场景下不能用 findByRecordId 判断） */
    boolean existsByRecordId(Long recordId);

    List<Prescription> findByPatientIdOrderByCreateTimeDesc(Long patientId);

    List<Prescription> findByStatus(Integer status);

    /**
     * 处方列表（3 表 LEFT JOIN 投影），分页。
     * <p>原生投影需显式 countQuery；count 不 JOIN 患者/医生（多对一不会放大行数）。
     * ORDER BY 追加 id 兜底，避免同一 create_time 的处方翻页重复/漏行。
     */
    @Query(value = "SELECT p.id, p.code, p.record_id AS recordId, p.patient_id AS patientId, p.doctor_id AS doctorId, "
            + "p.total_amount AS totalAmount, p.status, p.create_time AS createTime, "
            + "pat.name AS patientName, doc.name AS doctorName "
            + "FROM prescription p "
            + "LEFT JOIN patient pat ON p.patient_id = pat.id "
            + "LEFT JOIN doctor doc ON p.doctor_id = doc.id "
            + "WHERE (:patientId IS NULL OR p.patient_id = :patientId) "
            + "AND (:today IS NULL OR DATE(p.create_time) = :today) "
            + "ORDER BY p.create_time DESC, p.id DESC",
            countQuery = "SELECT COUNT(*) FROM prescription p "
                    + "WHERE (:patientId IS NULL OR p.patient_id = :patientId) "
                    + "AND (:today IS NULL OR DATE(p.create_time) = :today)",
            nativeQuery = true)
    Page<PrescriptionListVO> findPrescriptionVOList(@Param("patientId") Long patientId,
                                                    @Param("today") LocalDate today,
                                                    Pageable pageable);

    /**
     * 取药 — 状态改为已取药(2)
     */
    @Modifying
    @Query("UPDATE Prescription p SET p.status = 2 WHERE p.id = :id AND p.status IN (0, 1)")
    int dispense(@Param("id") Long id);

    /**
     * 退药 — 仅已取药(2) → 已退药(4)；affected=0 表示不是已取药状态。
     */
    @Modifying
    @Query("UPDATE Prescription p SET p.status = 4 WHERE p.id = :id AND p.status = 2")
    int returnPrescription(@Param("id") Long id);

    /**
     * 作废 — 状态改为已作废(3)
     */
    @Modifying
    @Query("UPDATE Prescription p SET p.status = 3 WHERE p.id = :id AND p.status IN (0, 1)")
    int cancel(@Param("id") Long id);

    /**
     * 查询待取药处方数（今日创建且未取药）
     */
    @Query("SELECT COUNT(p) FROM Prescription p WHERE p.status IN (0, 1) AND DATE(p.createTime) = :today")
    long countPendingDispenseToday(@Param("today") LocalDate today);

    /**
     * 今日已完成就诊数
     */
    @Query("SELECT COUNT(p) FROM Prescription p WHERE p.status = 2 AND DATE(p.createTime) = :today")
    long countDispensedToday(@Param("today") LocalDate today);
    List<Prescription> findByDoctorIdOrderByCreateTimeDesc(Long doctorId);
}
