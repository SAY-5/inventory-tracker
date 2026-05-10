package com.say5.inventory.model;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class InventoryChangeJsonTest {

    private final ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());

    @Test
    void serializes_with_snake_case_field_names() throws Exception {
        InventoryChange c = new InventoryChange(
                "SKU-A",
                "warehouse-a",
                -5,
                45,
                7,
                Instant.parse("2024-01-01T00:00:00Z"),
                "req-1",
                "warehouse-a",
                "reserve");
        String json = mapper.writeValueAsString(c);

        assertThat(json).contains("\"warehouse_node\":\"warehouse-a\"");
        assertThat(json).contains("\"new_available\":45");
        assertThat(json).contains("\"request_id\":\"req-1\"");
        assertThat(json).contains("\"source_node\":\"warehouse-a\"");
    }

    @Test
    void roundtrip_preserves_fields() throws Exception {
        InventoryChange c = new InventoryChange(
                "SKU-A",
                "warehouse-a",
                -5,
                45,
                7,
                Instant.parse("2024-01-01T00:00:00Z"),
                "req-1",
                "warehouse-a",
                "reserve");
        String json = mapper.writeValueAsString(c);
        InventoryChange parsed = mapper.readValue(json, InventoryChange.class);

        assertThat(parsed).isEqualTo(c);
    }
}
