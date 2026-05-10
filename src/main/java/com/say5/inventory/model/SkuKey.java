package com.say5.inventory.model;

import java.util.Objects;

public final class SkuKey {
    private final String sku;
    private final String warehouseNode;

    public SkuKey(String sku, String warehouseNode) {
        this.sku = Objects.requireNonNull(sku, "sku");
        this.warehouseNode = Objects.requireNonNull(warehouseNode, "warehouseNode");
    }

    public String sku() {
        return sku;
    }

    public String warehouseNode() {
        return warehouseNode;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof SkuKey k)) {
            return false;
        }
        return sku.equals(k.sku) && warehouseNode.equals(k.warehouseNode);
    }

    @Override
    public int hashCode() {
        return Objects.hash(sku, warehouseNode);
    }

    @Override
    public String toString() {
        return "SkuKey[" + sku + "/" + warehouseNode + "]";
    }
}
