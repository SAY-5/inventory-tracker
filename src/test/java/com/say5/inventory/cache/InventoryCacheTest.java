package com.say5.inventory.cache;

import static org.assertj.core.api.Assertions.assertThat;

import com.say5.inventory.config.InventoryProperties;
import com.say5.inventory.model.InventoryRecord;
import com.say5.inventory.model.SkuKey;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class InventoryCacheTest {

    @Test
    void put_and_get_roundtrip() {
        InventoryCache c = new InventoryCache(new InventoryProperties());
        InventoryRecord r = rec(50, 0, 1);
        c.put(r);
        assertThat(c.get(r.key())).contains(r);
    }

    @Test
    void mergeIfNewer_keeps_higher_version() {
        InventoryCache c = new InventoryCache(new InventoryProperties());
        InventoryRecord older = rec(50, 0, 1);
        InventoryRecord newer = rec(40, 10, 2);
        c.put(older);
        c.mergeIfNewer(newer);
        assertThat(c.get(older.key()).orElseThrow().version()).isEqualTo(2);

        // applying the older version after newer should NOT overwrite
        c.mergeIfNewer(older);
        assertThat(c.get(older.key()).orElseThrow().version()).isEqualTo(2);
    }

    @Test
    void invalidate_removes_entry() {
        InventoryCache c = new InventoryCache(new InventoryProperties());
        InventoryRecord r = rec(5, 0, 0);
        c.put(r);
        c.invalidate(r.key());
        assertThat(c.get(r.key())).isEmpty();
    }

    private InventoryRecord rec(long avail, long resv, long version) {
        SkuKey k = new SkuKey("SKU-A", "warehouse-a");
        return new InventoryRecord(
                k.sku(), k.warehouseNode(), avail, resv, version, Instant.parse("2024-01-01T00:00:00Z"));
    }
}
