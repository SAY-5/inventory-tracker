package com.say5.inventory;

import com.say5.inventory.config.AwsProperties;
import com.say5.inventory.config.InventoryProperties;
import org.junit.jupiter.api.Test;

class AppContextSmokeTest {

    @Test
    void properties_have_sane_defaults() {
        InventoryProperties p = new InventoryProperties();
        org.assertj.core.api.Assertions.assertThat(p.getRetry().getMaxAttempts())
                .isEqualTo(3);
        org.assertj.core.api.Assertions.assertThat(p.getCache().getMaxEntries()).isEqualTo(10_000);
        org.assertj.core.api.Assertions.assertThat(p.getSqs().getMaxMessages()).isEqualTo(10);
        org.assertj.core.api.Assertions.assertThat(p.getSqs().isConsumerEnabled())
                .isTrue();
        org.assertj.core.api.Assertions.assertThat(p.getNodeId()).isEqualTo("warehouse-a");

        AwsProperties a = new AwsProperties();
        org.assertj.core.api.Assertions.assertThat(a.getRegion()).isEqualTo("us-east-1");
        org.assertj.core.api.Assertions.assertThat(a.getMetricNamespace()).isEqualTo("SAY5/Inventory");

        // Mutators round-trip
        p.setNodeId("warehouse-c");
        org.assertj.core.api.Assertions.assertThat(p.getNodeId()).isEqualTo("warehouse-c");
    }
}
