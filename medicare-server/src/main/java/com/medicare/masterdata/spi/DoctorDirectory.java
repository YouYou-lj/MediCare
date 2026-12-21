package com.medicare.masterdata.spi;

/**
 * 医生目录只读端口（masterdata 定义）。
 * <p>
 * 临床排班只需要「医生是否存在且可排班（在职）」，不应直接依赖 masterdata 的仓储实现。
 */
public interface DoctorDirectory {

    /** @return 医生存在且处于在职状态 */
    boolean exists(Long doctorId);

    /** @return 医生记录是否存在（不要求在职，用于账号绑定等历史引用校验） */
    boolean existsAny(Long doctorId);
}
