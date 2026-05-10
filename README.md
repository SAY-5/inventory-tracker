# inventory-tracker

Java service that simulates three warehouse nodes sharing inventory counts through
DynamoDB. Each reservation goes through a DynamoDB conditional write so concurrent
mutations can never oversell a SKU. Successful mutations are fanned out over SQS
so peer nodes refresh their local read cache, and CloudWatch alarms are reconciled
from a declarative YAML file at startup.

The project is built as a small AWS-native study; the load-bearing claim is the
concurrent-stress test: **with stock=50 and 100 parallel reservation requests, the
service produces exactly 50 successes and 50 `insufficient_stock` rejections, with
zero unexpected errors.** The number comes from the integration test in
`src/test/java/com/say5/inventory/InventoryConcurrencyIT.java` (see
`hundredParallelReserves_against_stock_of_fifty_yield_exactly_fifty_successes`),
run against localstack 3.8.1 in CI via testcontainers.

## What this studies

- **DynamoDB optimistic concurrency.** Every reserve / release is an `UpdateItem`
  with a `ConditionExpression` of the form `available >= :qty AND version = :exp`.
  Concurrent writers race on the same item; whoever loses gets
  `ConditionalCheckFailedException` and feeds back into the retry loop in
  `ConflictRetryLoop`. There is no application-level lock.
- **SQS as broadcast, not as source of truth.** DynamoDB is the only writer of
  authoritative state. SQS messages carry the post-write snapshot
  (`{sku, warehouse_node, delta, new_available, version, request_id, ...}`) so
  peer nodes can refresh their local Caffeine cache. Consumers dedupe by
  `request_id` (5-minute TTL) to absorb at-least-once delivery.
- **CloudWatch alarms as code.** `src/main/resources/alerts.yaml` declares the
  alarms; `AlarmRegistrar` reconciles them via `PutMetricAlarm` on startup and
  is idempotent on restart.

## Differentiation

This sits alongside three other small distributed-systems repos:

- [SAY-5/event-enricher](https://github.com/SAY-5/event-enricher) - Kafka EOS
  with Postgres lookup; trade-off is consumer determinism over throughput.
- [SAY-5/kafka-pipeline](https://github.com/SAY-5/kafka-pipeline) - Kafka into
  Postgres with a small rules layer.
- [SAY-5/job-controller](https://github.com/SAY-5/job-controller) - Go + C++
  job scheduling.

`inventory-tracker` is the only one of the four that exercises the
**conditional-write + SQS-fanout + alarms-as-code** AWS slice; the others are
Kafka/Postgres-shaped.

## Architecture

```
                         +-----------------+
                         |   client HTTP   |
                         +--------+--------+
                                  |
                                  v
+---------------------------+ +---------------------------+ +---------------------------+
| node A  (warehouse-a)     | | node B  (warehouse-b)     | | node C  (warehouse-c)     |
|  Spring REST              | |  Spring REST              | |  Spring REST              |
|  - GET    /sku/{id}       | |                           | |                           |
|  - PUT    /sku/{id}       | |                           | |                           |
|  - POST   /sku/{id}/reserve| |                           | |                           |
|  - POST   /sku/{id}/release| |                           | |                           |
|  Caffeine cache (TTL=60s) | |  Caffeine cache           | |  Caffeine cache           |
|  ConflictRetryLoop        | |  ConflictRetryLoop        | |  ConflictRetryLoop        |
+-------------+-------------+ +-------------+-------------+ +-------------+-------------+
              |    ^                        |    ^                        |    ^
   conditional|    | refresh from           |    | refresh from           |    | refresh from
   write      |    | fanout                 |    | fanout                 |    | fanout
              v    |                        v    |                        v    |
            +-+----+------------+         +-+----+------------+         +-+----+------------+
            |  DynamoDB (source |         |   SQS             |<--------+ +---------+      |
            |  of truth)        +-------->+  inventory-changes|         |  CloudWatch       |
            |  PK=sku, SK=node  |         |  fanout           |         |  metrics + alarms  |
            +-------------------+         +-------------------+         +-------------------+
```

State machine for a single `reserve`:

```
client -> InventoryService.reserve()
       -> RequestIdDeduper.firstSeen(req_id)        // idempotent client retries are no-ops
       -> ConflictRetryLoop.reserve()
            read current (sku, node) -> version v0
            loop:
              attempt UpdateItem with cond (available >= qty AND version = v0)
              on ConditionalCheckFailedException:
                re-read, raise InsufficientStockException if available < qty
                else update v0, sleep backoff[attempt], retry up to max_attempts
              on success:
                emit InventoryChange to SQS
                refresh local cache
                publish AvailableStock + ReserveOutcome metrics
```

## Load-bearing test result

```
Test: hundredParallelReserves_against_stock_of_fifty_yield_exactly_fifty_successes
Setup: initial available=50, 100 worker threads, 32-thread pool, all reserve qty=1
Outcome:
  success                = 50
  insufficient_stock     = 50
  other (unexpected)     = 0
  final available        = 0
  final reserved         = 50
  final version          = 50   (every successful write incremented version)
```

Reproduce locally with Docker running:

```
make verify
```

(The Maven failsafe plugin starts a localstack 3.8.1 container via testcontainers
and runs the test. No real AWS credentials are required.)

## What this is NOT

- It is **not** running against real AWS. Every test and the local compose stack
  use localstack. There are no real AWS credentials in this repo and the README
  intentionally does not claim production throughput numbers.
- It is **not** a real warehouse system. Backorders, reservations expiring,
  per-SKU policies, supplier integrations - none of that is implemented. The
  domain is a thin wrapper that exists to exercise the conditional-write +
  fanout + alarm-reconciliation slice end-to-end.
- It is **not** an event-sourced system. DynamoDB is the source of truth; SQS
  messages are derived, lossy-by-design cache refreshers. There is no
  `inventory_events` table, no replay, no projection rebuild.
- It is **not** using DynamoDB Streams or Lambda. The fanout uses plain SQS so
  the contract (at-least-once, explicit dedupe) is visible in code.
- It is **not** using Kinesis. SQS was chosen because the workload is at-least-once
  with strong per-message dedupe, not an ordered stream.

## Running

### Prerequisites

- JDK 21 (CI uses Temurin 21).
- Docker (for tests and the compose stack).

### Local: 3-node cluster on docker-compose

```
docker compose up --build
```

This brings up localstack, plus three service instances on ports 8080 / 8081 / 8082
for warehouses A, B, C.

Sample usage:

```
curl -s -X PUT  http://localhost:8080/sku/widget-1 \
  -H 'content-type: application/json' \
  -d '{"available": 100, "warehouseNode": "warehouse-a"}'

curl -s -X POST http://localhost:8080/sku/widget-1/reserve \
  -H 'content-type: application/json' \
  -d '{"qty": 3, "warehouseNode": "warehouse-a", "requestId": "client-req-1"}'

curl -s http://localhost:8081/sku/widget-1?warehouseNode=warehouse-a
```

### Tests

- `make test` - unit tests only (no Docker required).
- `make verify` - full Maven `verify`: spotless, unit, IT (localstack), jacoco gate.

## REST API

| Method | Path                     | Body                                                                | Result                          |
|--------|--------------------------|---------------------------------------------------------------------|---------------------------------|
| GET    | `/sku/{sku}?warehouseNode=...` |                                                                | `200` current `InventoryDto`    |
| PUT    | `/sku/{sku}`             | `{"available": n, "warehouseNode": "..."}`                          | `200` (admin/test seed)          |
| POST   | `/sku/{sku}/reserve`     | `{"qty": n, "warehouseNode": "...", "requestId": "..."}`            | `200` / `409 insufficient_stock` |
| POST   | `/sku/{sku}/release`     | `{"qty": n, "warehouseNode": "...", "requestId": "..."}`            | `200`                           |

Insufficient stock surfaces as `409` with body
`{"error":"insufficient_stock","requested":n,"available":m,...}`. Retry budget
exhaustion surfaces as `409 conflict_retries_exhausted`.

## Configuration

`application.yml` exposes:

```
inventory:
  node-id:        $INVENTORY_NODE_ID         (default warehouse-a)
  table-name:     $INVENTORY_TABLE_NAME      (default inventory)
  changes-queue:  $INVENTORY_CHANGES_QUEUE   (default inventory-changes)
  retry:
    max-attempts: 3
    backoff-ms:   [50, 100, 200]
  cache:
    max-entries:  10000
    ttl-seconds:  60
  sqs:
    poll-wait-seconds: 5
    max-messages:      10
    consumer-enabled:  $INVENTORY_CONSUMER_ENABLED  (default true)
aws:
  region:            $AWS_REGION               (default us-east-1)
  endpoint-override: $AWS_ENDPOINT_URL         (set to http://localstack:4566 to use localstack)
  metric-namespace:  SAY5/Inventory
```

`alerts.yaml` declares the CloudWatch alarms; see `docs/aws-architecture.md`.

## Design notes

- `docs/conflict-resolution.md` - the retry loop in detail, including the
  disambiguation between insufficient-stock and version-race failures.
- `docs/aws-architecture.md` - the DDB schema, SQS message shape, and the
  alarms-as-code reconciliation.

## License

MIT - see `LICENSE`.
