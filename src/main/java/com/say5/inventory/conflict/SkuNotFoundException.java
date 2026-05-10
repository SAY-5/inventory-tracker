package com.say5.inventory.conflict;

public class SkuNotFoundException extends RuntimeException {
    public SkuNotFoundException(String sku, String warehouseNode) {
        super("sku=" + sku + " node=" + warehouseNode);
    }
}
