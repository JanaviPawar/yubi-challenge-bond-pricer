package com.janavi.bondpricer.risk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.janavi.bondpricer.daycount.DayCount;
import com.janavi.bondpricer.domain.Bond;
import com.janavi.bondpricer.domain.BusinessDayConvention;
import com.janavi.bondpricer.domain.Frequency;
import com.janavi.bondpricer.domain.HolidayCalendar;
import com.janavi.bondpricer.pricing.BondPricer;
import com.janavi.bondpricer.pricing.PricingContext;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.time.api.Dates;
import org.junit.jupiter.api.Test;

class RiskCalculatorTest {

    private static final BigDecimal FACE = new BigDecimal("1000");
    private static final HolidayCalendar NONE = HolidayCalendar.NO_HOLIDAYS;
    private static final LocalDate ISSUE = LocalDate.of(2024, 1, 15);

    private static Bond bond(String rate, Frequency f, LocalDate issue, LocalDate maturity, DayCount dc) {
        return new Bond(FACE, new BigDecimal(rate), f, issue, maturity, dc, BusinessDayConvention.NONE);
    }

    // ---------- golden tests (closed-form answers) ----------

    @Test
    void zeroCouponBondHasKnownRiskMeasures() {
        // 5-year zero: Macaulay = 5, ModDur = 5/(1+y), Convexity = 5*6/(1+y)^2
        Bond b = bond("0", Frequency.ANNUAL, ISSUE, LocalDate.of(2029, 1, 15), DayCount.THIRTY_360);
        PricingContext ctx = BondPricer.prepare(b, ISSUE, NONE);
        RiskMeasures m = RiskCalculator.measures(ctx, 0.08);

        assertEquals(100.0 / Math.pow(1.08, 5), m.dirtyPrice(), 1e-9);
        assertEquals(5.0, m.macaulayDuration(), 1e-9);
        assertEquals(5.0 / 1.08, m.modifiedDuration(), 1e-9);
        assertEquals(30.0 / (1.08 * 1.08), m.convexity(), 1e-9);
        assertEquals(-5.0 / 1.08 * 0.08, m.yieldElasticity(), 1e-9);
    }

    @Test
    void parBondModifiedDurationMatchesClosedForm() {
        // coupon = yield: ModDur = (1 - (1+y/f)^-n) / y
        Bond b = bond("0.06", Frequency.SEMI_ANNUAL, ISSUE, LocalDate.of(2026, 1, 15), DayCount.THIRTY_360);
        PricingContext ctx = BondPricer.prepare(b, ISSUE, NONE);
        RiskMeasures m = RiskCalculator.measures(ctx, 0.06);

        assertEquals(100.0, m.dirtyPrice(), 1e-9);
        assertEquals((1.0 - Math.pow(1.03, -4)) / 0.06, m.modifiedDuration(), 1e-9);
    }

    @Test
    void dv01MatchesRepricingByOneBasisPoint() {
        Bond b = bond("0.07", Frequency.QUARTERLY, ISSUE, LocalDate.of(2030, 1, 15), DayCount.ACT_ACT_ISDA);
        PricingContext ctx = BondPricer.prepare(b, LocalDate.of(2024, 5, 20), NONE);
        double y = 0.065;
        RiskMeasures m = RiskCalculator.measures(ctx, y);

        double central = ctx.dirtyPrice(y - 0.00005) - ctx.dirtyPrice(y + 0.00005); // +/- half a bp
        assertEquals(central, m.dv01(), 1e-7);
        assertTrue(m.dv01() > 0.0);
    }

    @Test
    void invalidYieldIsRejected() {
        Bond b = bond("0.06", Frequency.SEMI_ANNUAL, ISSUE, LocalDate.of(2026, 1, 15), DayCount.THIRTY_360);
        PricingContext ctx = BondPricer.prepare(b, ISSUE, NONE);
        assertThrows(IllegalArgumentException.class, () -> RiskCalculator.measures(ctx, -2.0));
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

    private static PricingContext context(LocalDate maturity, int periods, BigDecimal rate, Frequency freq,
                                          DayCount dc, int seed) {
        LocalDate issue = maturity.minusMonths((long) periods * freq.monthsPerPeriod());
        Bond b = new Bond(FACE, rate, freq, issue, maturity, dc, BusinessDayConvention.NONE);
        long life = ChronoUnit.DAYS.between(issue, maturity);
        LocalDate settle = issue.plusDays(seed % life);
        return BondPricer.prepare(b, settle, NONE);
    }

    /** Durations and convexity are non-negative; Macaulay never exceeds the last cash-flow time. */
    @Property
    void durationAndConvexityBounds(
            @ForAll("maturities") LocalDate maturity,
            @ForAll @IntRange(min = 1, max = 40) int periods,
            @ForAll("rates") BigDecimal rate,
            @ForAll Frequency freq,
            @ForAll DayCount dc,
            @ForAll @IntRange(min = 0, max = 1_000_000) int seed,
            @ForAll @IntRange(min = 0, max = 2000) int ybp) {

        PricingContext ctx = context(maturity, periods, rate, freq, dc, seed);
        double y = ybp / 10_000.0;
        RiskMeasures m = RiskCalculator.measures(ctx, y);

        double r = 1.0 + y / freq.perYear();
        double lastTimeYears = (ctx.nextCouponFraction() + ctx.cashFlowCount() - 1) / freq.perYear();

        assertTrue(m.macaulayDuration() >= 0.0);
        assertTrue(m.macaulayDuration() <= lastTimeYears + 1e-9);
        assertEquals(m.macaulayDuration() / r, m.modifiedDuration(), 1e-9);
        assertTrue(m.convexity() >= 0.0);
        assertTrue(m.dv01() >= 0.0);
    }

    /** Analytic first and second derivatives agree with finite differences of the pricer. */
    @Property
    void analyticDerivativesMatchFiniteDifferences(
            @ForAll("maturities") LocalDate maturity,
            @ForAll @IntRange(min = 1, max = 40) int periods,
            @ForAll("rates") BigDecimal rate,
            @ForAll Frequency freq,
            @ForAll DayCount dc,
            @ForAll @IntRange(min = 0, max = 1_000_000) int seed,
            @ForAll @IntRange(min = 0, max = 2000) int ybp) {

        PricingContext ctx = context(maturity, periods, rate, freq, dc, seed);
        double y = ybp / 10_000.0;
        double h = 1e-4;
        double p0 = ctx.dirtyPrice(y);
        double up = ctx.dirtyPrice(y + h);
        double down = ctx.dirtyPrice(y - h);
        double numFirst = (up - down) / (2.0 * h);
        double numSecond = (up - 2.0 * p0 + down) / (h * h);

        PricingContext.Sensitivities s = ctx.sensitivities(y);
        assertEquals(p0, s.price(), 1e-9);
        assertEquals(numFirst, s.firstDerivative(), 1e-6 + 1e-4 * Math.abs(numFirst));
        assertEquals(numSecond, s.secondDerivative(), 1e-4 + 1e-4 * Math.abs(numSecond));
    }

    /** Adding the convexity term never makes the price-change estimate worse than duration alone. */
    @Property
    void convexityImprovesTheDurationEstimate(
            @ForAll("maturities") LocalDate maturity,
            @ForAll @IntRange(min = 1, max = 40) int periods,
            @ForAll("rates") BigDecimal rate,
            @ForAll Frequency freq,
            @ForAll DayCount dc,
            @ForAll @IntRange(min = 0, max = 1_000_000) int seed,
            @ForAll @IntRange(min = 0, max = 2000) int ybp,
            @ForAll @IntRange(min = 1, max = 50) int gapBp,
            @ForAll boolean up) {

        PricingContext ctx = context(maturity, periods, rate, freq, dc, seed);
        double y = ybp / 10_000.0;
        double dy = (up ? 1 : -1) * gapBp / 10_000.0;
        RiskMeasures m = RiskCalculator.measures(ctx, y);

        double exact = ctx.dirtyPrice(y + dy) / m.dirtyPrice() - 1.0;
        double durationOnly = -m.modifiedDuration() * dy;
        double withConvexity = m.estimatedRelativePriceChange(dy);

        assertTrue(Math.abs(exact - withConvexity) <= Math.abs(exact - durationOnly) + 1e-12);
    }
}