package com.janavi.bondpricer.api;

import com.janavi.bondpricer.daycount.DayCount;
import com.janavi.bondpricer.domain.BusinessDayConvention;
import com.janavi.bondpricer.domain.Frequency;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Set;

/**
 * One bond term sheet plus a settlement date. Provide exactly one of yield or cleanPrice.
 * Rates and yields are annual decimals (0.06 = 6%); cleanPrice is per 100 face.
 */
public record PricingRequest(
        BigDecimal faceValue,
        BigDecimal couponRate,
        Frequency frequency,
        LocalDate issueDate,
        LocalDate maturityDate,
        DayCount dayCount,
        BusinessDayConvention businessDayConvention,   // optional, defaults to NONE
        LocalDate settlementDate,
        BigDecimal yield,
        BigDecimal cleanPrice,
        Set<LocalDate> holidays,                       // optional
        Boolean endOfMonth) {                          // optional, defaults to false

    /** Backwards-compatible constructor: endOfMonth not set. */
    public PricingRequest(BigDecimal faceValue, BigDecimal couponRate, Frequency frequency,
                          LocalDate issueDate, LocalDate maturityDate, DayCount dayCount,
                          BusinessDayConvention businessDayConvention, LocalDate settlementDate,
                          BigDecimal yield, BigDecimal cleanPrice, Set<LocalDate> holidays) {
        this(faceValue, couponRate, frequency, issueDate, maturityDate, dayCount, businessDayConvention,
                settlementDate, yield, cleanPrice, holidays, null);
    }
}