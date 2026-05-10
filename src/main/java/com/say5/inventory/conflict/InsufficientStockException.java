package com.say5.inventory.conflict;

public class InsufficientStockException extends RuntimeException {
    private final long requested;
    private final long available;

    public InsufficientStockException(long requested, long available) {
        super("requested=" + requested + " available=" + available);
        this.requested = requested;
        this.available = available;
    }

    public long requested() {
        return requested;
    }

    public long available() {
        return available;
    }
}
