# RSpace E2E Tests

Playwright TypeScript framework. UI browser tests (`*.e2e.ts`) and REST API
tests (`*.api.spec.ts`) that run against a real RSpace instance.

## Prerequisites

- Standalone pnpm (`pnpm install --frozen-lockfile`)
- Playwright browsers: `pnpm exec playwright install --with-deps`
- A running RSpace instance (local or remote)

## Configuration

All variables have seed-data defaults — no `.env` file is needed for a standard
local stack. Copy the template only if you need to override for a non-seed
environment (pangolin, cloud staging):

```bash
cp src/main/webapp/ui/.env.example src/main/webapp/ui/.env
```

| Variable | Default | Description |
|---|---|---|
| `RSPACE_BASE_URL` | `http://localhost:8080` | Target instance URL |
| `HEADLESS` | `true` | Set `false` to watch browsers |
| `E2E_BROWSER` | _(all)_ | Select `chromium`, `firefox`, `webkit`, `mobile`, or `api`, or a comma-separated list such as `mobile,api`. Cloud mode defaults to the three desktop browsers. |
| `E2E_CLOUD` | `false` | Set `true` to select community UI specs against RSpace running with `deployment.cloud=true`. |
| `RSPACE_SYSADMIN_USERNAME` | `sysadmin1` | Sysadmin username |
| `RSPACE_SYSADMIN_PASSWORD` | `sysWisc23!` | Sysadmin password |
| `RSPACE_SYSADMIN_API_KEY` | `abcdefghijklmnop12` | Sysadmin API key |

All three sysadmin variables default to the devtest seed values. Override them
when targeting an environment where the sysadmin credentials differ.

Real-mode credentials for the `@apps` specs (`FIELDMARK_API_KEY`,
`ZENODO_API_KEY`, `GALAXY_EU_APIKEY`) are documented in
`docs/e2e-mocking.md`, alongside the mock/real mode switch they pair with.

## Running locally

```bash
# All browsers + API
pnpm run test-e2e

# Single browser
E2E_BROWSER=chromium pnpm run test-e2e

# API tests only
pnpm run test-e2e:api

# Watch mode (headed)
pnpm run test-e2e:ui

# Tag filter
pnpm run test-e2e --grep @apps
```

> **Reporter hang:** local runs open an HTML report on failure and block the
> process. Kill with Ctrl-C or override: `pnpm run test-e2e --reporter=list`

## Running against pangolin

```bash
RSPACE_BASE_URL=https://pangolin<xx>.com pnpm run test-e2e
```

Credentials for pangolin go in `.env` — never commit that file.

## Running against local Docker stack

Boot the dev stack (see `docker/dev/README.md`):

```bash
./docker/dev/rspace-dev up
```

Use the app URL printed by `./docker/dev/rspace-dev ps` as `RSPACE_BASE_URL`.
The default is `http://localhost:8080`; other worktrees may use another port.

## Running the community (cloud) specs

`specs/cloud/` covers community-only flows (email-verified signup, cloud group
creation and invitations, directory search, confirmed email change). They need
a server started with `-Ddeployment.cloud=true`, which is fixed at startup,
and Mailpit. `E2E_CLOUD=true` selects these specs in the same `chromium`,
`firefox`, and `webkit` projects used for standard RSpace. Without it, the
runner excludes community specs. This flag selects tests; it does not change
the deployment property on an already running server.

On the Docker dev stack, add `deployment.cloud=true` to the worktree's
gitignored `src/main/resources/deployments/dev/deployment.properties`, then:

```bash
./docker/dev/rspace-dev up --mailpit
```

If the app was already running, run `./docker/dev/rspace-dev restart` to apply
the changed deployment property. Wait for Jetty to finish starting, then use
the app and Mailpit ports printed by `./docker/dev/rspace-dev ps`:

```bash
E2E_CLOUD=true RSPACE_BASE_URL=http://localhost:<app port> \
  MAILPIT_HTTP_URL=http://localhost:<mailpit port> pnpm run test-e2e --reporter=list
```

`E2E_CLOUD=true` runs all three desktop browsers. Add `E2E_BROWSER=chromium`,
`firefox`, or `webkit` to select one. `mobile` is rejected in cloud mode because
no community spec is tagged `@mobile`, and `E2E_CLOUD` accepts only `true` or
`false`.
Unknown `E2E_BROWSER` values fail before authentication or test execution.
Check selection without starting browsers or contacting RSpace with
`E2E_CLOUD=true pnpm run test-e2e --list --reporter=list`.

`projects.ts` defines browser engines, seed users, and project selection for
both the Playwright config and authentication setup. Add or change browser
projects there so their login state stays consistent with the runner.

CI varies the `cloud` deployment property independently of the browser in
`.github/workflows/e2e.yml`. One unsharded community job runs all three desktop
browsers against its own server in both mock and real integration modes. The
same `E2E_CLOUD` value sets the server property and selects the test suite.
Short suites share a job to save runners: `E2E_BROWSER=mobile,api` runs the
mobile and API projects together.

The server starts with the `prod` Spring profile and the dev deployment
properties. Those properties turn off the CSRF filter and licensing and allow
permissive CORS, so an e2e pass does not cover CSRF or CORS.

Accounts created through the signup form and groups created through the UI are
left behind; only `clientSysadmin.createUser` accounts are disabled at teardown.
Names are unique, so leftovers don't affect later runs; reset the database to
clear them.

## Filestore and ROR specs

`specs/system/config/filestores/` follows `E2E_INTEGRATION_MODE`. Mock mode tests RSpace against local
containers; real mode tests it against the real hosts. A backend that isn't configured for the mode is skipped;
a configured one that can't be reached fails.

| Backend | Mock mode (containers) | Real mode (real hosts) |
|---|---|---|
| S3 | MinIO | Cloudflare R2 test bucket (`E2E_REAL_S3_URL`, `_BUCKET`, `_REGION`) |
| SFTP | atmoz/sftp | internal test host, **VPN required** (`E2E_REAL_SFTP_URL`, `_HOST_KEY`, `_USERNAME`, `_PASSWORD`); skipped in CI |
| Samba | dperson/samba | internal test host, **VPN required** (`E2E_REAL_SAMBA_URL`, `_SHARE`, `_USERNAME`, `_PASSWORD`); skipped in CI |
| iRODS | bihealth/irods-docker + PostgreSQL | shared test host (`E2E_REAL_IRODS_URL`, `_USERNAME`, `_PASSWORD`) |
| iRODS over the HTTP API (`irods-http`) | irods/irods_http_api 0.7.0 next to the iRODS container (`E2E_IRODS_HTTP_FILESTORE_URL`) | none; skipped |
| iRODS 5.1 (`irods-5`) | image built from `scripts/irods5/`, only with `FILESTORE_IRODS5=1` (`E2E_IRODS5_FILESTORE_URL`, `_PORT`) | none; skipped |

RSpace adds a file system with the HTTP connector only while the system setting `irods.http.available` is
`ALLOWED`, and it is seeded `DENIED`. The `irods-http` backend sets it to `ALLOWED` only while it adds its file
system and puts it back before the test runs: the setting gates only adding one.

In CI (`e2e.yml`), mock mode starts the containers. Real mode uses these repository secrets: `R2_ACCESS_KEY`,
`R2_SECRET_KEY`, `E2E_REAL_S3_URL`, `E2E_REAL_IRODS_USERNAME` and `E2E_REAL_IRODS_PASSWORD`. SFTP and Samba
stay local because GitHub can't reach their internal hosts. Real-mode CI uploads only `e2e-junit.xml`,
since the HTML report and traces record filled passwords.

For RSpace running directly on the host, including CI:

```bash
src/main/webapp/ui/src/__tests__/e2e/scripts/start-filestore-servers.sh >> src/main/webapp/ui/.env
```

For the per-worktree Docker dev stack, start it first, then attach the filestore containers to its network:

```bash
./docker/dev/rspace-dev up --e2e
dev_project=$(sed -n 's/^COMPOSE_PROJECT_NAME=//p' docker/dev/.env)
FILESTORE_DOCKER_NETWORK="${dev_project}_default" \
FILESTORE_CONTAINER_PREFIX="${dev_project}-filestore" \
  src/main/webapp/ui/src/__tests__/e2e/scripts/start-filestore-servers.sh >> src/main/webapp/ui/.env
```

Both commands seed `playwright-test/` and print the test configuration. Docker-network mode emits
container names and internal ports reachable by Java; it publishes no host ports. Host Playwright
passes these addresses to RSpace and does not connect to the filestore servers directly.
Use the app URL and mock port from `rspace-dev ps` as `RSPACE_BASE_URL` and `E2E_MOCK_PORT` when running tests.

- In host mode, ports 9000, 2222, 445 and 1247 on 127.0.0.1 must be free; RSpace's Samba client requires 445.
- MinIO uses a digest-pinned [Coollabs community build](https://github.com/coollabsio/minio) on GHCR.
  When updating it, verify that `mc` and `sh` are available and bucket seeding still works.
- The iRODS image is about 5 GB; the first start pulls it. The iRODS HTTP API image is about 730 MB and
  amd64 only; in host mode it is published on 127.0.0.1:9010.
- `FILESTORE_IRODS5=1` also starts an iRODS 5.1 zone for the `irods-5` backend; CI sets it. No public 5.x
  server image exists, so the script builds `rspace-e2e-irods5:5.1.0` from `scripts/irods5/` on first use
  (amd64 only; several minutes on Apple Silicon), and CI builds it only when those files change, restoring
  it from a cache otherwise. In host mode port 1248 on 127.0.0.1 must also be free. The files under
  `scripts/irods5/` are adapted from [irods/irods_demo](https://github.com/irods/irods_demo) (BSD-3-Clause,
  see `LICENSE.irods_demo`).
- Host RSpace must be started with `-Dnetfilestores.s3.global.credentials.accessKey=rspacetest`,
  `-Dnetfilestores.s3.global.credentials.secretKey=rspacetestsecret` and
  `-Dnetfilestores.irods.httpApi.allowHttp=true` (the HTTP API container has no TLS). CI and
  `rspace-dev up --e2e` supply these and the ROR mock override automatically.
- In Docker-network mode the iRODS HTTP API URL is built from the container prefix, so the prefix must be
  a valid host name: no `_`. A container name longer than 63 characters does not resolve, so a long
  project name needs a shorter prefix, such as `FILESTORE_CONTAINER_PREFIX=e2e-fs`.
- `FILESTORE_CONTAINER_PREFIX` defaults to `rspace-e2e`. Containers are reused only when their recorded
  networking matches. Use a different prefix when switching modes or migrating containers created by
  an older script; stop old containers first if their host ports are needed.
- `>>` appends on every run. Delete the old `E2E_*` filestore lines first: a recreated SFTP container has a
  new host key.

`specs/system/config/rorRegistry.e2e.ts` runs in both modes. Real mode calls `api.ror.org`; mock mode
requires `-Dror.api.url=http://localhost:<E2E_MOCK_PORT>/ror`, served by `mocks/ror.ts`.
The IGSN publication scenario also reads the DOI directly from DataCite with `affiliation=true`.
In mock mode, the DataCite handler returns the metadata RSpace submitted for that DOI; in real mode,
the test reads the configured DataCite server. This checks the institution's ROR name and identifier
at the provider as well as on RSpace's public preview.

## File naming — wrong suffix = test silently never runs

| Suffix | Project | Description |
|---|---|---|
| `*.e2e.ts` | chromium, firefox, webkit (and mobile if tagged `@mobile`) | UI browser spec |
| `specs/cloud/**/*.e2e.ts` | chromium, firefox, webkit with `E2E_CLOUD=true` | Community UI spec |
| `*.api.spec.ts` | api | Node HTTP spec (no browser) |

## Directory layout

```
src/__tests__/e2e/
  specs/               # Test files (*.e2e.ts, *.api.spec.ts)
    cloud/             # Community UI specs selected by E2E_CLOUD=true
  pageObjects/         # One class per screen, grouped by feature
    BasePage.ts        # Abstract base — not feature-specific, stays at the root
    document/ notebook/ workspace/ inventory/ auth/ system/ apps/ gallery/ myrspace/ groups/
  components/          # Reusable UI fragments composed into page objects, same grouping
    document/ notebook/ workspace/ navigation/ shared/
  api/
    clients/           # One class per API resource
    models/            # TypeScript types for request/response bodies
  fixtures/            # Typed UI, API, flow, and dynamic-user fixture layers
  env.ts               # Environment and mock | real mode configuration
  users.ts             # Seed user map (user1a–user10 + SYSADMIN, password: user1234)
  tags.ts              # @apps and @inventory tag constants
```

Cross-feature-folder imports (e.g. `pageObjects/notebook/` importing from
`components/document/`) use the `@/__tests__/e2e/...` absolute alias, not
`../../` — see `AGENTS.md`.

Locator and page-object conventions live in `AGENTS.md`.

## Cross-browser notes

- **WebKit** — Playwright's bundled WebKit has an older TLS stack. If the
  target host uses certain cipher suites, navigation fails with
  `WebKit encountered an internal error`. The webkit project sets
  `ignoreHTTPSErrors: true` to bypass this. Does not apply to chromium/firefox.

  When a `beforeAll` creates a secondary context via `browser.newContext()`,
  the project-level option does **not** carry over automatically. Use the
  `browserContextOptions` fixture instead of a hand-written condition:

  ```ts
  test.beforeAll(async ({ browser, browserContextOptions, appUser }) => {
    const ctx = await browser.newContext(browserContextOptions);
    // ...
  });
  ```

## Parallel isolation

Each project uses a distinct seed user so parallel shards do not collide:

| Project | User | Roles |
|---|---|---|
| chromium | user1a | PI + USER |
| firefox | user3c | PI + USER |
| webkit | user4d | PI + USER |
| mobile | user7g | PI + USER |
| api | user2b | USER |

All browser projects use PI+USER accounts. See `users.ts` for the full seed
map and `AGENTS.md` for isolation and multi-user rules. A seed user's workspace
root is created by its first UI login, so authenticate any new workspace actor
in `auth.setup.ts` before using its API key.
