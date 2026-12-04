package com.janavi.bondpricer.pricing;

import com.janavi.bondpricer.domain.Bond;
import com.janavi.bondpricer.domain.CashFlow;
import com.janavi.bondpricer.domain.HolidayCalendar;
import com.janavi.bondpricer.domain.PriceResult;
import com.janavi.bondpricer.schedule.ScheduleGenerator;
import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/** Stateless and thread-safe. */
public final class BondPricer {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private BondPricer() {
    }

    public static PriceResult price(Bond bond, LocalDate settlement, BigDecimal yield, HolidayCalendar calendar) {
        Objects.requireNonNull(yield, "yield");
        PricingContext ctx = prepare(bond, settlement, calendar);
        BigDecimal dirty = BigDecimal.valueOf(ctx.dirtyPrice(yield.doubleValue()));
        BigDecimal accrued = ctx.accruedInterest();
        return new PriceResult(dirty.subtract(accrued), dirty, accrued);
    }

    public static PricingContext prepare(Bond bond, LocalDate settlement, HolidayCalendar calendar) {
        Objects.requireNonNull(bond, "bond");
        Objects.requireNonNull(settlement, "settlement");
        Objects.requireNonNull(calendar, "calendar");
        if (settlement.isBefore(bond.issueDate())) {
            throw new IllegalArgumentException("settlement " + settlement + " is before issue " + bond.issueDate());
        }
        if (!settlement.isBefore(bond.maturityDate())) {
            throw new IllegalArgumentException("settlement " + settlement + " is not before maturity " + bond.maturityDate());
        }

        List<CashFlow> all = ScheduleGenerator.generate(bond, calendar);
        int first = 0;
        while (!all.get(first).accrualEnd().isAfter(settlement)) {
            first++; // terminates: the last accrualEnd is the maturity, which is after settlement
        }

        CashFlow current = all.get(first);
        long periodDays = bond.dayCount().days(current.accrualStart(), current.accrualEnd());
        long elapsedDays = bond.dayCount().days(current.accrualStart(), settlement);

        // A period can have zero length under 30/360 (e.g. 30 Dec -> 31 Dec); treat as nothing elapsed.
        BigDecimal elapsed = periodDays == 0
                ? BigDecimal.ZERO
                : BigDecimal.valueOf(elapsedDays)
                        .divide(BigDecimal.valueOf(periodDays), MathContext.DECIMAL128)
                        .min(BigDecimal.ONE);

        BigDecimal per100 = HUNDRED.divide(bond.faceValue(), MathContext.DECIMAL128);
        BigDecimal accrued = current.coupon().multiply(elapsed).multiply(per100, MathContext.DECIMAL128);

        double[] flows = new double[all.size() - first];
        for (int i = 0; i < flows.length; i++) {
            flows[i] = all.get(first + i).total().multiply(per100, MathContext.DECIMAL128).doubleValue();
        }
        double nextCouponFraction = BigDecimal.ONE.subtract(elapsed).doubleValue();

        return new PricingContext(flows, nextCouponFraction, bond.frequency().perYear(), accrued);
    }
}