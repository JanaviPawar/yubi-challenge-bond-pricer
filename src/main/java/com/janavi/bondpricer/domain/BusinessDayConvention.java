package com.janavi.bondpricer.domain;

import java.time.DayOfWeek;
import java.time.LocalDate;

public enum BusinessDayConvention {
    NONE, FOLLOWING, MODIFIED_FOLLOWING, PRECEDING;

    public LocalDate adjust(LocalDate date, HolidayCalendar calendar) {
        return switch (this) {
            case NONE -> date;
            case FOLLOWING -> roll(date, 1, calendar);
            case PRECEDING -> roll(date, -1, calendar);
            case MODIFIED_FOLLOWING -> {
                LocalDate forward = roll(date, 1, calendar);
                yield forward.getMonth() == date.getMonth() ? forward : roll(date, -1, calendar);
            }
        };
    }

    public static boolean isBusinessDay(LocalDate date, HolidayCalendar calendar) {
        DayOfWeek dow = date.getDayOfWeek();
        return dow != DayOfWeek.SATURDAY && dow != DayOfWeek.SUNDAY && !calendar.isHoliday(date);
    }

    private static LocalDate roll(LocalDate date, int step, HolidayCalendar calendar) {
        LocalDate d = date;
        while (!isBusinessDay(d, calendar)) {
            d = d.plusDays(step);
        }
        return d;
    }
}