package com.janavi.bondpricer.api;

import java.util.ArrayList;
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
    private static final int MAX_CHUNK = 500;
    private static final int CHUNKS_PER_THREAD = 4;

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

        List<PricingRequest> items = request.items();
        int n = items.size();
        int threads = Runtime.getRuntime().availableProcessors();
        // Chunked tasks: far less scheduling and allocation overhead than one task per bond,
        // but still at least CHUNKS_PER_THREAD tasks per thread so small batches stay parallel.
        int chunk = Math.max(1, Math.min(MAX_CHUNK, (n + threads * CHUNKS_PER_THREAD - 1) / (threads * CHUNKS_PER_THREAD)));

        long start = System.nanoTime();
        List<CompletableFuture<List<PricingResponse>>> futures = new ArrayList<>();
        for (int from = 0; from < n; from += chunk) {
            final int lo = from;
            final int hi = Math.min(n, from + chunk);
            futures.add(CompletableFuture.supplyAsync(() -> {
                List<PricingResponse> part = new ArrayList<>(hi - lo);
                for (int i = lo; i < hi; i++) {
                    part.add(service.price(items.get(i)));
                }
                return part;
            }, executor));
        }
        List<PricingResponse> results = new ArrayList<>(n);
        for (CompletableFuture<List<PricingResponse>> f : futures) {
            results.addAll(f.join());   // joined in submission order, so output order = input order
        }
        long elapsedMicros = (System.nanoTime() - start) / 1_000;

        int succeeded = (int) results.stream().filter(PricingResponse::ok).count();
        return new BatchResponse(results.size(), succeeded, results.size() - succeeded, elapsedMicros, results);
    }
}