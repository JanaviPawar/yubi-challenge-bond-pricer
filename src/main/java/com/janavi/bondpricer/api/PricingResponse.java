package com.janavi.bondpricer.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.janavi.bondpricer.domain.PriceResult;
import com.janavi.bondpricer.risk.RiskMeasures;
import java.math.BigDecimal;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record PricingResponse(
        boolean ok,
        String error,
        BigDecimal cleanPrice,
        BigDecimal dirtyPrice,
        BigDecimal accruedInterest,
        BigDecimal yield,
        Double macaulayDuration,
        Double modifiedDuration,
        Double convexity,
        Double dv01,
        Double yieldElasticity) {

    static PricingResponse success(PriceResult p, BigDecimal yield, RiskMeasures m) {
        return new PricingResponse(true, null, p.cleanPrice(), p.dirtyPrice(), p.accruedInterest(), yield,
                m.macaulayDuration(), m.modifiedDuration(), m.convexity(), m.dv01(), m.yieldElasticity());
    }

    static PricingResponse failure(String message) {
        return new PricingResponse(false, message == null ? "invalid request" : message,
                null, null, null, null, null, null, null, null, null);
    }
}