Submission Header: Problem 1 - High-Precision Bond Pricing Engine
Candidate Name: Janavi Pawar
Institution & Roll Identifier: Vellore Institute of Technology | YOUR-ROLL-NUMBER
GitHub Repository Link: https://github.com/YOUR-USERNAME/yubi-challenge-bond-pricer
Target Commit Hash: TODO-SHA

## 1. Problem Definition
Given a term sheet (face, coupon, frequency, dates, day count, business-day rule, holidays), a settlement date, and a yield or clean price, return clean/dirty price, accrued interest, yield and price sensitivity, deterministically at batch scale. I read "price elasticity" as price sensitivity to yield (duration, convexity, DV01); a demand-curve reading needs data the brief lacks.

## 2. Solution Approach with Use Case
Use case: a desk prices thousands of bonds from yields or clean prices.
1. POST term sheets to `/api/v1/price/batch` (one bond: `/price`).
2. Each item is validated; exactly one of yield or cleanPrice is allowed; a bad item fails alone, not the batch.
3. The schedule is built backwards from maturity (prorated short first coupon, business-day rule on payment dates).
4. Accrued, dirty and clean price are computed; a clean price is solved back to a yield; risk measures are returned.

Trade-offs:
- Dates anchored to maturity avoid month-end drift; no explicit end-of-month flag.
- Batches use chunked tasks on a fixed pool; one task per bond was 1.4-1.9x slower in my harness (2 GB heap, not profiled).

## 3. User Interface Design
No GUI: JSON REST API (Spring Boot) plus a CLI evaluation runner; errors name the offending field.

## 4. System Architecture & Technical Approach
With r = 1 + y/f, w = fraction of current period remaining, CF_i remaining cash flows:
- Dirty P = sum of CF_i * r^-(w+i); accrued = coupon * days(start, settle)/days(start, end) under the bond's day count; clean = P - accrued.
- Modified duration = -P'/P; convexity = P''/P; DV01 = ModDur * P * 1e-4 (analytic, single pass).

Choices:
- Immutable records and enum strategies: stateless, lock-free, thread-safe.
- BigDecimal (DECIMAL128) for accruals, double for discounting (fractional powers); rounded once at output, clean = dirty - accrued, so the identity survives rounding.
- Newton-Raphson with analytic derivative, falling back to bracketing plus Brent when Newton leaves the domain or stalls; price strictly decreases in yield, so the root is unique.
- Fixed thread pool sized to cores (CPU-bound), results in input order, 10,000-item cap.

## 5. Invariants, Concurrency & Edge Conditions
55 tests: 45 example tests and 10 property tests (1,000 random cases each).
- Price = par when yield = coupon on any coupon date.
- Price non-increasing in yield; price->yield->price round-trips; Newton and Brent agree.
- clean + accrued = dirty (also after rounding); 0 <= accrued <= one coupon.
- Schedules contiguous, principal repaid once, stub <= regular coupon; derivatives match finite differences; parallel = sequential.

Edge cases: leap days, ACT/ACT year splits, 31st rules, 29 Feb start, zero-length stub, settlement on a coupon date or outside bond life, negative/extreme yields, malformed JSON, oversized batch, chunk boundaries.

## 6. Empirical Benchmarks & Performance Metrics
Environment: Docker (Linux, Java 17.0.12, 12 CPUs, 1.9 GB heap) on Windows 11/WSL2, in-process (no HTTP), best of 3 after JIT warm-up, three runs. Workload: 100,000 synthetic bonds (seed 42): all day counts and frequencies, 30% stubs, half priced from yield, half solved from clean price.
- Failed requests 0; invariant violations 0; parallel = sequential.
- Round trips (49,880): max yield error 1.1e-7, limited by 6-dp price input.
- Latency (1 thread): p50 15.3-15.5 us, p95 56-67 us, p99 99-132 us; max 19-107 ms outliers (not profiled).
- Throughput: 38.7-43.1k/s sequential; 128-172k/s one task per bond (3.2-4.0x); 234-250k/s chunked (5.4-6.5x). Native JVM, 4 GB heap: variants within 2.4%.

Not measured: HTTP/JSON overhead; REST endpoint not load-tested.

## 7. Trade-Off Analysis & Scalability Limits
- double discounting: faster; error ~1e-13, far below quoted precision.
- Gaps: no ex-coupon period, no US 30/360 end-of-February rule, no end-of-month flag.
- At 10x, JSON serialization and the batch cap, not pricing, will bind; schedules are rebuilt per bond and BigDecimal allocation drives GC. Remediation: schedule cache by term sheet, streaming NDJSON, primitive-double hot path, scale out behind a queue.

## 8. AI Assistance Audit Log
Tools: Claude (Anthropic) for design and code/test drafting; Maven, JUnit 5, jqwik for verification. I ran every build myself.
Flawed output:
1. Linux shell commands and a Java 21 assumption on my Windows/Java 17 machine. Diagnosis: PowerShell errors and `java -version`. Fix: PowerShell equivalents, `java.version=17`.
2. My AI-drafted batch design used one task per bond; Docker benchmarks showed it 1.4-1.9x slower than chunked tasks (probably GC pressure; not profiled). Fix: chunked endpoint (<=500 items, order preserved) plus a boundary test.