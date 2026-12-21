package com.medicare.clinical.spi;

/**
 * 科室挂号量。
 *
 * @param departmentName 科室名（可能为 null）
 * @param count          今日挂号量
 */
public record DeptCount(String departmentName, long count) {
}
