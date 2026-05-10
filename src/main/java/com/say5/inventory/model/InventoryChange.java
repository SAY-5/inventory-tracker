package com.say5.inventory.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;

public record InventoryChange(
        @JsonProperty("sku") String sku,
        @JsonProperty("warehouse_node") String warehouseNode,
        @JsonProperty("delta") long delta,
        @JsonProperty("new_available") long newAvailable,
        @JsonProperty("version") long version,
        @JsonProperty("timestamp") Instant timestamp,
        @JsonProperty("request_id") String requestId,
        @JsonProperty("source_node") String sourceNode,
        @JsonProperty("operation") String operation) {

    @JsonCreator
    public InventoryChange {}
}
