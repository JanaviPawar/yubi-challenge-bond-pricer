package com.janavi.bondpricer.schedule;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.janavi.bondpricer.daycount.DayCount;
import com.janavi.bondpricer.domain.Bond;
import com.janavi.bondpricer.domain.BusinessDayConvention;
import com.janavi.bondpricer.domain.CashFlow;
import com.janavi.bondpricer.domain.Frequency;
import com.janavi.bondpricer.domain.HolidayCalendar;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class EndOfMonthTest {

    private static Bond bond(Frequency f, LocalDate issue, LocalDate maturity, boolean eom) {
        return new Bond(new BigDecimal("1000"), new BigDecimal("0.06"), f, issue, maturity,
                DayCount.THIRTY_360, BusinessDayConvention.NONE, eom);
    }

    private static List<LocalDate> ends(List<CashFlow> cfs) {
        return cfs.stream().map(CashFlow::accrualEnd).toList();
    }

    @Test
    void flagKeepsEveryPeriodEndOnTheLastDayOfItsMonth() {
        List<CashFlow> cfs = ScheduleGenerator.generate(
                bond(Frequency.SEMI_ANNUAL, LocalDate.of(2024, 8, 31), LocalDate.of(2026, 2, 28), true),
                HolidayCalendar.NO_HOLIDAYS);
        assertEquals(List.of(LocalDate.of(2025, 2, 28), LocalDate.of(2025, 8, 31), LocalDate.of(2026, 2, 28)),
                ends(cfs));
        cfs.forEach(cf -> assertEquals(0, new BigDecimal("30").compareTo(cf.coupon())));
    }

    @Test
    void withoutFlagTheOldBehaviourIsUnchanged() {
        List<CashFlow> cfs = ScheduleGenerator.generate(
                bond(Frequency.SEMI_ANNUAL, LocalDate.of(2024, 8, 31), LocalDate.of(2026, 2, 28), false),
                HolidayCalendar.NO_HOLIDAYS);
        assertEquals(List.of(LocalDate.of(2025, 2, 28), LocalDate.of(2025, 8, 28), LocalDate.of(2026, 2, 28)),
                ends(cfs));
        assertTrue(cfs.get(0).coupon().compareTo(new BigDecimal("30")) < 0); // the short stub the flag removes
    }

    @Test
    void flagIsIgnoredWhenMaturityIsNotAMonthEnd() {
        LocalDate issue = LocalDate.of(2024, 8, 27);
        LocalDate maturity = LocalDate.of(2026, 2, 27);
        assertEquals(
                ScheduleGenerator.generate(bond(Frequency.SEMI_ANNUAL, issue, maturity, false), HolidayCalendar.NO_HOLIDAYS),
                ScheduleGenerator.generate(bond(Frequency.SEMI_ANNUAL, issue, maturity, true), HolidayCalendar.NO_HOLIDAYS));
    }

    @Test
    void quarterlyScheduleEndingOnLeapFebruary() {
        List<CashFlow> cfs = ScheduleGenerator.generate(
                bond(Frequency.QUARTERLY, LocalDate.of(2023, 5, 31), LocalDate.of(2024, 2, 29), true),
                HolidayCalendar.NO_HOLIDAYS);
        assertEquals(List.of(LocalDate.of(2023, 8, 31), LocalDate.of(2023, 11, 30), LocalDate.of(2024, 2, 29)),
                ends(cfs));
        cfs.forEach(cf -> assertEquals(0, new BigDecimal("15").compareTo(cf.coupon())));
    }
}