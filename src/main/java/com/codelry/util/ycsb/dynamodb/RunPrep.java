package com.codelry.util.ycsb.dynamodb;

import com.codelry.util.ycsb.TestSetup;

import java.util.Properties;
import java.util.Scanner;

import software.amazon.awssdk.services.dynamodb.DynamoDbClient;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Prepare a DynamoDB table for testing.
 */
public final class RunPrep extends TestSetup {

  public static final Logger logger = LoggerFactory.getLogger(RunPrep.class);

  @Override
  public void testSetup(Properties properties) {
    try {
      DynamoDbConfig config = new DynamoDbConfig(properties);
      requestConfirmation(config);
      prepareTable(config);
    } catch (Exception e) {
      logger.error(e.getMessage(), e);
      System.exit(1);
    }
  }

  public void requestConfirmation(DynamoDbConfig config) {
    if (System.getProperty("ycsb.run.confirm") != null
        || config.getConfirmationResponse().equals("yes")) {
      return;
    }

    Scanner scanner = new Scanner(System.in);

    logger.info("WARNING: This will drop and recreate DynamoDB table {}.", config.getTableName());
    logger.info("Proceed with benchmark run? (y/n): ");
    String response = scanner.nextLine().toLowerCase();

    if (response.equals("y") || response.equals("yes")) {
      System.setProperty("ycsb.run.confirm", "true");
      scanner.close();
    } else {
      logger.warn("Benchmark run cancelled.");
      System.exit(0);
    }
  }

  public static void prepareTable(DynamoDbConfig config) {
    try (DynamoDbClient client = DynamoDbClientFactory.createAdmin(config)) {
      logger.info("Dropping table {} if it exists", config.getTableName());
      DynamoDbTables.dropTable(client, config);

      logger.info("Creating table {}", config.getTableName());
      DynamoDbTables.createTable(client, config);
    } catch (Exception e) {
      logger.error("DynamoDB table preparation failed: {}", e.getMessage(), e);
      System.exit(1);
    }
  }

  public RunPrep() {
    super();
  }
}
