package com.say5.inventory.sqs;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.say5.inventory.model.InventoryChange;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.CreateQueueRequest;
import software.amazon.awssdk.services.sqs.model.GetQueueUrlRequest;
import software.amazon.awssdk.services.sqs.model.QueueDoesNotExistException;
import software.amazon.awssdk.services.sqs.model.SendMessageRequest;

/**
 * Publishes inventory mutation events to the SQS fanout queue. Idempotent queue creation on
 * startup. SQS provides at-least-once delivery; consumers dedupe via request_id.
 */
@Component
public class InventoryEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(InventoryEventPublisher.class);

    private final SqsClient sqs;
    private final ObjectMapper mapper;
    private final String queueName;
    private volatile String queueUrl;

    public InventoryEventPublisher(
            SqsClient sqs, ObjectMapper mapper, com.say5.inventory.config.InventoryProperties props) {
        this.sqs = sqs;
        this.mapper = mapper;
        this.queueName = props.getChangesQueue();
    }

    @PostConstruct
    public void ensureQueue() {
        try {
            this.queueUrl = sqs.getQueueUrl(
                            GetQueueUrlRequest.builder().queueName(queueName).build())
                    .queueUrl();
            log.info("SQS queue exists name={} url={}", queueName, queueUrl);
        } catch (QueueDoesNotExistException e) {
            this.queueUrl = sqs.createQueue(
                            CreateQueueRequest.builder().queueName(queueName).build())
                    .queueUrl();
            log.info("SQS queue created name={} url={}", queueName, queueUrl);
        }
    }

    public String queueUrl() {
        return queueUrl;
    }

    public void publish(InventoryChange change) {
        if (queueUrl == null) {
            ensureQueue();
        }
        try {
            String body = mapper.writeValueAsString(change);
            sqs.sendMessage(SendMessageRequest.builder()
                    .queueUrl(queueUrl)
                    .messageBody(body)
                    .build());
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("failed to serialize InventoryChange", e);
        }
    }
}
