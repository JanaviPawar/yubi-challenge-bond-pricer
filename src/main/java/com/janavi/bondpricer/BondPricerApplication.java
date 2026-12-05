package com.janavi.bondpricer;

import com.janavi.bondpricer.bench.EvaluationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class BondPricerApplication {
    public static void main(String[] args) throws Exception {
        if (args.length > 0 && args[0].equals("evaluate")) {
            EvaluationRunner.run(args);
            return;
        }
        SpringApplication.run(BondPricerApplication.class, args);
    }
}