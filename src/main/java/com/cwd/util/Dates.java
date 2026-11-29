package com.cwd.util;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

/**
 * 班次与日期工具：两班倒，白班 06:00–18:00，夜班 18:00–次日06:00
 * 夜班归属其 18:00 开始当日的日期
 */
public final class Dates {

    public static final String SHIFT_DAY = "DAY";
    public static final String SHIFT_NIGHT = "NIGHT";

    public static final LocalTime DAY_START = LocalTime.of(6, 0);
    public static final LocalTime NIGHT_START = LocalTime.of(18, 0);

    private Dates() {
    }

    /** 当前时间所属班次：返回 [日期, 班次] */
    public static String[] currentShift(LocalDateTime now) {
        LocalDate date = now.toLocalDate();
        LocalTime time = now.toLocalTime();
        if (time.isBefore(DAY_START)) {
            return new String[]{date.minusDays(1).toString(), SHIFT_NIGHT};
        }
        if (time.isBefore(NIGHT_START)) {
            return new String[]{date.toString(), SHIFT_DAY};
        }
        return new String[]{date.toString(), SHIFT_NIGHT};
    }

    /** 该班次的结束时刻 */
    public static LocalDateTime shiftEnd(LocalDate date, String shift) {
        return SHIFT_NIGHT.equals(shift) ? LocalDateTime.of(date.plusDays(1), DAY_START)
                : LocalDateTime.of(date, NIGHT_START);
    }

    /** 上一班次：返回 [日期, 班次] */
    public static String[] prevShift(LocalDate date, String shift) {
        if (SHIFT_NIGHT.equals(shift)) {
            return new String[]{date.toString(), SHIFT_DAY};
        }
        return new String[]{date.minusDays(1).toString(), SHIFT_NIGHT};
    }

    public static String shiftLabel(String shift) {
        return SHIFT_NIGHT.equals(shift) ? "夜班" : "白班";
    }
}
