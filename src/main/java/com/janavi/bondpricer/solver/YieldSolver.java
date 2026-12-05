package com.janavi.bondpricer.solver;

import com.janavi.bondpricer.domain.Bond;
import com.janavi.bondpricer.domain.HolidayCalendar;
import com.janavi.bondpricer.pricing.BondPricer;
import com.janavi.bondpricer.pricing.PricingContext;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;
import java.util.function.DoubleUnaryOperator;

/**
 * Finds the yield that reproduces a target dirty price. Stateless and thread-safe.
 * Price is strictly decreasing in yield, so the root is unique when it exists.
 */
public final class YieldSolver {

    static final double PRICE_TOL = 1e-10;   // per 100 face
    private static final double X_TOL = 1e-15;
    private static final double EPS = Math.ulp(1.0);
    private static final double INITIAL_GUESS = 0.05;
    private static final double MAX_YIELD = 1e6;
    private static final int MAX_NEWTON = 50;
    private static final int MAX_BRENT = 200;

    private YieldSolver() {
    }

    /** Convenience entry point: clean price in, yield out (annual, decimal, compounded at coupon frequency). */
    public static BigDecimal yieldFromCleanPrice(Bond bond, LocalDate settlement, BigDecimal cleanPrice,
                                                 HolidayCalendar calendar) {
        Objects.requireNonNull(cleanPrice, "cleanPrice");
        PricingContext ctx = BondPricer.prepare(bond, settlement, calendar);
        double targetDirty = cleanPrice.add(ctx.accruedInterest()).doubleValue();
        return BigDecimal.valueOf(solve(ctx, targetDirty).yield());
    }

    /** Newton-Raphson with analytic derivative; falls back to Brent when Newton cannot be trusted. */
    public static SolverResult solve(PricingContext ctx, double targetDirty) {
        validate(targetDirty);
        double lowerLimit = -0.99 * ctx.frequency();
        double y = INITIAL_GUESS;

        for (int i = 1; i <= MAX_NEWTON; i++) {
            double fy = ctx.dirtyPrice(y) - targetDirty;
            double dfy = ctx.dirtyPriceDerivative(y);
            if (!Double.isFinite(fy) || !Double.isFinite(dfy) || dfy == 0.0) {
                break;
            }
            if (Math.abs(fy) <= PRICE_TOL) {
                return new SolverResult(y, i, false);
            }
            double next = y - fy / dfy;
            if (!Double.isFinite(next) || next <= lowerLimit) {
                break; // stepped outside the valid domain
            }
            y = next;
        }
        SolverResult r = solveWithBrent(ctx, targetDirty);
        return new SolverResult(r.yield(), r.iterations(), true);
    }

    /** Bracket then Brent. Public so tests and benchmarks can exercise it directly. */
    public static SolverResult solveWithBrent(PricingContext ctx, double targetDirty) {
        validate(targetDirty);
        DoubleUnaryOperator f = y -> residual(ctx, y, targetDirty);

        // Bracket: f is decreasing; need f(lo) >= 0 >= f(hi).
        double lowerLimit = -0.99 * ctx.frequency();
        double lo = 0.0;
        double flo = f.applyAsDouble(lo);
        int guard = 0;
        while (flo < 0.0) {                        // target above price at 0%: yield is negative
            if (++guard > 60) {
                throw new IllegalStateException("cannot bracket yield: target price too high");
            }
            lo = lo + (lowerLimit - lo) / 2.0;
            flo = f.applyAsDouble(lo);
        }
        if (flo == 0.0) {
            return new SolverResult(lo, 0, true);
        }
        double step = 0.1;
        double hi = lo + step;
        double fhi = f.applyAsDouble(hi);
        while (fhi > 0.0) {                        // widen upward, keeping the bracket tight
            lo = hi;
            flo = fhi;
            step *= 2.0;
            hi = lo + step;
            if (hi > MAX_YIELD) {
                throw new IllegalStateException("cannot bracket yield: target price too low");
            }
            fhi = f.applyAsDouble(hi);
        }
        return brent(f, lo, hi, flo, fhi);
    }

    private static double residual(PricingContext ctx, double y, double target) {
        double v = ctx.dirtyPrice(y) - target;
        if (!Double.isFinite(v)) {
            throw new IllegalStateException("price is not finite at yield " + y);
        }
        return v;
    }

    private static void validate(double targetDirty) {
        if (!Double.isFinite(targetDirty) || targetDirty <= 0.0) {
            throw new IllegalArgumentException("target price must be a positive finite number");
        }
    }

    /** Brent's method (inverse quadratic interpolation + secant + bisection safeguard). */
    private static SolverResult brent(DoubleUnaryOperator f, double x1, double x2, double f1, double f2) {
        double a = x1, b = x2, c = x2;
        double fa = f1, fb = f2, fc = f2;
        double d = 0.0, e = 0.0;

        for (int iter = 1; iter <= MAX_BRENT; iter++) {
            if ((fb > 0.0 && fc > 0.0) || (fb < 0.0 && fc < 0.0)) {
                c = a;
                fc = fa;
                d = b - a;
                e = d;
            }
            if (Math.abs(fc) < Math.abs(fb)) {
                a = b;
                b = c;
                c = a;
                fa = fb;
                fb = fc;
                fc = fa;
            }
            double tol1 = 2.0 * EPS * Math.abs(b) + 0.5 * X_TOL;
            double xm = 0.5 * (c - b);
            if (Math.abs(xm) <= tol1 || fb == 0.0) {
                return new SolverResult(b, iter, true);
            }
            if (Math.abs(e) >= tol1 && Math.abs(fa) > Math.abs(fb)) {
                double s = fb / fa;
                double p;
                double q;
                if (a == c) {
                    p = 2.0 * xm * s;
                    q = 1.0 - s;
                } else {
                    double qq = fa / fc;
                    double rr = fb / fc;
                    p = s * (2.0 * xm * qq * (qq - rr) - (b - a) * (rr - 1.0));
                    q = (qq - 1.0) * (rr - 1.0) * (s - 1.0);
                }
                if (p > 0.0) {
                    q = -q;
                }
                p = Math.abs(p);
                double min1 = 3.0 * xm * q - Math.abs(tol1 * q);
                double min2 = Math.abs(e * q);
                if (2.0 * p < Math.min(min1, min2)) {
                    e = d;
                    d = p / q;
                } else {
                    d = xm;
                    e = d;
                }
            } else {
                d = xm;
                e = d;
            }
            a = b;
            fa = fb;
            b += Math.abs(d) > tol1 ? d : (xm > 0.0 ? tol1 : -tol1);
            fb = f.applyAsDouble(b);
        }
        throw new IllegalStateException("Brent did not converge in " + MAX_BRENT + " iterations");
    }
}