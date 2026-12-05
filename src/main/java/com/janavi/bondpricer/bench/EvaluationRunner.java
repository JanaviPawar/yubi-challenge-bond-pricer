package com.janavi.bondpricer.bench;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.janavi.bondpricer.api.PricingRequest;
import com.janavi.bondpricer.api.PricingResponse;
import com.janavi.bondpricer.api.PricingService;
import com.janavi.bondpricer.daycount.DayCount;
import com.janavi.bondpricer.domain.BusinessDayConvention;
import com.janavi.bondpricer.domain.Frequency;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** End-to-end evaluation: sample bonds, invariant checks and benchmarks. Run with: evaluate [file] [n]. */
public final class EvaluationRunner {

    private static final long SEED = 42L;
    private static final int CHUNK = 500;
    private static final int REPEATS = 3;
    private static final PricingService SERVICE = new PricingService();

    private record Workload(List<PricingRequest> requests, BigDecimal[] sourceYield) {
    }

    private EvaluationRunner() {
    }

    public static void run(String[] args) throws Exception {
        Path sampleFile = Path.of(args.length > 1 ? args[1] : "sample-data/sample-bonds.json");
        int n = args.length > 2 ? Integer.parseInt(args[2]) : 100_000;
        if (n < 1000) {
            throw new IllegalArgumentException("workload size must be at least 1000");
        }
        printEnvironment(n);
        runSamples(sampleFile);
        runBenchmark(n);
    }

    private static void out(String format, Object... args) {
        System.out.printf(Locale.ROOT, format, args);
    }

    private static void printEnvironment(int n) {
        Runtime rt = Runtime.getRuntime();
        out("=== Environment ===%n");
        out("java=%s (%s)%n", System.getProperty("java.version"), System.getProperty("java.vm.name"));
        out("os=%s %s, arch=%s%n", System.getProperty("os.name"), System.getProperty("os.version"),
                System.getProperty("os.arch"));
        out("cores=%d, maxHeapMB=%d%n", rt.availableProcessors(), rt.maxMemory() / (1024 * 1024));
        out("workload=%d synthetic bonds, seed=%d, parallel chunk=%d, best of %d runs%n", n, SEED, CHUNK, REPEATS);
    }

    private static void runSamples(Path sampleFile) throws Exception {
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
        PricingRequest[] samples = mapper.readValue(sampleFile.toFile(), PricingRequest[].class);

        out("%n=== Sample bonds (%s) ===%n", sampleFile);
        out("%-3s %-4s %-13s %-13s %-11s %-14s %-9s %-9s%n",
                "#", "ok", "clean", "dirty", "accrued", "yield", "modDur", "convexity");
        for (int i = 0; i < samples.length; i++) {
            PricingResponse r = SERVICE.price(samples[i]);
            if (r.ok()) {
                out("%-3d %-4s %-13s %-13s %-11s %-14s %-9.4f %-9.4f%n", i + 1, "yes",
                        r.cleanPrice().toPlainString(), r.dirtyPrice().toPlainString(),
                        r.accruedInterest().toPlainString(), r.yield().toPlainString(),
                        r.modifiedDuration(), r.convexity());
            } else {
                out("%-3d %-4s %s%n", i + 1, "NO", r.error());
            }
        }
    }

    private static void runBenchmark(int n) throws Exception {
        Workload w = buildWorkload(n);
        List<PricingRequest> reqs = w.requests();

        // JIT warm-up, results discarded
        for (int i = 0; i < Math.min(n, 20_000); i++) {
            SERVICE.price(reqs.get(i));
        }

        // sequential run with per-request latency
        long[] latencies = new long[n];
        List<PricingResponse> sequential = new ArrayList<>(n);
        long t0 = System.nanoTime();
        for (int i = 0; i < n; i++) {
            long s = System.nanoTime();
            sequential.add(SERVICE.price(reqs.get(i)));
            latencies[i] = System.nanoTime() - s;
        }
        long seqNanos = System.nanoTime() - t0;
        long[] sorted = latencies.clone();
        Arrays.sort(sorted);

        // invariants on the sequential results
        int failures = 0;
        int identityViolations = 0;
        double maxYieldError = 0.0;
        int roundTrips = 0;
        for (int i = 0; i < n; i++) {
            PricingResponse r = sequential.get(i);
            if (!r.ok()) {
                failures++;
                continue;
            }
            if (r.cleanPrice().add(r.accruedInterest()).compareTo(r.dirtyPrice()) != 0) {
                identityViolations++;
            }
            BigDecimal source = w.sourceYield()[i];
            if (source != null) {
                roundTrips++;
                maxYieldError = Math.max(maxYieldError, r.yield().subtract(source).abs().doubleValue());
            }
        }

        // parallel runs
        int cores = Runtime.getRuntime().availableProcessors();
        ExecutorService pool = Executors.newFixedThreadPool(cores);
        List<PricingResponse> perItem = null;
        List<PricingResponse> chunked = null;
        long bestPerItem = Long.MAX_VALUE;
        long bestChunked = Long.MAX_VALUE;
        try {
            for (int rep = 0; rep < REPEATS; rep++) {
                long s = System.nanoTime();
                perItem = priceParallelPerItem(pool, reqs);
                bestPerItem = Math.min(bestPerItem, System.nanoTime() - s);

                s = System.nanoTime();
                chunked = priceParallelChunked(pool, reqs);
                bestChunked = Math.min(bestChunked, System.nanoTime() - s);
            }
        } finally {
            pool.shutdown();
        }
        boolean identical = sequential.equals(perItem) && sequential.equals(chunked);

        out("%n=== Invariants over %d synthetic bonds ===%n", n);
        out("failed requests: %d%n", failures);
        out("clean + accrued == dirty violations: %d%n", identityViolations);
        out("parallel results identical to sequential (per-item and chunked): %s%n", identical);
        out("price->yield round trips: %d, max |yield error|: %.3e (input price rounded to 6 dp)%n",
                roundTrips, maxYieldError);

        out("%n=== Single-request latency (1 thread, microseconds) ===%n");
        out("p50=%.2f  p95=%.2f  p99=%.2f  max=%.2f%n", percentileMicros(sorted, 0.50),
                percentileMicros(sorted, 0.95), percentileMicros(sorted, 0.99), sorted[n - 1] / 1_000.0);

        double seqRate = n / (seqNanos / 1e9);
        double itemRate = n / (bestPerItem / 1e9);
        double chunkRate = n / (bestChunked / 1e9);
        out("%n=== Throughput (requests/second) ===%n");
        out("sequential (1 thread):       %,.0f%n", seqRate);
        out("parallel per-item (%d thr):  %,.0f  (speedup %.2fx)%n", cores, itemRate, itemRate / seqRate);
        out("parallel chunked (%d thr):   %,.0f  (speedup %.2fx)%n", cores, chunkRate, chunkRate / seqRate);
        out("note: latency is timed per call with System.nanoTime(), which adds roughly 0.03-0.1 us.%n");
    }

    private static double percentileMicros(long[] sorted, double p) {
        int idx = (int) Math.ceil(p * sorted.length) - 1;
        return sorted[Math.max(0, idx)] / 1_000.0;
    }

    private static List<PricingResponse> priceParallelPerItem(ExecutorService pool, List<PricingRequest> reqs)
            throws Exception {
        List<Future<PricingResponse>> futures = new ArrayList<>(reqs.size());
        for (PricingRequest r : reqs) {
            futures.add(pool.submit(() -> SERVICE.price(r)));
        }
        List<PricingResponse> result = new ArrayList<>(reqs.size());
        for (Future<PricingResponse> f : futures) {
            result.add(f.get());
        }
        return result;
    }

    private static List<PricingResponse> priceParallelChunked(ExecutorService pool, List<PricingRequest> reqs)
            throws Exception {
        List<Future<List<PricingResponse>>> futures = new ArrayList<>();
        for (int from = 0; from < reqs.size(); from += CHUNK) {
            final int start = from;
            final int end = Math.min(reqs.size(), from + CHUNK);
            futures.add(pool.submit(() -> {
                List<PricingResponse> part = new ArrayList<>(end - start);
                for (int i = start; i < end; i++) {
                    part.add(SERVICE.price(reqs.get(i)));
                }
                return part;
            }));
        }
        List<PricingResponse> result = new ArrayList<>(reqs.size());
        for (Future<List<PricingResponse>> f : futures) {
            result.addAll(f.get());
        }
        return result;
    }

    /** Deterministic synthetic portfolio. Half the requests give a yield, half give a clean price to solve. */
    private static Workload buildWorkload(int n) {
        Random rnd = new Random(SEED);
        Frequency[] freqs = Frequency.values();
        DayCount[] dayCounts = DayCount.values();
        BusinessDayConvention[] conventions = BusinessDayConvention.values();

        List<PricingRequest> requests = new ArrayList<>(n);
        BigDecimal[] sourceYield = new BigDecimal[n];

        for (int i = 0; i < n; i++) {
            Frequency f = freqs[rnd.nextInt(freqs.length)];
            DayCount dc = dayCounts[rnd.nextInt(dayCounts.length)];
            BusinessDayConvention bdc = conventions[rnd.nextInt(conventions.length)];
            LocalDate issue = LocalDate.of(2015, 1, 1).plusDays(rnd.nextInt(4000));
            int periods = 2 + rnd.nextInt(60);
            LocalDate maturity = issue.plusMonths((long) periods * f.monthsPerPeriod());
            if (rnd.nextInt(10) < 3) {
                maturity = maturity.plusDays(1 + rnd.nextInt(60)); // odd first coupon (stub)
            }
            long life = ChronoUnit.DAYS.between(issue, maturity);
            LocalDate settlement = issue.plusDays(rnd.nextInt((int) Math.max(1, life - 30)));
            BigDecimal face = rnd.nextBoolean() ? new BigDecimal("1000") : new BigDecimal("100000");
            BigDecimal coupon = BigDecimal.valueOf(rnd.nextInt(1300), 4);   // 0.00% - 12.99%
            BigDecimal yield = BigDecimal.valueOf(100 + rnd.nextInt(1400), 4); // 1.00% - 14.99%

            PricingRequest byYield = new PricingRequest(face, coupon, f, issue, maturity, dc, bdc, settlement,
                    yield, null, null);
            if (rnd.nextBoolean()) {
                requests.add(byYield);
            } else {
                PricingResponse priced = SERVICE.price(byYield);
                if (priced.ok()) {
                    requests.add(new PricingRequest(face, coupon, f, issue, maturity, dc, bdc, settlement,
                            null, priced.cleanPrice(), null));
                    sourceYield[i] = yield;
                } else {
                    requests.add(byYield);
                }
            }
        }
        return new Workload(requests, sourceYield);
    }
}