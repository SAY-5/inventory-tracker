# Conflict resolution

## What we want

For each `(sku, warehouse_node)` pair, all clients must agree on `available`
and `reserved` counts. A reservation must never push `available` below zero
even if N clients race against the same item.

## What the storage layer gives us

DynamoDB's `UpdateItem` accepts a `ConditionExpression`. The whole update
(read-modify-write) executes atomically against a single item; if the
condition is false, the item is untouched and the SDK throws
`ConditionalCheckFailedException`.

We use that to implement optimistic concurrency:

```
UpdateItem
  Key: { sku, warehouse_node }
  UpdateExpression:    SET available = available - :qty,
                           reserved  = reserved  + :qty,
                           version   = version   + :one,
                           last_updated = :now
  ConditionExpression: available >= :qty AND version = :expected_version
```

Two failure modes share that exception:

1. **Insufficient stock** - `available < :qty`. Fail-fast.
2. **Version race** - another writer beat us; the item now has version > expected.
   Re-read and retry.

## The disambiguation step

`ConflictRetryLoop` cannot read the cause directly from the exception, so on
every failure it re-reads the row and inspects the post-state:

```java
try {
    return write.execute(key, qty, current.version());
} catch (ConditionalCheckFailedException e) {
    attempt++;
    current = repo.requireGet(key);
    check.check(current, qty);     // throws InsufficientStockException if available < qty
    if (attempt >= max) {
        throw new ConflictResolutionExceededException(...);
    }
    Thread.sleep(backoff[Math.min(attempt - 1, backoff.size() - 1)]);
}
```

That gives the caller exactly three terminal outcomes:

| Outcome                         | Surface                                          |
|---------------------------------|--------------------------------------------------|
| Conditional update succeeded    | `InventoryRecord` with new version               |
| Stock genuinely depleted        | `InsufficientStockException` -> HTTP 409          |
| Lost too many version races     | `ConflictResolutionExceededException` -> HTTP 409 |

## Why bounded retries matter

Unbounded retries on a hot key turn into a livelock under contention. The
default budget is 3 attempts with `[50, 100, 200] ms` backoff. The integration
test uses 200 attempts with shorter backoffs so that **every** thread can be
guaranteed to either succeed or see the depleted state - that is what makes
the "50 success + 50 insufficient_stock, 0 other" result deterministic in a
hermetic CI environment.

## What about deadlocks?

There are none in this design - DynamoDB does not lock the item. Each
`UpdateItem` is independent; losers fail and retry. There is also no
cross-item transaction, so no two-phase commit. (If we needed atomic
multi-SKU reserves we would reach for `TransactWriteItems`, but the cost
profile - up to 4 conditions, 25 items, doubled WCU - is heavy and was not
needed.)

## What about exactly-once?

We do not promise exactly-once. The producer dedupes client retries by
`request_id` (`RequestIdDeduper`, 5 min TTL). The consumer dedupes SQS
redeliveries by `request_id` (`ConsumerMessageDeduper`, 5 min TTL). Beyond
that window, a delayed duplicate could re-apply a cache refresh. Cache
correctness is preserved because cache updates merge by `version` and only
overwrite when `incoming.version > existing.version`.

## What we tested

`InventoryConcurrencyIT.hundredParallelReserves_against_stock_of_fifty_yield_exactly_fifty_successes`
sets up a SKU with `available=50` and fires 100 reservations of `qty=1`
through a 32-thread pool, with a `CountDownLatch` to release them as a herd.

Expected outcome (asserted, hermetic, on every CI run):

```
success                = 50
insufficient_stock     = 50
other (unexpected)     = 0
final available        = 0
final reserved         = 50
final version          = 50
```

`final version == 50` confirms there were exactly 50 successful conditional
writes, no double-counts, and no lost updates.
