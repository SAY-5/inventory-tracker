package com.say5.inventory.conflict;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.say5.inventory.config.InventoryProperties;
import com.say5.inventory.ddb.InventoryRepository;
import com.say5.inventory.model.InventoryRecord;
import com.say5.inventory.model.SkuKey;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.invocation.InvocationOnMock;
import software.amazon.awssdk.services.dynamodb.model.ConditionalCheckFailedException;

class ConflictRetryLoopTest {

    private InventoryRepository repo;
    private InventoryProperties props;
    private ConflictRetryLoop loop;
    private final SkuKey key = new SkuKey("SKU-1", "warehouse-a");

    @BeforeEach
    void setup() {
        repo = mock(InventoryRepository.class);
        props = new InventoryProperties();
        props.getRetry().setMaxAttempts(3);
        props.getRetry().setBackoffMs(List.of(1L, 2L, 4L));
        loop = new ConflictRetryLoop(repo, props, millis -> {
            /* no sleep in tests */
        });
    }

    @Test
    void reserve_succeedsOnFirstTry() {
        InventoryRecord initial = rec(50, 0, 0);
        InventoryRecord after = rec(40, 10, 1);
        when(repo.requireGet(key)).thenReturn(initial);
        when(repo.conditionalReserve(eq(key), eq(10L), eq(0L))).thenReturn(after);
        // delegate to real assertSufficient
        doRealAssert(repo);

        InventoryRecord got = loop.reserve(key, 10);

        assertThat(got.available()).isEqualTo(40);
        assertThat(got.version()).isEqualTo(1);
        verify(repo, times(1)).conditionalReserve(any(), anyLong(), anyLong());
    }

    @Test
    void reserve_succeedsAfterOneVersionRace() {
        InventoryRecord stale = rec(50, 0, 0);
        InventoryRecord fresh = rec(40, 10, 1);
        InventoryRecord after = rec(30, 20, 2);
        when(repo.requireGet(key)).thenReturn(stale, fresh);
        when(repo.conditionalReserve(eq(key), eq(10L), eq(0L)))
                .thenThrow(ConditionalCheckFailedException.builder()
                        .message("race")
                        .build());
        when(repo.conditionalReserve(eq(key), eq(10L), eq(1L))).thenReturn(after);
        doRealAssert(repo);

        InventoryRecord got = loop.reserve(key, 10);

        assertThat(got.version()).isEqualTo(2);
        verify(repo, times(2)).conditionalReserve(any(), anyLong(), anyLong());
    }

    @Test
    void reserve_failsFastWhenInsufficientStock() {
        InventoryRecord r = rec(5, 0, 0);
        when(repo.requireGet(key)).thenReturn(r);
        doRealAssert(repo);

        assertThatThrownBy(() -> loop.reserve(key, 10)).isInstanceOf(InsufficientStockException.class);
        verify(repo, times(0)).conditionalReserve(any(), anyLong(), anyLong());
    }

    @Test
    void reserve_exhaustsRetriesAndThrowsTypedException() {
        InventoryRecord persistentlyStale = rec(50, 0, 0);
        when(repo.requireGet(key)).thenReturn(persistentlyStale);
        when(repo.conditionalReserve(eq(key), eq(10L), anyLong()))
                .thenThrow(ConditionalCheckFailedException.builder()
                        .message("race")
                        .build());
        doRealAssert(repo);

        assertThatThrownBy(() -> loop.reserve(key, 10))
                .isInstanceOf(ConflictResolutionExceededException.class)
                .hasMessageContaining("attempts=3");
        verify(repo, times(3)).conditionalReserve(any(), anyLong(), anyLong());
    }

    @Test
    void release_succeeds() {
        InventoryRecord initial = rec(40, 10, 5);
        InventoryRecord after = rec(50, 0, 6);
        when(repo.requireGet(key)).thenReturn(initial);
        when(repo.conditionalRelease(eq(key), eq(10L), eq(5L))).thenReturn(after);

        InventoryRecord got = loop.release(key, 10);

        assertThat(got.reserved()).isEqualTo(0);
        assertThat(got.version()).isEqualTo(6);
    }

    private InventoryRecord rec(long available, long reserved, long version) {
        return new InventoryRecord(
                "SKU-1", "warehouse-a", available, reserved, version, Instant.parse("2024-01-01T00:00:00Z"));
    }

    private static void doRealAssert(InventoryRepository repo) {
        // Mockito won't call real method on a mock; emulate assertSufficient inline.
        org.mockito.Mockito.doAnswer((InvocationOnMock inv) -> {
                    InventoryRecord r = inv.getArgument(0);
                    long q = inv.getArgument(1);
                    if (r.available() < q) {
                        throw new InsufficientStockException(q, r.available());
                    }
                    return null;
                })
                .when(repo)
                .assertSufficient(any(), anyLong());
    }
}
