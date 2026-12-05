package com.janavi.bondpricer.api;

import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class ApiExceptionHandler {

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<PricingResponse> badRequest(IllegalArgumentException e) {
        return ResponseEntity.badRequest().body(PricingResponse.failure(e.getMessage()));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<PricingResponse> unreadable(HttpMessageNotReadableException e) {
        return ResponseEntity.badRequest().body(PricingResponse.failure("malformed request body"));
    }
}