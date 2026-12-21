package com.medicare.masterdata.infra;

import com.medicare.entity.Department;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

/**
 * 科室仓储（masterdata 模块自有）—— 同时承担实现与查询入口。
 * <p>
 * 旧 {@code com.medicare.repository.DepartmentRepository} 由历史 controller/service 使用，
 * 迁移完成后本接口是新代码唯一入口；两者接口名不同，Spring Data 的 bean 名不会冲突。
 */
public interface JpaDepartmentRepository extends JpaRepository<Department, Long>,
        JpaSpecificationExecutor<Department> {

    /** 名称是否已存在（唯一键 {@code uk_department_name} 的应用侧预检） */
    boolean existsByName(String name);

    /** 更新场景的名称唯一性预检（排除自身） */
    boolean existsByNameAndIdNot(String name, Long id);

    /**
     * 关键词目录检索（代码/名称/位置/电话），条件下沉数据库并直接分页，避免「取前 N 条再内存过滤」漏结果。
     *
     * @param keyword 已转小写的关键词；空串表示不过滤
     */
    @Query("""
            SELECT d FROM Department d
            WHERE :keyword = ''
               OR LOWER(d.name) LIKE CONCAT('%', :keyword, '%')
               OR LOWER(d.location) LIKE CONCAT('%', :keyword, '%')
               OR LOWER(d.phone) LIKE CONCAT('%', :keyword, '%')
            ORDER BY d.id ASC
            """)
    List<Department> searchByKeyword(@Param("keyword") String keyword, Pageable pageable);
}
