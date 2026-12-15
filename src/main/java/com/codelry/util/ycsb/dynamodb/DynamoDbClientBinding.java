package com.codelry.util.ycsb.dynamodb;

import com.codelry.util.ycsb.ByteIterator;
import com.codelry.util.ycsb.DB;
import com.codelry.util.ycsb.DBException;
import com.codelry.util.ycsb.Status;

import java.util.HashMap;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.Vector;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Amazon DynamoDB client for YCSB framework.
 *
 * <p>Each YCSB client thread gets its own binding instance; all instances share a single
 * {@code DynamoDbClient} (and HTTP connection pool) that is closed when the last instance
 * is cleaned up. Records are stored as string attributes keyed by {@code dynamodb.primaryKey}.
 * See {@link DynamoDbConfig} for the supported properties.
 */
public class DynamoDbClientBinding extends DB {

  private static final Logger LOGGER = LoggerFactory.getLogger(DynamoDbClientBinding.class);

  private RecordStore recordStore;

  @Override
  public void init() throws DBException {
    Properties props = new Properties();
    props.putAll(getProperties());

    try {
      DynamoDbConfig config = new DynamoDbConfig(props);
      recordStore = new DynamoDbRecordStore(config);
    } catch (Exception e) {
      LOGGER.error("Could not initialize DynamoDB client", e);
      throw new DBException(e);
    }
  }

  @Override
  public void cleanup() {
    if (recordStore != null) {
      recordStore.disconnect();
    }
  }

  @Override
  public Status delete(String table, String key) {
    return recordStore.delete(table, key);
  }

  @Override
  public Status insert(String table, String key, Map<String, ByteIterator> values) {
    return recordStore.insert(table, key, values);
  }

  @Override
  public Status read(String table, String key, Set<String> fields,
                     Map<String, ByteIterator> result) {
    return recordStore.read(table, key, fields, result);
  }

  @Override
  public Status update(String table, String key, Map<String, ByteIterator> values) {
    return recordStore.update(table, key, values);
  }

  @Override
  public Status scan(String table, String startkey, int recordcount,
                     Set<String> fields, Vector<HashMap<String, ByteIterator>> result) {
    return recordStore.scan(table, startkey, recordcount, fields, result);
  }
}
