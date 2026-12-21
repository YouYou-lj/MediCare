package com.medicare.masterdata.spi;

import java.util.List;

/**
 * 基础数据只读查询端口（AI 查询动作：科室、医生）。
 *
 * <p>只读；科室/医生维护仍由基础数据页面完成（写接口只对管理员开放）。
 */
public interface MasterDataQueryPort {

    /** 按名称/位置/电话模糊查询科室，最多 limit 条。 */
    List<DepartmentView> searchDepartments(String keyword, int limit);

    /** 按医生姓名/职称/科室名称模糊查询医生，最多 limit 条。 */
    List<DoctorView> searchDoctors(String keyword, int limit);

    record DepartmentView(
            Long id,
            String code,
            String name,
            String location,
            String phone,
            Integer status
    ) {
    }

    record DoctorView(
            Long id,
            String code,
            String name,
            String departmentName,
            String title,
            Integer status
    ) {
    }
}
