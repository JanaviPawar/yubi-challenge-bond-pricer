package com.janavi.bondpricer.schedule;

import com.janavi.bondpricer.domain.Bond;
import com.janavi.bondpricer.domain.CashFlow;
import com.janavi.bondpricer.domain.HolidayCalendar;
import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/** Stateless and thread-safe: builds the full cash-flow schedule of a bullet bond. */
public final class ScheduleGenerator {

    private ScheduleGenerator() {
    }

    public static List<CashFlow> generate(Bond bond, HolidayCalendar calendar) {
        Objects.requireNonNull(bond, "bond");
        Objects.requireNonNull(calendar, "calendar");

        int months = bond.frequency().monthsPerPeriod();
        // End-of-month rule applies only if the bond opts in AND matures on the last day of a month.
        boolean endOfMonth = bond.endOfMonth() && isLastDayOfMonth(bond.maturityDate());

        // Period end dates, anchored to maturity and generated backwards
        // (computed from maturity each time, so month-end days do not drift).
        List<LocalDate> ends = new ArrayList<>();
        int k = 0;
        LocalDate d;
        while (true) {
            d = periodEnd(bond.maturityDate(), k, months, endOfMonth);
            if (!d.isAfter(bond.issueDate())) {
                break;
            }
            ends.add(d);
            k++;
        }
        Collections.reverse(ends);
        LocalDate firstFullStart = d; // notional start of the first full period

        BigDecimal regularCoupon = bond.faceValue()
                .multiply(bond.couponRate())
                .divide(BigDecimal.valueOf(bond.frequency().perYear()), MathContext.DECIMAL128);

        List<CashFlow> flows = new ArrayList<>(ends.size());
        LocalDate start = bond.issueDate();
        for (int i = 0; i < ends.size(); i++) {
            LocalDate end = ends.get(i);
            BigDecimal coupon = regularCoupon;
            if (i == 0 && start.isAfter(firstFullStart)) {
                // short first coupon: prorate by actual days
                long stubDays = ChronoUnit.DAYS.between(start, end);
                long fullDays = ChronoUnit.DAYS.between(firstFullStart, end);
                coupon = regularCoupon
                        .multiply(BigDecimal.valueOf(stubDays))
                        .divide(BigDecimal.valueOf(fullDays), MathContext.DECIMAL128);
            }
            boolean last = i == ends.size() - 1;
            flows.add(new CashFlow(
                    start,
                    end,
                    bond.businessDayConvention().adjust(end, calendar),
                    coupon,
                    last ? bond.faceValue() : BigDecimal.ZERO));
            start = end;
        }
        return List.copyOf(flows);
    }

    private static LocalDate periodEnd(LocalDate maturity, int k, int months, boolean endOfMonth) {
        LocalDate d = maturity.minusMonths((long) k * months);
        return endOfMonth ? d.withDayOfMonth(d.lengthOfMonth()) : d;
    }

    private static boolean isLastDayOfMonth(LocalDate date) {
        return date.getDayOfMonth() == date.lengthOfMonth();
    }
}