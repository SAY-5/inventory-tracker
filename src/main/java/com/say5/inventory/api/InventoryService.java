package com.say5.inventory.api;

import com.say5.inventory.cache.InventoryCache;
import com.say5.inventory.cloudwatch.MetricPublisher;
import com.say5.inventory.config.InventoryProperties;
import com.say5.inventory.conflict.ConflictRetryLoop;
import com.say5.inventory.conflict.InsufficientStockException;
import com.say5.inventory.ddb.InventoryRepository;
import com.say5.inventory.model.InventoryChange;
import com.say5.inventory.model.InventoryRecord;
import com.say5.inventory.model.SkuKey;
import com.say5.inventory.sqs.InventoryEventPublisher;
import com.say5.inventory.sqs.RequestIdDeduper;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Orchestrates the per-mutation pipeline:
 *
 * <ol>
 *   <li>Dedupe by request_id (idempotent retries from clients are no-ops).
 *   <li>Conditional write to DDB through the retry loop.
 *   <li>Publish change to SQS for peer-node cache fanout.
 *   <li>Update local cache and emit CloudWatch metric.
 * </ol>
 */
@Service
public class InventoryService {

    private static final Logger log = LoggerFactory.getLogger(InventoryService.class);

    private final InventoryRepository repo;
    private final ConflictRetryLoop loop;
    private final InventoryEventPublisher publisher;
    private final InventoryCache cache;
    private final MetricPublisher metrics;
    private final RequestIdDeduper deduper;
    private final InventoryProperties props;

    public InventoryService(
            InventoryRepository repo,
            ConflictRetryLoop loop,
            InventoryEventPublisher publisher,
            InventoryCache cache,
            MetricPublisher metrics,
            RequestIdDeduper deduper,
            InventoryProperties props) {
        this.repo = repo;
        this.loop = loop;
        this.publisher = publisher;
        this.cache = cache;
        this.metrics = metrics;
        this.deduper = deduper;
        this.props = props;
    }

    public InventoryRecord get(String sku, String warehouseNode) {
        SkuKey key = new SkuKey(sku, warehouseNode);
        return cache.get(key).orElseGet(() -> {
            InventoryRecord rec = repo.requireGet(key);
            cache.put(rec);
            return rec;
        });
    }

    public InventoryRecord put(String sku, String warehouseNode, long available) {
        InventoryRecord rec = repo.put(sku, warehouseNode, available, 0);
        cache.put(rec);
        return rec;
    }

    public InventoryRecord reserve(String sku, String warehouseNode, long qty, String requestId) {
        return mutate(sku, warehouseNode, qty, requestId, "reserve", -qty);
    }

    public InventoryRecord release(String sku, String warehouseNode, long qty, String requestId) {
        return mutate(sku, warehouseNode, qty, requestId, "release", qty);
    }

    private InventoryRecord mutate(
            String sku, String warehouseNode, long qty, String requestId, String op, long delta) {
        if (qty <= 0) {
            throw new IllegalArgumentException("qty must be positive");
        }
        String id =
                (requestId == null || requestId.isBlank()) ? UUID.randomUUID().toString() : requestId;
        SkuKey key = new SkuKey(sku, warehouseNode);
        if (!deduper.firstSeen(id)) {
            log.info("duplicate request_id={} op={} sku={}, returning current state", id, op, sku);
            return repo.requireGet(key);
        }
        InventoryRecord result;
        try {
            result = "reserve".equals(op) ? loop.reserve(key, qty) : loop.release(key, qty);
            metrics.publishReservationOutcome(warehouseNode, "success");
        } catch (InsufficientStockException ise) {
            metrics.publishReservationOutcome(warehouseNode, "insufficient_stock");
            throw ise;
        }
        cache.put(result);
        publisher.publish(new InventoryChange(
                result.sku(),
                result.warehouseNode(),
                delta,
                result.available(),
                result.version(),
                Instant.now(),
                id,
                props.getNodeId(),
                op));
        metrics.publishAvailableStock(warehouseNode, sku, result.available());
        return result;
    }
}
