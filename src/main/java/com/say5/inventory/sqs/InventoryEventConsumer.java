package com.say5.inventory.sqs;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.say5.inventory.cache.InventoryCache;
import com.say5.inventory.config.InventoryProperties;
import com.say5.inventory.model.InventoryChange;
import com.say5.inventory.model.InventoryRecord;
import com.say5.inventory.model.SkuKey;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.DeleteMessageRequest;
import software.amazon.awssdk.services.sqs.model.Message;
import software.amazon.awssdk.services.sqs.model.ReceiveMessageRequest;

/**
 * Long-polls SQS for inventory change events broadcast by peer nodes (and ourselves) and applies
 * them to the local Caffeine cache. Critically, this consumer does NOT write to DynamoDB — DDB
 * remains the source of truth and only the originating node owns the conditional write.
 *
 * <p>Idempotency: every event carries a request_id that we track in {@link
 * ConsumerMessageDeduper}. If we see the same id twice (SQS at-least-once retransmits, dual
 * delivery to peers), the second application is a no-op.
 */
@Component
public class InventoryEventConsumer {

    private static final Logger log = LoggerFactory.getLogger(InventoryEventConsumer.class);

    private final SqsClient sqs;
    private final ObjectMapper mapper;
    private final InventoryEventPublisher publisher;
    private final InventoryCache cache;
    private final ConsumerMessageDeduper deduper;
    private final InventoryProperties props;
    private final AtomicLong appliedEvents = new AtomicLong();
    private final AtomicLong skippedDuplicates = new AtomicLong();

    private volatile boolean running = false;
    private ExecutorService poolThread;

    public InventoryEventConsumer(
            SqsClient sqs,
            ObjectMapper mapper,
            InventoryEventPublisher publisher,
            InventoryCache cache,
            ConsumerMessageDeduper deduper,
            InventoryProperties props) {
        this.sqs = sqs;
        this.mapper = mapper;
        this.publisher = publisher;
        this.cache = cache;
        this.deduper = deduper;
        this.props = props;
    }

    @PostConstruct
    public void start() {
        if (!props.getSqs().isConsumerEnabled()) {
            log.info("SQS consumer disabled by config");
            return;
        }
        running = true;
        poolThread = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "inventory-sqs-consumer");
            t.setDaemon(true);
            return t;
        });
        poolThread.submit(this::pollLoop);
    }

    @PreDestroy
    public void stop() {
        running = false;
        if (poolThread != null) {
            poolThread.shutdownNow();
        }
    }

    void pollLoop() {
        log.info("SQS consumer started node={}", props.getNodeId());
        while (running) {
            try {
                pollOnce();
            } catch (Exception e) {
                if (!running) {
                    return;
                }
                log.warn("SQS poll error: {}", e.getMessage());
                try {
                    Thread.sleep(500);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
    }

    /** Visible for tests. Polls one batch and applies it. */
    public int pollOnce() {
        String url = publisher.queueUrl();
        if (url == null) {
            return 0;
        }
        List<Message> messages = sqs.receiveMessage(ReceiveMessageRequest.builder()
                        .queueUrl(url)
                        .maxNumberOfMessages(props.getSqs().getMaxMessages())
                        .waitTimeSeconds(props.getSqs().getPollWaitSeconds())
                        .build())
                .messages();
        for (Message m : messages) {
            apply(m);
            sqs.deleteMessage(DeleteMessageRequest.builder()
                    .queueUrl(url)
                    .receiptHandle(m.receiptHandle())
                    .build());
        }
        return messages.size();
    }

    private void apply(Message m) {
        InventoryChange change;
        try {
            change = mapper.readValue(m.body(), InventoryChange.class);
        } catch (Exception e) {
            log.warn("failed to deserialize SQS message: {}", e.getMessage());
            return;
        }
        if (!deduper.firstApply(change.requestId())) {
            skippedDuplicates.incrementAndGet();
            return;
        }
        InventoryRecord rec = new InventoryRecord(
                change.sku(),
                change.warehouseNode(),
                change.newAvailable(),
                0,
                change.version(),
                change.timestamp() == null ? Instant.now() : change.timestamp());
        cache.mergeIfNewer(rec);
        appliedEvents.incrementAndGet();
    }

    public long appliedEvents() {
        return appliedEvents.get();
    }

    public long skippedDuplicates() {
        return skippedDuplicates.get();
    }

    SkuKey sampleKey(String sku) {
        return new SkuKey(sku, props.getNodeId());
    }
}
