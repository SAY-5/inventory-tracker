package com.say5.inventory.config;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "inventory")
public class InventoryProperties {

    private String nodeId = "warehouse-a";
    private String tableName = "inventory";
    private String changesQueue = "inventory-changes";
    private String alertsConfig = "classpath:alerts.yaml";
    private Retry retry = new Retry();
    private Cache cache = new Cache();
    private Sqs sqs = new Sqs();

    public String getNodeId() {
        return nodeId;
    }

    public void setNodeId(String nodeId) {
        this.nodeId = nodeId;
    }

    public String getTableName() {
        return tableName;
    }

    public void setTableName(String tableName) {
        this.tableName = tableName;
    }

    public String getChangesQueue() {
        return changesQueue;
    }

    public void setChangesQueue(String changesQueue) {
        this.changesQueue = changesQueue;
    }

    public String getAlertsConfig() {
        return alertsConfig;
    }

    public void setAlertsConfig(String alertsConfig) {
        this.alertsConfig = alertsConfig;
    }

    public Retry getRetry() {
        return retry;
    }

    public void setRetry(Retry retry) {
        this.retry = retry;
    }

    public Cache getCache() {
        return cache;
    }

    public void setCache(Cache cache) {
        this.cache = cache;
    }

    public Sqs getSqs() {
        return sqs;
    }

    public void setSqs(Sqs sqs) {
        this.sqs = sqs;
    }

    public static class Retry {
        private int maxAttempts = 3;
        private List<Long> backoffMs = List.of(50L, 100L, 200L);

        public int getMaxAttempts() {
            return maxAttempts;
        }

        public void setMaxAttempts(int maxAttempts) {
            this.maxAttempts = maxAttempts;
        }

        public List<Long> getBackoffMs() {
            return backoffMs;
        }

        public void setBackoffMs(List<Long> backoffMs) {
            this.backoffMs = backoffMs;
        }
    }

    public static class Cache {
        private int maxEntries = 10000;
        private long ttlSeconds = 60;

        public int getMaxEntries() {
            return maxEntries;
        }

        public void setMaxEntries(int maxEntries) {
            this.maxEntries = maxEntries;
        }

        public long getTtlSeconds() {
            return ttlSeconds;
        }

        public void setTtlSeconds(long ttlSeconds) {
            this.ttlSeconds = ttlSeconds;
        }
    }

    public static class Sqs {
        private int pollWaitSeconds = 5;
        private int maxMessages = 10;
        private boolean consumerEnabled = true;

        public int getPollWaitSeconds() {
            return pollWaitSeconds;
        }

        public void setPollWaitSeconds(int pollWaitSeconds) {
            this.pollWaitSeconds = pollWaitSeconds;
        }

        public int getMaxMessages() {
            return maxMessages;
        }

        public void setMaxMessages(int maxMessages) {
            this.maxMessages = maxMessages;
        }

        public boolean isConsumerEnabled() {
            return consumerEnabled;
        }

        public void setConsumerEnabled(boolean consumerEnabled) {
            this.consumerEnabled = consumerEnabled;
        }
    }
}
