package com.say5.inventory.api;

import com.say5.inventory.conflict.ConflictResolutionExceededException;
import com.say5.inventory.conflict.InsufficientStockException;
import com.say5.inventory.conflict.SkuNotFoundException;
import java.time.Instant;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class ApiExceptionHandler {

    @ExceptionHandler(SkuNotFoundException.class)
    public ResponseEntity<Map<String, Object>> notFound(SkuNotFoundException e) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(body("sku_not_found", e.getMessage()));
    }

    @ExceptionHandler(InsufficientStockException.class)
    public ResponseEntity<Map<String, Object>> insufficient(InsufficientStockException e) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(Map.of(
                        "error", "insufficient_stock",
                        "requested", e.requested(),
                        "available", e.available(),
                        "ts", Instant.now().toString()));
    }

    @ExceptionHandler(ConflictResolutionExceededException.class)
    public ResponseEntity<Map<String, Object>> exhausted(ConflictResolutionExceededException e) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(body("conflict_retries_exhausted", e.getMessage()));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, Object>> badArg(IllegalArgumentException e) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(body("bad_request", e.getMessage()));
    }

    private Map<String, Object> body(String code, String message) {
        return Map.of("error", code, "message", message, "ts", Instant.now().toString());
    }
}
