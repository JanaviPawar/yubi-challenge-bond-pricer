package com.janavi.bondpricer.domain;

import java.math.BigDecimal;
import java.time.LocalDate;

/** One coupon period. accrual dates are unadjusted; paymentDate is business-day adjusted. */
public record CashFlow(
        LocalDate accrualStart,
        LocalDate accrualEnd,
        LocalDate paymentDate,
        BigDecimal coupon,
        BigDecimal principal) {

    public BigDecimal total() {
        return coupon.add(principal);
    }
}