package com.say5.inventory.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class SkuKeyTest {

    @Test
    void equality_and_hashing_by_value() {
        SkuKey a = new SkuKey("SKU-A", "warehouse-a");
        SkuKey b = new SkuKey("SKU-A", "warehouse-a");
        SkuKey c = new SkuKey("SKU-A", "warehouse-b");
        assertThat(a).isEqualTo(b).hasSameHashCodeAs(b);
        assertThat(a).isNotEqualTo(c);
        assertThat(a.toString()).contains("SKU-A").contains("warehouse-a");
    }

    @Test
    void rejects_null() {
        assertThatThrownBy(() -> new SkuKey(null, "n")).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new SkuKey("s", null)).isInstanceOf(NullPointerException.class);
    }
}
