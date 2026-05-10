package com.say5.inventory.conflict;

public class ConflictResolutionExceededException extends RuntimeException {
    public ConflictResolutionExceededException(String message) {
        super(message);
    }

    public ConflictResolutionExceededException(String message, Throwable cause) {
        super(message, cause);
    }
}
