package com.codelry.util.ycsb.dynamodb;

import com.codelry.util.ycsb.ByteIterator;
import com.codelry.util.ycsb.Status;
import com.codelry.util.ycsb.StringByteIterator;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.Vector;
import java.util.concurrent.atomic.AtomicInteger;

import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.BatchWriteItemRequest;
import software.amazon.awssdk.services.dynamodb.model.BatchWriteItemResponse;
import software.amazon.awssdk.services.dynamodb.model.ConditionalCheckFailedException;
import software.amazon.awssdk.services.dynamodb.model.DeleteItemRequest;
import software.amazon.awssdk.services.dynamodb.model.GetItemRequest;
import software.amazon.awssdk.services.dynamodb.model.GetItemResponse;
import software.amazon.awssdk.services.dynamodb.model.PutItemRequest;
import software.amazon.awssdk.services.dynamodb.model.PutRequest;
import software.amazon.awssdk.services.dynamodb.model.QueryRequest;
import software.amazon.awssdk.services.dynamodb.model.QueryResponse;
import software.amazon.awssdk.services.dynamodb.model.ScanRequest;
import software.amazon.awssdk.services.dynamodb.model.ScanResponse;
import software.amazon.awssdk.services.dynamodb.model.UpdateItemRequest;
import software.amazon.awssdk.services.dynamodb.model.WriteRequest;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * DynamoDB record store using string attributes.
 *
 * <p>The table used is always {@link DynamoDbConfig#getTableName()} so that the benchmark
 * operations, {@link RunPrep} and {@link RunClean} agree on a single table; the {@code table}
 * argument supplied by YCSB is ignored.
 */
public class DynamoDbRecordStore implements RecordStore {

  private static final Logger logger = LoggerFactory.getLogger(DynamoDbRecordStore.class);

  private static final Object INIT_COORDINATOR = new Object();
  private static final AtomicInteger INIT_COUNT = new AtomicInteger(0);
  private static final int MAX_BATCH_RETRIES = 10;
  private static final long BATCH_RETRY_BASE_MS = 25;
  private static final long BATCH_RETRY_MAX_MS = 1000;

  private static DynamoDbClient dynamoDb;

  private final DynamoDbConfig config;
  private final String tableName;
  private final String primaryKey;
  private final boolean hashAndRange;
  private final boolean consistentReads;
  private final int batchSize;

  private final List<Map<String, AttributeValue>> pendingInserts = new ArrayList<>();

  DynamoDbRecordStore(DynamoDbConfig config) {
    this.config = config;
    this.tableName = config.getTableName();
    this.primaryKey = config.getPrimaryKey();
    this.hashAndRange = config.getPrimaryKeyType() == DynamoDbConfig.PrimaryKeyType.HASH_AND_RANGE;
    this.consistentReads = config.isConsistentReads();
    this.batchSize = config.getBatchSize();

    synchronized (INIT_COORDINATOR) {
      if (dynamoDb == null) {
        dynamoDb = DynamoDbClientFactory.create(config);
        logger.info("DynamoDB client ready (table={}, keyType={}, batchsize={}, connectMax={})",
            tableName, config.getPrimaryKeyType(), batchSize, config.getConnectMax());
      }
      INIT_COUNT.incrementAndGet();
    }
  }

  @Override
  public void disconnect() {
    flushPendingInserts();
    synchronized (INIT_COORDINATOR) {
      if (INIT_COUNT.decrementAndGet() <= 0 && dynamoDb != null) {
        logger.debug("Closing DynamoDB client");
        dynamoDb.close();
        dynamoDb = null;
        INIT_COUNT.set(0);
      }
    }
  }

  @Override
  public Status read(String table, String key, Set<String> fields, Map<String, ByteIterator> result) {
    flushPendingInserts();
    Map<String, String> names = new HashMap<>();
    GetItemRequest.Builder request = GetItemRequest.builder()
        .tableName(tableName)
        .key(createKey(key))
        .consistentRead(consistentReads);
    String projection = buildProjection(fields, names);
    if (projection != null) {
      request.projectionExpression(projection).expressionAttributeNames(names);
    }

    try {
      GetItemResponse response = dynamoDb.getItem(request.build());
      if (!response.hasItem() || response.item().isEmpty()) {
        return Status.NOT_FOUND;
      }
      result.putAll(extractResult(response.item()));
      return Status.OK;
    } catch (SdkException e) {
      return error("read", key, e);
    }
  }

  @Override
  public Status insert(String table, String key, Map<String, ByteIterator> values) {
    Map<String, AttributeValue> item = createItem(key, values);
    if (batchSize <= 1) {
      try {
        dynamoDb.putItem(PutItemRequest.builder().tableName(tableName).item(item).build());
        return Status.OK;
      } catch (SdkException e) {
        return error("insert", key, e);
      }
    }

    pendingInserts.add(item);
    if (pendingInserts.size() < batchSize) {
      return Status.BATCHED_OK;
    }
    return flushPendingInserts();
  }

  @Override
  public Status update(String table, String key, Map<String, ByteIterator> values) {
    flushPendingInserts();
    if (values == null || values.isEmpty()) {
      return Status.BAD_REQUEST;
    }

    Map<String, String> names = new HashMap<>();
    Map<String, AttributeValue> expressionValues = new HashMap<>();
    names.put("#pk", primaryKey);
    StringBuilder expression = new StringBuilder("SET ");
    int index = 0;
    for (Map.Entry<String, ByteIterator> entry : values.entrySet()) {
      if (index > 0) {
        expression.append(", ");
      }
      String nameRef = "#u" + index;
      String valueRef = ":u" + index;
      names.put(nameRef, entry.getKey());
      expressionValues.put(valueRef, AttributeValue.fromS(entry.getValue().toString()));
      expression.append(nameRef).append(" = ").append(valueRef);
      index++;
    }

    UpdateItemRequest request = UpdateItemRequest.builder()
        .tableName(tableName)
        .key(createKey(key))
        .updateExpression(expression.toString())
        .conditionExpression("attribute_exists(#pk)")
        .expressionAttributeNames(names)
        .expressionAttributeValues(expressionValues)
        .build();

    try {
      dynamoDb.updateItem(request);
      return Status.OK;
    } catch (ConditionalCheckFailedException e) {
      return Status.NOT_FOUND;
    } catch (SdkException e) {
      return error("update", key, e);
    }
  }

  @Override
  public Status delete(String table, String key) {
    flushPendingInserts();
    try {
      dynamoDb.deleteItem(DeleteItemRequest.builder()
          .tableName(tableName)
          .key(createKey(key))
          .build());
      return Status.OK;
    } catch (SdkException e) {
      return error("delete", key, e);
    }
  }

  @Override
  public Status scan(String table, String startkey, int recordcount, Set<String> fields,
                     Vector<HashMap<String, ByteIterator>> result) {
    flushPendingInserts();
    if (recordcount <= 0) {
      return Status.OK;
    }
    try {
      if (hashAndRange) {
        queryRange(startkey, recordcount, fields, result);
      } else {
        scanHash(startkey, recordcount, fields, result);
      }
      return Status.OK;
    } catch (SdkException e) {
      return error("scan", startkey, e);
    }
  }

  /**
   * HASH tables have no key ordering, so a scan returns the item at {@code startkey} followed by
   * the items after it in DynamoDB's internal (hashed) order.
   */
  private void scanHash(String startkey, int recordcount, Set<String> fields,
                        Vector<HashMap<String, ByteIterator>> result) {
    Map<String, String> names = new HashMap<>();
    String projection = buildProjection(fields, names);

    GetItemRequest.Builder get = GetItemRequest.builder()
        .tableName(tableName)
        .key(createKey(startkey))
        .consistentRead(consistentReads);
    if (projection != null) {
      get.projectionExpression(projection).expressionAttributeNames(names);
    }
    GetItemResponse first = dynamoDb.getItem(get.build());
    int remaining = recordcount;
    if (first.hasItem() && !first.item().isEmpty()) {
      result.add(extractResult(first.item()));
      remaining--;
    }

    Map<String, AttributeValue> lastKey = createKey(startkey);
    while (remaining > 0) {
      ScanRequest.Builder scan = ScanRequest.builder()
          .tableName(tableName)
          .exclusiveStartKey(lastKey)
          .limit(remaining)
          .consistentRead(consistentReads);
      if (projection != null) {
        scan.projectionExpression(projection).expressionAttributeNames(names);
      }
      ScanResponse response = dynamoDb.scan(scan.build());
      for (Map<String, AttributeValue> item : response.items()) {
        result.add(extractResult(item));
        remaining--;
      }
      if (!response.hasLastEvaluatedKey() || response.lastEvaluatedKey().isEmpty()) {
        break;
      }
      lastKey = response.lastEvaluatedKey();
    }
  }

  /**
   * HASH_AND_RANGE tables hold every record under one hash key value, so a scan is an ordered
   * range query starting at {@code startkey}.
   */
  private void queryRange(String startkey, int recordcount, Set<String> fields,
                          Vector<HashMap<String, ByteIterator>> result) {
    Map<String, String> names = new HashMap<>();
    String projection = buildProjection(fields, names);
    names.put("#h", config.getHashKeyName());
    names.put("#r", primaryKey);
    Map<String, AttributeValue> values = new HashMap<>();
    values.put(":h", AttributeValue.fromS(config.getHashKeyValue()));
    values.put(":s", AttributeValue.fromS(startkey));

    int remaining = recordcount;
    Map<String, AttributeValue> lastKey = null;
    while (remaining > 0) {
      QueryRequest.Builder query = QueryRequest.builder()
          .tableName(tableName)
          .keyConditionExpression("#h = :h AND #r >= :s")
          .expressionAttributeNames(names)
          .expressionAttributeValues(values)
          .limit(remaining)
          .consistentRead(consistentReads);
      if (projection != null) {
        query.projectionExpression(projection);
      }
      if (lastKey != null) {
        query.exclusiveStartKey(lastKey);
      }
      QueryResponse response = dynamoDb.query(query.build());
      for (Map<String, AttributeValue> item : response.items()) {
        result.add(extractResult(item));
        remaining--;
      }
      if (!response.hasLastEvaluatedKey() || response.lastEvaluatedKey().isEmpty()) {
        break;
      }
      lastKey = response.lastEvaluatedKey();
    }
  }

  private Status flushPendingInserts() {
    if (pendingInserts.isEmpty()) {
      return Status.OK;
    }

    List<Map<String, AttributeValue>> batch = new ArrayList<>(pendingInserts);
    pendingInserts.clear();

    List<WriteRequest> writes = new ArrayList<>(batch.size());
    for (Map<String, AttributeValue> item : batch) {
      writes.add(WriteRequest.builder()
          .putRequest(PutRequest.builder().item(item).build())
          .build());
    }

    try {
      Map<String, List<WriteRequest>> pending = Map.of(tableName, writes);
      long delay = BATCH_RETRY_BASE_MS;
      for (int attempt = 0; !pending.isEmpty(); attempt++) {
        if (attempt > MAX_BATCH_RETRIES) {
          logger.error("batched insert gave up with {} unprocessed items",
              pending.values().stream().mapToInt(List::size).sum());
          return Status.ERROR;
        }
        if (attempt > 0) {
          Thread.sleep(delay);
          delay = Math.min(delay * 2, BATCH_RETRY_MAX_MS);
        }
        BatchWriteItemResponse response = dynamoDb.batchWriteItem(
            BatchWriteItemRequest.builder().requestItems(pending).build());
        pending = response.hasUnprocessedItems() ? response.unprocessedItems() : Map.of();
      }
      return Status.OK;
    } catch (SdkException e) {
      return error("batched insert", String.valueOf(batch.size()), e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      logger.error("batched insert interrupted");
      return Status.ERROR;
    }
  }

  private Map<String, AttributeValue> createKey(String key) {
    Map<String, AttributeValue> keyMap = new HashMap<>(2);
    keyMap.put(primaryKey, AttributeValue.fromS(key));
    if (hashAndRange) {
      keyMap.put(config.getHashKeyName(), AttributeValue.fromS(config.getHashKeyValue()));
    }
    return keyMap;
  }

  private Map<String, AttributeValue> createItem(String key, Map<String, ByteIterator> values) {
    Map<String, AttributeValue> item = new HashMap<>(values.size() + 2);
    for (Map.Entry<String, ByteIterator> entry : values.entrySet()) {
      item.put(entry.getKey(), AttributeValue.fromS(entry.getValue().toString()));
    }
    item.putAll(createKey(key));
    return item;
  }

  private HashMap<String, ByteIterator> extractResult(Map<String, AttributeValue> item) {
    HashMap<String, ByteIterator> row = new HashMap<>(item.size());
    for (Map.Entry<String, AttributeValue> entry : item.entrySet()) {
      String name = entry.getKey();
      if (name.equals(primaryKey) || (hashAndRange && name.equals(config.getHashKeyName()))) {
        continue;
      }
      String value = entry.getValue().s();
      if (value != null) {
        row.put(name, new StringByteIterator(value));
      }
    }
    return row;
  }

  /**
   * Build a projection expression using placeholders so reserved words are safe.
   *
   * @return the expression, or null when all attributes are requested
   */
  private static String buildProjection(Set<String> fields, Map<String, String> names) {
    if (fields == null || fields.isEmpty()) {
      return null;
    }
    StringBuilder projection = new StringBuilder();
    int index = 0;
    for (String field : fields) {
      String ref = "#p" + index++;
      names.put(ref, field);
      if (projection.length() > 0) {
        projection.append(", ");
      }
      projection.append(ref);
    }
    return projection.toString();
  }

  private static Status error(String operation, String key, SdkException e) {
    if (logger.isDebugEnabled()) {
      logger.debug("{} failed for key {}", operation, key, e);
    } else {
      logger.error("{} failed for key {}: {}", operation, key, e.getMessage());
    }
    return Status.ERROR;
  }
}
