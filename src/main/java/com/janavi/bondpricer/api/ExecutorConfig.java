package com.janavi.bondpricer.api;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class ExecutorConfig {

    /** Pricing is CPU-bound, so the pool is sized to the number of cores. */
    @Bean(destroyMethod = "shutdown")
    public ExecutorService pricingExecutor() {
        int threads = Runtime.getRuntime().availableProcessors();
        AtomicInteger counter = new AtomicInteger();
        return Executors.newFixedThreadPool(threads, runnable -> {
            Thread t = new Thread(runnable, "pricing-" + counter.incrementAndGet());
            t.setDaemon(true);
            return t;
        });
    }
}