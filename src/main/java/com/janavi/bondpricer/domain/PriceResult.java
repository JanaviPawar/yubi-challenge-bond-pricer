package com.janavi.bondpricer.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Prices are quoted per 100 of face value. */
public record PriceResult(BigDecimal cleanPrice, BigDecimal dirtyPrice, BigDecimal accruedInterest) {

    /**
     * Rounds for display. Dirty and accrued are rounded first, then clean = dirty - accrued,
     * so the identity clean + accrued = dirty still holds exactly after rounding.
     */
    public PriceResult scaled(int scale) {
        BigDecimal dirty = dirtyPrice.setScale(scale, RoundingMode.HALF_UP);
        BigDecimal accrued = accruedInterest.setScale(scale, RoundingMode.HALF_UP);
        return new PriceResult(dirty.subtract(accrued), dirty, accrued);
    }
}