package com.janavi.bondpricer.api;

import java.util.List;

public record BatchRequest(List<PricingRequest> items) {
}