package com.say5.inventory.config;

import java.net.URI;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.awscore.client.builder.AwsClientBuilder;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.cloudwatch.CloudWatchClient;
import software.amazon.awssdk.services.cloudwatch.CloudWatchClientBuilder;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.DynamoDbClientBuilder;
import software.amazon.awssdk.services.sns.SnsClient;
import software.amazon.awssdk.services.sns.SnsClientBuilder;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.SqsClientBuilder;

@Configuration
@EnableConfigurationProperties({AwsProperties.class, InventoryProperties.class})
public class AwsClientsConfig {

    @Bean
    public DynamoDbClient dynamoDbClient(AwsProperties props) {
        DynamoDbClientBuilder b = DynamoDbClient.builder().region(Region.of(props.getRegion()));
        applyEndpointAndCreds(b, props);
        return b.build();
    }

    @Bean
    public SqsClient sqsClient(AwsProperties props) {
        SqsClientBuilder b = SqsClient.builder().region(Region.of(props.getRegion()));
        applyEndpointAndCreds(b, props);
        return b.build();
    }

    @Bean
    public CloudWatchClient cloudWatchClient(AwsProperties props) {
        CloudWatchClientBuilder b = CloudWatchClient.builder().region(Region.of(props.getRegion()));
        applyEndpointAndCreds(b, props);
        return b.build();
    }

    @Bean
    public SnsClient snsClient(AwsProperties props) {
        SnsClientBuilder b = SnsClient.builder().region(Region.of(props.getRegion()));
        applyEndpointAndCreds(b, props);
        return b.build();
    }

    private static void applyEndpointAndCreds(AwsClientBuilder<?, ?> b, AwsProperties props) {
        if (props.getEndpointOverride() != null && !props.getEndpointOverride().isBlank()) {
            b.endpointOverride(URI.create(props.getEndpointOverride()));
            b.credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create("test", "test")));
        } else {
            b.credentialsProvider(DefaultCredentialsProvider.create());
        }
    }
}
