package com.medicare.clinical.spi;

import java.util.List;

/**
 * 患者档案操作端口（AI 受控操作用）。
 *
 * <p>写操作复用 {@code PatientService}：身份证唯一性校验、审计与页面建档一致。
 */
public interface PatientOperationPort {

    /** 按姓名/身份证/手机号模糊搜索，最多 limit 条。 */
    List<PatientView> search(String keyword, int limit);

    /** 最近建档的 limit 位患者（AI 本地索引增量构建用，不返回给外部模型）。 */
    List<PatientView> listRecent(int limit);

    /** 按 id 查患者；不存在返回 null。 */
    PatientView findById(Long id);

    /** 新建患者档案。 */
    PatientView create(PatientDraft draft);

    /** 局部修改患者档案；null 字段不修改。 */
    PatientView update(Long id, PatientDraft patch);
}
