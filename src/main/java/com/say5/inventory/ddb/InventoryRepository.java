package com.say5.inventory.ddb;

import com.say5.inventory.config.InventoryProperties;
import com.say5.inventory.conflict.InsufficientStockException;
import com.say5.inventory.conflict.SkuNotFoundException;
import com.say5.inventory.model.InventoryRecord;
import com.say5.inventory.model.SkuKey;
import jakarta.annotation.PostConstruct;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Repository;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeDefinition;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.BillingMode;
import software.amazon.awssdk.services.dynamodb.model.ConditionalCheckFailedException;
import software.amazon.awssdk.services.dynamodb.model.CreateTableRequest;
import software.amazon.awssdk.services.dynamodb.model.DescribeTableRequest;
import software.amazon.awssdk.services.dynamodb.model.GetItemRequest;
import software.amazon.awssdk.services.dynamodb.model.KeySchemaElement;
import software.amazon.awssdk.services.dynamodb.model.KeyType;
import software.amazon.awssdk.services.dynamodb.model.PutItemRequest;
import software.amazon.awssdk.services.dynamodb.model.ResourceNotFoundException;
import software.amazon.awssdk.services.dynamodb.model.ReturnValue;
import software.amazon.awssdk.services.dynamodb.model.ScalarAttributeType;
import software.amazon.awssdk.services.dynamodb.model.UpdateItemRequest;
import software.amazon.awssdk.services.dynamodb.model.UpdateItemResponse;

/**
 * Source of truth for inventory state. Writes use DynamoDB conditional updates so concurrent
 * mutations against the same (sku, warehouse_node) item never oversell.
 *
 * <p>Schema:
 *
 * <pre>
 *   pk = sku                  (partition key, S)
 *   sk = warehouse_node       (sort key, S)
 *   available                 (N)
 *   reserved                  (N)
 *   version                   (N) -- monotonic, incremented every successful write
 *   last_updated              (S, ISO-8601)
 * </pre>
 */
@Repository
public class InventoryRepository {

    private static final Logger log = LoggerFactory.getLogger(InventoryRepository.class);

    static final String ATTR_SKU = "sku";
    static final String ATTR_NODE = "warehouse_node";
    static final String ATTR_AVAILABLE = "available";
    static final String ATTR_RESERVED = "reserved";
    static final String ATTR_VERSION = "version";
    static final String ATTR_LAST_UPDATED = "last_updated";

    private final DynamoDbClient ddb;
    private final InventoryProperties props;

    public InventoryRepository(DynamoDbClient ddb, InventoryProperties props) {
        this.ddb = ddb;
        this.props = props;
    }

    @PostConstruct
    public void ensureTable() {
        String table = props.getTableName();
        try {
            ddb.describeTable(DescribeTableRequest.builder().tableName(table).build());
            log.info("DynamoDB table already exists table={}", table);
        } catch (ResourceNotFoundException e) {
            log.info("Creating DynamoDB table table={}", table);
            ddb.createTable(CreateTableRequest.builder()
                    .tableName(table)
                    .keySchema(
                            KeySchemaElement.builder()
                                    .attributeName(ATTR_SKU)
                                    .keyType(KeyType.HASH)
                                    .build(),
                            KeySchemaElement.builder()
                                    .attributeName(ATTR_NODE)
                                    .keyType(KeyType.RANGE)
                                    .build())
                    .attributeDefinitions(
                            AttributeDefinition.builder()
                                    .attributeName(ATTR_SKU)
                                    .attributeType(ScalarAttributeType.S)
                                    .build(),
                            AttributeDefinition.builder()
                                    .attributeName(ATTR_NODE)
                                    .attributeType(ScalarAttributeType.S)
                                    .build())
                    .billingMode(BillingMode.PAY_PER_REQUEST)
                    .build());
            ddb.waiter()
                    .waitUntilTableExists(
                            DescribeTableRequest.builder().tableName(table).build());
        }
    }

    public Optional<InventoryRecord> get(SkuKey key) {
        Map<String, AttributeValue> response = ddb.getItem(GetItemRequest.builder()
                        .tableName(props.getTableName())
                        .key(primaryKey(key))
                        .consistentRead(true)
                        .build())
                .item();
        if (response == null || response.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(toRecord(response));
    }

    /**
     * Idempotently inserts a fresh inventory record. Used for tests and admin bootstrap. Will
     * overwrite any existing record at the same key.
     */
    public InventoryRecord put(String sku, String warehouseNode, long available, long reserved) {
        Instant now = Instant.now();
        Map<String, AttributeValue> item = new HashMap<>();
        item.put(ATTR_SKU, AttributeValue.fromS(sku));
        item.put(ATTR_NODE, AttributeValue.fromS(warehouseNode));
        item.put(ATTR_AVAILABLE, AttributeValue.fromN(Long.toString(available)));
        item.put(ATTR_RESERVED, AttributeValue.fromN(Long.toString(reserved)));
        item.put(ATTR_VERSION, AttributeValue.fromN("0"));
        item.put(ATTR_LAST_UPDATED, AttributeValue.fromS(now.toString()));
        ddb.putItem(PutItemRequest.builder()
                .tableName(props.getTableName())
                .item(item)
                .build());
        return new InventoryRecord(sku, warehouseNode, available, reserved, 0, now);
    }

    /**
     * Conditional reserve. Decrements {@code available} by {@code qty}, increments {@code reserved}
     * by {@code qty}, and bumps {@code version} from {@code expectedVersion} to {@code
     * expectedVersion+1}. Fails atomically if either condition is false:
     *
     * <ul>
     *   <li>{@code available < qty} (would oversell)
     *   <li>{@code version != expectedVersion} (concurrent writer raced us)
     * </ul>
     *
     * @throws ConditionalCheckFailedException on failed precondition. The caller is expected to
     *     re-read state and decide between retry (version mismatch) and giving up (insufficient
     *     stock).
     */
    public InventoryRecord conditionalReserve(SkuKey key, long qty, long expectedVersion) {
        Instant now = Instant.now();
        Map<String, String> names = Map.of(
                "#a", ATTR_AVAILABLE,
                "#r", ATTR_RESERVED,
                "#v", ATTR_VERSION,
                "#u", ATTR_LAST_UPDATED);
        Map<String, AttributeValue> values = new HashMap<>();
        values.put(":qty", AttributeValue.fromN(Long.toString(qty)));
        values.put(":one", AttributeValue.fromN("1"));
        values.put(":exp", AttributeValue.fromN(Long.toString(expectedVersion)));
        values.put(":now", AttributeValue.fromS(now.toString()));

        UpdateItemResponse resp = ddb.updateItem(UpdateItemRequest.builder()
                .tableName(props.getTableName())
                .key(primaryKey(key))
                .updateExpression("SET #a = #a - :qty, #r = #r + :qty, #v = #v + :one, #u = :now")
                .conditionExpression("#a >= :qty AND #v = :exp")
                .expressionAttributeNames(names)
                .expressionAttributeValues(values)
                .returnValues(ReturnValue.ALL_NEW)
                .build());
        return toRecord(resp.attributes());
    }

    /**
     * Conditional release. Increments {@code available} by {@code qty}, decrements {@code reserved}
     * by {@code qty} (clamped at 0 by precondition), bumps version. Fails on version mismatch.
     */
    public InventoryRecord conditionalRelease(SkuKey key, long qty, long expectedVersion) {
        Instant now = Instant.now();
        Map<String, String> names = Map.of(
                "#a", ATTR_AVAILABLE,
                "#r", ATTR_RESERVED,
                "#v", ATTR_VERSION,
                "#u", ATTR_LAST_UPDATED);
        Map<String, AttributeValue> values = new HashMap<>();
        values.put(":qty", AttributeValue.fromN(Long.toString(qty)));
        values.put(":one", AttributeValue.fromN("1"));
        values.put(":exp", AttributeValue.fromN(Long.toString(expectedVersion)));
        values.put(":now", AttributeValue.fromS(now.toString()));

        UpdateItemResponse resp = ddb.updateItem(UpdateItemRequest.builder()
                .tableName(props.getTableName())
                .key(primaryKey(key))
                .updateExpression("SET #a = #a + :qty, #r = #r - :qty, #v = #v + :one, #u = :now")
                .conditionExpression("#r >= :qty AND #v = :exp")
                .expressionAttributeNames(names)
                .expressionAttributeValues(values)
                .returnValues(ReturnValue.ALL_NEW)
                .build());
        return toRecord(resp.attributes());
    }

    public InventoryRecord requireGet(SkuKey key) {
        return get(key).orElseThrow(() -> new SkuNotFoundException(key.sku(), key.warehouseNode()));
    }

    /** Used by callers to surface friendly insufficient-stock errors after a precondition fails. */
    public void assertSufficient(InventoryRecord rec, long qty) {
        if (rec.available() < qty) {
            throw new InsufficientStockException(qty, rec.available());
        }
    }

    private Map<String, AttributeValue> primaryKey(SkuKey key) {
        return Map.of(
                ATTR_SKU, AttributeValue.fromS(key.sku()),
                ATTR_NODE, AttributeValue.fromS(key.warehouseNode()));
    }

    private static InventoryRecord toRecord(Map<String, AttributeValue> item) {
        return new InventoryRecord(
                item.get(ATTR_SKU).s(),
                item.get(ATTR_NODE).s(),
                Long.parseLong(item.get(ATTR_AVAILABLE).n()),
                Long.parseLong(item.get(ATTR_RESERVED).n()),
                Long.parseLong(item.get(ATTR_VERSION).n()),
                Instant.parse(item.get(ATTR_LAST_UPDATED).s()));
    }

    /** Returned for documentation / telemetry; not used at runtime. */
    public List<String> attributeOrder() {
        return List.of(ATTR_SKU, ATTR_NODE, ATTR_AVAILABLE, ATTR_RESERVED, ATTR_VERSION, ATTR_LAST_UPDATED);
    }
}
