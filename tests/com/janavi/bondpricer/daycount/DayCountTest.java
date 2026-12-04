package com.janavi.bondpricer.daycount;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.stream.Stream;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.time.api.Dates;
import org.junit.jupiter.api.Test;

class DayCountTest {

    private static final BigDecimal TOL = new BigDecimal("1e-20");

    private static void assertFraction(BigDecimal expected, BigDecimal actual) {
        assertTrue(expected.subtract(actual).abs().compareTo(TOL) < 0,
                "expected " + expected + " but was " + actual);
    }

    private static BigDecimal frac(long n, long d) {
        return BigDecimal.valueOf(n).divide(BigDecimal.valueOf(d), java.math.MathContext.DECIMAL128);
    }

    // ---------- golden tests ----------

    @Test
    void act360And365_halfYear() {
        LocalDate s = LocalDate.of(2024, 1, 1);
        LocalDate e = LocalDate.of(2024, 7, 1);
        assertEquals(182, DayCount.ACT_360.days(s, e));
        assertFraction(frac(182, 360), DayCount.ACT_360.yearFraction(s, e));
        assertFraction(frac(182, 365), DayCount.ACT_365F.yearFraction(s, e));
    }

    @Test
    void thirty360_endOfMonth31stRule() {
        // D1=31 -> 30, then D2=31 -> 30 because D1 is 30
        assertEquals(60, DayCount.THIRTY_360.days(LocalDate.of(2024, 1, 31), LocalDate.of(2024, 3, 31)));
    }

    @Test
    void thirty360_vs_thirtyE360_differOn31stWhenStartBefore30th() {
        LocalDate s = LocalDate.of(2024, 1, 15);
        LocalDate e = LocalDate.of(2024, 3, 31);
        assertEquals(76, DayCount.THIRTY_360.days(s, e));    // D2 stays 31
        assertEquals(75, DayCount.THIRTY_E_360.days(s, e));  // D2 -> 30
    }

    @Test
    void thirty360_leapDayStart() {
        assertEquals(180, DayCount.THIRTY_360.days(LocalDate.of(2024, 2, 29), LocalDate.of(2024, 8, 29)));
        assertEquals(182, DayCount.THIRTY_360.days(LocalDate.of(2024, 2, 29), LocalDate.of(2024, 8, 31)));
    }

    @Test
    void actActIsda_fullYearsAreExactlyOne() {
        assertFraction(BigDecimal.ONE,
                DayCount.ACT_ACT_ISDA.yearFraction(LocalDate.of(2024, 1, 1), LocalDate.of(2025, 1, 1))); // leap
        assertFraction(BigDecimal.ONE,
                DayCount.ACT_ACT_ISDA.yearFraction(LocalDate.of(2023, 1, 1), LocalDate.of(2024, 1, 1))); // non-leap
    }

    @Test
    void actActIsda_spansLeapBoundary() {
        // 184 days in 2023 (/365) + 182 days in 2024 (/366)
        BigDecimal expected = frac(184, 365).add(frac(182, 366));
        assertFraction(expected,
                DayCount.ACT_ACT_ISDA.yearFraction(LocalDate.of(2023, 7, 1), LocalDate.of(2024, 7, 1)));
    }

    @Test
    void endBeforeStartIsRejected() {
        LocalDate s = LocalDate.of(2024, 5, 1);
        LocalDate e = LocalDate.of(2024, 4, 1);
        for (DayCount dc : DayCount.values()) {
            assertThrows(IllegalArgumentException.class, () -> dc.days(s, e));
            assertThrows(IllegalArgumentException.class, () -> dc.yearFraction(s, e));
        }
    }

    // ---------- property tests (invariants) ----------

    @Provide
    Arbitrary<LocalDate> dates() {
        return Dates.dates().between(LocalDate.of(1990, 1, 1), LocalDate.of(2060, 12, 31));
    }

    @Provide
    Arbitrary<DayCount> actualConventions() {
        return Arbitraries.of(DayCount.ACT_360, DayCount.ACT_365F, DayCount.ACT_ACT_ISDA);
    }

    @Provide
    Arbitrary<DayCount> allConventions() {
        return Arbitraries.of(DayCount.values());
    }

    /** Actual-day conventions are additive: f(a,c) = f(a,b) + f(b,c). */
    @Property
    void actualConventionsAreAdditive(
            @ForAll("actualConventions") DayCount dc,
            @ForAll("dates") LocalDate x,
            @ForAll("dates") LocalDate y,
            @ForAll("dates") LocalDate z) {
        LocalDate[] d = Stream.of(x, y, z).sorted().toArray(LocalDate[]::new);
        BigDecimal whole = dc.yearFraction(d[0], d[2]);
        BigDecimal parts = dc.yearFraction(d[0], d[1]).add(dc.yearFraction(d[1], d[2]));
        assertFraction(whole, parts);
    }

    /** Zero length period has zero fraction; fractions are never negative. */
    @Property
    void zeroLengthIsZeroAndNeverNegative(
            @ForAll("allConventions") DayCount dc,
            @ForAll("dates") LocalDate x,
            @ForAll("dates") LocalDate y) {
        assertEquals(0, dc.yearFraction(x, x).compareTo(BigDecimal.ZERO));
        LocalDate lo = x.isBefore(y) ? x : y;
        LocalDate hi = x.isBefore(y) ? y : x;
        assertTrue(dc.yearFraction(lo, hi).signum() >= 0);
    }
}