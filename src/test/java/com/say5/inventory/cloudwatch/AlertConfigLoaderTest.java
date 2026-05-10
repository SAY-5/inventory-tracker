package com.say5.inventory.cloudwatch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class AlertConfigLoaderTest {

    private final AlertConfigLoader loader = new AlertConfigLoader();

    @Test
    void parses_alerts_with_dimensions_and_actions() {
        String yaml =
                """
                alerts:
                  - name: low-stock
                    metric: AvailableStock
                    namespace: SAY5/Inventory
                    statistic: Minimum
                    dimensions:
                      - name: warehouse_node
                        value: warehouse-a
                    threshold: 10
                    comparison: LessThanThreshold
                    evaluation-periods: 2
                    period-seconds: 60
                    actions:
                      - publish-to-topic: alerts.low-stock
                """;

        AlertConfig cfg = loader.parse(yaml);

        assertThat(cfg.alerts()).hasSize(1);
        AlertSpec a = cfg.alerts().get(0);
        assertThat(a.name()).isEqualTo("low-stock");
        assertThat(a.threshold()).isEqualTo(10.0);
        assertThat(a.comparison()).isEqualTo("LessThanThreshold");
        assertThat(a.evaluationPeriods()).isEqualTo(2);
        assertThat(a.periodSeconds()).isEqualTo(60);
        assertThat(a.dimensions()).hasSize(1);
        assertThat(a.dimensions().get(0).name()).isEqualTo("warehouse_node");
        assertThat(a.dimensions().get(0).value()).isEqualTo("warehouse-a");
        assertThat(a.actions()).hasSize(1);
        assertThat(a.actions().get(0).publishToTopic()).isEqualTo("alerts.low-stock");
    }

    @Test
    void empty_alerts_yields_empty_list() {
        assertThat(loader.parse("alerts: []").alerts()).isEmpty();
    }

    @Test
    void invalid_yaml_throws_iae() {
        assertThatThrownBy(() -> loader.parse(":::not yaml::")).isInstanceOf(IllegalArgumentException.class);
    }
}
