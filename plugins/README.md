# Toolkit Manual

This package contains a set of tools for TRON, the followings are the documentation for each tool.

NOTE: All `db` tools operate directly on the database files. Before performing a database
operation (archive, convert, copy, lite, mv, root), you must stop the currently running
FullNode service.

## DB Archive(Requires x86 + LevelDB)

DB archive provides the ability to reformat the manifest according to the current `database`, parameters are compatible with the previous `ArchiveManifest`.

### Available parameters:

- `-b | --batch-size`: Specify the batch manifest size, default: 80000.
- `-d | --database-directory`: Specify the database directory to be processed, default: output-directory/database.
- `-m | --manifest-size`: Specify the minimum required manifest file size, unit: M, default: 0.
- `-h | --help`: Provide the help info.

### Examples:

```shell script
# full command
  java -jar Toolkit.jar db archive [-h] [-b=<maxBatchSize>] [-d=<databaseDirectory>] [-m=<maxManifestSize>]
# examples
   java -jar Toolkit.jar db archive #1. use default settings
   java -jar Toolkit.jar db archive -d /tmp/db/database #2. specify the database directory as /tmp/db/database
   java -jar Toolkit.jar db archive -b 64000 #3. specify the batch size to 64000 when optimizing manifest
   java -jar Toolkit.jar db archive -m 128 #4. specify optimization only when Manifest exceeds 128M
```


## DB Convert(Requires x86 + LevelDB)

DB convert provides a helper which can convert LevelDB data to RocksDB data, parameters are compatible with previous `DBConvert`.

### Available parameters:

- `<src>`: Input path for leveldb, default: output-directory/database.
- `<dest>`: Output path for rocksdb, default: output-directory-dst/database.
- `-h | --help`: Provide the help info.

### Examples:

```shell script
# full command
  java -jar Toolkit.jar db convert [-h] <src> <dest>
# examples
  java -jar Toolkit.jar db convert  output-directory/database /tmp/database
```

## DB Copy

DB copy provides a helper which can copy LevelDB or RocksDB data quickly on the same file systems by creating hard links.

### Available parameters:

- `<src>`: Source path for database. Default: output-directory/database
- `<dest>`: Output path for database. Default: output-directory-cp/database
- `-h | --help`: provide the help info

### Examples:

```shell script
# full command
  java -jar Toolkit.jar db cp [-h] <src> <dest>
# examples
  java -jar Toolkit.jar db cp  output-directory/database /tmp/databse
```

## DB Lite(LevelDB unavailable on ARM)

DB lite provides lite database, parameters are compatible with previous `LiteFullNodeTool`.

### Available parameters:

- `-o | --operate`: [split,merge], default: split.
- `-t | --type`: Only used with operate=split: [snapshot,history], default: snapshot.
- `-fn | --fn-data-path`: The database path to be split or merged.
- `-ds | --dataset-path`: When operation is `split`,`dataset-path` is the path that store the `snapshot` or `history`, when
  operation is `split`, `dataset-path` is the `history` data path.
- `--exclude-historical-balance`: Only used with `operate=split -t snapshot`, default: false. When set to true, `balance-trace` and `account-trace` are excluded from the lite snapshot. The flag has functional impact only when the source full node ran with `historyBalanceLookup=true` (off by default; most operators are unaffected). **WARNING:** for nodes that had `historyBalanceLookup=true`, this loss is permanent — a lite node booted from such a snapshot cannot safely serve historical balance lookups (`getBlockBalance` may fail, and `getAccountBalance` may return `balance=0` when `account-trace` data is missing), and running `merge` afterwards will NOT restore the feature. If you need historical balance lookup on the resulting lite node, do **not** enable this flag. `split -t history` and `merge` ignore this flag.
- `-h | --help`: Provide the help info.

### Examples:

```shell script
# full command
  java -jar Toolkit.jar db lite [-h] -ds=<datasetPath> -fn=<fnDataPath> [-o=<operate>] [-t=<type>] [--exclude-historical-balance]
# examples
  #split and get a snapshot dataset
  java -jar Toolkit.jar db lite -o split -t snapshot --fn-data-path output-directory/database --dataset-path /tmp
  #split and get a snapshot dataset without balance-trace / account-trace (smaller snapshot;
  #historical balance lookup cannot be safely served on the resulting lite node)
  java -jar Toolkit.jar db lite -o split -t snapshot --fn-data-path output-directory/database --dataset-path /tmp --exclude-historical-balance
  #split and get a history dataset
  java -jar Toolkit.jar db lite -o split -t history --fn-data-path output-directory/database --dataset-path /tmp
  #merge history dataset and snapshot dataset
  java -jar Toolkit.jar db lite -o merge --fn-data-path /tmp/snapshot --dataset-path /tmp/history
```

## DB Move

DB move provides a helper to move some dbs to a pre-set new path. For example move `block`, `transactionRetStore` or `transactionHistoryStore` to HDD for reducing storage expenses.

### Available parameters:

- `-c | --config`: config file. Default: config.conf.
- `-d | --database-directory`: database directory path. Default: output-directory.
- `-h | --help`: provide the help info

### Examples:

Take the example of moving `block` and `trans`.


Set path for `block` and `trans`.

```conf
storage {
 ......
  properties = [
    {
     name = "block",
     path = "/data1/tron",
    },
    {
     name = "trans",
     path = "/data1/tron",
   }
  ]
 ......
}
```
Execute move command.
```shell script
# full command
  java -jar Toolkit.jar db mv [-h] [-c=<config>] [-d=<database>]
# examples
  java -jar Toolkit.jar db mv -c main_net_config.conf -d /data/tron/output-directory
```

## DB Root(LevelDB unavailable on ARM)

DB root provides a helper which can compute merkle root for tiny db.

NOTE: large db may GC overhead limit exceeded.

### Available parameters:

- `<src>`: Source path for database. Default: output-directory/database
- `--db`: db name.
- `-h | --help`: provide the help info

## DB Backfill-Bloom

DB backfill bloom rebuilds missing historical SectionBloom indexes from transaction results stored in `transactionRetStore`, enabling `eth_getLogs` to filter by address and topics. This is useful for historical blocks processed by versions before v4.8.1 while JSON-RPC filtering (`isJsonRpcFilterEnabled`) was disabled. Since v4.8.1, SectionBloom indexes are generated independently of this setting.

### Prerequisites and behavior

- Use a database from a fully synchronized node that has been running v4.8.1 or later with unconditional SectionBloom generation for a sustained period, or a recent database snapshot produced by such a node. Sections containing pre-upgrade indexing gaps must already be outside the checkpoint replay range.
- An old database immediately after upgrade, while affected sections remain in the checkpoint replay range, is outside the supported scope. The command does not inspect or update checkpoints; replay on the next node start can overwrite backfilled bits in overlapping records. Waiting with the node stopped does not advance checkpoints.
- Stop the node and any other process using the database before running the command.
- The database directory must contain the `properties` and `transactionRetStore` databases. `transactionRetStore` must contain at least one non-zero block.
- Ensure `storage.transHistory.switch` was enabled while the historical blocks were processed. Only blocks whose transaction results are still present in `transactionRetStore` can be backfilled; this tool cannot recover missing transaction results.
- Blocks without a `transactionRetStore` entry are skipped and reported as `Blocks without transactionRet`, separately from successfully processed blocks. Empty blocks normally have no entry. Skipping does not cause a nonzero exit status; the tool processes retained transaction results without checking the block database for historical completeness.
- The start and end block numbers are inclusive.
- The command creates or updates the `section-bloom` database in the specified database directory.
- A non-empty `section-bloom` directory uses its own engine. A missing or empty target directory inherits the engine of `transactionRetStore`. The source databases and any non-empty target must use the same engine; a mismatch is rejected before opening any database. Missing `engine.properties` is treated as LevelDB for compatibility with older databases.
- An existing `engine.properties` must contain a readable `ENGINE=LEVELDB` or `ENGINE=ROCKSDB` value (case-insensitive). Empty files, missing keys, and unrecognized values are rejected before opening any database.
- On ARM64, only RocksDB is supported. LevelDB is rejected before any database is opened or created.
- Under these prerequisites, the operation is idempotent. If it is interrupted, safely rerun the same block range. Existing SectionBloom bits are preserved, and unchanged index records are not rewritten. Do not run multiple backfill processes concurrently.

### Available parameters

- `-d | --database-directory`: Parent directory containing the source databases and the destination `section-bloom` database. Default: `output-directory/database`.
- `-s | --start-block`: Inclusive start block. Omitted or `0` selects the earliest non-zero block in `transactionRetStore`. A lower value is automatically raised to the earliest available block. Negative values are rejected.
- `-e | --end-block`: Inclusive end block. Omitted or `0` selects the latest persisted block header number (`latest_block_header_number`) in `properties`. A higher value is automatically reduced to this height. Negative values are rejected.
- `-c | --max-concurrency`: Maximum number of processing threads, from 1 to 128. Default: 8. Use 4–8 for SATA SSD, 8–16 for NVMe SSD, or 1–2 for HDD. The actual concurrency does not exceed the number of sections being processed.
- `-h | --help`: Display the help message.

### Examples

```shell script
# Full command
java -jar Toolkit.jar db backfill-bloom [-d <databaseDirectory>] [-s <startBlock>] [-e <endBlock>] [-c <maxConcurrency>] [-h]

# Backfill the complete available range in the default database directory
java -jar Toolkit.jar db backfill-bloom

# Backfill blocks 1,000,000 through 2,000,000, inclusive
java -jar Toolkit.jar db backfill-bloom -s 1000000 -e 2000000

# Use a custom database directory and eight processing threads
java -jar Toolkit.jar db backfill-bloom -d /path/to/database -c 8
```

### Progress and performance

Each worker accumulates index bits for one section of up to 2,048 blocks. At the end of the section, each touched index record is read once, merged with existing bits, and written only if it changes. The Bloom write count reports actual index-record writes.

The terminal progress bar displays scanned blocks, elapsed time, and estimated remaining time. `toolkit.log` records progress every 10,000 scanned blocks and includes the percentage, elapsed time, average rate, and estimated remaining time. A section's successful-block and log-block counts are added only after its required index writes finish. If a section write fails, none of its blocks are counted as successful; rerunning the same range completes any partially written section. The final summary reports scanned and successful blocks, blocks without transaction results, blocks containing logs, block/task errors, Bloom writes, duration, rates, and the concurrency used. The success rate excludes skipped blocks and is omitted when all scanned blocks are skipped. Blocks with transaction results but no logs still count as successfully processed.

Performance depends on the number of logs, storage engine, disk, CPU, and database compaction. Increase `--max-concurrency` gradually while monitoring disk latency and CPU usage.

## Keystore

Keystore provides commands for managing account keystore files (Web3 Secret Storage format).

> **Migrating from `--keystore-factory`**: The legacy `FullNode.jar --keystore-factory` interactive mode has been removed. Use the Toolkit keystore commands below instead. The mapping is:
> - `GenKeystore` → `keystore new`
> - `ImportPrivateKey` → `keystore import`
> - (new) `keystore list` — list all keystores in a directory
> - (new) `keystore update` — change the password of a keystore

### Subcommands

#### keystore new

Generate a new keystore file with a random keypair.

```shell script
# full command
  java -jar Toolkit.jar keystore new [-h] [--keystore-dir=<dir>] [--password-file=<file>] [--json]
# examples
  java -jar Toolkit.jar keystore new                                  # interactive prompt
  java -jar Toolkit.jar keystore new --keystore-dir /data/keystores   # custom directory
  java -jar Toolkit.jar keystore new --password-file pass.txt --json  # non-interactive with JSON output
```

#### keystore import

Import a private key into a new keystore file.

```shell script
# full command
  java -jar Toolkit.jar keystore import [-h] [--keystore-dir=<dir>] [--password-file=<file>] [--key-file=<file>] [--force] [--json]
# examples
  java -jar Toolkit.jar keystore import                                # interactive prompt
  java -jar Toolkit.jar keystore import --key-file key.txt --json      # from file with JSON output
```

#### keystore list

List all keystore files in a directory.

```shell script
# full command
  java -jar Toolkit.jar keystore list [-h] [--keystore-dir=<dir>] [--json]
# examples
  java -jar Toolkit.jar keystore list                                  # list default ./Wallet directory
  java -jar Toolkit.jar keystore list --keystore-dir /data/keystores   # custom directory
```

> **Note**: `list` displays the `address` field as declared in each keystore JSON without decrypting the file. A tampered keystore can claim an address that does not correspond to its encrypted private key. The address is only cryptographically verified at decryption time (e.g. by `update` or by tools that load the credentials). Only trust keystores from sources you control.

#### keystore update

Change the password of a keystore file.

```shell script
# full command
  java -jar Toolkit.jar keystore update [-h] <address> [--keystore-dir=<dir>] [--password-file=<file>] [--json]
# examples
  java -jar Toolkit.jar keystore update TXyz...abc                          # interactive prompt
  java -jar Toolkit.jar keystore update TXyz...abc --keystore-dir /data/ks  # custom directory
```

When using `--password-file` with `update`, the file must contain exactly two lines: the **current** password on the first line and the **new** password on the second line. Both leading/trailing whitespace within a line is preserved (passphrases with spaces are supported).

### Common Options

- `--keystore-dir`: Keystore directory, default: `./Wallet`.
- `--password-file`: Read password from a file instead of interactive prompt. For `keystore update`, the file must contain exactly two lines (current password, then new password).
- `--key-file`: Read the private key (hex, with or without `0x` prefix) from a file instead of the interactive prompt (`keystore import` only).
- `--force`: For `keystore import`, allow importing a private key whose address already has a keystore in the directory (creates an additional file).
- `--json`: Output in JSON format for scripting.
- `-h | --help`: Provide the help info.

## PQ Key (`pq-key`)

`pq-key` generates and manages post-quantum key files. Each file holds one keypair (seed, private key, public key, and derived TRON address) in JSON format.

### Subcommands

#### pq-key new

Generate a new post-quantum key JSON file.

```shell script
# full command
  java -jar Toolkit.jar pq-key new [-h] [--scheme=<FN_DSA_512|ML_DSA_44|SLH_DSA_SHA2_128S|SLH_DSA_SHA2_128F>] [--output-dir=<dir>] [--json]
# examples
  java -jar Toolkit.jar pq-key new --scheme SLH_DSA_SHA2_128S            # transaction key
  java -jar Toolkit.jar pq-key new --scheme SLH_DSA_SHA2_128F            # SR block signing key
  java -jar Toolkit.jar pq-key new --scheme ML_DSA_44                    # generate ML-DSA-44 key file
  java -jar Toolkit.jar pq-key new --scheme ML_DSA_44 --output-dir keys/ # custom output directory
  java -jar Toolkit.jar pq-key new --scheme ML_DSA_44 --json             # JSON summary output
  java -jar Toolkit.jar pq-key new --scheme FN_DSA_512                   # generate Falcon-512 key file
```

**Generated file format:**

```json
{
  "scheme": "SLH_DSA_SHA2_128S",
  "seed": "<96 hex chars>",
  "privateKey": "<128 hex chars>",
  "publicKey": "<64 hex chars>",
  "address": "T..."
}
```

Field lengths in hexadecimal characters:

| `scheme` | `seed` | `privateKey` | `publicKey` |
|---|---:|---:|---:|
| `FN_DSA_512` | 96 | 2560 | 1792 |
| `ML_DSA_44` | 64 | 5120 | 2624 |
| `SLH_DSA_SHA2_128S` | 96 | 128 | 64 |
| `SLH_DSA_SHA2_128F` | 96 | 128 | 64 |

`privateKey` takes priority at load time; `seed` is retained as a backup field.

> **NOTE (FN_DSA_512):** The `seed` field is for reference only. Falcon keygen is NOT bit-stable
> across JVM versions or CPU architectures — `privateKey` + `publicKey` are always used.

**JSON summary output (`--json`):**

```json
{ "address": "T...", "scheme": "ML_DSA_44", "file": "keys/pq--ML_DSA_44--2025-01-01T00-00-00--TABCdef12.json" }
```

### Common Options

- `--scheme`: PQ signature scheme, default: `FN_DSA_512`. Valid values: `FN_DSA_512`, `ML_DSA_44`, `SLH_DSA_SHA2_128S`, `SLH_DSA_SHA2_128F`. For SLH-DSA, choose 128s for transactions and 128f for SR block signing and fast-forward relay authentication.
- `--output-dir`: Output directory, default: `Wallet`. Created automatically if missing.
- `--json`: Print a JSON summary (address, scheme, file path) to stdout instead of human-readable text.
- `-h | --help`: Provide the help info.

**Security notes:**

- The key file is written with `0600` (owner-read/write only) permissions on POSIX systems.
- Never share the key file. It grants full control over the corresponding address.
- Back up the key file. Loss of the file means loss of access to the address.
> **Note:** `--password-file` and `--key-file` must be owner-only (`chmod 600`). Files readable or writable by group/other are rejected — create them with a restrictive umask or run `chmod 600 <file>` before use.
