package com.medicare.clinical.infra;

import com.medicare.clinical.api.RegistrationVO;
import com.medicare.clinical.domain.Registration;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;

public interface RegistrationRepository extends JpaRepository<Registration, Long> {

    long countByPatientId(Long patientId);

    List<Registration> findByPatientIdOrderByCreateTimeDesc(Long patientId);

    /**
     * 查询今日挂号列表 — 4 表 LEFT JOIN 投影。
     * <p>保留全量版本给 AI 业务上下文快照（提示词需要「共 N 条」的真实总数），接口侧只用下面的分页版本；
     * 两段 SQL 的过滤条件必须保持一致，改一处就要同步另一处。
     */
    @Query(value = "SELECT r.id, r.code, r.patient_id AS patientId, r.schedule_id AS scheduleId, s.doctor_id AS doctorId, "
            + "r.reg_time AS regTime, r.status, r.seq_no AS seqNo, r.fee, r.create_time AS createTime, "
            + "p.name AS patientName, d.name AS doctorName, dep.name AS departmentName, s.time_slot AS timeSlot "
            + "FROM registration r "
            + "LEFT JOIN patient p ON r.patient_id = p.id "
            + "LEFT JOIN schedule s ON r.schedule_id = s.id "
            + "LEFT JOIN doctor d ON s.doctor_id = d.id "
            + "LEFT JOIN department dep ON d.department_id = dep.id "
            + "WHERE DATE(r.reg_time) = :date "
            + "AND (:status IS NULL OR r.status = :status) "
            + "ORDER BY r.reg_time DESC",
            nativeQuery = true)
    List<RegistrationVO> findTodayList(@Param("date") LocalDate date, @Param("status") Integer status);

    /**
     * 今日挂号分页查询（接口用）。
     * <p>原生投影必须显式给 countQuery（Spring Data 无法从原生 SQL 派生 count）；
     * ORDER BY 追加 id 兜底，避免同一时刻的挂号在翻页时重复/漏行。count 不 JOIN 患者/医生/科室：
     * 这些 LEFT JOIN 都是多对一，不会放大行数。
     */
    @Query(value = "SELECT r.id, r.code, r.patient_id AS patientId, r.schedule_id AS scheduleId, s.doctor_id AS doctorId, "
            + "r.reg_time AS regTime, r.status, r.seq_no AS seqNo, r.fee, r.create_time AS createTime, "
            + "p.name AS patientName, d.name AS doctorName, dep.name AS departmentName, s.time_slot AS timeSlot "
            + "FROM registration r "
            + "LEFT JOIN patient p ON r.patient_id = p.id "
            + "LEFT JOIN schedule s ON r.schedule_id = s.id "
            + "LEFT JOIN doctor d ON s.doctor_id = d.id "
            + "LEFT JOIN department dep ON d.department_id = dep.id "
            + "WHERE DATE(r.reg_time) = :date "
            + "AND (:status IS NULL OR r.status = :status) "
            + "ORDER BY r.reg_time DESC, r.id DESC",
            countQuery = "SELECT COUNT(*) FROM registration r "
                    + "WHERE DATE(r.reg_time) = :date "
                    + "AND (:status IS NULL OR r.status = :status)",
            nativeQuery = true)
    Page<RegistrationVO> findTodayListPage(@Param("date") LocalDate date,
                                           @Param("status") Integer status,
                                           Pageable pageable);

    /**
     * 按医生查询候诊/就诊中列表
     */
    @Query(value = "SELECT r.id, r.code, r.patient_id AS patientId, r.schedule_id AS scheduleId, s.doctor_id AS doctorId, "
            + "r.reg_time AS regTime, r.status, r.seq_no AS seqNo, r.fee, r.create_time AS createTime, "
            + "p.name AS patientName, d.name AS doctorName, dep.name AS departmentName, s.time_slot AS timeSlot "
            + "FROM registration r "
            + "LEFT JOIN patient p ON r.patient_id = p.id "
            + "LEFT JOIN schedule s ON r.schedule_id = s.id "
            + "LEFT JOIN doctor d ON s.doctor_id = d.id "
            + "LEFT JOIN department dep ON d.department_id = dep.id "
            + "WHERE s.doctor_id = :doctorId AND r.status IN :statuses "
            + "ORDER BY r.seq_no",
            nativeQuery = true)
    List<RegistrationVO> findByDoctorAndStatusIn(@Param("doctorId") Long doctorId, @Param("statuses") List<Integer> statuses);

    /**
     * 叫号 — 状态 0→1
     */
    @Modifying
    @Query("UPDATE Registration r SET r.status = 1 WHERE r.id = :id AND r.status = 0")
    int callPatient(@Param("id") Long id);

    /**
     * 完成就诊 — 状态 1→2
     */
    @Modifying
    @Query("UPDATE Registration r SET r.status = 2 WHERE r.id = :id AND r.status = 1")
    int completeRegistration(@Param("id") Long id);

    /**
     * 取消挂号 — 条件更新，仅候诊(0)/就诊中(1) 可取消；并发取消只有一个能成功，避免双倍回补号源。
     */
    @Modifying
    @Query("UPDATE Registration r SET r.status = 3 WHERE r.id = :id AND r.status IN (0, 1)")
    int cancelRegistration(@Param("id") Long id);

    /**
     * 按排班统计挂号数（用于序号分配）
     */
    @Query("SELECT COUNT(r) FROM Registration r WHERE r.scheduleId = :scheduleId AND r.status <> 3")
    long countByScheduleAndNotCancelled(@Param("scheduleId") Long scheduleId);

    /**
     * 查询某排班下已分配的最大序号（用于新挂号序号衔接，避免取消导致重复）
     */
    @Query("SELECT COALESCE(MAX(r.seqNo), 0) FROM Registration r WHERE r.scheduleId = :scheduleId")
    int findMaxSeqNoByScheduleId(@Param("scheduleId") Long scheduleId);

    /**
     * 按日期范围统计每日挂号数
     */
    @Query(value = "SELECT DATE(r.reg_time) as reg_date, COUNT(*) as cnt FROM registration r WHERE DATE(r.reg_time) >= :startDate GROUP BY DATE(r.reg_time) ORDER BY reg_date",
            nativeQuery = true)
    List<Object[]> countRegByDateRange(@Param("startDate") LocalDate startDate);

    /**
     * 某日挂号总数 — 直接 COUNT，避免为统计数字拉取 4 表 JOIN 全量行。
     */
    @Query(value = "SELECT COUNT(*) FROM registration r WHERE DATE(r.reg_time) = :date", nativeQuery = true)
    long countByDate(@Param("date") LocalDate date);

    /**
     * 某日指定状态挂号数 — 与 {@link #findTodayList} 的日期/状态口径一致。
     */
    @Query(value = "SELECT COUNT(*) FROM registration r WHERE DATE(r.reg_time) = :date AND r.status = :status", nativeQuery = true)
    long countByDateAndStatus(@Param("date") LocalDate date, @Param("status") Integer status);

    /**
     * 按科室统计今日挂号数
     */
    @Query(value = "SELECT dep.name, COUNT(*) FROM registration r "
            + "LEFT JOIN schedule s ON r.schedule_id = s.id "
            + "LEFT JOIN doctor d ON s.doctor_id = d.id "
            + "LEFT JOIN department dep ON d.department_id = dep.id "
            + "WHERE DATE(r.reg_time) = :date "
            + "GROUP BY dep.name",
            nativeQuery = true)
    List<Object[]> countTodayRegByDept(@Param("date") LocalDate date);
    @Query(value = "SELECT r.id, r.code, r.patient_id AS patientId, r.schedule_id AS scheduleId, s.doctor_id AS doctorId, "
            + "r.reg_time AS regTime, r.status, r.seq_no AS seqNo, r.fee, r.create_time AS createTime, "
            + "p.name AS patientName, d.name AS doctorName, dep.name AS departmentName, s.time_slot AS timeSlot "
            + "FROM registration r "
            + "LEFT JOIN patient p ON r.patient_id = p.id "
            + "LEFT JOIN schedule s ON r.schedule_id = s.id "
            + "LEFT JOIN doctor d ON s.doctor_id = d.id "
            + "LEFT JOIN department dep ON d.department_id = dep.id "
            + "WHERE r.patient_id = :patientId "
            + "ORDER BY r.reg_time DESC",
            nativeQuery = true)
    List<RegistrationVO> findByPatientId(@Param("patientId") Long patientId);
}
