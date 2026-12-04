package com.janavi.bondpricer.domain;

import com.janavi.bondpricer.daycount.DayCount;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;

/**
 * Term sheet of a plain bullet bond. couponRate is an annual decimal rate (0.065 = 6.5%).
 */
public record Bond(
        BigDecimal faceValue,
        BigDecimal couponRate,
        Frequency frequency,
        LocalDate issueDate,
        LocalDate maturityDate,
        DayCount dayCount,
        BusinessDayConvention businessDayConvention) {

    public Bond {
        Objects.requireNonNull(faceValue, "faceValue");
        Objects.requireNonNull(couponRate, "couponRate");
        Objects.requireNonNull(frequency, "frequency");
        Objects.requireNonNull(issueDate, "issueDate");
        Objects.requireNonNull(maturityDate, "maturityDate");
        Objects.requireNonNull(dayCount, "dayCount");
        Objects.requireNonNull(businessDayConvention, "businessDayConvention");
        if (faceValue.signum() <= 0) {
            throw new IllegalArgumentException("faceValue must be positive");
        }
        if (couponRate.signum() < 0) {
            throw new IllegalArgumentException("couponRate must not be negative");
        }
        if (!maturityDate.isAfter(issueDate)) {
            throw new IllegalArgumentException("maturityDate must be after issueDate");
        }
    }
}