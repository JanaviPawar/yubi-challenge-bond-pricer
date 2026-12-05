package com.janavi.bondpricer.risk;

/** All values per 100 face; durations in years, convexity in years squared. */
public record RiskMeasures(
        double dirtyPrice,
        double macaulayDuration,
        double modifiedDuration,
        double convexity,
        double dv01,              // price change per 100 face for a +1bp yield move (positive number)
        double yieldElasticity) { // % price change per 1% change in the yield level

    /** Duration-convexity estimate of the relative price change for a parallel yield shift. */
    public double estimatedRelativePriceChange(double deltaYield) {
        return -modifiedDuration * deltaYield + 0.5 * convexity * deltaYield * deltaYield;
    }
}