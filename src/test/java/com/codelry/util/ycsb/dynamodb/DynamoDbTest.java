package com.codelry.util.ycsb.dynamodb;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;

import software.amazon.awssdk.services.dynamodb.DynamoDbClient;

/**
 * Base class that runs each test against a fresh DynamoDB Local container.
 */
public abstract class DynamoDbTest {

  protected static final int DYNAMODB_PORT = 8000;

  protected GenericContainer<?> dynamo;

  @BeforeEach
  void startDynamoDb() {
    dynamo = new GenericContainer<>(DockerImageName.parse("amazon/dynamodb-local:latest"))
        .withExposedPorts(DYNAMODB_PORT)
        .withCommand("-jar", "DynamoDBLocal.jar", "-inMemory", "-sharedDb")
        .waitingFor(Wait.forListeningPort());
    dynamo.start();
    System.setProperty(DynamoDbConfig.DYNAMODB_ENDPOINT,
        "http://" + dynamo.getHost() + ":" + dynamo.getMappedPort(DYNAMODB_PORT));
    System.setProperty(DynamoDbConfig.DYNAMODB_REGION, "us-east-1");
    System.setProperty(DynamoDbConfig.DYNAMODB_ACCESS_KEY_ID, "test");
    System.setProperty(DynamoDbConfig.DYNAMODB_SECRET_ACCESS_KEY, "test");
  }

  @AfterEach
  void stopDynamoDb() {
    System.clearProperty(DynamoDbConfig.DYNAMODB_ENDPOINT);
    System.clearProperty(DynamoDbConfig.DYNAMODB_REGION);
    System.clearProperty(DynamoDbConfig.DYNAMODB_ACCESS_KEY_ID);
    System.clearProperty(DynamoDbConfig.DYNAMODB_SECRET_ACCESS_KEY);
    if (dynamo != null) {
      dynamo.stop();
      dynamo = null;
    }
  }

  protected DynamoDbClient adminClient() {
    return DynamoDbClientFactory.createAdmin(new DynamoDbConfig());
  }
}
