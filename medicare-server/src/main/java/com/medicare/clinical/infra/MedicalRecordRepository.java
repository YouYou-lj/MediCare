package com.medicare.clinical.infra;

import com.medicare.clinical.api.MedicalRecordVO;
import com.medicare.clinical.domain.MedicalRecord;
import com.medicare.clinical.readmodel.RecordSearchRow;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface MedicalRecordRepository extends JpaRepository<MedicalRecord, Long> {

    long countByPatientId(Long patientId);

    Optional<MedicalRecord> findByRegistrationId(Long registrationId);

    List<MedicalRecord> findByPatientIdOrderByCreateTimeDesc(Long patientId);

    /**
     * 查询病历列表（带患者+医生名称），分页。
     * <p>原生投影需显式 countQuery；count 不加患者/医生 JOIN（多对一不会放大行数）。
     * ORDER BY 追加 id 兜底，避免同一 create_time 的记录翻页重复/漏行。
     */
    @Query(value = "SELECT mr.id, mr.code, mr.registration_id AS registrationId, mr.patient_id AS patientId, "
            + "mr.doctor_id AS doctorId, mr.chief_complaint AS chiefComplaint, mr.present_illness AS presentIllness, "
            + "mr.past_history AS pastHistory, mr.physical_exam AS physicalExam, mr.diagnosis, mr.advice, "
            + "mr.create_time AS createTime, "
            + "p.name AS patientName, d.name AS doctorName "
            + "FROM medical_record mr "
            + "LEFT JOIN patient p ON mr.patient_id = p.id "
            + "LEFT JOIN doctor d ON mr.doctor_id = d.id "
            + "WHERE (:patientId IS NULL OR mr.patient_id = :patientId) "
            + "AND (:registrationId IS NULL OR mr.registration_id = :registrationId) "
            + "ORDER BY mr.create_time DESC, mr.id DESC",
            countQuery = "SELECT COUNT(*) FROM medical_record mr "
                    + "WHERE (:patientId IS NULL OR mr.patient_id = :patientId) "
                    + "AND (:registrationId IS NULL OR mr.registration_id = :registrationId)",
            nativeQuery = true)
    Page<MedicalRecordVO> findRecordVOList(@Param("patientId") Long patientId,
                                           @Param("registrationId") Long registrationId,
                                           Pageable pageable);

    /**
     * 按挂号ID查询病历详情
     */
    @Query(value = "SELECT mr.id, mr.code, mr.registration_id AS registrationId, mr.patient_id AS patientId, "
            + "mr.doctor_id AS doctorId, mr.chief_complaint AS chiefComplaint, mr.present_illness AS presentIllness, "
            + "mr.past_history AS pastHistory, mr.physical_exam AS physicalExam, mr.diagnosis, mr.advice, "
            + "mr.create_time AS createTime, "
            + "p.name AS patientName, d.name AS doctorName "
            + "FROM medical_record mr "
            + "LEFT JOIN patient p ON mr.patient_id = p.id "
            + "LEFT JOIN doctor d ON mr.doctor_id = d.id "
            + "WHERE mr.registration_id = :registrationId",
            nativeQuery = true)
    MedicalRecordVO findRecordVOByRegistrationId(@Param("registrationId") Long registrationId);

    /**
     * 按ID查询病历详情（带患者+医生名称）
     */
    @Query(value = "SELECT mr.id, mr.code, mr.registration_id AS registrationId, mr.patient_id AS patientId, "
            + "mr.doctor_id AS doctorId, mr.chief_complaint AS chiefComplaint, mr.present_illness AS presentIllness, "
            + "mr.past_history AS pastHistory, mr.physical_exam AS physicalExam, mr.diagnosis, mr.advice, "
            + "mr.create_time AS createTime, "
            + "p.name AS patientName, d.name AS doctorName "
            + "FROM medical_record mr "
            + "LEFT JOIN patient p ON mr.patient_id = p.id "
            + "LEFT JOIN doctor d ON mr.doctor_id = d.id "
            + "WHERE mr.id = :id",
            nativeQuery = true)
    MedicalRecordVO findRecordVOById(@Param("id") Long id);

    /**
     * AI 病历检索：关键词（诊断/主诉/医嘱/患者姓名/医生姓名）在数据库侧过滤并直接 LIMIT，
     * 避免「先取最新 N 条再内存过滤」漏掉更早的匹配项。仅只读查询，不改变业务状态。
     *
     * @param keyword 已 trim + 小写的关键词；空串表示不过滤
     */
    @Query(value = """
            SELECT mr.id, mr.code, p.name AS patientName, d.name AS doctorName,
                   mr.chief_complaint AS chiefComplaint, mr.diagnosis, mr.advice,
                   mr.create_time AS createTime
            FROM medical_record mr
            LEFT JOIN patient p ON mr.patient_id = p.id
            LEFT JOIN doctor d ON mr.doctor_id = d.id
            WHERE :keyword = ''
               OR LOWER(COALESCE(mr.diagnosis, '')) LIKE CONCAT('%', :keyword, '%')
               OR LOWER(COALESCE(mr.chief_complaint, '')) LIKE CONCAT('%', :keyword, '%')
               OR LOWER(COALESCE(mr.advice, '')) LIKE CONCAT('%', :keyword, '%')
               OR LOWER(COALESCE(p.name, '')) LIKE CONCAT('%', :keyword, '%')
               OR LOWER(COALESCE(d.name, '')) LIKE CONCAT('%', :keyword, '%')
            ORDER BY mr.create_time DESC, mr.id DESC
            LIMIT :limit
            """, nativeQuery = true)
    List<RecordSearchRow> searchForAssistant(@Param("keyword") String keyword, @Param("limit") int limit);

}
