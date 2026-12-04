package com.janavi.bondpricer.pricing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.janavi.bondpricer.daycount.DayCount;
import com.janavi.bondpricer.domain.Bond;
import com.janavi.bondpricer.domain.BusinessDayConvention;
import com.janavi.bondpricer.domain.CashFlow;
import com.janavi.bondpricer.domain.Frequency;
import com.janavi.bondpricer.domain.HolidayCalendar;
import com.janavi.bondpricer.domain.PriceResult;
import com.janavi.bondpricer.schedule.ScheduleGenerator;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.time.api.Dates;
import org.junit.jupiter.api.Test;

class BondPricerTest {

    private static final BigDecimal FACE = new BigDecimal("1000");
    private static final HolidayCalendar NONE = HolidayCalendar.NO_HOLIDAYS;

    private static Bond bond(String rate, Frequency f, LocalDate issue, LocalDate maturity, DayCount dc) {
        return new Bond(FACE, new BigDecimal(rate), f, issue, maturity, dc, BusinessDayConvention.NONE);
    }

    private static Bond twoYearSixPercent(DayCount dc) {
        return bond("0.06", Frequency.SEMI_ANNUAL, LocalDate.of(2024, 1, 15), LocalDate.of(2026, 1, 15), dc);
    }

    // ---------- golden tests ----------

    @Test
    void goldenPriceAtIssueDate() {
        // flows 3,3,3,103 at 4% per half-year: 96.3701048 (hand-computed with the annuity formula)
        PriceResult r = BondPricer.price(twoYearSixPercent(DayCount.THIRTY_360),
                LocalDate.of(2024, 1, 15), new BigDecimal("0.08"), NONE);
        assertEquals(96.3701048, r.dirtyPrice().doubleValue(), 1e-5);
        assertEquals(0, r.accruedInterest().signum());
        assertEquals(r.dirtyPrice().doubleValue(), r.cleanPrice().doubleValue(), 1e-12);
    }

    @Test
    void accruedInterestFollowsTheDayCount() {
        LocalDate settle = LocalDate.of(2024, 3, 1);
        BigDecimal y = new BigDecimal("0.08");

        // 30/360: 46 / 180 of a 3.00 coupon
        PriceResult thirty = BondPricer.price(twoYearSixPercent(DayCount.THIRTY_360), settle, y, NONE);
        assertEquals(3.0 * 46 / 180, thirty.accruedInterest().doubleValue(), 1e-9);

        // actual days (2024 is a leap year): 46 / 182 of a 3.00 coupon
        PriceResult actual = BondPricer.price(twoYearSixPercent(DayCount.ACT_ACT_ISDA), settle, y, NONE);
        assertEquals(3.0 * 46 / 182, actual.accruedInterest().doubleValue(), 1e-9);
    }

    @Test
    void settlementOnCouponDateExcludesThePaidCoupon() {
        PriceResult r = BondPricer.price(twoYearSixPercent(DayCount.THIRTY_360),
                LocalDate.of(2024, 7, 15), new BigDecimal("0.08"), NONE);
        double expected = 3 / 1.04 + 3 / Math.pow(1.04, 2) + 103 / Math.pow(1.04, 3);
        assertEquals(0, r.accruedInterest().signum());
        assertEquals(expected, r.dirtyPrice().doubleValue(), 1e-9);
        assertEquals(0, r.cleanPrice().compareTo(r.dirtyPrice()));
    }

    @Test
    void invalidSettlementDatesAreRejected() {
        Bond b = twoYearSixPercent(DayCount.THIRTY_360);
        BigDecimal y = new BigDecimal("0.08");
        assertThrows(IllegalArgumentException.class,
                () -> BondPricer.price(b, LocalDate.of(2024, 1, 14), y, NONE)); // before issue
        assertThrows(IllegalArgumentException.class,
                () -> BondPricer.price(b, LocalDate.of(2026, 1, 15), y, NONE)); // on maturity
    }

    @Test
    void zeroLengthThirty360StubDoesNotDivideByZero() {
        // stub 30 Dec -> 31 Dec has 0 days under 30/360
        Bond b = bond("0.05", Frequency.ANNUAL, LocalDate.of(2024, 12, 30), LocalDate.of(2025, 12, 31),
                DayCount.THIRTY_360);
        PriceResult r = BondPricer.price(b, LocalDate.of(2024, 12, 30), new BigDecimal("0.05"), NONE);
        assertEquals(0, r.accruedInterest().signum());
    }

    // ---------- property tests (invariants) ----------

    @Provide
    Arbitrary<LocalDate> maturities() {
        return Dates.dates().between(LocalDate.of(2010, 1, 1), LocalDate.of(2060, 12, 31));
    }

    @Provide
    Arbitrary<BigDecimal> rates() {
        return Arbitraries.integers().between(0, 2000).map(bp -> BigDecimal.valueOf(bp, 4));
    }

    private static Bond regularBond(LocalDate maturity, int periods, BigDecimal rate, Frequency f, DayCount dc) {
        LocalDate issue = maturity.minusMonths((long) periods * f.monthsPerPeriod());
        return new Bond(FACE, rate, f, issue, maturity, dc, BusinessDayConvention.NONE);
    }

    /** Yield = coupon on any coupon date of a regular bond prices exactly at par (100). */
    @Property
    void parWhenYieldEqualsCouponOnAnyCouponDate(
            @ForAll("maturities") LocalDate maturity,
            @ForAll @IntRange(min = 1, max = 40) int periods,
            @ForAll("rates") BigDecimal rate,
            @ForAll Frequency freq,
            @ForAll DayCount dc,
            @ForAll @IntRange(min = 0, max = 1000) int pick) {
        Bond b = regularBond(maturity, periods, rate, freq, dc);
        List<CashFlow> cfs = ScheduleGenerator.generate(b, NONE);
        LocalDate settle = cfs.get(pick % cfs.size()).accrualStart();

        PriceResult r = BondPricer.price(b, settle, rate, NONE);
        assertEquals(100.0, r.dirtyPrice().doubleValue(), 1e-8);
        assertEquals(100.0, r.cleanPrice().doubleValue(), 1e-8);
        assertEquals(0, r.accruedInterest().signum());
    }

    /** Price never rises when yield rises (>= because 30/360 can leave zero time to the next coupon). */
    @Property
    void priceDoesNotRiseAsYieldRises(
            @ForAll("maturities") LocalDate maturity,
            @ForAll @IntRange(min = 1, max = 40) int periods,
            @ForAll("rates") BigDecimal rate,
            @ForAll Frequency freq,
            @ForAll DayCount dc,
            @ForAll @IntRange(min = 0, max = 1_000_000) int seed,
            @ForAll @IntRange(min = 0, max = 2000) int y1bp,
            @ForAll @IntRange(min = 1, max = 500) int gapBp) {
        Bond b = regularBond(maturity, periods, rate, freq, dc);
        long life = ChronoUnit.DAYS.between(b.issueDate(), b.maturityDate());
        LocalDate settle = b.issueDate().plusDays(seed % life);

        PricingContext ctx = BondPricer.prepare(b, settle, NONE);
        double low = y1bp / 10_000.0;
        double high = low + gapBp / 10_000.0;
        assertTrue(ctx.dirtyPrice(low) >= ctx.dirtyPrice(high));
    }

    /** Accrued is within [0, one coupon]; clean <= dirty; the identity survives rounding. */
    @Property
    void accruedBoundsAndPriceIdentity(
            @ForAll("maturities") LocalDate maturity,
            @ForAll @IntRange(min = 1, max = 40) int periods,
            @ForAll("rates") BigDecimal rate,
            @ForAll Frequency freq,
            @ForAll DayCount dc,
            @ForAll @IntRange(min = 0, max = 1_000_000) int seed,
            @ForAll @IntRange(min = 0, max = 2000) int ybp) {
        Bond b = regularBond(maturity, periods, rate, freq, dc);
        long life = ChronoUnit.DAYS.between(b.issueDate(), b.maturityDate());
        LocalDate settle = b.issueDate().plusDays(seed % life);

        PriceResult r = BondPricer.price(b, settle, BigDecimal.valueOf(ybp, 4), NONE);
        double couponPer100 = 100.0 * rate.doubleValue() / freq.perYear();

        assertTrue(r.accruedInterest().signum() >= 0);
        assertTrue(r.accruedInterest().doubleValue() <= couponPer100 + 1e-9);
        assertTrue(r.cleanPrice().compareTo(r.dirtyPrice()) <= 0);

        PriceResult s = r.scaled(6);
        assertEquals(0, s.cleanPrice().add(s.accruedInterest()).compareTo(s.dirtyPrice()));
    }
}