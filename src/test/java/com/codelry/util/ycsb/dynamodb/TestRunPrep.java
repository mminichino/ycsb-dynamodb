package com.codelry.util.ycsb.dynamodb;

import org.junit.jupiter.api.Test;

import java.util.Properties;

import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.BillingMode;
import software.amazon.awssdk.services.dynamodb.model.DescribeTableRequest;
import software.amazon.awssdk.services.dynamodb.model.KeyType;
import software.amazon.awssdk.services.dynamodb.model.TableDescription;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;

class TestRunPrep extends DynamoDbTest {

  private TableDescription describe(String table) {
    try (DynamoDbClient client = adminClient()) {
      return client.describeTable(DescribeTableRequest.builder().tableName(table).build()).table();
    }
  }

  @Test
  void runCreateTable() {
    Properties properties = new Properties();

    assertDoesNotThrow(() ->
        new RunPrep().testSetup(properties)
    );

    TableDescription table = describe("usertable");
    assertEquals(1, table.keySchema().size());
    assertEquals("userid", table.keySchema().get(0).attributeName());
    assertEquals(KeyType.HASH, table.keySchema().get(0).keyType());
    assertEquals(BillingMode.PAY_PER_REQUEST, table.billingModeSummary().billingMode());
  }

  @Test
  void recreatesExistingTable() {
    Properties properties = new Properties();
    new RunPrep().testSetup(properties);

    assertDoesNotThrow(() ->
        new RunPrep().testSetup(properties)
    );
    assertEquals("userid", describe("usertable").keySchema().get(0).attributeName());
  }

  @Test
  void createsHashAndRangeTable() {
    Properties properties = new Properties();
    properties.setProperty(DynamoDbConfig.DYNAMODB_PRIMARY_KEY_TYPE, "HASH_AND_RANGE");
    properties.setProperty(DynamoDbConfig.DYNAMODB_HASH_KEY_NAME, "hashid");

    new RunPrep().testSetup(properties);

    TableDescription table = describe("usertable");
    assertEquals(2, table.keySchema().size());
    assertEquals("hashid", table.keySchema().get(0).attributeName());
    assertEquals(KeyType.HASH, table.keySchema().get(0).keyType());
    assertEquals("userid", table.keySchema().get(1).attributeName());
    assertEquals(KeyType.RANGE, table.keySchema().get(1).keyType());
  }
}
