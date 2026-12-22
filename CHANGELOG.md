# Changelog

All notable changes to this project will be documented in this file.

## [1.0.1]

### Changed

- Updated `ycsb-core` to 0.18.9. The launcher accepts `-m` / `--min` to run workloads A-D only.


## [1.0.0]

### Added

- Initial release of the DynamoDB YCSB client binding as a standalone project, ported from the `dynamodb` binding in https://github.com/mminichino/YCSB
- Built on `ycsb-core` 0.18.8 and the AWS SDK for Java v2
- `RunPrep` / `RunClean` table lifecycle integrated with the YCSB load and run phases (replaces the `CreateTable` / `DropTable` command line tools)
- On-demand (default) or provisioned table billing
- `BatchWriteItem` insert batching via `batchsize`
- AWS default credential chain, named profiles (including IAM Identity Center), and static credentials
- Testcontainers integration tests against DynamoDB Local

### Changed

- Reads return the string attribute values rather than the SDK `AttributeValue#toString()` representation, and honor the requested field set
- Missing items now return `NOT_FOUND` for reads and updates instead of reporting success
- Updates use update expressions and no longer create the item when it does not exist
- `HASH_AND_RANGE` mode now uses `dynamodb.hashKeyName` as the table hash key and `dynamodb.primaryKey` as the range key, and scans use an ordered `Query`
- Default `dynamodb.hashKeyName` is `hashid` so it can no longer collide with the `field0` YCSB field
- The HTTP connection pool follows `threadcount` by default

### Fixed

- Table creation in `HASH_AND_RANGE` mode swapped the hash and range key attributes and omitted the hash key attribute definition

### Removed

- The `dynamodb.RCU` / `dynamodb.WCU` default of 10000 each; tables are on-demand unless capacity is set
- The unused `AWSCredentials.properties` file and `dynamodb.awsCredentialsFile` option
