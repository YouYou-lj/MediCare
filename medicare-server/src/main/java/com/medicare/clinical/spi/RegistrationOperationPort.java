package com.medicare.clinical.spi;

import java.time.LocalDate;
import java.util.List;

/**
 * 挂号查询与状态操作端口（AI 受控操作用）。
 *
 * <p>叫号/完成/退号复用 {@code RegistrationService} 的状态机与审计；
 * 退号只对管理员开放（与 {@code RegistrationController} 的 DELETE 权限一致）。
 */
public interface RegistrationOperationPort {

    /** 按日期/患者关键字/状态查询挂号，最多 limit 条；date 为空表示今日。 */
    List<RegistrationView> search(LocalDate date, String patientKeyword, Integer status, int limit);

    /** 按 id 查挂号；不存在返回 null。 */
    RegistrationView findById(Long id);

    /** 叫号（候诊 → 就诊中）。 */
    void call(Long registrationId);

    /** 完成接诊（就诊中 → 已完成）。 */
    void complete(Long registrationId);

    /** 退号（释放号源）。 */
    void cancel(Long registrationId);
}
