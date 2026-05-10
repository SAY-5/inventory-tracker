package com.say5.inventory.conflict;

/** Sleep abstraction so retry tests don't have to wait real wall-clock time. */
@FunctionalInterface
public interface RetryClock {
    void sleep(long millis) throws InterruptedException;

    RetryClock REAL = millis -> {
        if (millis > 0) {
            Thread.sleep(millis);
        }
    };
}
