# Yubi Engineering Campus Challenge - Problem 1: High-Precision Bond Pricing Engine

Deterministic, thread-safe bond pricing in Java 17 / Spring Boot: clean and dirty price, accrued
interest, yield (price to yield and back), and price sensitivity (duration, convexity, DV01).

## Run it (one command)
Requires Docker. From the repository root:

```
make run
```

Without `make` (for example Windows PowerShell):

```
docker build -t yubi-bond-pricer .
docker run --rm yubi-bond-pricer
```

This builds and runs end-to-end on sample data: it prices 6 sample bonds, generates 100,000 seeded
synthetic bonds, verifies invariants, and prints latency and throughput.

Measured on the author's machine (Windows 11, Docker Desktop): about 90 s to build with the base
images cached, plus about 14 s to run. A first-ever build that also pulled the base images took about
5 minutes on a slow connection (earlier Dockerfile revision).

| Command | What it does |
|---|---|
| `make run` | Build the image, run the evaluation on sample data |
| `make test` | Run all 60 tests (needs JDK 17 and Maven 3.9) |
| `make serve` | Start the REST API on port 8080 |

## REST API
`POST /api/v1/price` prices one bond; `POST /api/v1/price/batch` prices up to 10,000 (`{"items":[...]}`).
Provide exactly one of `yield` (annual decimal, 0.08 = 8%) or `cleanPrice` (per 100 face).
Optional: `endOfMonth` (true applies the end-of-month rule when maturity is a month end), `businessDayConvention`, `holidays`.

```
curl -X POST localhost:8080/api/v1/price -H "Content-Type: application/json" -d '{
  "faceValue": 1000, "couponRate": 0.06, "frequency": "SEMI_ANNUAL",
  "issueDate": "2024-01-15", "maturityDate": "2026-01-15",
  "dayCount": "THIRTY_360", "businessDayConvention": "NONE",
  "settlementDate": "2024-03-01", "yield": 0.08 }'
```

A single request returns HTTP 400 with `{"ok":false,"error":"..."}` for bad input. In a batch, a bad
item returns `ok:false` for that item only.

## Execution flow
```
request -> PricingService (validate)
        -> ScheduleGenerator (cash flows, built backwards from maturity)
        -> BondPricer.prepare (remaining flows + accrued interest = PricingContext)
        -> dirtyPrice(yield)   or   YieldSolver (Newton-Raphson, Brent fallback)
        -> RiskCalculator (Macaulay/modified duration, convexity, DV01, yield elasticity)
        -> PricingResponse
```

## Repository layout
```
src/main/java/com/janavi/bondpricer/
  daycount/  DayCount: 30/360, 30E/360, ACT/360, ACT/365F, ACT/ACT ISDA
  domain/    Bond, CashFlow, Frequency, BusinessDayConvention, HolidayCalendar, PriceResult
  schedule/  ScheduleGenerator
  pricing/   BondPricer, PricingContext
  solver/    YieldSolver
  risk/      RiskCalculator, RiskMeasures
  api/       controller, service, request/response records, thread pool
  bench/     EvaluationRunner (used by `make run`)
tests/       unit, golden, edge-case and property-based (jqwik) tests
sample-data/ sample-bonds.json
```

## Conventions and assumptions
- Yields are annual, compounded at the coupon frequency. Prices are per 100 face.
- Accrued interest = period coupon x elapsed/period, measured with the bond's day count.
- Accrual dates are unadjusted; payment dates follow the business-day rule. Discounting uses accrual dates.
- "Price elasticity" is implemented as price sensitivity to yield.
- Not modelled: ex-coupon periods and the US 30/360 end-of-February rule (30/360 here is the bond-basis variant). End-of-month coupon dates are opt-in via `endOfMonth`.

## Reproducibility
Spring Boot 3.3.5 parent (pins all managed dependency versions), jqwik 1.9.1, and exact Docker image
tags (`maven:3.9.9-eclipse-temurin-17`, `eclipse-temurin:17.0.12_7-jre-jammy`). The image build skips
tests to stay within the time limit; run `make test` for the full suite.

See `SUBMISSION.md` for the engineering write-up.