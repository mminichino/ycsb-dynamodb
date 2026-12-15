package com.codelry.util.ycsb.dynamodb;

import com.codelry.util.ycsb.TestCleanup;

import java.util.Properties;

import software.amazon.awssdk.services.dynamodb.DynamoDbClient;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Clean up the DynamoDB table after testing.
 */
public final class RunClean extends TestCleanup {

  public static final Logger logger = LoggerFactory.getLogger(RunClean.class);

  @Override
  public void testClean(Properties properties) {
    try {
      dropTable(new DynamoDbConfig(properties));
    } catch (Exception e) {
      logger.error("Error: {}", e.getMessage(), e);
      System.exit(1);
    }
  }

  public static void dropTable(DynamoDbConfig config) {
    try (DynamoDbClient client = DynamoDbClientFactory.createAdmin(config)) {
      logger.info("Dropping table {}", config.getTableName());
      DynamoDbTables.dropTable(client, config);
    } catch (Exception e) {
      logger.error("Error dropping table: {}", e.getMessage(), e);
      System.exit(1);
    }
  }

  public RunClean() {
    super();
  }
}
