# 26 CI and Personal Access Tokens

> Language: [English](./26-ci-and-pat.md) · [中文](../zh/26-CI 与个人访问令牌.md)

> Applies to: iBoot 1.0.0 release. PATs are issued by the auth service and verified offline by resource services;
> CI calls existing APIs only through the public entry `/api` (the portal reverse-proxies to the gateway)
> and does not bypass permissions, data scope or auditing.

## 1. Use Cases

- Scheduled backup triggers, job execution or inspection;
- Post-release verification of endpoints and permissions;
- Local agents troubleshooting in a browserless environment.

A PAT is a long-lived credential and should not replace a user's daily login. Browser actions still use
the interactive session of the portal or `iboot login`.

## 2. Prepare a Token

Issue one from a logged-in developer terminal (validity defaults to 30 days, maximum 90):

```bash
./bin/iboot login
./bin/iboot token create github-actions --expires-days 30 \
  --scope backup:record:create --scope backup:record:list --yes
```

`--scope` can be repeated and must be a subset of the current user's permissions; omitting it inherits all
permissions. The example allows only triggering backups and querying backup records, so the pipeline does
not need user-management or file-management permissions. The `token` field in the output appears only
once; save it to the CI secret immediately. `token list` shows metadata only:

```bash
./bin/iboot token list
```

Use a dedicated low-privilege account for CI, granting only the permissions the pipeline needs (such as
backup and job queries); do not reuse an administrator account.

## 3. Store as a CI Secret

In GitHub Actions, add `IBOOT_PAT` under **Settings → Secrets and variables → Actions** at the repository
or Environment level; do not write the token into workflow files. If using an Environment, also configure
required reviewers so arbitrary branches cannot read production credentials.

## 4. GitHub Actions Example

```yaml
name: iboot-ops

on:
  workflow_dispatch:
  schedule:
    - cron: '0 18 * * *' # UTC 18:00; adjust as needed

jobs:
  backup:
    runs-on: ubuntu-latest
    env:
      IBOOT_CONFIG_DIR: ${{ runner.temp }}/iboot
      IBOOT_GATEWAY: ${{ vars.IBOOT_GATEWAY }}
    steps:
      - uses: actions/checkout@v4

      - uses: actions/setup-java@v4
        with:
          distribution: temurin
          java-version: '25'

      - name: Build CLI
        run: mvn -B -pl iboot-cli package

      - name: Point CLI at the gateway
        run: ./bin/iboot config add ci --base-url "$IBOOT_GATEWAY" --use

      - name: Trigger backup and wait
        env:
          IBOOT_PAT: ${{ secrets.IBOOT_PAT }}
        run: |
          printf '%s' "$IBOOT_PAT" | ./bin/iboot backup trigger --wait --yes --token-stdin
```

Notes:

- `IBOOT_GATEWAY` must be an HTTPS public entry; the CLI rejects non-loopback `http://` base URLs. If the target environment uses a private CA, also set `IBOOT_CLI_TRUSTSTORE` to the PKCS12 trust store;
- `--token-stdin` reads the token from stdin; it takes precedence over `IBOOT_TOKEN` and local credentials and is not written to the credentials file;
- `--wait` polls the backup record until `SUCCESS` / `FAILED`, with a 2-second interval and 300-second timeout by default;
- Exit codes can drive later steps: `0` success, `3` authentication expired, `4` not authorized, `5` network or 5xx, `6` business error, `7` missing `--yes`.

If the pipeline uses a prebuilt CLI jar, skip the build step and set `IBOOT_CLI_JAR` to the jar path.

## 5. Rotation and Revocation

1. Issue a new token (same name or with a date suffix) and update the CI secret;
2. Run a read-only command to confirm the new token works;
3. Revoke the old token: `./bin/iboot token revoke <id> --yes`;
4. Confirm the issue and revocation records in the operation log.

Rotate before expiry to avoid pipeline failures on the expiration day.

## 6. Lifecycle and Permissions

- When a user is disabled or deleted, all of that user's PATs become invalid immediately; no per-token revocation is needed;
- PATs do not appear in the online list and are not affected by session-level forced logout; use `token revoke` to revoke a PAT;
- PAT permissions are a snapshot at issue time: after role or permission changes, revoke and reissue the PAT for them to take effect;
- Each user has at most 10 active tokens; revoke unused long-lived tokens promptly.

`authType` in operation logs is marked `PAT`, distinguishing it from human `SESSION` actions; use
`iboot log operate --json` or the portal operation log page to check pipeline behavior.

## 7. Troubleshooting

| Symptom | Handling |
|---|---|
| 401 | The token expired, was revoked, or the user was disabled/deleted; reissue |
| 403 | The account lacks permission for the endpoint; adjust roles by least privilege, never switch to an administrator token |
| Connection failure | Confirm CI can reach the HTTPS public entry and `IBOOT_GATEWAY` is an HTTPS address |
| Certificate verification failure | Set `IBOOT_CLI_TRUSTSTORE` when the target environment uses a private CA; do not use `-k` or disable verification |
| Backup feature not enabled | The target environment disabled backups; this is deployment configuration, not a token issue |
| Token leaked | Revoke immediately with `token revoke`; if needed, disable the user to invalidate all their PATs, then reissue |

For more commands and exit codes, see [25 Developer CLI Guide](<./25-developer-cli-guide.md>).
