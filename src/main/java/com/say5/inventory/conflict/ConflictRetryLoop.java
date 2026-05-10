package com.say5.inventory.conflict;

import com.say5.inventory.config.InventoryProperties;
import com.say5.inventory.ddb.InventoryRepository;
import com.say5.inventory.model.InventoryRecord;
import com.say5.inventory.model.SkuKey;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.dynamodb.model.ConditionalCheckFailedException;

/**
 * Bounded retry loop for {@link InventoryRepository} conditional writes.
 *
 * <p>On {@link ConditionalCheckFailedException} we cannot tell directly whether the cause was (a)
 * insufficient stock or (b) a version race. We re-read the current record and disambiguate:
 *
 * <ul>
 *   <li>If {@code available < qty}: insufficient stock, fail-fast (no retry).
 *   <li>Else: version mismatch — back off and retry with the freshly observed version.
 * </ul>
 *
 * Retries are bounded; on exhaustion we throw {@link ConflictResolutionExceededException} so the
 * caller can surface a 409.
 */
@Component
public class ConflictRetryLoop {

    private static final Logger log = LoggerFactory.getLogger(ConflictRetryLoop.class);

    private final InventoryRepository repo;
    private final InventoryProperties props;
    private final RetryClock clock;

    @Autowired
    public ConflictRetryLoop(InventoryRepository repo, InventoryProperties props) {
        this(repo, props, RetryClock.REAL);
    }

    ConflictRetryLoop(InventoryRepository repo, InventoryProperties props, RetryClock clock) {
        this.repo = repo;
        this.props = props;
        this.clock = clock;
    }

    public InventoryRecord reserve(SkuKey key, long qty) {
        return loop(
                key,
                qty,
                "reserve",
                (k, q, v) -> repo.conditionalReserve(k, q, v),
                (rec, q) -> repo.assertSufficient(rec, q));
    }

    public InventoryRecord release(SkuKey key, long qty) {
        return loop(key, qty, "release", (k, q, v) -> repo.conditionalRelease(k, q, v), (rec, q) -> {
            if (rec.reserved() < q) {
                throw new IllegalStateException("cannot release " + q + " units; reserved=" + rec.reserved());
            }
        });
    }

    private InventoryRecord loop(SkuKey key, long qty, String op, ConditionalWrite write, PreconditionCheck check) {
        int max = props.getRetry().getMaxAttempts();
        List<Long> backoff = props.getRetry().getBackoffMs();
        int attempt = 0;
        InventoryRecord current = repo.requireGet(key);
        while (true) {
            check.check(current, qty);
            try {
                return write.execute(key, qty, current.version());
            } catch (ConditionalCheckFailedException e) {
                attempt++;
                current = repo.requireGet(key);
                check.check(current, qty);
                if (attempt >= max) {
                    log.warn(
                            "conflict-resolution-exhausted op={} sku={} node={} attempts={}",
                            op,
                            key.sku(),
                            key.warehouseNode(),
                            attempt);
                    throw new ConflictResolutionExceededException(
                            "exhausted retries op=" + op + " key=" + key + " attempts=" + attempt, e);
                }
                long sleep = backoff.get(Math.min(attempt - 1, backoff.size() - 1));
                try {
                    clock.sleep(sleep);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw new ConflictResolutionExceededException(
                            "interrupted during retry op=" + op + " key=" + key, ie);
                }
            }
        }
    }

    @FunctionalInterface
    private interface ConditionalWrite {
        InventoryRecord execute(SkuKey key, long qty, long expectedVersion);
    }

    @FunctionalInterface
    private interface PreconditionCheck {
        void check(InventoryRecord rec, long qty);
    }
}
