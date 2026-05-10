package com.say5.inventory.sqs;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.time.Duration;
import org.springframework.stereotype.Component;

/**
 * 5-minute TTL set tracking recently seen request_ids. SQS provides at-least-once delivery, so any
 * idempotent consumer must dedupe; we also dedupe on the producer side for retried HTTP requests.
 */
@Component
public class RequestIdDeduper {

    private final Cache<String, Boolean> seen = Caffeine.newBuilder()
            .expireAfterWrite(Duration.ofMinutes(5))
            .maximumSize(100_000)
            .build();

    /** @return true if this is the first time we've seen the id; false if it's a duplicate. */
    public boolean firstSeen(String requestId) {
        if (requestId == null || requestId.isBlank()) {
            return true;
        }
        return seen.asMap().putIfAbsent(requestId, Boolean.TRUE) == null;
    }

    long approximateSize() {
        return seen.estimatedSize();
    }
}
