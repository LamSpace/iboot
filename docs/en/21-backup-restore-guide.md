# Data Backup and Restore Guide

> Language: [English](./21-backup-restore-guide.md) · [中文](../zh/21-数据备份与恢复操作指南.md)

> Applies to: iBoot 1.0.0 (schema starts from the V1 baseline in `iboot-db-init`; current migrations V1–V17)
>
> This guide covers enabling logical database backups, scheduled/manual execution, encrypted artifact
> storage, restore drills and troubleshooting.

---

## 1. Scope

| Capability | Description |
|---|---|
| Full logical backup | Uses `mysqldump` for a consistent snapshot, encrypts with AES-256-GCM and writes to the current file storage |
| Scheduled/manual trigger | Quartz job `backupTask.run` (02:00 daily by default); the admin "Data Backup" page can trigger immediately |
| Backup metadata | `db_backup_record` stores status, size, checksum, storage path and a per-table row-count snapshot |
| Restore drill | Restores only into the fixed drill database `iboot_restore_drill`, compares row counts per table and writes results to `db_restore_record` |
| Explicitly out of scope | binlog incremental backup, point-in-time recovery, automatic expiry deletion, native RDS backups, backup-failure notifications |

> **A restore drill never overwrites the business database.** The service enforces that the target
> database starts with `iboot_restore_` and is not the business database name; the API does not accept a
> client-supplied target database name.

---

## 2. Prerequisites

1. The MySQL container is running: `docker compose -f docker/docker-compose.yml up -d mysql`
2. Silo is running (if artifacts should go to object storage): `docker compose -f docker/docker-compose.yml up -d silo silo-init`
3. The host can run `docker`; the application process and Docker CLI use the same user
4. A 32-byte master key is generated and written to `.env` (see the next section)

No local `mysqldump`/`mysql` client is needed: the default command runs `docker exec` into `iboot-mysql`,
whose `mysqldump` is 8.4 and matches the database.
Since B2, MySQL refuses plaintext TCP with `require_secure_transport=ON`, and MySQL service accounts also
require client certificates (`REQUIRE SUBJECT`), so the backup command always uses `-h127.0.0.1` over the
in-container TCP loopback and presents `/certs/services/iboot-job.pem` and its private key; socket
connections cannot present certificates and cannot be used with business accounts.
JDBC connections likewise use TLS with the local CA and client-keystore authentication through
`MYSQL_SSL_PARAMS`.

---

## 3. Enablement Steps

### 3.1 Generate and Save the Master Key

```bash
cd <repository root>

KEY="$(openssl rand -base64 32)"

printf '\n# ============================================================\n# iBoot 0.2 data backup and restore - local environment variables\n# ============================================================\n# AES-256-GCM master key (Base64-encoded 32-byte random value)\n# Generate: openssl rand -base64 32\n# Encrypted backups cannot be recovered if it is lost; keep a copy in your password manager\nIBOOT_BACKUP_ENCRYPTION_KEY="%s"\n' "$KEY" >> .env

echo "Written to .env; save it to your password manager now: $KEY"
```

Verify (must print `32`):

```bash
set -a; source .env; set +a
printf '%s' "$IBOOT_BACKUP_ENCRYPTION_KEY" | base64 -d | wc -c
```

`.env` is ignored by `.gitignore`; `.env.example` keeps only an empty placeholder and must never contain
a real key.

### 3.2 Enable Backups

Set in `.env`:

```dotenv
IBOOT_BACKUP_ENABLED=true
```

### 3.3 Choose the Backup Artifact Storage (Optional)

After the V8 migration the default is `sys.file.storageType=silo`, and artifacts go to the Silo bucket;
to switch back to a local directory:

```sql
UPDATE sys_config SET config_value = 'local' WHERE config_key = 'sys.file.storageType';
```

You can also leave the database unchanged and override with `IBOOT_FILE_STORAGE_TYPE=local`
(environment variables take precedence over `sys_config`).

The setting is read at startup, so restart the application after changing it. The object location is:

```text
{current bucket}/backup/{database}/{yyyy}/{MM}/{dd}/{backupNo}.sql.enc
```

Silo console: <https://localhost:9001>, log in with `SILO_ROOT_USER` / `SILO_ROOT_PASSWORD` from `.env`.

### 3.4 Start the Application

Since phase 2, backup runs in the `iboot-job` scheduling service; the admin side no longer reads backup
configuration:

```bash
cd <repository root>
set -a; source .env; set +a
java -jar iboot-job/target/iboot-job-1.0.0.jar
```

When `IBOOT_BACKUP_ENABLED=true`, startup runs three self-checks:

1. A missing key, a key that cannot be decoded, or a key that is not 32 bytes → startup fails with `IBOOT_BACKUP_ENCRYPTION_KEY`;
2. The current storage provider is not writable → startup fails and names the provider;
3. `mysqldump --version` is unreachable → startup fails with the exit code and error output.

On success the log shows "Backup startup self-check passed: storage <type>, export command reachable".

---

## 4. Configuration

| Configuration | Default | Description |
|---|---|---|
| `iboot.backup.enabled` | `false` | Master switch |
| `iboot.backup.encryption-key` | empty | Master key, injected only from `IBOOT_BACKUP_ENCRYPTION_KEY` |
| `iboot.backup.database.host/port/name` | `localhost/3306/iboot` | Backup source connection (shared by JDBC and the command unless overridden) |
| `iboot.backup.database.username/password` | `iboot_job` / empty | Backup account; the password is injected from `MYSQL_PASSWORD` and passed to subprocesses only through `MYSQL_PWD` |
| `iboot.backup.command.dump-prefix` | `docker exec -i -e MYSQL_PWD iboot-mysql mysqldump` | Dump command prefix (list form, no shell concatenation) |
| `iboot.backup.command.restore-prefix` | `docker exec -i -e MYSQL_PWD iboot-mysql mysql` | Restore command prefix |
| `iboot.backup.command.host/port` | `127.0.0.1` / empty | Database address from the command's perspective; uses the in-container TCP loopback by default |
| `iboot.backup.command.mysql-client-cert/key/ca` | `/certs/services/iboot-job.pem` / `-key.pem` / `/certs/rootCA.pem` | Client certificate, private key and CA for mysqldump/mysql; empty falls back to password only |
| `iboot.backup.restore.schema` | `iboot_restore_drill` | Fixed drill database name |
| `iboot.backup.restore.prefix` | `iboot_restore_` | Allowed drill database prefix |
| `iboot.backup.stale-running-minutes` | `30` | Timeout threshold for resetting running records |

The dump command always includes:

```text
--single-transaction --quick --default-character-set=utf8mb4
--set-gtid-purged=OFF --no-tablespaces
```

It does not use `--databases`, so the same dump can be restored into a different database name.

---

## 5. Run a Backup and Verify

### 5.1 Manual Trigger

Admin portal: **System Operations → Data Backup → Back Up Now**.

Only one backup may run at a time; a repeated trigger returns "A backup is already running".

### 5.2 Scheduled Trigger

`V1__baseline.sql` seeds the job:

```sql
SELECT job_name, invoke_target, cron_expression, concurrent, status
FROM sys_job
WHERE invoke_target = 'backupTask.run';
```

The cron can be changed in **System Operations → Scheduled Jobs**; the default is 02:00 daily.
`concurrent=0` prevents the job from overlapping with itself.

### 5.3 Check the Result

```sql
SELECT id, backup_no, trigger_type, status, storage_type, storage_path,
       ciphertext_size, plaintext_size, checksum_sha256, duration_ms, error_message
FROM db_backup_record
ORDER BY id DESC
LIMIT 5;
```

A successful record must satisfy: `status='SUCCESS'`, non-empty `storage_path`, a 64-character
`checksum_sha256`, and an empty error message.

Verify the object in Silo:

```bash
set -a; source .env; set +a
docker exec -it iboot-silo sh -c \
  "mcli alias set local https://localhost:9000 '$SILO_ROOT_USER' '$SILO_ROOT_PASSWORD' >/dev/null && mcli ls -r local/iboot-files/backup/"
```

---

## 6. Restore Drill

### 6.1 Trigger

Admin portal: **Data Backup → Backup Records → Restore Drill** (only successful records are actionable).

The drill target is fixed to `iboot_restore_drill`. Each drill drops and recreates that database and
leaves it after the drill for manual inspection; the next drill recreates it, so storage is bounded.

### 6.2 Validation Logic

1. Read the encrypted object from storage;
2. Decrypt and verify the GCM authentication tag;
3. Compute the plaintext SHA-256 and compare it with `db_backup_record.checksum_sha256`;
4. Only after all checks pass, recreate the drill database and restore;
5. Compare row counts per table with the backup's `table_stats_json`;
6. All equal is `SUCCESS`; differences are `MISMATCH` with the differing tables listed; execution errors are `FAILED`.

If the ciphertext is corrupted or the checksum differs, the system fails before any DDL and does not
create or clear the drill database.

### 6.3 View the Result

```sql
SELECT id, backup_id, target_schema, status, table_count, duration_ms, error_message
FROM db_restore_record
ORDER BY id DESC
LIMIT 5;

-- Whether the drill database exists
SELECT schema_name FROM information_schema.schemata WHERE schema_name = 'iboot_restore_drill';
```

The admin drill details show the differing tables, expected row counts and actual row counts.

### 6.4 What If Row Counts Differ

`MISMATCH` is not success. Common causes:

- The business database received writes between the backup and the drill, but the comparison baseline is the **snapshot at backup time**, so normal writes should not affect the result; if differences appear, first check the time gap between the snapshot and the dump;
- A large transaction or DDL ran during the backup;
- The drill database retained extra objects from the previous run (this implementation recreates it each time, so this should not happen).

Handling: run a new backup during a low-traffic window and drill immediately. Do not manually change
`MISMATCH` to `SUCCESS`.

### 6.5 Clean Up the Drill Database

```sql
DROP DATABASE IF EXISTS iboot_restore_drill;
```

This affects only the drill database, not the business database.

---

## 7. Keys and Security

- The backup object contains `sys_user` password hashes and Silo secrets in `sys_config`; it **must be stored encrypted**.
- The master key exists only in environment variables and your password manager; the database stores only the algorithm identifier.
- **Losing the key makes backups permanently unusable**. 0.2 does not support key rotation.
- Error messages are sanitized of the database password and master key and truncated to 1000 characters before storage.
- The API never returns the database password or master key; storage paths are visible only to users with backup-view permission.

---

## 8. Troubleshooting

### Q1: "Cannot start command: docker"

The application process cannot find `docker`. Confirm:

```bash
docker version
```

Start the application from the same user/environment as the current shell (check PATH when starting from
an IDE).

### Q2: Access denied

`docker exec -e MYSQL_PWD` reads the password from the client environment. Confirm that the application
process environment has `MYSQL_PWD` (injected from `iboot.backup.database.password`), or switch to
`--defaults-extra-file`.

### Q3: mysqldump version mismatch

This project uses the in-container client by default, matching `mysql:8.4.13`. If you switch to a host
client, you must ensure the major version is 8.4 for the client.

### Q4: Testcontainers cannot pull `testcontainers/ryuk`

Only `0.12.0` is cached locally; when running container tests, specify it:

```bash
TESTCONTAINERS_RYUK_CONTAINER_IMAGE=testcontainers/ryuk:0.12.0 \
  mvn -pl iboot-job test
```

### Q5: The drill fails with "no permission to create a database"

The local root account has permission; a cloud RDS account may not have `CREATE DATABASE`. Phase 3 needs
IaC to pre-create the drill database or grant a dedicated account permission.

### Q6: Running the job immediately in development mode throws ClassCastException

When Spring Boot DevTools' restart classloader and the Quartz worker classloader differ, converting the
`Job` object across classloaders fails; other scheduled jobs are affected alike, unrelated to backup.
Disable DevTools restart when verifying scheduled jobs:

```bash
java -Dspring.devtools.restart.enabled=false \
  -jar iboot-job/target/iboot-job-1.0.0.jar
```

Or run the packaged jar.

---

## 9. Rollback

1. Set `IBOOT_BACKUP_ENABLED` to `false` and restart the application;
2. Or pause `backupTask.run` on the job management page;
3. Existing backup records and objects are retained, not deleted;
4. The backup tables are owned by `iboot-job`, and their structure is managed by `iboot-db-init`; rollback relies on `git revert` and a copy of the old database.

---

## 10. Cloud Migration Points

| Local implementation | Cloud evolution |
|---|---|
| `docker exec` calling the in-container `mysqldump` | Ship a mysql-client in the image, or add a `BackupExecutor` implementation that calls the RDS backup API |
| Silo storage | Switch the existing `FileStorageStrategy` to `oss`; backup business code stays unchanged |
| Environment-variable key | ACK Secret / KMS |
| Quartz cluster (already enabled in this phase) | Tune database-level locks and cluster recovery with instance count |
| Logical backup | RDS automatic backup remains the primary cloud path; this capability provides portable export and restore-drill validation |

---

## 11. Test Command Cheat Sheet

```bash
# Unit tests
mvn -pl iboot-job \
  -Dtest='Backup*Test,Restore*Test' test

# End-to-end integration tests (using the local MySQL image)
TESTCONTAINERS_RYUK_CONTAINER_IMAGE=testcontainers/ryuk:0.12.0 \
  mvn -pl iboot-job \
  -Dtest='BackupIntegrationTest' test

# Full regression
TESTCONTAINERS_RYUK_CONTAINER_IMAGE=testcontainers/ryuk:0.12.0 \
  mvn clean verify
```
