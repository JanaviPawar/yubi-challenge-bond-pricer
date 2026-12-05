package com.janavi.bondpricer.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.janavi.bondpricer.daycount.DayCount;
import com.janavi.bondpricer.domain.BusinessDayConvention;
import com.janavi.bondpricer.domain.Frequency;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class PricingServiceTest {

    private final PricingService service = new PricingService();

    private static PricingRequest request(LocalDate settlement, BigDecimal yield, BigDecimal cleanPrice) {
        return new PricingRequest(new BigDecimal("1000"), new BigDecimal("0.06"), Frequency.SEMI_ANNUAL,
                LocalDate.of(2024, 1, 15), LocalDate.of(2026, 1, 15), DayCount.THIRTY_360,
                BusinessDayConvention.NONE, settlement, yield, cleanPrice, null);
    }

    private static final LocalDate ISSUE = LocalDate.of(2024, 1, 15);

    @Test
    void goldenYieldToPrice() {
        PricingResponse r = service.price(request(ISSUE, new BigDecimal("0.08"), null));
        assertTrue(r.ok());
        assertEquals(96.3701048, r.dirtyPrice().doubleValue(), 1e-5);
        assertEquals(0, r.accruedInterest().signum());
        assertEquals(0.08, r.yield().doubleValue(), 1e-12);
    }

    @Test
    void cleanPriceToYieldRoundTrips() {
        LocalDate settle = LocalDate.of(2024, 3, 1);
        PricingResponse priced = service.price(request(settle, new BigDecimal("0.08"), null));
        PricingResponse solved = service.price(request(settle, null, priced.cleanPrice()));

        assertTrue(solved.ok());
        assertEquals(0.08, solved.yield().doubleValue(), 1e-7);
        assertEquals(0, priced.dirtyPrice().compareTo(solved.dirtyPrice()));
    }

    @Test
    void roundedPricesKeepTheIdentityCleanPlusAccruedEqualsDirty() {
        PricingResponse r = service.price(request(LocalDate.of(2024, 3, 1), new BigDecimal("0.0765"), null));
        assertEquals(0, r.cleanPrice().add(r.accruedInterest()).compareTo(r.dirtyPrice()));
    }

    @Test
    void riskMeasuresArePresentAndSensible() {
        PricingResponse r = service.price(request(ISSUE, new BigDecimal("0.08"), null));
        assertEquals(1.9125, r.macaulayDuration(), 1e-3);
        assertTrue(r.modifiedDuration() > 1.8 && r.modifiedDuration() < 1.9);
        assertTrue(r.convexity() > 0 && r.dv01() > 0);
    }

    @Test
    void exactlyOneOfYieldOrCleanPriceIsRequired() {
        PricingResponse both = service.price(request(ISSUE, new BigDecimal("0.08"), new BigDecimal("99")));
        PricingResponse neither = service.price(request(ISSUE, null, null));
        assertFalse(both.ok());
        assertFalse(neither.ok());
        assertTrue(both.error().contains("exactly one"));
    }

    @Test
    void missingFieldIsNamedInTheError() {
        PricingRequest bad = new PricingRequest(null, new BigDecimal("0.06"), Frequency.SEMI_ANNUAL,
                ISSUE, LocalDate.of(2026, 1, 15), DayCount.THIRTY_360, null, ISSUE,
                new BigDecimal("0.08"), null, null);
        PricingResponse r = service.price(bad);
        assertFalse(r.ok());
        assertTrue(r.error().contains("faceValue"));
    }

    @Test
    void settlementOutsideBondLifeIsRejected() {
        assertFalse(service.price(request(LocalDate.of(2026, 1, 15), new BigDecimal("0.08"), null)).ok());
        assertFalse(service.price(request(LocalDate.of(2023, 12, 31), new BigDecimal("0.08"), null)).ok());
    }
}