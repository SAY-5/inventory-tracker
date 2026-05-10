package com.say5.inventory.cache;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.say5.inventory.config.InventoryProperties;
import com.say5.inventory.model.InventoryRecord;
import com.say5.inventory.model.SkuKey;
import java.time.Duration;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * Per-node cache. Reads hit the cache first; cache is populated on read-through and on inbound SQS
 * fanout messages from peer nodes (which also published a write). Writes from THIS node bypass the
 * cache and update DDB directly, then refresh the cache from the response. The cache is never the
 * source of truth.
 */
@Component
public class InventoryCache {

    private final Cache<SkuKey, InventoryRecord> cache;

    public InventoryCache(InventoryProperties props) {
        this.cache = Caffeine.newBuilder()
                .maximumSize(props.getCache().getMaxEntries())
                .expireAfterWrite(Duration.ofSeconds(props.getCache().getTtlSeconds()))
                .build();
    }

    public Optional<InventoryRecord> get(SkuKey key) {
        return Optional.ofNullable(cache.getIfPresent(key));
    }

    public void put(InventoryRecord rec) {
        cache.put(rec.key(), rec);
    }

    /** Insert only if our cached version is older or absent — protects against out-of-order SQS delivery. */
    public void mergeIfNewer(InventoryRecord rec) {
        cache.asMap()
                .merge(
                        rec.key(),
                        rec,
                        (existing, incoming) -> incoming.version() > existing.version() ? incoming : existing);
    }

    public void invalidate(SkuKey key) {
        cache.invalidate(key);
    }

    long approximateSize() {
        return cache.estimatedSize();
    }
}
