package com.codelry.util.ycsb.dynamodb;

import org.junit.jupiter.api.Test;

import java.util.Properties;

import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.ListTablesRequest;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;

class TestRunClean extends DynamoDbTest {

  @Test
  void runTestClean() {
    Properties properties = new Properties();
    new RunPrep().testSetup(properties);

    assertDoesNotThrow(() ->
        new RunClean().testClean(properties)
    );

    try (DynamoDbClient client = adminClient()) {
      assertFalse(client.listTables(ListTablesRequest.builder().build())
          .tableNames().contains("usertable"));
    }
  }

  @Test
  void cleanMissingTableIsNotAnError() {
    assertDoesNotThrow(() ->
        new RunClean().testClean(new Properties())
    );
  }
}
