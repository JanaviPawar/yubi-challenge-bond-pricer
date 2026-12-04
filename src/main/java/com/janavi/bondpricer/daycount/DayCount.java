package com.janavi.bondpricer.daycount;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;
import java.time.Year;
import java.time.temporal.ChronoUnit;

/**
 * Day-count conventions. All methods are pure and stateless, hence thread-safe.
 * Invariant: end must not be before start (otherwise IllegalArgumentException).
 */
public enum DayCount {

    /** 30/360 bond basis: D1=31 -> 30; D2=31 -> 30 only if D1 is 30 (after adjustment). */
    THIRTY_360("30/360") {
        @Override
        public long days(LocalDate start, LocalDate end) {
            requireOrdered(start, end);
            int d1 = start.getDayOfMonth();
            int d2 = end.getDayOfMonth();
            if (d1 == 31) d1 = 30;
            if (d2 == 31 && d1 == 30) d2 = 30;
            return thirtyDays(start, end, d1, d2);
        }

        @Override
        public BigDecimal yearFraction(LocalDate start, LocalDate end) {
            return ratio(days(start, end), 360);
        }
    },

    /** 30E/360 (Eurobond): any 31st becomes the 30th, for both dates. */
    THIRTY_E_360("30E/360") {
        @Override
        public long days(LocalDate start, LocalDate end) {
            requireOrdered(start, end);
            int d1 = Math.min(start.getDayOfMonth(), 30);
            int d2 = Math.min(end.getDayOfMonth(), 30);
            return thirtyDays(start, end, d1, d2);
        }

        @Override
        public BigDecimal yearFraction(LocalDate start, LocalDate end) {
            return ratio(days(start, end), 360);
        }
    },

    ACT_360("ACT/360") {
        @Override
        public long days(LocalDate start, LocalDate end) {
            requireOrdered(start, end);
            return ChronoUnit.DAYS.between(start, end);
        }

        @Override
        public BigDecimal yearFraction(LocalDate start, LocalDate end) {
            return ratio(days(start, end), 360);
        }
    },

    ACT_365F("ACT/365F") {
        @Override
        public long days(LocalDate start, LocalDate end) {
            requireOrdered(start, end);
            return ChronoUnit.DAYS.between(start, end);
        }

        @Override
        public BigDecimal yearFraction(LocalDate start, LocalDate end) {
            return ratio(days(start, end), 365);
        }
    },

    /** ACT/ACT ISDA: days in each calendar year divided by that year's length (365 or 366). */
    ACT_ACT_ISDA("ACT/ACT ISDA") {
        @Override
        public long days(LocalDate start, LocalDate end) {
            requireOrdered(start, end);
            return ChronoUnit.DAYS.between(start, end);
        }

        @Override
        public BigDecimal yearFraction(LocalDate start, LocalDate end) {
            requireOrdered(start, end);
            BigDecimal total = BigDecimal.ZERO;
            for (int y = start.getYear(); y <= end.getYear(); y++) {
                LocalDate yearStart = LocalDate.of(y, 1, 1);
                LocalDate yearEnd = LocalDate.of(y + 1, 1, 1);
                LocalDate from = start.isAfter(yearStart) ? start : yearStart;
                LocalDate to = end.isBefore(yearEnd) ? end : yearEnd;
                long d = ChronoUnit.DAYS.between(from, to);
                if (d > 0) {
                    total = total.add(ratio(d, Year.isLeap(y) ? 366 : 365));
                }
            }
            return total;
        }
    };

    private final String label;

    DayCount(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    /** Number of days between start and end under this convention. */
    public abstract long days(LocalDate start, LocalDate end);

    /** Year fraction between start and end under this convention. */
    public abstract BigDecimal yearFraction(LocalDate start, LocalDate end);

    // ---- helpers (package-private static so constant bodies can use them) ----

    static void requireOrdered(LocalDate start, LocalDate end) {
        if (start == null || end == null) {
            throw new IllegalArgumentException("dates must not be null");
        }
        if (end.isBefore(start)) {
            throw new IllegalArgumentException("end " + end + " is before start " + start);
        }
    }

    static long thirtyDays(LocalDate start, LocalDate end, int d1, int d2) {
        return 360L * (end.getYear() - start.getYear())
                + 30L * (end.getMonthValue() - start.getMonthValue())
                + (d2 - d1);
    }

    static BigDecimal ratio(long numerator, long denominator) {
        return BigDecimal.valueOf(numerator)
                .divide(BigDecimal.valueOf(denominator), MathContext.DECIMAL128);
    }
}