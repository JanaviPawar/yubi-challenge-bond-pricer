package com.janavi.bondpricer.schedule;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.janavi.bondpricer.daycount.DayCount;
import com.janavi.bondpricer.domain.Bond;
import com.janavi.bondpricer.domain.BusinessDayConvention;
import com.janavi.bondpricer.domain.CashFlow;
import com.janavi.bondpricer.domain.Frequency;
import com.janavi.bondpricer.domain.HolidayCalendar;
import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.time.api.Dates;
import org.junit.jupiter.api.Test;

class ScheduleGeneratorTest {

    private static final BigDecimal FACE = new BigDecimal("1000");

    private static Bond bond(String rate, Frequency f, LocalDate issue, LocalDate maturity,
                             BusinessDayConvention bdc) {
        return new Bond(FACE, new BigDecimal(rate), f, issue, maturity, DayCount.THIRTY_360, bdc);
    }

    private static void assertNumEquals(String expected, BigDecimal actual) {
        assertEquals(0, new BigDecimal(expected).compareTo(actual), "expected " + expected + " but was " + actual);
    }

    // ---------- golden tests ----------

    @Test
    void regularSemiAnnualSchedule() {
        Bond b = bond("0.06", Frequency.SEMI_ANNUAL, LocalDate.of(2024, 1, 15),
                LocalDate.of(2026, 1, 15), BusinessDayConvention.NONE);
        List<CashFlow> cfs = ScheduleGenerator.generate(b, HolidayCalendar.NO_HOLIDAYS);

        assertEquals(List.of(
                LocalDate.of(2024, 7, 15), LocalDate.of(2025, 1, 15),
                LocalDate.of(2025, 7, 15), LocalDate.of(2026, 1, 15)),
                cfs.stream().map(CashFlow::paymentDate).toList());
        cfs.forEach(cf -> assertNumEquals("30", cf.coupon()));
        assertNumEquals("0", cfs.get(0).principal());
        assertNumEquals("1000", cfs.get(3).principal());
    }

    @Test
    void shortFirstCouponIsProratedByActualDays() {
        // stub 2024-03-01 -> 2024-07-15 = 136 days; full period 2024-01-15 -> 2024-07-15 = 182 days
        Bond b = bond("0.06", Frequency.SEMI_ANNUAL, LocalDate.of(2024, 3, 1),
                LocalDate.of(2026, 1, 15), BusinessDayConvention.NONE);
        List<CashFlow> cfs = ScheduleGenerator.generate(b, HolidayCalendar.NO_HOLIDAYS);

        assertEquals(4, cfs.size());
        assertEquals(LocalDate.of(2024, 3, 1), cfs.get(0).accrualStart());
        assertEquals(22.4175824176, cfs.get(0).coupon().doubleValue(), 1e-9); // 30 * 136 / 182
        assertNumEquals("30", cfs.get(1).coupon());
    }

    @Test
    void endOfMonthDatesAnchorToMaturityDay() {
        Bond b = bond("0.05", Frequency.SEMI_ANNUAL, LocalDate.of(2024, 8, 31),
                LocalDate.of(2025, 8, 31), BusinessDayConvention.NONE);
        List<CashFlow> cfs = ScheduleGenerator.generate(b, HolidayCalendar.NO_HOLIDAYS);

        assertEquals(List.of(LocalDate.of(2025, 2, 28), LocalDate.of(2025, 8, 31)),
                cfs.stream().map(CashFlow::accrualEnd).toList());
        assertNumEquals("25", cfs.get(0).coupon()); // regular, not a stub
    }

    @Test
    void businessDayRolling() {
        LocalDate sat = LocalDate.of(2026, 1, 17);
        LocalDate monthEnd = LocalDate.of(2026, 1, 31); // also a Saturday
        HolidayCalendar none = HolidayCalendar.NO_HOLIDAYS;

        assertEquals(sat, BusinessDayConvention.NONE.adjust(sat, none));
        assertEquals(LocalDate.of(2026, 1, 19), BusinessDayConvention.FOLLOWING.adjust(sat, none));
        assertEquals(LocalDate.of(2026, 1, 16), BusinessDayConvention.PRECEDING.adjust(sat, none));
        assertEquals(LocalDate.of(2026, 2, 2), BusinessDayConvention.FOLLOWING.adjust(monthEnd, none));
        assertEquals(LocalDate.of(2026, 1, 30), BusinessDayConvention.MODIFIED_FOLLOWING.adjust(monthEnd, none));
    }

    @Test
    void holidaysAreSkipped() {
        HolidayCalendar cal = HolidayCalendar.of(Set.of(LocalDate.of(2026, 1, 19)));
        assertEquals(LocalDate.of(2026, 1, 20),
                BusinessDayConvention.FOLLOWING.adjust(LocalDate.of(2026, 1, 17), cal));
    }

    @Test
    void paymentDateIsAdjustedButAccrualDateIsNot() {
        Bond b = bond("0.06", Frequency.SEMI_ANNUAL, LocalDate.of(2025, 1, 17),
                LocalDate.of(2026, 1, 17), BusinessDayConvention.FOLLOWING);
        CashFlow last = ScheduleGenerator.generate(b, HolidayCalendar.NO_HOLIDAYS).get(1);

        assertEquals(LocalDate.of(2026, 1, 17), last.accrualEnd());
        assertEquals(LocalDate.of(2026, 1, 19), last.paymentDate());
    }

    @Test
    void invalidBondIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> bond("0.06", Frequency.ANNUAL,
                LocalDate.of(2025, 1, 1), LocalDate.of(2025, 1, 1), BusinessDayConvention.NONE));
        assertThrows(IllegalArgumentException.class, () -> bond("-0.01", Frequency.ANNUAL,
                LocalDate.of(2025, 1, 1), LocalDate.of(2026, 1, 1), BusinessDayConvention.NONE));
    }

    // ---------- property test (invariants) ----------

    @Provide
    Arbitrary<LocalDate> issueDates() {
        return Dates.dates().between(LocalDate.of(2000, 1, 1), LocalDate.of(2050, 12, 31));
    }

    @Provide
    Arbitrary<Integer> tenorDays() {
        return Arbitraries.integers().between(1, 365 * 30);
    }

    @Provide
    Arbitrary<BigDecimal> rates() {
        return Arbitraries.integers().between(0, 2000).map(bp -> BigDecimal.valueOf(bp, 4));
    }

    @Property
    void scheduleInvariantsHoldForAnyBond(
            @ForAll("issueDates") LocalDate issue,
            @ForAll("tenorDays") int days,
            @ForAll("rates") BigDecimal rate,
            @ForAll Frequency freq,
            @ForAll BusinessDayConvention bdc) {

        LocalDate maturity = issue.plusDays(days);
        Bond b = new Bond(FACE, rate, freq, issue, maturity, DayCount.ACT_ACT_ISDA, bdc);
        List<CashFlow> cfs = ScheduleGenerator.generate(b, HolidayCalendar.NO_HOLIDAYS);

        assertTrue(!cfs.isEmpty());
        assertEquals(issue, cfs.get(0).accrualStart());
        assertEquals(maturity, cfs.get(cfs.size() - 1).accrualEnd());

        BigDecimal regular = FACE.multiply(rate)
                .divide(BigDecimal.valueOf(freq.perYear()), MathContext.DECIMAL128);
        BigDecimal principalSum = BigDecimal.ZERO;

        for (int i = 0; i < cfs.size(); i++) {
            CashFlow cf = cfs.get(i);
            assertTrue(cf.accrualStart().isBefore(cf.accrualEnd()));
            if (i > 0) {
                assertEquals(cfs.get(i - 1).accrualEnd(), cf.accrualStart());      // contiguous periods
                assertTrue(!cf.paymentDate().isBefore(cfs.get(i - 1).paymentDate())); // ordered payments
            }
            assertTrue(cf.coupon().signum() >= 0);
            assertTrue(cf.coupon().compareTo(regular) <= 0);                       // stub never exceeds regular
            if (bdc != BusinessDayConvention.NONE) {
                assertTrue(BusinessDayConvention.isBusinessDay(cf.paymentDate(), HolidayCalendar.NO_HOLIDAYS));
            }
            principalSum = principalSum.add(cf.principal());
        }
        assertEquals(0, FACE.compareTo(principalSum)); // principal repaid exactly once
    }
}