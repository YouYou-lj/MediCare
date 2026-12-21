package com.medicare.clinical.spi;

import java.time.LocalDate;

/**
 * 挂号趋势点。
 *
 * @param date  日期
 * @param count 当日挂号量
 */
public record TrendPoint(LocalDate date, long count) {
}
