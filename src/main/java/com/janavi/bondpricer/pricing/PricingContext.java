package com.janavi.bondpricer.pricing;

import java.math.BigDecimal;

/**
 * Immutable, thread-safe snapshot of everything needed to price one bond on one settlement date.
 * Built once, then evaluated at many yields (used by the solver and by risk measures).
 */
public final class PricingContext {

    private final double[] flows;              // remaining cash flows per 100 face, next one first
    private final double nextCouponFraction;   // w: fraction of the current period still to run
    private final int frequency;
    private final BigDecimal accruedInterest;  // per 100 face

    PricingContext(double[] flows, double nextCouponFraction, int frequency, BigDecimal accruedInterest) {
        this.flows = flows.clone();
        this.nextCouponFraction = nextCouponFraction;
        this.frequency = frequency;
        this.accruedInterest = accruedInterest;
    }

    /** Dirty price per 100 face at an annual yield (decimal, compounded at the coupon frequency). */
    public double dirtyPrice(double yield) {
        double r = 1.0 + yield / frequency;
        if (!(r > 0.0)) {
            throw new IllegalArgumentException("yield must be greater than -" + frequency);
        }
        double discount = Math.pow(r, -nextCouponFraction);
        double step = 1.0 / r;
        double pv = 0.0;
        for (double cf : flows) {
            pv += cf * discount;
            discount *= step;
        }
        return pv;
    }
        /** d(dirty price)/d(yield) per 100 face, analytic. Used by Newton and by duration later. */
    public double dirtyPriceDerivative(double yield) {
        double r = 1.0 + yield / frequency;
        if (!(r > 0.0)) {
            throw new IllegalArgumentException("yield must be greater than -" + frequency);
        }
        double step = 1.0 / r;
        double discount = Math.pow(r, -nextCouponFraction);
        double t = nextCouponFraction;
        double sum = 0.0;
        for (double cf : flows) {
            sum += cf * t * discount;
            discount *= step;
            t += 1.0;
        }
        return -sum / (frequency * r);
    }
        /** Price, first and second derivative w.r.t. yield, and sum(PV * time in years), in a single pass. */
    public Sensitivities sensitivities(double yield) {
        double r = 1.0 + yield / frequency;
        if (!(r > 0.0)) {
            throw new IllegalArgumentException("yield must be greater than -" + frequency);
        }
        double step = 1.0 / r;
        double discount = Math.pow(r, -nextCouponFraction);
        double t = nextCouponFraction;
        double price = 0.0;
        double s1 = 0.0;   // sum(PV * t)
        double s2 = 0.0;   // sum(PV * t * (t + 1))
        for (double cf : flows) {
            double pv = cf * discount;
            price += pv;
            s1 += pv * t;
            s2 += pv * t * (t + 1.0);
            discount *= step;
            t += 1.0;
        }
        double f = frequency;
        return new Sensitivities(price, -s1 / (f * r), s2 / (f * f * r * r), s1 / f);
    }

    public record Sensitivities(double price, double firstDerivative, double secondDerivative,
                                double timeWeightedPv) {
    }

    public BigDecimal accruedInterest() {
        return accruedInterest;
    }

    public int cashFlowCount() {
        return flows.length;
    }

    public double cashFlow(int index) {
        return flows[index];
    }

    public double nextCouponFraction() {
        return nextCouponFraction;
    }

    public int frequency() {
        return frequency;
    }
}