package com.say5.inventory.sqs;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.time.Duration;
import org.springframework.stereotype.Component;

/**
 * Consumer-side dedupe set, isolated from the producer-side {@link RequestIdDeduper}. SQS provides
 * at-least-once delivery; this class lets the cache-fanout consumer skip duplicate deliveries of
 * the same message body. It is intentionally separate from the producer dedupe so the originating
 * node can both: (a) accept a client request (producer dedupe sees it for the first time, owns the
 * mutation) and (b) also apply the fanout event to its local cache when SQS echoes it back.
 */
@Component
public class ConsumerMessageDeduper {

    private final Cache<String, Boolean> applied = Caffeine.newBuilder()
            .expireAfterWrite(Duration.ofMinutes(5))
            .maximumSize(100_000)
            .build();

    /**
     * @return true if this message was not previously applied to the local cache; false if it
     *     duplicates an earlier delivery.
     */
    public boolean firstApply(String requestId) {
        if (requestId == null || requestId.isBlank()) {
            return true;
        }
        return applied.asMap().putIfAbsent(requestId, Boolean.TRUE) == null;
    }

    long approximateSize() {
        return applied.estimatedSize();
    }
}
