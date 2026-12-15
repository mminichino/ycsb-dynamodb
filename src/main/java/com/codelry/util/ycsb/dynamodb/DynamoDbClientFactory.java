package com.codelry.util.ycsb.dynamodb;

import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;
import software.amazon.awssdk.auth.credentials.AwsSessionCredentials;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.auth.credentials.ProfileCredentialsProvider;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.awscore.defaultsmode.DefaultsMode;
import software.amazon.awssdk.http.apache.ApacheHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.regions.providers.DefaultAwsRegionProviderChain;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.DynamoDbClientBuilder;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Builds {@link DynamoDbClient} instances from a {@link DynamoDbConfig}.
 */
public final class DynamoDbClientFactory {

  private static final Logger logger = LoggerFactory.getLogger(DynamoDbClientFactory.class);

  private static final Region FALLBACK_REGION = Region.US_EAST_1;

  private DynamoDbClientFactory() {
  }

  /**
   * Create a client sized for the benchmark ({@code dynamodb.connectMax} HTTP connections).
   */
  public static DynamoDbClient create(DynamoDbConfig config) {
    return create(config, config.getConnectMax());
  }

  /**
   * Create a small client for administrative operations (table create and drop).
   */
  public static DynamoDbClient createAdmin(DynamoDbConfig config) {
    return create(config, 2);
  }

  private static DynamoDbClient create(DynamoDbConfig config, int maxConnections) {
    DynamoDbClientBuilder builder = DynamoDbClient.builder()
        .defaultsMode(DefaultsMode.STANDARD)
        .region(resolveRegion(config))
        .credentialsProvider(resolveCredentials(config))
        .httpClientBuilder(ApacheHttpClient.builder().maxConnections(maxConnections));
    if (config.getEndpointUri() != null) {
      builder.endpointOverride(config.getEndpointUri());
    }
    return builder.build();
  }

  static Region resolveRegion(DynamoDbConfig config) {
    if (!config.getRegion().isEmpty()) {
      return Region.of(config.getRegion());
    }
    try {
      return DefaultAwsRegionProviderChain.builder()
          .profileName(config.getProfile().isEmpty() ? null : config.getProfile())
          .build()
          .getRegion();
    } catch (RuntimeException e) {
      logger.warn("No AWS region configured (set dynamodb.region); using {}", FALLBACK_REGION);
      return FALLBACK_REGION;
    }
  }

  static AwsCredentialsProvider resolveCredentials(DynamoDbConfig config) {
    if (!config.getAccessKeyId().isEmpty()) {
      if (config.getSessionToken().isEmpty()) {
        return StaticCredentialsProvider.create(
            AwsBasicCredentials.create(config.getAccessKeyId(), config.getSecretAccessKey()));
      }
      return StaticCredentialsProvider.create(AwsSessionCredentials.create(
          config.getAccessKeyId(), config.getSecretAccessKey(), config.getSessionToken()));
    }
    if (!config.getProfile().isEmpty()) {
      return ProfileCredentialsProvider.create(config.getProfile());
    }
    return DefaultCredentialsProvider.builder().build();
  }
}
