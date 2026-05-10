package com.say5.inventory.cloudwatch;

import com.say5.inventory.config.AwsProperties;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.cloudwatch.CloudWatchClient;
import software.amazon.awssdk.services.cloudwatch.model.Dimension;
import software.amazon.awssdk.services.cloudwatch.model.MetricDatum;
import software.amazon.awssdk.services.cloudwatch.model.PutMetricDataRequest;
import software.amazon.awssdk.services.cloudwatch.model.StandardUnit;

@Component
public class MetricPublisher {

    private static final Logger log = LoggerFactory.getLogger(MetricPublisher.class);

    private final CloudWatchClient cw;
    private final AwsProperties awsProps;

    public MetricPublisher(CloudWatchClient cw, AwsProperties awsProps) {
        this.cw = cw;
        this.awsProps = awsProps;
    }

    public void publishAvailableStock(String warehouseNode, String sku, long available) {
        try {
            cw.putMetricData(PutMetricDataRequest.builder()
                    .namespace(awsProps.getMetricNamespace())
                    .metricData(MetricDatum.builder()
                            .metricName("AvailableStock")
                            .timestamp(Instant.now())
                            .value((double) available)
                            .unit(StandardUnit.COUNT)
                            .dimensions(
                                    Dimension.builder()
                                            .name("warehouse_node")
                                            .value(warehouseNode)
                                            .build(),
                                    Dimension.builder().name("sku").value(sku).build())
                            .build())
                    .build());
        } catch (Exception e) {
            log.debug("metric publish skipped: {}", e.getMessage());
        }
    }

    public void publishReservationOutcome(String warehouseNode, String outcome) {
        try {
            cw.putMetricData(PutMetricDataRequest.builder()
                    .namespace(awsProps.getMetricNamespace())
                    .metricData(MetricDatum.builder()
                            .metricName("ReserveOutcome")
                            .timestamp(Instant.now())
                            .value(1.0)
                            .unit(StandardUnit.COUNT)
                            .dimensions(
                                    Dimension.builder()
                                            .name("warehouse_node")
                                            .value(warehouseNode)
                                            .build(),
                                    Dimension.builder()
                                            .name("outcome")
                                            .value(outcome)
                                            .build())
                            .build())
                    .build());
        } catch (Exception e) {
            log.debug("metric publish skipped: {}", e.getMessage());
        }
    }
}
