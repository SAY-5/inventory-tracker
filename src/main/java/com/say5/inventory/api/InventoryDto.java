package com.say5.inventory.api;

import com.say5.inventory.model.InventoryRecord;
import java.time.Instant;

public record InventoryDto(
        String sku, String warehouseNode, long available, long reserved, long version, Instant lastUpdated) {

    public static InventoryDto from(InventoryRecord rec) {
        return new InventoryDto(
                rec.sku(), rec.warehouseNode(), rec.available(), rec.reserved(), rec.version(), rec.lastUpdated());
    }
}
