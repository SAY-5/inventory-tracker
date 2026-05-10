# AWS architecture

Three AWS services are used; everything is exercised against localstack 3.8.1
in CI.

## DynamoDB

Single table named `inventory` (configurable via `inventory.table-name`).

| Attribute       | Type   | Purpose                                       |
|-----------------|--------|-----------------------------------------------|
| `sku`           | S (PK) | Partition key                                 |
| `warehouse_node`| S (SK) | Sort key, identifies the storing warehouse    |
| `available`     | N      | Units available for reservation               |
| `reserved`      | N      | Units reserved but not yet released/fulfilled |
| `version`       | N      | Monotonic, incremented on every write         |
| `last_updated`  | S      | ISO-8601 timestamp of the last successful write |

Billing mode: `PAY_PER_REQUEST` (the table is intended to be ephemeral; this
keeps localstack and CI fast). On startup the service calls `DescribeTable`
and only issues `CreateTable` if the table is missing.

The conditional-write contract is documented in `docs/conflict-resolution.md`.

## SQS

One standard queue: `inventory-changes` (configurable). Created idempotently on
startup. Messages are JSON of the form:

```json
{
  "sku": "widget-1",
  "warehouse_node": "warehouse-a",
  "delta": -3,
  "new_available": 97,
  "version": 12,
  "timestamp": "2026-05-01T12:34:56Z",
  "request_id": "client-req-1",
  "source_node": "warehouse-a",
  "operation": "reserve"
}
```

A long-polling consumer (`InventoryEventConsumer`) reads messages with
`waitTimeSeconds=5`, applies them to the local Caffeine cache via
`cache.mergeIfNewer(record)` (so an out-of-order older message is dropped),
then deletes the message. Dedup against SQS at-least-once delivery is in
`ConsumerMessageDeduper` (5-minute TTL on the `request_id`).

The consumer is independent of the producer's `RequestIdDeduper`: client
idempotency (don't double-reserve when a client retries the HTTP call) and
delivery idempotency (don't double-apply when SQS redelivers) are different
concerns with different lifetimes, so they get separate dedupe sets.

## CloudWatch

Two things happen against CloudWatch:

1. **Metrics**. Every successful reserve/release calls
   `PutMetricData(AvailableStock, ReserveOutcome)` with `warehouse_node` and
   either `sku` or `outcome` (`success` / `insufficient_stock`) dimensions in
   the namespace `SAY5/Inventory`.
2. **Alarms as code**. `src/main/resources/alerts.yaml` declares the alarms.
   `AlarmRegistrar` reconciles them on startup via `PutMetricAlarm`,
   creating the matching SNS topic via `CreateTopic` if one is named in the
   alert's `actions`. The registrar lists existing alarms first and skips
   anything already present, so re-starts are idempotent.

Example:

```yaml
alerts:
  - name: low-stock-warehouse
    metric: AvailableStock
    namespace: SAY5/Inventory
    statistic: Minimum
    dimensions:
      - name: warehouse_node
        value: warehouse-a
    threshold: 10
    comparison: LessThanThreshold
    evaluation-periods: 2
    period-seconds: 60
    actions:
      - publish-to-topic: alerts.low-stock
```

## What we are NOT using

- **No DynamoDB Streams.** A streams + Lambda fanout would be tighter, but it
  hides the at-least-once delivery contract behind AWS plumbing. SQS keeps
  the contract visible in code (which is the point of the project).
- **No Kinesis.** Inventory mutations are independent events, not an ordered
  stream; SQS with per-message dedupe is the right fit.
- **No EventBridge.** Single producer, single consumer per node; no need for
  a bus.
- **No DAX.** The local Caffeine cache is per-node and gets refreshed from SQS
  fanout. DAX would shift the cache to AWS-managed storage, but the project
  intentionally exercises the consumer-fanout pattern.
- **No real AWS.** Everything runs against localstack 3.8.1 in CI. There are
  no AWS credentials in this repository.

## Sequence: one reservation

```
Client     InventoryService    ConflictRetryLoop    DynamoDB        SQS         Local Caffeine
  |                |                  |                 |             |              |
  |--reserve()---->|                  |                 |             |              |
  |                |--firstSeen?----->| (producer dedup)|             |              |
  |                |--reserve()------>|                 |             |              |
  |                |                  |--GetItem------->|             |              |
  |                |                  |<---record------ |             |              |
  |                |                  |--UpdateItem---->|             |              |
  |                |                  |<--new record--- |             |              |
  |                |--SendMessage----------------------->|             |              |
  |                |--cache.put(new record)-------------------------->|              |
  |                |--PutMetricData(AvailableStock, ReserveOutcome)                  |
  |<---DTO---------|                  |                 |             |              |
```

A peer node, polling SQS, then sees the same `InventoryChange`, hits
`ConsumerMessageDeduper.firstApply(request_id)` (true on first delivery),
and calls `cache.mergeIfNewer(record)` so its read cache catches up to the
authoritative DDB state without ever writing to DDB itself.
