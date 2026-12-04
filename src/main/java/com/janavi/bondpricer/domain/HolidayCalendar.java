package com.janavi.bondpricer.domain;

import java.time.LocalDate;
import java.util.Set;

/** Holidays only; weekends are handled by BusinessDayConvention. */
@FunctionalInterface
public interface HolidayCalendar {

    boolean isHoliday(LocalDate date);

    HolidayCalendar NO_HOLIDAYS = date -> false;

    static HolidayCalendar of(Set<LocalDate> holidays) {
        Set<LocalDate> copy = Set.copyOf(holidays);
        return copy::contains;
    }
}