package com.medicare.clinical.infra;

import com.medicare.clinical.api.ScheduleVO;
import com.medicare.clinical.domain.Schedule;
import com.medicare.clinical.readmodel.ScheduleSearchRow;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;

public interface ScheduleRepository extends JpaRepository<Schedule, Long> {

    /**
     * 原子扣减号源 — WHERE remain_slots > 0 防止超卖
     * @return 影响行数，0 表示号源不足
     */
    @Modifying
    @Query("UPDATE Schedule s SET s.remainSlots = s.remainSlots - 1 WHERE s.id = :id AND s.remainSlots > 0")
    int decrementRemain(@Param("id") Long id);

    /**
     * 原子回增号源（取消挂号时）
     */
    @Modifying
    @Query("UPDATE Schedule s SET s.remainSlots = s.remainSlots + 1 WHERE s.id = :id AND s.remainSlots < s.totalSlots")
    int incrementRemain(@Param("id") Long id);

    /** 排班修改时对行加写锁（自赋值 UPDATE 触发悲观行锁），与原子扣减/回补串行化，防止剩余号源被旧值覆盖 */
    @Modifying
    @Query("UPDATE Schedule s SET s.remainSlots = s.remainSlots WHERE s.id = :id")
    int lockForUpdate(@Param("id") Long id);

    /**
     * 查询排班列表（带医生+科室名称），分页。
     * <p>原生投影必须显式 countQuery；count 保留 doctor JOIN（deptId 过滤条件在 doctor 上），
     * 但不 JOIN department（多对一，不放大行数）。ORDER BY 追加 id 兜底保证翻页稳定。
     */
    @Query(value = "SELECT s.id, s.code, s.doctor_id AS doctorId, s.work_date AS workDate, s.time_slot AS timeSlot, "
            + "s.total_slots AS totalSlots, s.remain_slots AS remainSlots, s.create_time AS createTime, "
            + "d.name AS doctorName, dep.name AS departmentName "
            + "FROM schedule s LEFT JOIN doctor d ON s.doctor_id = d.id "
            + "LEFT JOIN department dep ON d.department_id = dep.id "
            + "WHERE (:date IS NULL OR s.work_date = :date) "
            + "AND (:deptId IS NULL OR d.department_id = :deptId) "
            + "ORDER BY s.work_date, s.time_slot, s.id",
            countQuery = "SELECT COUNT(*) FROM schedule s LEFT JOIN doctor d ON s.doctor_id = d.id "
                    + "WHERE (:date IS NULL OR s.work_date = :date) "
                    + "AND (:deptId IS NULL OR d.department_id = :deptId)",
            nativeQuery = true)
    Page<ScheduleVO> findScheduleVOList(@Param("date") LocalDate date,
                                        @Param("deptId") Long deptId,
                                        Pageable pageable);

    /**
     * 查询可用号源（剩余 > 0），分页。count 条件与主查询一致（含 remain_slots > 0）。
     */
    @Query(value = "SELECT s.id, s.code, s.doctor_id AS doctorId, s.work_date AS workDate, s.time_slot AS timeSlot, "
            + "s.total_slots AS totalSlots, s.remain_slots AS remainSlots, s.create_time AS createTime, "
            + "d.name AS doctorName, dep.name AS departmentName "
            + "FROM schedule s LEFT JOIN doctor d ON s.doctor_id = d.id "
            + "LEFT JOIN department dep ON d.department_id = dep.id "
            + "WHERE s.remain_slots > 0 "
            + "AND (:date IS NULL OR s.work_date = :date) "
            + "AND (:deptId IS NULL OR d.department_id = :deptId) "
            + "ORDER BY s.work_date, s.time_slot, s.id",
            countQuery = "SELECT COUNT(*) FROM schedule s LEFT JOIN doctor d ON s.doctor_id = d.id "
                    + "WHERE s.remain_slots > 0 "
                    + "AND (:date IS NULL OR s.work_date = :date) "
                    + "AND (:deptId IS NULL OR d.department_id = :deptId)",
            nativeQuery = true)
    Page<ScheduleVO> findAvailableSchedules(@Param("date") LocalDate date,
                                            @Param("deptId") Long deptId,
                                            Pageable pageable);

    /**
     * 查询某天某医生已有几条排班（用于序号分配）
     */
    @Query("SELECT COUNT(s) FROM Schedule s WHERE s.doctorId = :doctorId AND s.workDate = :date")
    long countByDoctorAndDate(@Param("doctorId") Long doctorId, @Param("date") LocalDate date);

    /**
     * AI 排班检索：日期与科室名称在数据库侧过滤并直接 LIMIT，避免「先取前 N 条再内存过滤」漏项。
     *
     * @param date    可为 null，表示不限日期
     * @param keyword 已 trim + 小写的科室名称关键词；空串表示不过滤
     */
    @Query(value = """
            SELECT s.id, s.code, d.name AS doctorName, dep.name AS departmentName,
                   s.work_date AS workDate, s.time_slot AS timeSlot,
                   s.total_slots AS totalSlots, s.remain_slots AS remainSlots
            FROM schedule s
            LEFT JOIN doctor d ON s.doctor_id = d.id
            LEFT JOIN department dep ON d.department_id = dep.id
            WHERE (:date IS NULL OR s.work_date = :date)
              AND (:keyword = '' OR LOWER(COALESCE(dep.name, '')) LIKE CONCAT('%', :keyword, '%'))
            ORDER BY s.work_date ASC, s.time_slot ASC, s.id ASC
            LIMIT :limit
            """, nativeQuery = true)
    List<ScheduleSearchRow> searchForAssistant(@Param("date") LocalDate date,
                                               @Param("keyword") String keyword,
                                               @Param("limit") int limit);

}
