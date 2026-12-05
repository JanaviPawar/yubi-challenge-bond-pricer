package com.janavi.bondpricer.api;

import java.util.List;

public record BatchResponse(int count, int succeeded, int failed, long elapsedMicros,
                            List<PricingResponse> results) {
}