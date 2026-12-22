# DynamoDB YCSB 1.0.1
This package is a YCSB implementation to test Amazon DynamoDB (and DynamoDB-compatible endpoints such as DynamoDB Local). It is based on YCSB core 0.18.9 and the AWS SDK for Java v2.

## Requirements
- Java 17 JRE or JDK
- Linux, macOS, or Windows load generator system (8 cores / 32GB RAM minimum recommended)
- An AWS account and credentials with permission to create, delete, and use DynamoDB tables

## Quickstart

### 1. Set up YCSB
Download the distribution to begin testing.
```
curl -OLs https://github.com/mminichino/ycsb-dynamodb/releases/download/v1.0.1/ycsb-dynamodb-1.0.1.zip
```
```
unzip ycsb-dynamodb-1.0.0.zip
```
```
cd ycsb-dynamodb-1.0.0
```
Edit the `conf/db.properties` properties file to configure database settings.<br>
On Linux/macOS:
```
vi conf/db.properties
```
On Windows:
```
notepad conf\db.properties
```
To run all test scenarios:<br>
On Linux/macOS:
```
bin/ycsb-dynamodb
```
On Windows:
```
bin\ycsb-dynamodb.bat
```

To run a single scenario, pass its letter: `bin/ycsb-dynamodb -w a`.

## Authentication
When no static credentials are configured the AWS default credential provider chain is used, so any of the following work without further configuration:

- Environment variables (`AWS_ACCESS_KEY_ID`, `AWS_SECRET_ACCESS_KEY`, `AWS_SESSION_TOKEN`)
- A named profile (`AWS_PROFILE` or `dynamodb.profile`), including AWS IAM Identity Center (SSO) profiles after `aws sso login`
- Container or EC2 instance roles

## Data model
- The YCSB key is stored as a string attribute named by `dynamodb.primaryKey` (default `userid`).
- Each YCSB field (`field0` … `field{N-1}`) is stored as a string attribute.
- Reads honor the requested field set via a projection expression.
- Updates set only the fields present in the write, and return `NOT_FOUND` rather than creating the item when the key does not exist.
- `dynamodb.primaryKeyType`:
  - `HASH` (default) — the YCSB key is the table hash key. DynamoDB does not order hash keys, so a scan returns the item at the start key followed by the items after it in DynamoDB's internal order.
  - `HASH_AND_RANGE` — every record shares one hash key value (`dynamodb.hashKeyName` / `dynamodb.hashKeyValue`) and the YCSB key is the range key. This benchmarks a single logical partition and gives ordered scans via `Query`.

`RunPrep` drops and recreates the table before each load. The table is created on-demand (`PAY_PER_REQUEST`) unless both `dynamodb.RCU` and `dynamodb.WCU` are set, in which case it is created with provisioned capacity. `RunClean` drops the table after the run phase.

## DynamoDB Configuration Parameters
Every property may also be supplied as a JVM system property or an environment variable (the property name upper-cased with `.` replaced by `_`, for example `DYNAMODB_ENDPOINT`).

- `dynamodb.region` — AWS region. When unset the AWS SDK region chain is used (`AWS_REGION`, then the selected profile), falling back to `us-east-1`
- `dynamodb.endpoint` — Optional endpoint override (DynamoDB Local, VPC endpoint, proxy)
- `dynamodb.tableName` — Table name. Falls back to the YCSB `table` property, then `usertable`
- `dynamodb.primaryKey` — Key attribute name (default: `userid`). The range key attribute in `HASH_AND_RANGE` mode
- `dynamodb.primaryKeyType` — `HASH` (default) or `HASH_AND_RANGE`
- `dynamodb.hashKeyName` — Hash key attribute name in `HASH_AND_RANGE` mode (default: `hashid`)
- `dynamodb.hashKeyValue` — Fixed hash key value in `HASH_AND_RANGE` mode (default: `YCSB_0`)
- `dynamodb.consistentReads` — Use strongly consistent reads and scans; these cost twice the read capacity (default: `false`)
- `dynamodb.RCU` / `dynamodb.WCU` — Provisioned capacity for the table created by `RunPrep`. Both must be set together; when unset the table is on-demand
- `dynamodb.connectMax` — Maximum HTTP connections (default: the larger of `50` and `threadcount`)
- `dynamodb.profile` — Named AWS profile for credentials and region
- `dynamodb.accessKeyID` / `dynamodb.secretAccessKey` / `dynamodb.sessionToken` — Static credentials (the key ID and secret must be set together)
- `dynamodb.debug` — Override logging to DEBUG level (`true` / `false`, default: `false`)
- `batchsize` — Insert batch size using `BatchWriteItem` (default: `1`, maximum `25`)
- `test.confirmation.response` — Set to `yes` to skip the interactive confirmation before the table is dropped and recreated

## Notes on DynamoDB benchmarking
- Use a uniform request distribution (`requestdistribution=uniform`) for predictable performance. A skewed distribution concentrates traffic on a few partitions and can cause throttling.
- Item size affects cost. DynamoDB meters writes per 1 KB and reads per 4 KB, so the default 10 fields × 100 bytes (about 1 KB plus the key) costs 2 write units per insert. Setting `fieldlength=90` keeps an item within 1 KB.
- Watch `ThrottledRequests` in CloudWatch. When requests are throttled, reduce `threadcount`/`target` or raise the table capacity, since throttling inflates measured latency.
- On-demand tables scale up gradually; a freshly created table may throttle a very high initial load.
- `RunPrep` and `RunClean` delete the configured table. Do not point them at a table you want to keep.

## Development
Tests run against DynamoDB Local in a Docker container using Testcontainers, so Docker must be running:
```
./gradlew test
```
