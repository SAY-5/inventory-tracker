# Architecture

This document is the top-level entry point. The two detailed design notes live
under `docs/`:

- [`docs/conflict-resolution.md`](docs/conflict-resolution.md) — the
  DynamoDB conditional-write contract, the retry loop, and the disambiguation
  between insufficient-stock and version-race failures.
- [`docs/aws-architecture.md`](docs/aws-architecture.md) — DynamoDB table
  shape, the SQS message envelope, and the CloudWatch alarm reconciliation
  loop.

The rest of this file summarises the load-bearing decisions so a reader can
skim before diving in.

## Topology

```
        ┌──────────────┐
client ─┤ Spring REST  ├── reserve / release / read ──┐
        └──────┬───────┘                              │
               │                                      ▼
               │                                ┌───────────┐
               │                                │ DynamoDB  │  source of truth
               │   conditional UpdateItem ◀────▶│ inventory │  (PK=sku, SK=node)
               │                                └─────┬─────┘
               │                                      │ mutation event
               ▼                                      ▼
        ┌──────────────┐                       ┌─────────────┐
        │ Caffeine     │◀── SQS subscriber ────│ SQS:        │
        │ per-node     │                       │ inventory-  │
        │ read cache   │                       │ changes     │
        └──────────────┘                       └─────────────┘
                                                      │
                                                      ▼
                                               ┌─────────────┐
                                               │ CloudWatch  │
                                               │ alarms      │
                                               └─────────────┘
```

DynamoDB is the only source of truth. SQS is a broadcast bus that lets each
node keep a local read cache warm — subscribers update Caffeine, never DDB.
CloudWatch alarms are registered from `alerts.yaml` at startup and reconciled
on every boot.

## Load-bearing pieces

1. **Conditional UpdateItem prevents overselling.** The condition expression
   is `available >= :qty AND version = :expected_version`, so a request that
   would oversell *or* lost a concurrency race fails with
   `ConditionalCheckFailedException`. The retry loop disambiguates the two
   cases (one is retryable, the other is not).

2. **SQS subscribers never write back to DDB.** The subscriber path is read-
   only against DDB; broadcast messages mutate the local Caffeine cache only.
   This keeps the source-of-truth invariant single-writer per row.

3. **Producer / consumer dedup caches are independent.** The producer marks a
   `request_id` after a successful DDB write; the consumer marks one after
   applying the broadcast to its local cache. Sharing one cache caused the
   originating node to skip its own broadcast and miss the cache update — a
   real bug caught during the build (commit history shows the fix).

4. **CloudWatch alarm-as-code.** `alerts.yaml` declares alarms; `AlarmRegistrar`
   diffs against `DescribeAlarms` at startup and calls `PutMetricAlarm` only
   for missing or drifted alarms.

## What's deliberately not here

- No real AWS provisioning — all AWS calls go through localstack endpoints in
  tests and via `AWS_ENDPOINT_URL` override locally. Production swap is one
  env var.
- No multi-region replication or DynamoDB Global Tables — single-region,
  single-account.
- No DynamoDB Streams / Lambda fanout — SQS is the broadcast layer because it
  is account-portable (the tooling is the same whether the consumer is in the
  same VPC, a sibling account, or a different region) and supports at-least-
  once delivery with explicit DLQ semantics.
- No event sourcing — current state lives in DDB, not in an event log.
- No write-through cache. The Caffeine cache is for hot reads and can be cold
  on first request; DDB is always consistent.
