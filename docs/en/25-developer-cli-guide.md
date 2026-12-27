# 25 Developer CLI Guide

> Language: [English](./25-developer-cli-guide.md) · [中文](../zh/25-开发者 CLI 操作指南.md)

> Applies to: iBoot 1.0.0 release. The CLI is the independent `iboot-cli` module; it calls existing APIs only
> through the portal's public entry `/api/**` (the portal reverse-proxies to the gateway), never connects
> to the database directly, and is not part of the Docker/Helm deployment inventory.

## 1. Positioning and Boundaries

The `iboot` command-line tool serves two kinds of users:

- Developers completing login, queries and troubleshooting in a terminal;
- Local agents/CI reusing the same identity and permissions in a browserless environment.

It is **not** a replacement for the portal and **not** an execution channel for the Web agent. The web
workbench keeps using `AgentTool`; the MCP client now adds external tools. The CLI is still not an
execution channel for the web agent and is only for agents that run commands on the local machine.

## 2. Build and Start

```bash
# From the repository root
mvn -pl iboot-cli package
./bin/iboot --help
```

`bin/iboot` uses `iboot-cli/target/iboot-cli-1.0.0.jar` by default; set `IBOOT_CLI_JAR` to use a different
jar. The CLI depends only on JDK 25, not on Spring or `iboot-kernel`.

## 3. Login and Contexts

The default context is `dev`, pointing at the host-development portal HTTPS entry
`https://localhost:5173`. On first use, generate the local CA and Java trust store:

```bash
scripts/tls-init.sh
# Browser trust (one time; may require administrator privileges)
CAROOT=docker/certs/ca mkcert -install

# The CLI uses the same PKCS12 trust store
export IBOOT_CLI_TRUSTSTORE="$PWD/docker/certs/truststore.p12"

./bin/iboot login
./bin/iboot status
./bin/iboot logout
```

Host development requires the portal dev server to be running (`scripts/dev-init.sh --frontend`); the
CLI's OIDC discovery, authorization and `/api` requests all go through that entry. Full Docker deployment
uses a separate context:

```bash
./bin/iboot config add docker \
  --base-url https://localhost --issuer https://localhost --use
```

A non-loopback `http://` base URL is rejected; only loopback addresses may use HTTP, for
`IBOOT_TLS_ENABLED=false` troubleshooting. Certificate generation, trust distribution and rotation are in
[docs/zh/27](<./27-tls-zero-trust-guide.md>).

`login` starts a loopback callback on `127.0.0.1:8765` and opens the system browser; the password is
entered only on the auth service login page and never passes through the CLI. For headless environments:

```bash
./bin/iboot login --no-browser
# The terminal prints the authorization URL; after login in any browser, the CLI receives the callback automatically
```

`--timeout` controls how many seconds to wait for the callback, 300 by default.

Configuration files and credentials live in `~/.config/iboot/` by default, overridable with
`IBOOT_CONFIG_DIR`:

```bash
./bin/iboot config list
./bin/iboot config use dev
./bin/iboot config show

# Add/remove a context; when --issuer is omitted, the base URL is used
./bin/iboot config add staging --base-url https://staging.example.com --use
./bin/iboot config remove staging
```

New contexts can override defaults with `--issuer`, `--client-id` and `--redirect-uri`; removing the
current context is rejected, so switch to another context first. Removing a context also clears that
context's local credentials.

`credentials.json` has `0600` permissions and is isolated per context; switching contexts never reuses
another environment's token.

## 4. Read-Only Commands

| Command | Description |
|---|---|
| `iboot user list [--username] [--status] [-p/-s]` | User list |
| `iboot user get <id>` | User details |
| `iboot role list` | Role list |
| `iboot dept tree` / `iboot dept org-chart` | Department tree / organization chart data |
| `iboot dict types` / `iboot dict data <dictType>` | Dictionary types / dictionary data |
| `iboot param list` / `iboot param get <key>` | Parameter configuration |
| `iboot job list` / `iboot job logs` | Scheduled jobs and execution logs |
| `iboot backup list` / `iboot backup summary` | Backup records and summary |
| `iboot log login` / `iboot log operate` | Login logs / operation logs |
| `iboot online list` | Online sessions |
| `iboot token list` | Current user's personal access token metadata |
| `iboot api <METHOD> <PATH> [-d body]` | Escape hatch for any existing endpoint |

All query commands support `-p/--page` and `-s/--size`; paginated commands also support `--all`: it
ignores `--page`, fetches all pages at 100 rows each and merges them, and refuses when the result exceeds
10,000 rows, suggesting narrower filters. `--json` outputs unwrapped business data, `--raw` outputs the raw
response (including the CloudEvents envelope).

### Operational Write Commands

| Command | Description |
|---|---|
| `iboot job run <id> --yes` | Run a scheduled job once now; inspect the result with `job logs --job-id <id>` |
| `iboot job run <id> --wait --yes` | Trigger and wait for this execution to reach a terminal state; failures exit with a business error |
| `iboot job logs --job-id <id>` | Filter execution logs by job |
| `iboot backup trigger --yes` | Manually trigger a backup |
| `iboot backup trigger --wait --yes` | Trigger and poll until `SUCCESS`/`FAILED` |
| `iboot online kick <tokenId> --yes` | Force logout a session from `online list` |

Write commands are refused by default and require `--yes`; `--dry-run` only prints the method, path and
request body without sending. `backup trigger --wait` polls every 2 seconds by default and waits up to 300
seconds, overridable with `--interval` / `--timeout`; a failed or timed-out wait exits with a business
error code and never deletes or modifies backup records.

`job run --wait` records the job's latest execution log before triggering and accepts only newly produced
logs afterward; it polls every 2 seconds by default and waits up to 300 seconds. Success prints the log
ID; failure prints the exception and exits with a business error; timeout reports that no new terminal log
appeared.

Write operations are recorded server-side by `@Log` and can be viewed with `iboot log operate`; full
Docker deployment disables backups by default, so `backup trigger` returns the business error "backup
feature is not enabled", which is expected.

### Personal Access Tokens

PATs target CI and browserless environments. They are issued from an interactive login session and can
then be used long-term:

| Command | Description |
|---|---|
| `iboot token create <name> [--expires-days <n>] [--scope <perm>]... --yes` | Issue a PAT; the plaintext is shown only once |
| `iboot token list` | List the current user's PAT metadata |
| `iboot token revoke <id> --yes` | Revoke a PAT |

Validity defaults to 30 days, maximum 90 days; each user has at most 10 active tokens. Issuing and
revoking are writes and require `--yes`; `--dry-run` only prints the request. `status` in the list is
`ACTIVE`, `REVOKED` or `EXPIRED`, with the last-used time (best effort and may be missing).

```bash
./bin/iboot token create ci --expires-days 30 --yes
# Save the printed plaintext token immediately; list never returns it again
./bin/iboot token list
./bin/iboot token revoke 3 --yes
```

`--scope` can be repeated and must be a subset of the current user's permissions; omitting it inherits
all permissions. For example, allow CI only to query users and trigger jobs:

```bash
./bin/iboot token create ci --scope user:list --scope job:run --yes
```

Effective permissions are the intersection of the permission snapshot and the scope; endpoints outside
the scope return HTTP 403 to the caller. PAT permissions are a snapshot at issue time: role or permission changes do not
sync automatically, so revoke and reissue. When a user is disabled or deleted, all of that user's PATs
become invalid immediately. PATs do not appear in the online list and are not covered by session-level
forced logout; revoke through `token revoke` or by disabling/deleting the user.

`authType` in operation logs distinguishes `SESSION` and `PAT`; view it with `iboot log operate --json`
or the portal's operation log page to separate human actions from CI triggers.

In CI, prefer stdin injection to keep the token out of command-line arguments and shell history:

```bash
printf '%s' "$IBOOT_PAT" | ./bin/iboot user list --token-stdin
```

Token precedence is `--token-stdin` > `IBOOT_TOKEN` > local credentials; a token from stdin is not written
to the credentials file.

## 5. Output and Exit Codes

Output is tabular by default; list responses automatically detect array fields such as `rows`, `records`,
`list` and `items`.

| Exit code | Meaning |
|---|---|
| `0` | Success |
| `2` | Usage error or invalid arguments |
| `3` | Authentication expired; log in again |
| `4` | Not authorized (server 403) |
| `5` | Network error or server 5xx |
| `6` | Business error or local configuration error |
| `7` | Write operation missing `--yes` |

`iboot api` allows GET/HEAD/OPTIONS by default; other methods require `--yes`, and `--dry-run` only prints
the request. The CLI does not implement local permission decisions; both feature permissions and data
scope are enforced server-side.

## 6. Security Notes

- Passwords never pass through the CLI; the CLI stores access tokens and identity tokens; if the server returns a refresh token, it stores that too.
- Tokens are not written to logs or printed to the terminal; `status` shows only the user and JWT expiry.
- Spring Authorization Server **does not issue refresh tokens** to public clients using the authorization code flow; session semantics rely on the shared Redis sliding renewal: resource servers do not reject requests still within a session because the JWT's own `exp` has passed. A 401 means the session is invalid, and the CLI directly prompts a new login; it attempts renewal once only when the server actually returns a refresh token.
- `IBOOT_TOKEN` and `--token-stdin` are for CI/testing only; `--token-stdin` takes precedence over the environment variable and is not written to the credentials file. Do not use long-lived tokens in interactive terminals or shared environments.
- A PAT is a long-lived credential: store it in a CI secret, never commit it to the repository or write it to logs; if leakage is suspected, revoke it immediately with `token revoke`, and disable the user if needed to revoke all their PATs.
- Restarting the auth service invalidates in-memory authorization records; since there is no refresh token, simply `login` again.

### Multi-Client Sessions

Portal and CLI sessions isolate their online mappings by client type
(`online_token:<userId>:<clientType>`); CLI authorization-code login writes a shared session and
online mapping with `clientType=cli`:

- Portal and CLI logins do not evict each other; repeated logins of the same client type only evict
  older sessions of that type when exclusive sessions are enabled;
- CLI sessions appear in the "Online Users" list and export with client type `cli`; an administrator
  can force-logout a session, which revokes only that session and leaves the same user's portal or
  other client-type sessions intact;
- The online user count is deduplicated by user: a user with both portal and CLI sessions counts as
  one online user;
- The CLI's own `logout` clears only the CLI session and `online_token:<userId>:cli`, leaving the
  portal session intact;
- PATs do not appear in the online list and are not covered by session-level forced logout; PATs can
  be revoked only via `token revoke` or by disabling/deleting the user;
- Historical sessions without `clientType` are treated as `web`, and the legacy
  `online_token:<userId>` key is cleaned during eviction, logout or forced logout.

Default client-type mappings are `iboot-portal → web` and `iboot-cli → cli`, with
`iboot-miniapp → miniapp` reserved (mini-program login endpoints and binding belong to S3 and are not
implemented yet). See `openspec/specs/auth-service/spec.md` and `openspec/specs/developer-cli/spec.md`.

## 7. Troubleshooting

| Symptom | Handling |
|---|---|
| `127.0.0.1:8765` is in use | Close the process using it; the CLI uses a fixed port that must match the redirect URI registered with the auth service |
| 401 immediately after login | Check that the context's issuer matches the gateway address; confirm the auth service is running |
| `403` | The current user lacks permission for that endpoint; use an account with permission, never bypass server-side authorization |
| PAT request 401 | The token expired, was revoked, or the user was disabled/deleted; reissue or restore the user |
| Connection failure | Confirm the portal is reachable at `https://localhost:5173` (host development) or `https://localhost` (Docker); gateway `http://localhost:8088` is no longer a client entry |
| Certificate verification failure | Set `IBOOT_CLI_TRUSTSTORE="$PWD/docker/certs/truststore.p12"`; run `scripts/tls-init.sh` first. Do not bypass with `-k` or by disabling verification |
| OIDC discovery failure | Confirm `https://<public origin>/.well-known/openid-configuration` is reachable and the discovery issuer matches the context issuer |
| Docker environment connection failure | Run `scripts/docker-deploy.sh status` first, then confirm the Docker context (`https://localhost`) is in use |

## 8. Capability Boundaries and Next Steps

The CLI covers login, read-only queries, operational write commands, PATs and CI automation; the feature
surface stops here, with no new version number, driven by real use going forward.

- Optional polish: shell completion, prebuilt jar/install script, `iboot api -d @file`, `token list --expiring-in`, `job logs --follow`; no separate change.
- Belongs to other capability domains: portal PAT management page, administrator viewing/revoking others' PATs, scope presets, real-time PAT permission sync.
- Explicitly out of scope: administrative CRUD, destructive operations such as `backup restore`, message/approval/AI commands and the MCP channel.

See [ROADMAP](../../ROADMAP.md) for the roadmap, non-goals and multi-client session boundaries.

## 9. Related Documentation

- [06 API Integration](<./06-api-integration.md>)
- [10 Backend Configuration](<./10-backend-configuration.md>) (OAuth2 client configuration)
- [23 Microservice Foundation Guide](./23-microservice-foundation-guide.md)
- [ROADMAP](../../ROADMAP.md) (developer CLI roadmap and criteria)
