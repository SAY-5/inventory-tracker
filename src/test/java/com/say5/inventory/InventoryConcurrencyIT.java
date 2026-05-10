package com.say5.inventory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.say5.inventory.api.InventoryService;
import com.say5.inventory.cache.InventoryCache;
import com.say5.inventory.cloudwatch.AlarmRegistrar;
import com.say5.inventory.config.InventoryProperties;
import com.say5.inventory.conflict.InsufficientStockException;
import com.say5.inventory.ddb.InventoryRepository;
import com.say5.inventory.model.InventoryChange;
import com.say5.inventory.model.InventoryRecord;
import com.say5.inventory.model.SkuKey;
import com.say5.inventory.sqs.InventoryEventConsumer;
import com.say5.inventory.sqs.InventoryEventPublisher;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ContextConfiguration;
import software.amazon.awssdk.services.cloudwatch.CloudWatchClient;
import software.amazon.awssdk.services.cloudwatch.model.DescribeAlarmsRequest;

@SpringBootTest
@ContextConfiguration(initializers = LocalstackBase.Initializer.class)
class InventoryConcurrencyIT extends LocalstackBase {

    @Autowired
    private InventoryService service;

    @Autowired
    private InventoryRepository repo;

    @Autowired
    private InventoryEventPublisher publisher;

    @Autowired
    private InventoryEventConsumer consumer;

    @Autowired
    private InventoryCache cache;

    @Autowired
    private CloudWatchClient cloudwatch;

    @Autowired
    private AlarmRegistrar alarmRegistrar;

    @Autowired
    private InventoryProperties props;

    /**
     * The load-bearing assertion: with stock=50 and 100 concurrent reservations of qty=1, exactly
     * 50 should succeed and exactly 50 should be rejected as insufficient_stock. No overselling.
     */
    @Test
    void hundredParallelReserves_against_stock_of_fifty_yield_exactly_fifty_successes() throws Exception {
        final String sku = "SKU-LOAD-" + UUID.randomUUID();
        final String node = props.getNodeId();
        final int initial = 50;
        final int parallelism = 100;

        repo.put(sku, node, initial, 0);

        ExecutorService pool = Executors.newFixedThreadPool(32);
        CountDownLatch ready = new CountDownLatch(parallelism);
        CountDownLatch go = new CountDownLatch(1);
        AtomicInteger success = new AtomicInteger();
        AtomicInteger insufficient = new AtomicInteger();
        AtomicInteger other = new AtomicInteger();

        for (int i = 0; i < parallelism; i++) {
            final String reqId = "req-" + i + "-" + UUID.randomUUID();
            pool.submit(() -> {
                ready.countDown();
                try {
                    go.await();
                    service.reserve(sku, node, 1, reqId);
                    success.incrementAndGet();
                } catch (InsufficientStockException ise) {
                    insufficient.incrementAndGet();
                } catch (Exception e) {
                    other.incrementAndGet();
                }
            });
        }

        ready.await(30, TimeUnit.SECONDS);
        go.countDown();
        pool.shutdown();
        assertThat(pool.awaitTermination(60, TimeUnit.SECONDS)).isTrue();

        assertThat(success.get()).as("successful reserves").isEqualTo(initial);
        assertThat(insufficient.get()).as("insufficient_stock rejections").isEqualTo(parallelism - initial);
        assertThat(other.get()).as("unexpected errors").isZero();

        InventoryRecord finalState = repo.requireGet(new SkuKey(sku, node));
        assertThat(finalState.available()).isZero();
        assertThat(finalState.reserved()).isEqualTo(initial);
        assertThat(finalState.version()).isEqualTo(initial);
    }

    /** SQS fanout: messages are published, consumer applies them to peer cache idempotently. */
    @Test
    void sqs_fanout_updates_peer_cache_and_dedupes() throws Exception {
        final String sku = "SKU-FAN-" + UUID.randomUUID();
        final String node = props.getNodeId();
        repo.put(sku, node, 100, 0);

        // Reserve twice — should produce 2 SQS messages.
        service.reserve(sku, node, 5, "fan-req-1");
        service.reserve(sku, node, 3, "fan-req-2");

        // Drain the queue manually (consumer is disabled in IT to give us deterministic control).
        long before = consumer.appliedEvents();
        // Long-poll a few times to drain.
        int total = 0;
        for (int i = 0; i < 5 && total < 2; i++) {
            total += consumer.pollOnce();
        }
        assertThat(total).isGreaterThanOrEqualTo(2);

        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> assertThat(consumer.appliedEvents() - before)
                .isGreaterThanOrEqualTo(2));

        // Re-publish a duplicate — should be deduped.
        publisher.publish(
                new InventoryChange(sku, node, -5, 95, 1, java.time.Instant.now(), "fan-req-1", node, "reserve"));
        // Drain again.
        for (int i = 0; i < 3; i++) {
            consumer.pollOnce();
        }

        assertThat(consumer.skippedDuplicates()).isGreaterThanOrEqualTo(1);
    }

    /** Alarms-as-code: alerts.yaml is reconciled into CloudWatch on startup. */
    @Test
    void alarms_are_registered_idempotently_from_yaml() {
        var alarms = cloudwatch
                .describeAlarms(DescribeAlarmsRequest.builder().build())
                .metricAlarms();
        assertThat(alarms).extracting(a -> a.alarmName()).contains("low-stock-warehouse", "critical-stock-floor");

        // Re-running registrar should be idempotent.
        alarmRegistrar.registerOnStartup();
        var alarms2 = cloudwatch
                .describeAlarms(DescribeAlarmsRequest.builder().build())
                .metricAlarms();
        assertThat(alarms2).hasSize(alarms.size());
    }

    /** Read goes via cache after first lookup. */
    @Test
    void reads_populate_local_cache() {
        final String sku = "SKU-CACHE-" + UUID.randomUUID();
        final String node = props.getNodeId();
        repo.put(sku, node, 7, 0);

        cache.invalidate(new SkuKey(sku, node));
        InventoryRecord r1 = service.get(sku, node);
        assertThat(r1.available()).isEqualTo(7);
        assertThat(cache.get(new SkuKey(sku, node))).isPresent();
    }
}
