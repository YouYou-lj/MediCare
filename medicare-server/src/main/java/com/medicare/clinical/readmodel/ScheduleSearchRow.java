package com.medicare.clinical.readmodel;

import java.time.LocalDate;

/** AI 排班检索的只读投影（别名与 {@code ScheduleRepository.searchForAssistant} 的 SQL 列别名一一对应）。 */
public interface ScheduleSearchRow {

    Long getId();

    String getCode();

    String getDoctorName();

    String getDepartmentName();

    LocalDate getWorkDate();

    String getTimeSlot();

    Integer getTotalSlots();

    Integer getRemainSlots();
}
