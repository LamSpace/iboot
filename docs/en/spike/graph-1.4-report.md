# Knowledge Graph (1.4) Verification Report

> Language: [English](./graph-1.4-report.md) · [中文](../../zh/spike/graph-1.4-report.md)

> Recorded: 2026-10-28
> Goal: confirm that the Neo4j version is compatible with the `iboot-ai` stack and provide reproducible local verification evidence.

## 1. Conclusion

| Item | Conclusion |
|---|---|
| Server version | Neo4j **5.26.29-community** (5.x LTS line) works |
| Client driver | `org.neo4j.driver:neo4j-java-driver` **6.0.2** (managed by Boot 4.0.3) |
| Compatibility | The 6.x driver is officially declared compatible with Neo4j 4.4 / 5.x / 2025.x servers, and 5.26.29 is in range |
| Memory | Container measured **883.5 MiB** (512m heap + 256m page cache), matching R4's on-demand policy |
| Constraints | Four node-type `id` uniqueness constraints created idempotently |

## 2. Image and Runtime Parameters

```
Image      neo4j:5.26.29-community
Image ID   sha256:ef736d1c92b0dc792f4032b48adb6ff99b0611b585df0107f680e28b954fdf0e
Size       968,591,851 bytes (about 359MB compressed)
Ports      7474 (HTTP), 7687 (Bolt)
Auth       NEO4J_AUTH=neo4j/<NEO4J_PASSWORD>
Start      docker compose --profile graph up -d neo4j
```

The image is pulled through the mirror path (same as `scripts/pull-docker-images.sh`):

```bash
docker pull swr.cn-north-4.myhuaweicloud.com/ddn-k8s/docker.io/library/neo4j:5.26.29-community
docker tag  swr.cn-north-4.myhuaweicloud.com/ddn-k8s/docker.io/library/neo4j:5.26.29-community \
            docker.io/library/neo4j:5.26.29-community
```

## 3. Version Compatibility Evidence

- Boot 4.0.3's `spring-boot-dependencies` declares `neo4j-java-driver.version = 6.0.2`; this project does not write version numbers explicitly.
- The official driver manual declares that the 6.x driver supports 4.4 / 5.x / 2025.x servers (see `neo4j.com/docs/java-manual/current/upgrade/`).
- Measured server version at runtime:

```bash
docker exec iboot-neo4j cypher-shell -u neo4j -p iboot123456 \
  "CALL dbms.components() YIELD name, versions RETURN name, versions"
# "Neo4j Kernel", ["5.26.29"]
```

`spring-boot-starter-data-neo4j` was not adopted: all graph queries here are fixed templates, OGM mapping
brings no benefit, and it does not match `iboot-ai`'s existing `JdbcTemplate` style.

## 4. Memory Measurement

```
docker stats --no-stream --format 'Mem={{.MemUsage}} CPU={{.CPUPerc}}' iboot-neo4j
# Mem=883.5MiB / 7.388GiB CPU=0.98%
```

Configuration source (`docker/docker-compose.yml`):

- `NEO4J_server_memory_heap_initial__size=512m`
- `NEO4J_server_memory_heap_max__size=512m`
- `NEO4J_server_memory_pagecache_size=256m`

With an empty database, 883.5 MiB already includes JVM and page-cache overhead; per R4, the service is
placed in the `graph` profile by default and produces no resident memory when disabled.

## 5. Constraints

Created idempotently by `GraphSchemaInitializer` at application startup; repeated runs produce no
duplicate constraints:

```
name              type         labelsOrTypes  properties
dept_id_unique    UNIQUENESS   ["Dept"]       ["id"]
user_id_unique    UNIQUENESS   ["User"]       ["id"]
role_id_unique    UNIQUENESS   ["Role"]       ["id"]
menu_id_unique    UNIQUENESS   ["Menu"]       ["id"]
```

## 6. Test Evidence

```bash
TESTCONTAINERS_RYUK_CONTAINER_IMAGE=testcontainers/ryuk:0.12.0 \
mvn -pl iboot-ai -Dtest='GraphSchemaInitializerTest,Neo4jGraphRepositoryTest' test
```

| Test | Coverage | Result |
|---|---|---|
| `GraphSchemaInitializerTest` | Idempotent repeated constraint initialization | Passed |
| `Neo4jGraphRepositoryTest` | Node/relationship counts, idempotent repeated writes, deleted-entity cleanup, state reads | Passed |

Testcontainers uses the locally present `neo4j:5.26.29-community` image and does not go through Docker Hub;
Ryuk is fixed to the locally available `testcontainers/ryuk:0.12.0`.

## 7. Known Limitations

- Community edition is single-database with no cluster; phase 3 should use a managed graph database if high availability is needed.
- Sync is a caller-triggered full replacement; with very large organizations, the single-transaction duration needs assessment; it is acceptable at the current scale.
- Scheduled sync depends on service identity and was left to phase 2 together with Nacos / mTLS.

> **Follow-up (2026-10-29)**: when 1.4 was delivered, template parameters were only primary keys and
> permission codes, so the model could not resolve names such as "R&D" or "User Management" into primary
> keys; fuzzy questions repeatedly changed parameters and ended with `step_limit`. Phase 1.5's `search_nodes`
> name-resolution template solved this limitation (see `ROADMAP.md` §4.1 1.5 and doc 22 §13.2); resolution
> results and query templates share the same data scope filter, and no full-text index was introduced.
