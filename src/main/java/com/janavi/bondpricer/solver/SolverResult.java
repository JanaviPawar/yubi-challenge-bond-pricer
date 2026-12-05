package com.janavi.bondpricer.solver;

public record SolverResult(double yield, int iterations, boolean usedFallback) {
}