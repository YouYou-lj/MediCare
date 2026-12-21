package com.medicare.clinical.infra;

import com.medicare.clinical.domain.Patient;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface PatientRepository extends JpaRepository<Patient, Long> {

    boolean existsByIdCard(String idCard);
    boolean existsByIdCardAndIdNot(String idCard, Long id);

    Optional<Patient> findByIdCard(String idCard);

    /**
     * 按关键字搜索患者（姓名/身份证/手机号），分页返回。
     * <p>count 由 Spring Data 从 JPQL 派生；排序由调用方 Pageable 指定（id 升序保证翻页稳定）。
     */
    @Query("SELECT p FROM Patient p WHERE p.name LIKE %:keyword% OR p.idCard LIKE %:keyword% OR p.phone LIKE %:keyword%")
    Page<Patient> search(@Param("keyword") String keyword, Pageable pageable);
}
