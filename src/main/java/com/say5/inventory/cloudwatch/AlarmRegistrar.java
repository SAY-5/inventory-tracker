package com.say5.inventory.cloudwatch;

import com.say5.inventory.config.InventoryProperties;
import jakarta.annotation.PostConstruct;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationContext;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.cloudwatch.CloudWatchClient;
import software.amazon.awssdk.services.cloudwatch.model.ComparisonOperator;
import software.amazon.awssdk.services.cloudwatch.model.DescribeAlarmsRequest;
import software.amazon.awssdk.services.cloudwatch.model.MetricAlarm;
import software.amazon.awssdk.services.cloudwatch.model.PutMetricAlarmRequest;
import software.amazon.awssdk.services.cloudwatch.model.Statistic;
import software.amazon.awssdk.services.sns.SnsClient;
import software.amazon.awssdk.services.sns.model.CreateTopicRequest;

/**
 * Reads {@code alerts.yaml} and registers each alert as a CloudWatch alarm via {@code
 * PutMetricAlarm}. Idempotent: alarms with the same name are skipped if already present.
 *
 * <p>This is the "alarms-as-code" pattern: the YAML config is the declarative spec, this class is
 * the reconciler. SNS topics named in the config are also created idempotently.
 */
@Component
public class AlarmRegistrar {

    private static final Logger log = LoggerFactory.getLogger(AlarmRegistrar.class);

    private final CloudWatchClient cw;
    private final SnsClient sns;
    private final InventoryProperties props;
    private final ApplicationContext ctx;
    private final AlertConfigLoader loader = new AlertConfigLoader();

    public AlarmRegistrar(CloudWatchClient cw, SnsClient sns, InventoryProperties props, ApplicationContext ctx) {
        this.cw = cw;
        this.sns = sns;
        this.props = props;
        this.ctx = ctx;
    }

    @PostConstruct
    public void registerOnStartup() {
        Resource resource = ctx.getResource(props.getAlertsConfig());
        if (!resource.exists()) {
            log.warn("alerts config not found at {}", props.getAlertsConfig());
            return;
        }
        registerAll(loader.load(resource).alerts());
    }

    public void registerAll(List<AlertSpec> alerts) {
        if (alerts == null || alerts.isEmpty()) {
            return;
        }
        var existing = cw.describeAlarms(DescribeAlarmsRequest.builder().build()).metricAlarms().stream()
                .map(MetricAlarm::alarmName)
                .toList();
        for (AlertSpec a : alerts) {
            if (existing.contains(a.name())) {
                log.info("alarm already exists name={}", a.name());
                continue;
            }
            String topicArn = ensureTopic(a);
            PutMetricAlarmRequest.Builder b = PutMetricAlarmRequest.builder()
                    .alarmName(a.name())
                    .metricName(a.metric())
                    .namespace(a.namespace())
                    .statistic(Statistic.fromValue(a.statistic()))
                    .threshold(a.threshold())
                    .comparisonOperator(ComparisonOperator.fromValue(a.comparison()))
                    .evaluationPeriods(a.evaluationPeriods())
                    .period(a.periodSeconds())
                    .actionsEnabled(true);
            if (a.dimensions() != null) {
                b.dimensions(a.dimensions().stream()
                        .map(d -> software.amazon.awssdk.services.cloudwatch.model.Dimension.builder()
                                .name(d.name())
                                .value(d.value())
                                .build())
                        .toList());
            }
            if (topicArn != null) {
                b.alarmActions(topicArn);
            }
            cw.putMetricAlarm(b.build());
            log.info("alarm registered name={} metric={} threshold={}", a.name(), a.metric(), a.threshold());
        }
    }

    private String ensureTopic(AlertSpec a) {
        if (a.actions() == null || a.actions().isEmpty()) {
            return null;
        }
        String topicName = a.actions().get(0).publishToTopic();
        if (topicName == null) {
            return null;
        }
        try {
            return sns.createTopic(CreateTopicRequest.builder()
                            .name(topicName.replace('.', '-'))
                            .build())
                    .topicArn();
        } catch (Exception e) {
            log.warn("failed to ensure SNS topic {}: {}", topicName, e.getMessage());
            return null;
        }
    }
}
