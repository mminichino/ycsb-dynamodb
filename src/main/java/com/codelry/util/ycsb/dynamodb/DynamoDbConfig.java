package com.codelry.util.ycsb.dynamodb;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.util.Locale;
import java.util.Properties;

import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.core.config.Configurator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * DynamoDB connection and test configuration.
 *
 * <p>Resolution order (highest wins): JVM system property, constructor overrides (the YCSB
 * properties), environment variables (the property name upper-cased with {@code .} replaced by
 * {@code _}, for example {@code DYNAMODB_ENDPOINT}), {@code db.properties}.
 */
public class DynamoDbConfig {

  private static final Logger logger = LoggerFactory.getLogger(DynamoDbConfig.class);

  public static final String PROPERTY_FILE = "db.properties";

  public static final String DYNAMODB_ENDPOINT = "dynamodb.endpoint";
  public static final String DYNAMODB_REGION = "dynamodb.region";
  public static final String DYNAMODB_TABLE_NAME = "dynamodb.tableName";
  public static final String DYNAMODB_PRIMARY_KEY = "dynamodb.primaryKey";
  public static final String DYNAMODB_PRIMARY_KEY_TYPE = "dynamodb.primaryKeyType";
  public static final String DYNAMODB_HASH_KEY_NAME = "dynamodb.hashKeyName";
  public static final String DYNAMODB_HASH_KEY_VALUE = "dynamodb.hashKeyValue";
  public static final String DYNAMODB_CONSISTENT_READS = "dynamodb.consistentReads";
  public static final String DYNAMODB_RCU = "dynamodb.RCU";
  public static final String DYNAMODB_WCU = "dynamodb.WCU";
  public static final String DYNAMODB_DEBUG = "dynamodb.debug";
  public static final String DYNAMODB_CONNECT_MAX = "dynamodb.connectMax";
  public static final String DYNAMODB_PROFILE = "dynamodb.profile";
  public static final String DYNAMODB_ACCESS_KEY_ID = "dynamodb.accessKeyID";
  public static final String DYNAMODB_SECRET_ACCESS_KEY = "dynamodb.secretAccessKey";
  public static final String DYNAMODB_SESSION_TOKEN = "dynamodb.sessionToken";
  public static final String BATCH_SIZE = "batchsize";
  public static final String TEST_CONFIRMATION_RESPONSE = "test.confirmation.response";

  /** Standard YCSB properties consulted as fallbacks. */
  public static final String TABLE_PROPERTY = "table";
  public static final String TABLE_PROPERTY_DEFAULT = "usertable";
  public static final String THREAD_COUNT_PROPERTY = "threadcount";

  public static final String DEFAULT_PRIMARY_KEY = "userid";
  public static final String DEFAULT_HASH_KEY_NAME = "hashid";
  public static final String DEFAULT_HASH_KEY_VALUE = "YCSB_0";
  public static final int DEFAULT_CONNECT_MAX = 50;

  /** DynamoDB hard limit for items in a single {@code BatchWriteItem} request. */
  public static final int MAX_BATCH_SIZE = 25;

  private static final String[] ENV_KEYS = {
      DYNAMODB_ENDPOINT, DYNAMODB_REGION, DYNAMODB_TABLE_NAME, DYNAMODB_PRIMARY_KEY,
      DYNAMODB_PRIMARY_KEY_TYPE, DYNAMODB_HASH_KEY_NAME, DYNAMODB_HASH_KEY_VALUE,
      DYNAMODB_CONSISTENT_READS, DYNAMODB_RCU, DYNAMODB_WCU, DYNAMODB_DEBUG,
      DYNAMODB_CONNECT_MAX, DYNAMODB_PROFILE, DYNAMODB_ACCESS_KEY_ID,
      DYNAMODB_SECRET_ACCESS_KEY, DYNAMODB_SESSION_TOKEN
  };

  /** Primary key layout of the table. */
  public enum PrimaryKeyType {
    /** Single hash key; the YCSB key is the hash key. */
    HASH,
    /** Fixed hash key value with the YCSB key as the range key. */
    HASH_AND_RANGE
  }

  private final String endpoint;
  private final String region;
  private final String tableName;
  private final String primaryKey;
  private final PrimaryKeyType primaryKeyType;
  private final String hashKeyName;
  private final String hashKeyValue;
  private final boolean consistentReads;
  private final long rcu;
  private final long wcu;
  private final boolean debug;
  private final int connectMax;
  private final String profile;
  private final String accessKeyId;
  private final String secretAccessKey;
  private final String sessionToken;
  private final int batchSize;
  private final String confirmationResponse;

  public DynamoDbConfig() {
    this(new Properties());
  }

  public DynamoDbConfig(Properties overrides) {
    Properties loaded = loadPropertyFile();
    for (String key : ENV_KEYS) {
      String value = System.getenv(key.toUpperCase(Locale.ROOT).replace('.', '_'));
      if (!isBlank(value)) {
        loaded.setProperty(key, value);
      }
    }
    if (overrides != null) {
      for (String name : overrides.stringPropertyNames()) {
        loaded.setProperty(name, overrides.getProperty(name));
      }
    }

    this.endpoint = resolve(loaded, DYNAMODB_ENDPOINT, "");
    this.region = resolve(loaded, DYNAMODB_REGION, "");
    this.tableName = firstNonEmpty(
        System.getProperty(DYNAMODB_TABLE_NAME),
        loaded.getProperty(DYNAMODB_TABLE_NAME, ""),
        loaded.getProperty(TABLE_PROPERTY, ""),
        TABLE_PROPERTY_DEFAULT);
    this.primaryKey = resolve(loaded, DYNAMODB_PRIMARY_KEY, DEFAULT_PRIMARY_KEY);
    String keyType = resolve(loaded, DYNAMODB_PRIMARY_KEY_TYPE, PrimaryKeyType.HASH.name());
    try {
      this.primaryKeyType = PrimaryKeyType.valueOf(keyType.toUpperCase(Locale.ROOT));
    } catch (IllegalArgumentException e) {
      throw new IllegalArgumentException("Invalid " + DYNAMODB_PRIMARY_KEY_TYPE + " '" + keyType
          + "'. Expecting HASH or HASH_AND_RANGE.", e);
    }
    this.hashKeyName = resolve(loaded, DYNAMODB_HASH_KEY_NAME, DEFAULT_HASH_KEY_NAME);
    this.hashKeyValue = resolve(loaded, DYNAMODB_HASH_KEY_VALUE, DEFAULT_HASH_KEY_VALUE);
    if (primaryKeyType == PrimaryKeyType.HASH_AND_RANGE && hashKeyName.equals(primaryKey)) {
      throw new IllegalArgumentException(DYNAMODB_HASH_KEY_NAME + " must differ from "
          + DYNAMODB_PRIMARY_KEY + " when " + DYNAMODB_PRIMARY_KEY_TYPE + " is HASH_AND_RANGE");
    }
    this.consistentReads = Boolean.parseBoolean(resolve(loaded, DYNAMODB_CONSISTENT_READS, "false"));
    this.rcu = Long.parseLong(resolve(loaded, DYNAMODB_RCU, "0"));
    this.wcu = Long.parseLong(resolve(loaded, DYNAMODB_WCU, "0"));
    if ((rcu > 0) != (wcu > 0)) {
      throw new IllegalArgumentException("Provisioned billing requires both " + DYNAMODB_RCU
          + " and " + DYNAMODB_WCU + " to be set");
    }
    this.debug = Boolean.parseBoolean(resolve(loaded, DYNAMODB_DEBUG, "false"));
    int threads = Integer.parseInt(resolve(loaded, THREAD_COUNT_PROPERTY, "0"));
    this.connectMax = Integer.parseInt(resolve(loaded, DYNAMODB_CONNECT_MAX,
        Integer.toString(Math.max(DEFAULT_CONNECT_MAX, threads))));
    this.profile = resolve(loaded, DYNAMODB_PROFILE, "");
    this.accessKeyId = resolve(loaded, DYNAMODB_ACCESS_KEY_ID, "");
    this.secretAccessKey = resolve(loaded, DYNAMODB_SECRET_ACCESS_KEY, "");
    this.sessionToken = resolve(loaded, DYNAMODB_SESSION_TOKEN, "");
    if (isBlank(accessKeyId) != isBlank(secretAccessKey)) {
      throw new IllegalArgumentException(DYNAMODB_ACCESS_KEY_ID + " and "
          + DYNAMODB_SECRET_ACCESS_KEY + " must be set together");
    }
    int requestedBatch = Integer.parseInt(resolve(loaded, BATCH_SIZE, "1"));
    if (requestedBatch < 1) {
      throw new IllegalArgumentException(BATCH_SIZE + " must be at least 1");
    }
    if (requestedBatch > MAX_BATCH_SIZE) {
      logger.warn("{}={} exceeds the DynamoDB BatchWriteItem limit; using {}",
          BATCH_SIZE, requestedBatch, MAX_BATCH_SIZE);
    }
    this.batchSize = Math.min(requestedBatch, MAX_BATCH_SIZE);
    this.confirmationResponse = resolve(loaded, TEST_CONFIRMATION_RESPONSE, "")
        .toLowerCase(Locale.ROOT);

    if (debug) {
      Configurator.setRootLevel(Level.DEBUG);
      Configurator.setLevel("com.codelry.util.ycsb.dynamodb", Level.DEBUG);
      logger.debug("DynamoDB debug logging enabled");
    }
  }

  private static String resolve(Properties loaded, String key, String defaultValue) {
    return firstNonEmpty(System.getProperty(key), loaded.getProperty(key, ""), defaultValue);
  }

  public String getEndpoint() {
    return endpoint;
  }

  public URI getEndpointUri() {
    return isBlank(endpoint) ? null : URI.create(endpoint);
  }

  /** Configured region, or an empty string to defer to the AWS SDK region provider chain. */
  public String getRegion() {
    return region;
  }

  public String getTableName() {
    return tableName;
  }

  public String getPrimaryKey() {
    return primaryKey;
  }

  public PrimaryKeyType getPrimaryKeyType() {
    return primaryKeyType;
  }

  public String getHashKeyName() {
    return hashKeyName;
  }

  public String getHashKeyValue() {
    return hashKeyValue;
  }

  public boolean isConsistentReads() {
    return consistentReads;
  }

  public long getRcu() {
    return rcu;
  }

  public long getWcu() {
    return wcu;
  }

  /** True when both RCU and WCU are set; otherwise the table is created on-demand. */
  public boolean isProvisioned() {
    return rcu > 0 && wcu > 0;
  }

  public boolean isDebug() {
    return debug;
  }

  public int getConnectMax() {
    return connectMax;
  }

  public String getProfile() {
    return profile;
  }

  public String getAccessKeyId() {
    return accessKeyId;
  }

  public String getSecretAccessKey() {
    return secretAccessKey;
  }

  public String getSessionToken() {
    return sessionToken;
  }

  public int getBatchSize() {
    return batchSize;
  }

  public String getConfirmationResponse() {
    return confirmationResponse;
  }

  private static Properties loadPropertyFile() {
    Properties properties = new Properties();
    ClassLoader classLoader = Thread.currentThread().getContextClassLoader();
    if (classLoader == null) {
      classLoader = DynamoDbConfig.class.getClassLoader();
    }
    try (InputStream in = classLoader.getResourceAsStream(PROPERTY_FILE)) {
      if (in != null) {
        properties.load(in);
      }
    } catch (IOException e) {
      logger.warn("Unable to load {}", PROPERTY_FILE, e);
    }
    return properties;
  }

  private static boolean isBlank(String value) {
    return value == null || value.isBlank();
  }

  private static String firstNonEmpty(String... values) {
    for (String value : values) {
      if (value != null && !value.isBlank()) {
        return value.trim();
      }
    }
    return "";
  }
}
