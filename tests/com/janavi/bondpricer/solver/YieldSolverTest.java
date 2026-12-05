package com.janavi.bondpricer.solver;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.janavi.bondpricer.daycount.DayCount;
import com.janavi.bondpricer.domain.Bond;
import com.janavi.bondpricer.domain.BusinessDayConvention;
import com.janavi.bondpricer.domain.Frequency;
import com.janavi.bondpricer.domain.HolidayCalendar;
import com.janavi.bondpricer.domain.PriceResult;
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

class YieldSolverTest {

    private static final BigDecimal FACE = new BigDecimal("1000");
    private static final HolidayCalendar NONE = HolidayCalendar.NO_HOLIDAYS;
    private static final LocalDate ISSUE = LocalDate.of(2024, 1, 15);

    private static Bond bond(String rate, Frequency f, LocalDate issue, LocalDate maturity, DayCount dc) {
        return new Bond(FACE, new BigDecimal(rate), f, issue, maturity, dc, BusinessDayConvention.NONE);
    }

    private static Bond twoYearSixPercent() {
        return bond("0.06", Frequency.SEMI_ANNUAL, ISSUE, LocalDate.of(2026, 1, 15), DayCount.THIRTY_360);
    }

    // ---------- golden tests ----------

    @Test
    void goldenPriceToYield() {
        PricingContext ctx = BondPricer.prepare(twoYearSixPercent(), ISSUE, NONE);
        SolverResult r = YieldSolver.solve(ctx, 96.3701048); // price at 8% from Step 4
        assertEquals(0.08, r.yield(), 1e-8);
        assertTrue(r.iterations() <= 10);
    }

    @Test
    void parPriceGivesCouponYield() {
        PricingContext ctx = BondPricer.prepare(twoYearSixPercent(), ISSUE, NONE);
        assertEquals(0.06, YieldSolver.solve(ctx, 100.0).yield(), 1e-10);
        assertEquals(0.06, YieldSolver.solveWithBrent(ctx, 100.0).yield(), 1e-10);
    }

    @Test
    void negativeYieldNeedsDownwardBracket() {
        Bond b = bond("0.01", Frequency.SEMI_ANNUAL, ISSUE, LocalDate.of(2026, 1, 15), DayCount.THIRTY_360);
        PricingContext ctx = BondPricer.prepare(b, ISSUE, NONE);
        // undiscounted cash flows sum to 102, so a price of 105 implies a negative yield
        SolverResult brent = YieldSolver.solveWithBrent(ctx, 105.0);
        assertTrue(brent.yield() < 0.0);
        assertEquals(105.0, ctx.dirtyPrice(brent.yield()), 1e-8);

        SolverResult any = YieldSolver.solve(ctx, 105.0);
        assertEquals(105.0, ctx.dirtyPrice(any.yield()), 1e-8);
    }

    @Test
    void veryHighYieldIsStillSolved() {
        Bond b = bond("0.06", Frequency.ANNUAL, ISSUE, LocalDate.of(2034, 1, 15), DayCount.THIRTY_360);
        PricingContext ctx = BondPricer.prepare(b, ISSUE, NONE);
        SolverResult r = YieldSolver.solve(ctx, 0.5); // distressed: priced at 0.5 per 100
        assertTrue(r.yield() > 5.0);
        assertEquals(0.5, ctx.dirtyPrice(r.yield()), 1e-8);
    }

    @Test
    void invalidTargetsAreRejected() {
        PricingContext ctx = BondPricer.prepare(twoYearSixPercent(), ISSUE, NONE);
        assertThrows(IllegalArgumentException.class, () -> YieldSolver.solve(ctx, 0.0));
        assertThrows(IllegalArgumentException.class, () -> YieldSolver.solve(ctx, -5.0));
        assertThrows(IllegalArgumentException.class, () -> YieldSolver.solve(ctx, Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> YieldSolver.solveWithBrent(ctx, 0.0));
    }

    @Test
    void yieldFromCleanPriceRoundTripsThroughThePricer() {
        Bond b = twoYearSixPercent();
        LocalDate settle = LocalDate.of(2024, 3, 1);
        PriceResult p = BondPricer.price(b, settle, new BigDecimal("0.08"), NONE);
        BigDecimal y = YieldSolver.yieldFromCleanPrice(b, settle, p.cleanPrice(), NONE);
        assertEquals(0.08, y.doubleValue(), 1e-9);
    }

    // ---------- property test (invariants) ----------

    @Provide
    Arbitrary<LocalDate> maturities() {
        return Dates.dates().between(LocalDate.of(2010, 1, 1), LocalDate.of(2060, 12, 31));
    }

    @Provide
    Arbitrary<BigDecimal> rates() {
        return Arbitraries.integers().between(0, 2000).map(bp -> BigDecimal.valueOf(bp, 4));
    }

    /** price -> yield -> price round trip, and Newton and Brent agree, for any bond and settlement. */
    @Property
    void roundTripPriceYieldPrice(
            @ForAll("maturities") LocalDate maturity,
            @ForAll @IntRange(min = 1, max = 40) int periods,
            @ForAll("rates") BigDecimal rate,
            @ForAll Frequency freq,
            @ForAll DayCount dc,
            @ForAll @IntRange(min = 0, max = 1_000_000) int seed,
            @ForAll @IntRange(min = 0, max = 2000) int ybp) {

        LocalDate issue = maturity.minusMonths((long) periods * freq.monthsPerPeriod());
        Bond b = new Bond(FACE, rate, freq, issue, maturity, dc, BusinessDayConvention.NONE);
        long life = ChronoUnit.DAYS.between(issue, maturity);
        LocalDate settle = issue.plusDays(seed % life);

        PricingContext ctx = BondPricer.prepare(b, settle, NONE);
        double y = ybp / 10_000.0;
        double target = ctx.dirtyPrice(y);

        SolverResult newton = YieldSolver.solve(ctx, target);
        SolverResult brent = YieldSolver.solveWithBrent(ctx, target);

        assertEquals(target, ctx.dirtyPrice(newton.yield()), 1e-8);
        assertEquals(target, ctx.dirtyPrice(brent.yield()), 1e-8);
        if (Math.abs(ctx.dirtyPriceDerivative(y)) > 1.0) { // yield is identifiable only if price is sensitive to it
            assertEquals(y, newton.yield(), 1e-8);
            assertEquals(y, brent.yield(), 1e-8);
        }
    }
}