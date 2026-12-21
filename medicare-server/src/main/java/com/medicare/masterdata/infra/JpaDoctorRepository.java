package com.medicare.masterdata.infra;

import com.medicare.entity.Doctor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

/**
 * 医生仓储（masterdata 模块自有）。
 * <p>
 * 旧 {@code com.medicare.repository.DoctorRepository} 仍被 Schedule/Prescription 等历史服务引用，
 * 本接口只服务新 masterdata 代码；两者接口名不同，bean 名不冲突。
 */
public interface JpaDoctorRepository extends JpaRepository<Doctor, Long>,
        JpaSpecificationExecutor<Doctor> {

    /** 科室下是否还有医生（删除科室前的应用侧守卫） */
    boolean existsByDepartmentId(Long departmentId);

    /** 医生是否存在且处于可排班状态 */
    boolean existsByIdAndStatus(Long doctorId, Integer status);

    /**
     * 关键词医生检索（姓名/职称/所属科室名称），条件下沉数据库并直接分页。
     *
     * @param keyword 已转小写的关键词；空串表示不过滤
     */
    @Query("""
            SELECT d FROM Doctor d
            WHERE :keyword = ''
               OR LOWER(d.name) LIKE CONCAT('%', :keyword, '%')
               OR LOWER(d.title) LIKE CONCAT('%', :keyword, '%')
               OR d.departmentId IN (
                   SELECT dep.id FROM Department dep
                   WHERE LOWER(dep.name) LIKE CONCAT('%', :keyword, '%')
               )
            ORDER BY d.id ASC
            """)
    List<Doctor> searchByKeyword(@Param("keyword") String keyword, Pageable pageable);
}
