package com.say5.inventory.model;

import java.time.Instant;

public final class InventoryRecord {
    private final String sku;
    private final String warehouseNode;
    private final long available;
    private final long reserved;
    private final long version;
    private final Instant lastUpdated;

    public InventoryRecord(
            String sku, String warehouseNode, long available, long reserved, long version, Instant lastUpdated) {
        this.sku = sku;
        this.warehouseNode = warehouseNode;
        this.available = available;
        this.reserved = reserved;
        this.version = version;
        this.lastUpdated = lastUpdated;
    }

    public String sku() {
        return sku;
    }

    public String warehouseNode() {
        return warehouseNode;
    }

    public long available() {
        return available;
    }

    public long reserved() {
        return reserved;
    }

    public long version() {
        return version;
    }

    public Instant lastUpdated() {
        return lastUpdated;
    }

    public SkuKey key() {
        return new SkuKey(sku, warehouseNode);
    }
}
