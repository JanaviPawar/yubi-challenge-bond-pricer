package com.janavi.bondpricer.api;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class PricingController {

    static final int MAX_BATCH = 10_000;

    private final PricingService service;
    private final ExecutorService executor;

    public PricingController(PricingService service, ExecutorService executor) {
        this.service = service;
        this.executor = executor;
    }

    @PostMapping("/price")
    public ResponseEntity<PricingResponse> price(@RequestBody PricingRequest request) {
        PricingResponse response = service.price(request);
        return response.ok() ? ResponseEntity.ok(response) : ResponseEntity.badRequest().body(response);
    }

    @PostMapping("/price/batch")
    public BatchResponse batch(@RequestBody BatchRequest request) {
        if (request == null || request.items() == null || request.items().isEmpty()) {
            throw new IllegalArgumentException("items must not be empty");
        }
        if (request.items().size() > MAX_BATCH) {
            throw new IllegalArgumentException("batch too large: maximum is " + MAX_BATCH + " items");
        }

        long start = System.nanoTime();
        List<CompletableFuture<PricingResponse>> futures = request.items().stream()
                .map(item -> CompletableFuture.supplyAsync(() -> service.price(item), executor))
                .toList();
        List<PricingResponse> results = futures.stream().map(CompletableFuture::join).toList(); // keeps input order
        long elapsedMicros = (System.nanoTime() - start) / 1_000;

        int succeeded = (int) results.stream().filter(PricingResponse::ok).count();
        return new BatchResponse(results.size(), succeeded, results.size() - succeeded, elapsedMicros, results);
    }
}