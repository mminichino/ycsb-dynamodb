package com.codelry.util.ycsb.dynamodb;

import java.util.ArrayList;
import java.util.List;

import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeDefinition;
import software.amazon.awssdk.services.dynamodb.model.BillingMode;
import software.amazon.awssdk.services.dynamodb.model.CreateTableRequest;
import software.amazon.awssdk.services.dynamodb.model.DeleteTableRequest;
import software.amazon.awssdk.services.dynamodb.model.DescribeTableRequest;
import software.amazon.awssdk.services.dynamodb.model.KeySchemaElement;
import software.amazon.awssdk.services.dynamodb.model.KeyType;
import software.amazon.awssdk.services.dynamodb.model.ProvisionedThroughput;
import software.amazon.awssdk.services.dynamodb.model.ResourceInUseException;
import software.amazon.awssdk.services.dynamodb.model.ResourceNotFoundException;
import software.amazon.awssdk.services.dynamodb.model.ScalarAttributeType;
import software.amazon.awssdk.services.dynamodb.waiters.DynamoDbWaiter;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Table lifecycle helpers shared by {@link RunPrep} and {@link RunClean}.
 */
public final class DynamoDbTables {

  private static final Logger logger = LoggerFactory.getLogger(DynamoDbTables.class);

  private DynamoDbTables() {
  }

  /**
   * Describe the table schema (key schema, attribute definitions, billing) for the configuration.
   */
  static CreateTableRequest buildCreateRequest(DynamoDbConfig config) {
    List<AttributeDefinition> attributes = new ArrayList<>();
    List<KeySchemaElement> keySchema = new ArrayList<>();

    if (config.getPrimaryKeyType() == DynamoDbConfig.PrimaryKeyType.HASH_AND_RANGE) {
      attributes.add(stringAttribute(config.getHashKeyName()));
      attributes.add(stringAttribute(config.getPrimaryKey()));
      keySchema.add(key(config.getHashKeyName(), KeyType.HASH));
      keySchema.add(key(config.getPrimaryKey(), KeyType.RANGE));
    } else {
      attributes.add(stringAttribute(config.getPrimaryKey()));
      keySchema.add(key(config.getPrimaryKey(), KeyType.HASH));
    }

    CreateTableRequest.Builder request = CreateTableRequest.builder()
        .tableName(config.getTableName())
        .attributeDefinitions(attributes)
        .keySchema(keySchema);

    if (config.isProvisioned()) {
      request.billingMode(BillingMode.PROVISIONED)
          .provisionedThroughput(ProvisionedThroughput.builder()
              .readCapacityUnits(config.getRcu())
              .writeCapacityUnits(config.getWcu())
              .build());
    } else {
      request.billingMode(BillingMode.PAY_PER_REQUEST);
    }
    return request.build();
  }

  /**
   * Create the table and wait until it is active.
   *
   * @return true if the table was created, false if it already existed
   */
  public static boolean createTable(DynamoDbClient client, DynamoDbConfig config) {
    String table = config.getTableName();
    try {
      client.createTable(buildCreateRequest(config));
    } catch (ResourceInUseException e) {
      logger.warn("Table {} already exists", table);
      return false;
    }
    try (DynamoDbWaiter waiter = client.waiter()) {
      waiter.waitUntilTableExists(DescribeTableRequest.builder().tableName(table).build());
    }
    if (config.isProvisioned()) {
      logger.info("Created table {} with {} RCU / {} WCU", table, config.getRcu(), config.getWcu());
    } else {
      logger.info("Created table {} (on-demand)", table);
    }
    return true;
  }

  /**
   * Delete the table and wait until it is gone.
   *
   * @return true if the table was deleted, false if it did not exist
   */
  public static boolean dropTable(DynamoDbClient client, DynamoDbConfig config) {
    String table = config.getTableName();
    DescribeTableRequest describe = DescribeTableRequest.builder().tableName(table).build();
    try (DynamoDbWaiter waiter = client.waiter()) {
      try {
        deleteTable(client, table);
      } catch (ResourceInUseException e) {
        // The table is still being created or updated; wait for it to become active, then retry.
        logger.info("Table {} is busy; waiting for it to become active", table);
        waiter.waitUntilTableExists(describe);
        deleteTable(client, table);
      } catch (ResourceNotFoundException e) {
        logger.info("Table {} does not exist", table);
        return false;
      }
      waiter.waitUntilTableNotExists(describe);
    } catch (ResourceNotFoundException e) {
      logger.info("Table {} does not exist", table);
      return false;
    }
    logger.info("Dropped table {}", table);
    return true;
  }

  private static void deleteTable(DynamoDbClient client, String table) {
    client.deleteTable(DeleteTableRequest.builder().tableName(table).build());
  }

  private static AttributeDefinition stringAttribute(String name) {
    return AttributeDefinition.builder()
        .attributeName(name)
        .attributeType(ScalarAttributeType.S)
        .build();
  }

  private static KeySchemaElement key(String name, KeyType type) {
    return KeySchemaElement.builder().attributeName(name).keyType(type).build();
  }
}
