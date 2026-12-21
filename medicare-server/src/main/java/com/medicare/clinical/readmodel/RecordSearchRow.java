package com.medicare.clinical.readmodel;

import java.time.LocalDateTime;

/** AI 病历检索的只读投影（别名与 {@code MedicalRecordRepository.searchForAssistant} 的 SQL 列别名一一对应）。 */
public interface RecordSearchRow {

    Long getId();

    String getCode();

    String getPatientName();

    String getDoctorName();

    String getChiefComplaint();

    String getDiagnosis();

    String getAdvice();

    LocalDateTime getCreateTime();
}
