# Design

## Context

See `proposal.md` for motivation. Current constraints that shape the approach:

- 11 portal views render third-party consoles through `IframePanel.vue`; each view duplicates URL loading, defaults, toolbar buttons and fit/refresh logic.
- Host services (`iboot-system`, `iboot-ops`) require mTLS client certificates and OPA service authorization; browsers cannot present `portal.pem`, and OPA only allows `CN=iboot-portal` on `/druid/**`, `/swagger-ui/**` and SBA paths.
- Container consoles (Nacos, Sentinel, Kibana, Grafana, Prometheus, Alertmanager, Thanos, Silo) are separately reachable over HTTPS and authenticate on their own.
- `ConfigController.resolveConfigValue` already supports env-over-`sys_config` (`sys.x.y` -> `SYS_X_Y`), so per-environment URLs do not need a rebuild.
- Vite dev proxies `/sba`, `/actuator`, `/instances`, `/applications` and `/nacos-console` with a client certificate; Nginx already proxies `/druid`, `/swagger-ui*`, `/v3/api-docs`, `/webjars`, `/swagger-resources`, `/sba`, `/actuator`, `/instances`, `/applications`.
- Existing specs require iframe embedding in development and forbid the portal from reading or displaying console credentials; both requirements are intentionally replaced by this change.

## Goals / Non-Goals

**Goals:**

- One shared console-entry component and one registry definition for all 11 consoles.
- Two link modes: direct absolute URL, or portal same-origin proxy path for mTLS/OPA consoles.
- Credential display modes `full` and `hint`, permission-gated; no auto-fill, no console session storage.
- Config-driven URLs, link modes and credential mode with env override and safe fallbacks.
- Remove all iframe usage and duplicated toolbar controls.
- Keep menu paths, permissions and routes unchanged.

**Non-Goals:**

- Changing how Nacos, Sentinel, Kibana, Grafana, Druid or SBA authenticate users.
- Adding a login form to Druid or Swagger.
- Portal SSO/auto-login into third-party consoles.
- Exposing business-service ports directly to browsers or weakening mTLS.
- Refactoring the `sys_menu` model or permission model.

## Decisions

### 1. Link modes: direct vs portal proxy

- `direct`: the console is browser-reachable and authenticates itself (Nacos, Sentinel, Kibana, Grafana, Prometheus, Alertmanager, Thanos, Tempo, Silo). Use an absolute URL from config.
- `proxy`: the console lives on a business service behind mTLS + OPA (Druid, Swagger, SBA). Use a portal-relative path that Vite/Nginx proxies with the portal client certificate.

Why not let the browser connect directly to 8080/8089:

- The browser has no `portal.pem` client certificate; TLS fails with `certificate_required`.
- OPA service authorization only permits the portal certificate identity, so even a client cert in the browser would be rejected.
- Installing a client certificate in every operator browser is worse UX and does not fix OPA.

Why not create a public gateway listener for consoles: it weakens the zero-trust boundary and changes deployment topology, which is out of scope.

Specific paths:

| Console | Mode | Link |
|---|---|---|
| Druid | proxy | `/druid/index.html` |
| Swagger UI | proxy | `/swagger-ui/index.html` |
| SBA | proxy | `/sba` |
| Nacos | direct | configured absolute URL ending in `/next/` |
| Others | direct | configured absolute URL |

Redirect caveat: `/druid/` and `/swagger-ui.html` return 302 with an absolute `https://localhost:8080/...` location. Linking those would escape the proxy and hit mTLS. Link the final `index.html` paths; optionally add `proxy_redirect` in Nginx/Vite as a second layer.

### 2. Registry location and shape

Use a frontend registry (`src/consoles/registry.ts`) for presentation metadata, URL config keys, defaults, link modes and permission strings. Keep the backend credential endpoint limited to credentials.

Why not a full backend registry:

- Titles, icons and descriptions are i18n resources owned by the portal; moving them to the backend would duplicate or break the zh/en mechanism.
- URL keys and defaults are presentation/config concerns; the frontend already reads them with `getConfigByKey`.
- The only server-side need is permission checks and `full`/`hint` filtering for credentials.

Drift risk: the backend keeps a console-id -> permission map. Add a backend unit test that every supported console id has a permission, and keep the id list in one backend enum/service. Document the mapping in the design.

Registry entry shape (illustrative):

```ts
interface ConsoleDef {
  id: string;                 // nacos, sentinel, kibana, ...
  titleKey: string;           // i18n key
  descriptionKey: string;
  icon: Component;
  permission: string;         // mirrors sys_menu permission
  urlKey: string;             // sys.xxx.url
  devDefault: string;         // used when config is missing
  linkMode: 'direct' | 'proxy';
  credential: 'none' | 'login';
}
```

### 3. Credential source and API

Add `GET /api/system/consoles/{consoleId}/credentials` in the system service:

- Requires an authenticated user and the console-specific permission (same code as the menu).
- Reads `sys.console.credentials.mode` (`full` | `hint`, env-overridable) and the console's `sys.console.<id>.username`, `sys.console.<id>.password`, `sys.console.<id>.password-source`.
- `full`: return `{ mode: 'full', username, password, passwordSource }`.
- `hint`: return `{ mode: 'hint', username, passwordSource }`; never include `password`.
- `none` consoles (Druid, Swagger, Prometheus, Alertmanager, Thanos, Tempo) return `{ mode: 'none' }`.
- Unknown console id -> 404; missing permission -> 403; no password in the error body.
- Response marked `Cache-Control: no-store`.

Why not reuse `getConfigByKey` from the browser:

- It is authenticated but not permission-scoped, so any logged-in user could read any console password.
- It exposes raw config values without `full`/`hint` filtering.

Default mode is `hint` in code; the development `.env` sets `SYS_CONSOLE_CREDENTIALS_MODE=full`. Production docs keep `hint`.

Credential sources for this environment:

| Console | Username | Password source | Notes |
|---|---|---|---|
| Nacos | `nacos` | `NACOS_ADMIN_PASSWORD` | console admin, not service accounts |
| Sentinel | `sentinel` | `SENTINEL_DASHBOARD_PASSWORD` | default `sentinel123` |
| Kibana | `elastic` | `ELASTIC_PASSWORD` | UI uses an ES user; `kibana_system` is server-only |
| Grafana | `admin` | `GRAFANA_ADMIN_PASSWORD` | anonymous Viewer still applies |
| SBA | `ops` | `IBOOT_OPS_PASSWORD` | dev auth disabled; prod requires login |
| Silo | `SILO_ROOT_USER` | `SILO_ROOT_PASSWORD` | separate monitor page |
| Druid, Swagger, Prometheus, Alertmanager, Thanos, Tempo | - | - | no login |

`SYS_CONSOLE_*_PASSWORD` env vars are the bridge for `full` mode: the system service cannot read container-injected secrets such as `NACOS_ADMIN_PASSWORD` directly. `.env` (host mode) and the system service `environment` block (compose) map them. In host mode dev-init passes unknown env vars to all backend processes; for local development this is acceptable, but production must inject them only into the system service. Document this trade-off.

### 4. URL configuration

Keep existing keys; add per-console link/credential keys where needed:

- `sys.nacos.console.url` -> `https://localhost:8849/next/` (dev); `/nacos-console/` and its Vite proxy are removed.
- `sys.druid.monitor.url` -> `/druid/index.html` (proxy mode).
- `sys.swagger.ui.url` -> `/swagger-ui/index.html` (proxy mode).
- `monitor.sba.url` -> `/sba` (proxy mode, unchanged).
- `sys.silo.console.url` -> `https://localhost:9001` (currently HTTP, broken).
- Other observability URLs stay absolute.

Resolution rules:

- `proxy`: value must be a relative path; open `window.location.origin + path`.
- `direct`: value must be an absolute URL; open as-is.
- Missing/failed config: use the registry `devDefault`, show the warning state, never white-screen.
- Env override: existing `SYS_*` uppercase conversion; no new mechanism.

### 5. Frontend component and view migration

- New `ConsoleLanding.vue`: loads URL config, credential mode and credentials; renders title/description, URL with copy, credentials with show/copy and the `full` mode warning, and a primary new-tab button with `rel="noopener noreferrer"`.
- New `useConsoleEntry(consoleId)` composable: config loading, fallback, URL resolution, credential fetch.
- Keep the 11 view files as thin wrappers so `sys_menu.component` paths and routes do not change; each passes its console id.
- Delete `IframePanel.vue` after the last view migrates; remove `TopRight`/`Refresh` toolbar buttons and their i18n keys; add new keys for description, credentials, copy, warning and "无需登录".
- Keep data pages (Redis, online users, Silo metrics) and their own refresh behavior; only console-entry pages lose iframe refresh.

### 6. Proxy changes

- Vite: add a `systemTarget` with `proxyClientTls`; proxy `/druid`, `/swagger-ui`, `/swagger-ui.html`, `/v3/api-docs`, `/webjars`, `/swagger-resources` to `https://localhost:8080`; keep `/sba` and SBA endpoints; remove `/nacos-console`.
- Nginx: keep existing console locations; remove the `X-Frame-Options` rewrite hacks (no iframe anymore); add `proxy_redirect` for `/druid` and `/swagger-ui` as defense in depth; keep client certificates global.
- No change to OPA rules for portal access.

### 7. Migration

- V18 SQL: update Nacos/Silo/Sentinel URLs; delete `sys.nacos.console.embed` and `sys.sentinel.dashboard.embed`; insert `sys.console.credentials.mode` (`hint`) and per-console username/password-source rows; do not seed real passwords for env-managed secrets.
- `.env.example`: document `SYS_CONSOLE_CREDENTIALS_MODE=full` for development and `SYS_CONSOLE_*_PASSWORD` mappings; production sets `hint`.
- Update docs that describe iframe embedding, `/nacos-console`, old HTTP defaults and console credentials (05, 08, 11, 23, 27).

Rollback: revert the application and proxy changes and restore the V18 migration's previous config (DB backup or a V19 restore migration). Because embed keys are removed, rollback must restore them to re-enable iframes.

## Risks / Trade-offs

- [Password exposure in full mode] -> default mode is `hint`; `full` is set only in development; UI warning; permission-gated endpoint; `no-store`; never log credentials.
- [Frontend/backend registry drift] -> single id list per side plus a backend test asserting every console id has a permission; a smoke test opens all 11 pages.
- [Proxy redirect escapes mTLS] -> link final `index.html` paths; add `proxy_redirect`; smoke-test Druid/Swagger links through the portal origin.
- [Dev/prod proxy parity] -> document the Vite/Nginx path checklist; verify all proxy-mode links through `https://localhost:5173` in dev.
- [Users must log in per console] -> accepted trade-off; credentials are shown and copyable; browsers can remember them.
- [Host-mode credential env leakage] -> document that production injects `SYS_CONSOLE_*` only into the system service; keep `hint` mode in production.
- [Config cache delay] -> the existing config cache/eviction mechanism applies; entry pages read config on mount, so a page refresh picks up changes.
- [Kibana default user ambiguity] -> document `elastic`/`ELASTIC_PASSWORD` as the practical UI login; operators may substitute a dedicated `kibana_admin` user.

## Open Questions

- Whether production operators want Nacos/Sentinel behind the portal proxy instead of direct internal URLs. The registry and config support either; decide per deployment later without changing the specs.
- Whether to add a login to Druid (currently no `stat-view-servlet` credentials). That is a separate hardening change.
