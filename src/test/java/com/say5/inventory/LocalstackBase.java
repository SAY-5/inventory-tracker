package com.say5.inventory;

import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.testcontainers.containers.localstack.LocalStackContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

@Testcontainers
public abstract class LocalstackBase {

    @Container
    public static final LocalStackContainer LOCALSTACK = new LocalStackContainer(
                    DockerImageName.parse("localstack/localstack:3.8.1"))
            .withServices(
                    LocalStackContainer.Service.DYNAMODB,
                    LocalStackContainer.Service.SQS,
                    LocalStackContainer.Service.CLOUDWATCH,
                    LocalStackContainer.Service.SNS);

    public static class Initializer implements ApplicationContextInitializer<ConfigurableApplicationContext> {
        @Override
        public void initialize(ConfigurableApplicationContext ctx) {
            TestPropertyValues.of(
                            "aws.region=" + LOCALSTACK.getRegion(),
                            "aws.endpoint-override=" + LOCALSTACK.getEndpoint().toString(),
                            "inventory.sqs.poll-wait-seconds=1",
                            "inventory.sqs.consumer-enabled=false",
                            "inventory.retry.max-attempts=200",
                            "inventory.retry.backoff-ms[0]=2",
                            "inventory.retry.backoff-ms[1]=4",
                            "inventory.retry.backoff-ms[2]=8")
                    .applyTo(ctx.getEnvironment());
            System.setProperty("aws.accessKeyId", "test");
            System.setProperty("aws.secretAccessKey", "test");
        }
    }
}
