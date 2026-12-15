package com.codelry.util.ycsb.dynamodb;

import com.codelry.util.ycsb.ByteIterator;
import com.codelry.util.ycsb.Status;
import com.codelry.util.ycsb.StringByteIterator;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.Vector;

import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.ScanRequest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TestRecordStore extends DynamoDbTest {

  private static final String TABLE = "usertable";

  private RecordStore store;

  @AfterEach
  void disconnect() {
    if (store != null) {
      store.disconnect();
      store = null;
    }
  }

  private RecordStore open(Properties properties) {
    new RunPrep().testSetup(properties);
    store = new DynamoDbRecordStore(new DynamoDbConfig(properties));
    return store;
  }

  private static Map<String, ByteIterator> values(String... pairs) {
    Map<String, ByteIterator> map = new HashMap<>();
    for (int i = 0; i < pairs.length; i += 2) {
      map.put(pairs[i], new StringByteIterator(pairs[i + 1]));
    }
    return map;
  }

  private static Properties hashAndRange() {
    Properties properties = new Properties();
    properties.setProperty(DynamoDbConfig.DYNAMODB_PRIMARY_KEY_TYPE, "HASH_AND_RANGE");
    return properties;
  }

  @Test
  void crudRoundTrip() {
    RecordStore db = open(new Properties());

    assertEquals(Status.OK, db.insert(TABLE, "user1", values("field0", "a", "field1", "b")));

    Map<String, ByteIterator> result = new HashMap<>();
    assertEquals(Status.OK, db.read(TABLE, "user1", null, result));
    assertEquals(Set.of("field0", "field1"), result.keySet());
    assertEquals("a", result.get("field0").toString());

    assertEquals(Status.OK, db.update(TABLE, "user1", values("field1", "c", "field2", "d")));
    result.clear();
    assertEquals(Status.OK, db.read(TABLE, "user1", null, result));
    assertEquals("a", result.get("field0").toString());
    assertEquals("c", result.get("field1").toString());
    assertEquals("d", result.get("field2").toString());

    assertEquals(Status.OK, db.delete(TABLE, "user1"));
    assertEquals(Status.NOT_FOUND, db.read(TABLE, "user1", null, new HashMap<>()));
  }

  @Test
  void readHonorsFieldProjection() {
    RecordStore db = open(new Properties());
    db.insert(TABLE, "user1", values("field0", "a", "field1", "b", "field2", "c"));

    Map<String, ByteIterator> result = new HashMap<>();
    assertEquals(Status.OK, db.read(TABLE, "user1", Set.of("field1"), result));
    assertEquals(Set.of("field1"), result.keySet());
  }

  @Test
  void missingKeyBehavior() {
    RecordStore db = open(new Properties());

    assertEquals(Status.NOT_FOUND, db.read(TABLE, "nope", null, new HashMap<>()));
    assertEquals(Status.NOT_FOUND, db.update(TABLE, "nope", values("field0", "x")));
    assertEquals(Status.BAD_REQUEST, db.update(TABLE, "nope", new HashMap<>()));
    assertFalse(db.read(TABLE, "nope", null, new HashMap<>()).isOk());
  }

  @Test
  void hashScanStartsAtKeyAndNeverExceedsCount() {
    RecordStore db = open(new Properties());
    for (int i = 0; i < 20; i++) {
      db.insert(TABLE, String.format("user%02d", i), values("field0", "v" + i));
    }

    // HASH tables are unordered: the scan returns the start item, then whatever follows it.
    Vector<HashMap<String, ByteIterator>> result = new Vector<>();
    assertEquals(Status.OK, db.scan(TABLE, "user05", 7, null, result));
    assertTrue(result.size() >= 1 && result.size() <= 7);
    assertEquals("v5", result.get(0).get("field0").toString());
    assertTrue(result.stream().allMatch(row -> row.containsKey("field0") && row.size() == 1));

    Vector<HashMap<String, ByteIterator>> single = new Vector<>();
    assertEquals(Status.OK, db.scan(TABLE, "user05", 1, Set.of("field0"), single));
    assertEquals(1, single.size());

    // Scanning from the first item in table order walks the whole table.
    Vector<HashMap<String, ByteIterator>> everything = new Vector<>();
    Map<String, AttributeValue> first = firstItemKey();
    assertEquals(Status.OK, db.scan(TABLE, first.get("userid").s(), 100, null, everything));
    assertEquals(20, everything.size());
  }

  private Map<String, AttributeValue> firstItemKey() {
    try (DynamoDbClient client = adminClient()) {
      return client.scan(ScanRequest.builder().tableName(TABLE).limit(1).build())
          .items().get(0);
    }
  }

  @Test
  void hashAndRangeCrudAndOrderedScan() {
    RecordStore db = open(hashAndRange());
    for (int i = 0; i < 10; i++) {
      assertEquals(Status.OK, db.insert(TABLE, "user" + i, values("field0", "v" + i)));
    }

    Map<String, ByteIterator> result = new HashMap<>();
    assertEquals(Status.OK, db.read(TABLE, "user3", null, result));
    assertEquals(Set.of("field0"), result.keySet());
    assertEquals("v3", result.get("field0").toString());

    assertEquals(Status.OK, db.update(TABLE, "user3", values("field0", "updated")));
    result.clear();
    db.read(TABLE, "user3", null, result);
    assertEquals("updated", result.get("field0").toString());

    Vector<HashMap<String, ByteIterator>> scan = new Vector<>();
    assertEquals(Status.OK, db.scan(TABLE, "user6", 3, null, scan));
    assertEquals(3, scan.size());
    assertEquals("v6", scan.get(0).get("field0").toString());
    assertEquals("v7", scan.get(1).get("field0").toString());
    assertEquals("v8", scan.get(2).get("field0").toString());

    assertEquals(Status.OK, db.delete(TABLE, "user3"));
    assertEquals(Status.NOT_FOUND, db.read(TABLE, "user3", null, new HashMap<>()));
  }

  @Test
  void batchedInsertsAreFlushedOnReadAndDisconnect() {
    Properties properties = new Properties();
    properties.setProperty(DynamoDbConfig.BATCH_SIZE, "5");
    RecordStore db = open(properties);

    for (int i = 0; i < 4; i++) {
      assertEquals(Status.BATCHED_OK, db.insert(TABLE, "user" + i, values("field0", "v" + i)));
    }
    assertEquals(Status.OK, db.insert(TABLE, "user4", values("field0", "v4")));

    // A partial batch is flushed before the next read observes it.
    assertEquals(Status.BATCHED_OK, db.insert(TABLE, "user5", values("field0", "v5")));
    Map<String, ByteIterator> result = new HashMap<>();
    assertEquals(Status.OK, db.read(TABLE, "user5", null, result));
    assertEquals("v5", result.get("field0").toString());

    for (int i = 0; i < 5; i++) {
      assertEquals(Status.OK, db.read(TABLE, "user" + i, null, new HashMap<>()));
    }

    // A partial batch is flushed on disconnect.
    assertEquals(Status.BATCHED_OK, db.insert(TABLE, "user6", values("field0", "v6")));
    DynamoDbRecordStore verifier = new DynamoDbRecordStore(new DynamoDbConfig(properties));
    db.disconnect();
    store = verifier;
    assertEquals(Status.OK, verifier.read(TABLE, "user6", null, new HashMap<>()));
  }
}
