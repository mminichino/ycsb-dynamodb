package com.codelry.util.ycsb.dynamodb;

import org.junit.jupiter.api.Test;

import java.util.Properties;

import software.amazon.awssdk.services.dynamodb.model.BillingMode;
import software.amazon.awssdk.services.dynamodb.model.CreateTableRequest;
import software.amazon.awssdk.services.dynamodb.model.KeyType;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TestDynamoDbConfig {

  @Test
  void defaults() {
    DynamoDbConfig config = new DynamoDbConfig(new Properties());

    assertEquals("usertable", config.getTableName());
    assertEquals("userid", config.getPrimaryKey());
    assertEquals(DynamoDbConfig.PrimaryKeyType.HASH, config.getPrimaryKeyType());
    assertFalse(config.isProvisioned());
    assertNull(config.getEndpointUri());
    assertEquals(1, config.getBatchSize());
    assertEquals(50, config.getConnectMax());
  }

  @Test
  void tableNamePrecedence() {
    Properties properties = new Properties();
    properties.setProperty("table", "workloadtable");
    assertEquals("workloadtable", new DynamoDbConfig(properties).getTableName());

    properties.setProperty(DynamoDbConfig.DYNAMODB_TABLE_NAME, "explicit");
    assertEquals("explicit", new DynamoDbConfig(properties).getTableName());
  }

  @Test
  void connectMaxFollowsThreadCount() {
    Properties properties = new Properties();
    properties.setProperty(DynamoDbConfig.THREAD_COUNT_PROPERTY, "256");
    assertEquals(256, new DynamoDbConfig(properties).getConnectMax());

    properties.setProperty(DynamoDbConfig.DYNAMODB_CONNECT_MAX, "10");
    assertEquals(10, new DynamoDbConfig(properties).getConnectMax());
  }

  @Test
  void batchSizeIsCapped() {
    Properties properties = new Properties();
    properties.setProperty(DynamoDbConfig.BATCH_SIZE, "100");
    assertEquals(DynamoDbConfig.MAX_BATCH_SIZE, new DynamoDbConfig(properties).getBatchSize());
  }

  @Test
  void invalidSettingsAreRejected() {
    Properties badType = new Properties();
    badType.setProperty(DynamoDbConfig.DYNAMODB_PRIMARY_KEY_TYPE, "RANGE");
    assertThrows(IllegalArgumentException.class, () -> new DynamoDbConfig(badType));

    Properties oneCapacity = new Properties();
    oneCapacity.setProperty(DynamoDbConfig.DYNAMODB_RCU, "10");
    assertThrows(IllegalArgumentException.class, () -> new DynamoDbConfig(oneCapacity));

    Properties halfCredentials = new Properties();
    halfCredentials.setProperty(DynamoDbConfig.DYNAMODB_ACCESS_KEY_ID, "id");
    assertThrows(IllegalArgumentException.class, () -> new DynamoDbConfig(halfCredentials));

    Properties sameKeys = new Properties();
    sameKeys.setProperty(DynamoDbConfig.DYNAMODB_PRIMARY_KEY_TYPE, "HASH_AND_RANGE");
    sameKeys.setProperty(DynamoDbConfig.DYNAMODB_HASH_KEY_NAME, "userid");
    assertThrows(IllegalArgumentException.class, () -> new DynamoDbConfig(sameKeys));

    Properties badBatch = new Properties();
    badBatch.setProperty(DynamoDbConfig.BATCH_SIZE, "0");
    assertThrows(IllegalArgumentException.class, () -> new DynamoDbConfig(badBatch));
  }

  @Test
  void onDemandCreateRequest() {
    CreateTableRequest request = DynamoDbTables.buildCreateRequest(new DynamoDbConfig(new Properties()));

    assertEquals(BillingMode.PAY_PER_REQUEST, request.billingMode());
    assertEquals(1, request.keySchema().size());
    assertEquals(KeyType.HASH, request.keySchema().get(0).keyType());
  }

  @Test
  void provisionedCreateRequest() {
    Properties properties = new Properties();
    properties.setProperty(DynamoDbConfig.DYNAMODB_RCU, "100");
    properties.setProperty(DynamoDbConfig.DYNAMODB_WCU, "200");
    DynamoDbConfig config = new DynamoDbConfig(properties);
    CreateTableRequest request = DynamoDbTables.buildCreateRequest(config);

    assertTrue(config.isProvisioned());
    assertEquals(BillingMode.PROVISIONED, request.billingMode());
    assertEquals(100L, request.provisionedThroughput().readCapacityUnits());
    assertEquals(200L, request.provisionedThroughput().writeCapacityUnits());
  }

  @Test
  void hashAndRangeCreateRequest() {
    Properties properties = new Properties();
    properties.setProperty(DynamoDbConfig.DYNAMODB_PRIMARY_KEY_TYPE, "hash_and_range");
    properties.setProperty(DynamoDbConfig.DYNAMODB_HASH_KEY_NAME, "pk");
    CreateTableRequest request = DynamoDbTables.buildCreateRequest(new DynamoDbConfig(properties));

    assertEquals(2, request.attributeDefinitions().size());
    assertEquals("pk", request.keySchema().get(0).attributeName());
    assertEquals(KeyType.HASH, request.keySchema().get(0).keyType());
    assertEquals("userid", request.keySchema().get(1).attributeName());
    assertEquals(KeyType.RANGE, request.keySchema().get(1).keyType());
  }
}
