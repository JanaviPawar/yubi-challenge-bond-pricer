package com.janavi.bondpricer.domain;

public enum Frequency {
    ANNUAL(1), SEMI_ANNUAL(2), QUARTERLY(4), MONTHLY(12);

    private final int perYear;

    Frequency(int perYear) {
        this.perYear = perYear;
    }

    public int perYear() {
        return perYear;
    }

    public int monthsPerPeriod() {
        return 12 / perYear;
    }
}