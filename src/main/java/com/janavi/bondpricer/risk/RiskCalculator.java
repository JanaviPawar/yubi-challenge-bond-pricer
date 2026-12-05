package com.janavi.bondpricer.risk;

import com.janavi.bondpricer.domain.Bond;
import com.janavi.bondpricer.domain.HolidayCalendar;
import com.janavi.bondpricer.pricing.BondPricer;
import com.janavi.bondpricer.pricing.PricingContext;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;

/** Stateless and thread-safe. */
public final class RiskCalculator {

    private RiskCalculator() {
    }

    public static RiskMeasures measures(Bond bond, LocalDate settlement, BigDecimal yield,
                                        HolidayCalendar calendar) {
        Objects.requireNonNull(yield, "yield");
        return measures(BondPricer.prepare(bond, settlement, calendar), yield.doubleValue());
    }

    public static RiskMeasures measures(PricingContext ctx, double yield) {
        PricingContext.Sensitivities s = ctx.sensitivities(yield);
        double price = s.price();
        if (!Double.isFinite(price) || !(price > 0.0)) {
            throw new IllegalStateException("price is not a positive finite number at yield " + yield);
        }
        double macaulay = s.timeWeightedPv() / price;
        double modified = -s.firstDerivative() / price;
        double convexity = s.secondDerivative() / price;
        double dv01 = modified * price * 1e-4;
        double elasticity = -modified * yield;
        return new RiskMeasures(price, macaulay, modified, convexity, dv01, elasticity);
    }
}