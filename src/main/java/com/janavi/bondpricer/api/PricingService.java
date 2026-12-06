package com.janavi.bondpricer.api;

import com.janavi.bondpricer.domain.Bond;
import com.janavi.bondpricer.domain.BusinessDayConvention;
import com.janavi.bondpricer.domain.HolidayCalendar;
import com.janavi.bondpricer.domain.PriceResult;
import com.janavi.bondpricer.pricing.BondPricer;
import com.janavi.bondpricer.pricing.PricingContext;
import com.janavi.bondpricer.risk.RiskCalculator;
import com.janavi.bondpricer.risk.RiskMeasures;
import com.janavi.bondpricer.solver.YieldSolver;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

/** Stateless and thread-safe. Never throws for bad input: returns a failure response instead. */
@Service
public class PricingService {

    private static final int PRICE_SCALE = 6;
    private static final int YIELD_SCALE = 10;

    public PricingResponse price(PricingRequest r) {
        try {
            return compute(r);
        } catch (IllegalArgumentException | IllegalStateException e) {
            return PricingResponse.failure(e.getMessage());
        }
    }

    private PricingResponse compute(PricingRequest r) {
        if (r == null) {
            throw new IllegalArgumentException("request must not be null");
        }
        boolean hasYield = r.yield() != null;
        boolean hasPrice = r.cleanPrice() != null;
        if (hasYield == hasPrice) {
            throw new IllegalArgumentException("provide exactly one of yield or cleanPrice");
        }

        Bond bond = new Bond(
                required(r.faceValue(), "faceValue"),
                required(r.couponRate(), "couponRate"),
                required(r.frequency(), "frequency"),
                required(r.issueDate(), "issueDate"),
                required(r.maturityDate(), "maturityDate"),
                required(r.dayCount(), "dayCount"),
                r.businessDayConvention() == null ? BusinessDayConvention.NONE : r.businessDayConvention(),
                Boolean.TRUE.equals(r.endOfMonth()));
        LocalDate settlement = required(r.settlementDate(), "settlementDate");
        HolidayCalendar calendar = calendarOf(r.holidays());

        PricingContext ctx = BondPricer.prepare(bond, settlement, calendar);
        BigDecimal accrued = ctx.accruedInterest();

        double y;
        BigDecimal dirty;
        if (hasYield) {
            y = r.yield().doubleValue();
            dirty = BigDecimal.valueOf(ctx.dirtyPrice(y));
        } else {
            dirty = r.cleanPrice().add(accrued);
            y = YieldSolver.solve(ctx, dirty.doubleValue()).yield();
        }

        RiskMeasures risk = RiskCalculator.measures(ctx, y);
        PriceResult rounded = new PriceResult(dirty.subtract(accrued), dirty, accrued).scaled(PRICE_SCALE);
        BigDecimal yieldOut = BigDecimal.valueOf(y).setScale(YIELD_SCALE, RoundingMode.HALF_UP);
        return PricingResponse.success(rounded, yieldOut, risk);
    }

    private static <T> T required(T value, String name) {
        if (value == null) {
            throw new IllegalArgumentException(name + " is required");
        }
        return value;
    }

    private static HolidayCalendar calendarOf(Set<LocalDate> holidays) {
        if (holidays == null || holidays.isEmpty()) {
            return HolidayCalendar.NO_HOLIDAYS;
        }
        return HolidayCalendar.of(holidays.stream().filter(Objects::nonNull).collect(Collectors.toSet()));
    }
}