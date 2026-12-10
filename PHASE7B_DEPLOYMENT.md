# Phase 7B cloud deployment foundation

Status: implementation and local static validation are complete. No cloud
resources, DNS records, certificates, databases, images, or charges were
created. Docker is not installed in the current workstation, so image builds and
the local Compose stack remain externally blocked until Docker is available.
The Phase 7A remediation adds the V9 organization login limiter and removes the
unwired password-recovery/remember-me placeholders; see
`PHASE7A_OPERATIONS.md`.

This document is the deployment contract for the provider-neutral artifacts in
this repository. The implementation keeps the Phase 7A security model intact
and does not introduce Kubernetes, Redis, Kafka, or a new authentication model.

## 1. Architecture

```mermaid
flowchart LR
    U[Browser] -->|HTTPS| E[Managed TLS ingress / reverse proxy]
    E --> W[Frontend nginx container<br/>SPA + optional /api proxy]
    W -->|same-origin /api/v1| A[Spring Boot API container]
    A -->|PostgreSQL TLS<br/>verify-full by default| D[(Managed PostgreSQL)]
    R[Release pipeline] -->|one-off Flyway job<br/>same image| D
    R -->|new immutable image| A
    S[Cloud secret manager] -->|runtime injection| A
    S -->|migration job only| R
    E -->|liveness/readiness probes| A
```

The default production topology is deliberately simple:

1. A managed container service runs the backend image.
2. A static frontend container or managed static host serves the SPA.
3. The ingress routes `/api/*` to the backend, keeping browser cookies
   first-party and same-origin.
4. Managed PostgreSQL is private to the workload network.
5. A one-off release job runs Flyway before the application rollout.
6. Secrets are injected from the cloud secret manager; they are never baked
   into images or committed to the repository.

The artifacts are intentionally provider-neutral. Cloud-specific resources are
an operational choice documented below, not a hard-coded dependency.

## 2. Provider evaluation and recommendation

Official documentation reviewed on 2026-12-03:

| Provider | Managed containers | HTTPS / ingress | Session affinity | Managed PostgreSQL | Secret injection |
| --- | --- | --- | --- | --- | --- |
| AWS | ECS on Fargate | Application Load Balancer + ACM | ALB target-group sticky sessions (duration or application cookie) | RDS for PostgreSQL | Secrets Manager / ECS secrets |
| Azure | Azure Container Apps | Built-in HTTP ingress with managed certificates | Container Apps session affinity, single-revision mode only | Azure Database for PostgreSQL Flexible Server | Container Apps secrets / Key Vault |
| Google Cloud | Cloud Run | Managed HTTPS ingress | Cloud Run session affinity, explicitly best effort | Cloud SQL for PostgreSQL (connector or private IP) | Secret Manager / Cloud Run secret refs |

Official references:

- AWS ECS on Fargate: <https://docs.aws.amazon.com/AmazonECS/latest/developerguide/AWS_Fargate.html>
- AWS ALB sticky sessions: <https://docs.aws.amazon.com/elasticloadbalancing/latest/application/sticky-sessions.html>
- AWS RDS PostgreSQL: <https://docs.aws.amazon.com/AmazonRDS/latest/UserGuide/CHAP_PostgreSQL.html>
- AWS Secrets Manager: <https://docs.aws.amazon.com/secretsmanager/latest/userguide/intro.html>
- AWS Certificate Manager: <https://docs.aws.amazon.com/acm/latest/userguide/acm-overview.html>
- Azure Container Apps: <https://learn.microsoft.com/azure/container-apps/overview>
- Azure Container Apps session affinity: <https://learn.microsoft.com/azure/container-apps/sticky-sessions>
- Azure PostgreSQL Flexible Server: <https://learn.microsoft.com/azure/postgresql/flexible-server/overview>
- Azure Container Apps secrets: <https://learn.microsoft.com/azure/container-apps/manage-secrets>
- Google Cloud Run: <https://cloud.google.com/run/docs/overview/what-is-cloud-run>
- Google Cloud Run session affinity: <https://cloud.google.com/run/docs/configuring/session-affinity>
- Google Cloud SQL for PostgreSQL: <https://cloud.google.com/sql/docs/postgres>
- Google Cloud SQL from Cloud Run: <https://cloud.google.com/sql/docs/postgres/connect-run>
- Google Secret Manager: <https://cloud.google.com/secret-manager/docs>

### Provider evaluation (no provider selected)

This milestone does **not** select, provision, or recommend a single cloud
provider. The evaluation below exists to show that the provider-neutral artifacts
can be mapped to each of the three major platforms and to record the deciding
constraint. Provider, region, data-residency, and cost decisions remain with the
deployment owner and must be made before staging.

The deciding constraint is the current authentication model: Spring Security
stores the authenticated session in servlet `HttpSession` memory
(`HttpSessionSecurityContextRepository`). Any selected platform must therefore
provide sticky routing to a live replica (or a later shared session store); the
choice of vendor does not change this requirement.

Per-provider notes, without selecting one:

- AWS: ALB target-group stickiness supports the in-memory session model; ECS on
  Fargate avoids server management; RDS, Secrets Manager, and ACM cover the
  database, secret, and certificate concerns.
- Azure: Container Apps session affinity is limited to single-revision mode; a
  replica that becomes unavailable routes the client elsewhere.
- Google Cloud: Cloud Run session affinity is explicitly best effort, so it is
  not a durable replacement for an in-memory session store without additional
  work.

Stickiness is a compatibility measure, not a session-storage guarantee. On any
provider, a task/replica replacement or rollout can invalidate in-memory
sessions. The application should keep its current login behavior and document
that users may be asked to sign in again after a backend replacement. A shared
session store is a later architecture decision, not part of Phase 7B.

### Provider mapping without lock-in

| Concern | AWS mapping | Azure mapping | Google Cloud mapping |
| --- | --- | --- | --- |
| Backend image | ECS task definition | Container App revision | Cloud Run service |
| Release migration | ECS one-off task | Container Apps job | Cloud Run job |
| TLS | ALB + ACM | Container Apps managed certificate | Cloud Run managed certificate |
| Public seam | ALB listener | Container Apps ingress | Cloud Run ingress |
| DB | RDS PostgreSQL, private subnets | PostgreSQL Flexible Server, private access | Cloud SQL PostgreSQL, private IP/connector |
| Secrets | Secrets Manager | Key Vault / Container Apps secrets | Secret Manager |

The frontend image can be served by nginx, a managed static host, or a CDN. This
phase ships same-origin delivery only: the frontend calls `/api/v1/...` (or a
same-origin path prefix such as `/gateway`). A cross-origin API would also need
explicit CORS, `SameSite=None; Secure` cookies, and CSP changes, so it is a
separate, deliberate change rather than a supported `VITE_API_BASE_URL` value.

## 3. Images and frontend delivery

### Backend image

`backend/Dockerfile` is a multi-stage build:

- Maven/Java 25 build stage.
- Tests are not run in the image build; CI runs them separately against the
  isolated `salaryai_test` database.
- Runtime stage uses `eclipse-temurin:25-jre-jammy`, a non-root user, and only
  the executable application jar plus `curl` for the container health check.
- Port `8080`; JVM uses container-aware memory sizing and exits on OOM so the
  orchestrator can replace the task.

`backend/.dockerignore` excludes the local `application-local.properties`, test
sources, build output, environment files, private keys, logs, and Git metadata.
Path-based exclusions use `**/` so nested local configuration (for example
`src/main/resources/application-local.properties`) cannot enter the build
context; Docker does not apply a bare `.dockerignore` pattern recursively.

### Frontend image

`frontend/Dockerfile` builds the Vite application with Node 24 and serves the
result from nginx 1.27 on port `8080`.

The sign-in hero image is a bundled asset (`src/assets/hero.png`), not a
third-party URL. The restrictive `img-src 'self' data:` CSP therefore remains in
force without an external image dependency or privacy leak.

`VITE_API_BASE_URL` is a build-time setting:

- Empty (default): requests stay relative, for example `/api/v1/csrf`.
- Root path (for example `/gateway`): requests become `/gateway/api/v1/...`.

The helper validates the value at build/import time and accepts only a
root-relative path. It rejects protocol-relative values, absolute URLs (including
`https://`), credentials, query strings, fragments, and backslashes. The default
preserves the repository's first-party cookie and CSRF behavior. Cross-origin
use is not shipped; enabling it requires deliberate CORS, `SameSite`/cookie, and
CSP work at the same time.

`frontend/nginx/default.conf.template` provides:

- SPA history fallback to `index.html`.
- Long-lived immutable caching for hashed `/assets/` files and no-store HTML.
- Optional same-origin `/api/` proxy to `${BACKEND_ORIGIN}`.
- Security headers, including a restrictive CSP, frame denial, MIME sniffing
  protection, referrer policy, permissions policy, and HSTS.
- A `/healthz` endpoint for the container health check.

The CSP uses `connect-src 'self'`, which matches the shipped same-origin-only API
contract. Do not relax it without adding the corresponding CORS and cookie
changes.

Base images are referenced by version tags for readability. Release builds
should additionally pin each image by digest (for example
`nginx:1.27-alpine@sha256:...`) so a rebuild cannot silently pick up a mutated
upstream tag. Runtime package installation in the backend image (`curl`) is not
byte-reproducible; record the built image digest instead of assuming identical
rebuilds.

## 4. Production configuration contract

The application must start with `SPRING_PROFILES_ACTIVE=prod`. Production
startup fails closed on an unsafe contract before accepting traffic.

### Required secret/environment names

At minimum, inject these names from the secret manager or deployment
environment:

- `DB_URL`
- `DB_USERNAME`
- `DB_PASSWORD`
- `PLATFORM_ADMIN_LIMITER_HMAC_KEY` (at least 32 characters)
- `PLATFORM_ADMIN_LIMITER_PREVIOUS_HMAC_KEY` only during key rotation
- `PLATFORM_ADMIN_LIMITER_CURRENT_KEY_ID` / `PLATFORM_ADMIN_LIMITER_PREVIOUS_KEY_ID`
  during key rotation
- `TRUSTED_PROXY_CIDRS`
- `TRUSTED_PROXY_HOPS`

`DB_URL` must contain only the JDBC host/database form. Do not append any `ssl*`
parameter (including `sslmode`, `ssl`, `sslfactory`, or
`sslhostnameverifier`); providers that hand out such URLs must have those
parameters removed, and TLS is selected with `DB_SSLMODE` plus the JVM trust
store.

Optional non-secret tuning:

- `DB_SSLMODE` (default `verify-full`; only `verify-full` or `verify-ca` are
  accepted in production)
- `DB_POOL_SIZE` (default `10`)
- `DB_POOL_MIN_IDLE` (default `2`)
- `salaryai.security.organization-login-limiter.max-attempts` (default `10`,
  must be `1..100`)
- `salaryai.security.organization-login-limiter.max-active-sources` (default
  `10000`, must be positive)

Do not print, commit, or inject these values into test logs. The production
validator reports only property names and expected states.

### Database TLS and pool contract

`application-prod.properties` sets:

- `spring.datasource.hikari.data-source-properties.sslmode=${DB_SSLMODE:verify-full}`
- `spring.datasource.hikari.pool-name=SalaryAIHikariPool`
- explicit maximum pool, minimum idle, connection timeout, validation timeout,
  idle timeout, maximum lifetime, and keepalive settings.

TLS is configured only through `DB_SSLMODE` and the JVM trust store. `DB_URL`
must not contain any `ssl*` query parameter, including duplicate or URL-encoded
keys: pgjdbc applies the last duplicate value, and parameters such as
`sslfactory` or `sslhostnameverifier` could otherwise bypass server
authentication.

The validator rejects:

- non-secure SSL modes such as `disable`, `allow`, `prefer`, or `require`
  (`require` encrypts traffic but does not authenticate the server);
- any `ssl*` parameter in `DB_URL`, whether duplicated, conflicting, matching
  the configured mode, or attempting to override the socket/hostname verifier;
- Hikari's alternate `spring.datasource.hikari.jdbc-url`, `data-source`,
  `data-source-class-name`, and `driver-class-name` overrides, plus any
  `data-source-properties` TLS key other than `sslmode` (for example `ssl`,
  `sslfactory`, or `sslhostnameverifier`), which would otherwise bypass the
  validated URL, driver, and mode;
- invalid pool bounds, minimum idle above maximum, keepalive at/above maximum
  lifetime, and maximum lifetime at/below idle timeout.

For providers whose CA is not in the JVM trust store, mount the provider CA and
configure the JVM trust store through `JAVA_TOOL_OPTIONS`. Do not fall back to a
plaintext database connection.

### Trusted proxy contract

`TRUSTED_PROXY_CIDRS` is a comma-separated list of immediate proxy peer CIDRs.
`TRUSTED_PROXY_HOPS` is the number of trusted hops to skip when walking
`X-Forwarded-For` from right to left.

Production validation requires both settings, rejects `0.0.0.0/0` / `::/0`
(all-address trust), rejects invalid CIDRs, and restricts hops to `1..5`.
`server.forward-headers-strategy=none` prevents the servlet container from
independently trusting spoofable forwarding headers.

For a direct ALB-to-task topology, use the ALB subnet CIDRs and
`TRUSTED_PROXY_HOPS=1`. Add another hop only for a genuinely trusted proxy layer
such as a CDN/WAF in front of the ALB. The backend must not be reachable from
untrusted networks.

### CSRF and HTTPS

Phase 7A behavior is preserved:

- HTTPS termination is mandatory in production.
- CSRF cookie is Secure, HttpOnly, `SameSite=Lax`, path `/`.
- The authenticated session cookie (`JSESSIONID`) is also explicitly Secure,
  HttpOnly, and `SameSite=Lax`. Because TLS terminates at the ingress and the
  servlet container does not trust forwarded headers, these flags cannot be
  inferred from the internal HTTP connection; the production validator fails
  startup if they are weakened.
- Cookie name remains `XSRF-TOKEN`; header remains `X-XSRF-TOKEN`.
- The client obtains a fresh token from `GET /api/v1/csrf`.
- HTTP Basic and form login remain disabled.
- `/api/v1/platform-admin/setup` remains denied.

## 5. Session-state decision

The application currently uses in-memory servlet sessions. Phase 7B does not
silently change that model:

- Do not add Redis or another session store in this phase.
- Use managed ingress session affinity/stickiness for the initial deployment.
- Treat task replacement as a possible session invalidation event.
- Keep authentication and CSRF behavior unchanged.
- Evaluate a shared session store in a later phase if zero-session-loss
  deployments become a requirement.

This is a deployment constraint, not a claim that sticky sessions are durable.

## 6. Flyway release strategy

V1 through V8 are immutable. Phase 7B adds `V9__organization_login_rate_limit.sql`
as a new forward-only migration; it is additive (new table, functions and index)
and does not alter existing objects. `spring.flyway.baseline-on-migrate=false`
and `validate-on-migrate=true` remain in force. Production application startup still
validates/migrates through the existing custom Flyway bean, but the release
process should run a dedicated one-off job first so migration failures stop the
rollout before new application tasks receive traffic.

Use the same immutable backend image as the release job:

```text
java -jar app.jar \
  --spring.profiles.active=migration \
  --spring.main.web-application-type=none
```

Inject the production database URL, runtime role, password, secure `DB_SSLMODE`,
and `PLATFORM_ADMIN_LIMITER_HMAC_KEY` into that job. The migration profile uses
the same TLS contract and a small pool, but the backend image still constructs
the full Spring context, so the login-limiter key is required even though the
job is non-web. It does not activate the browser-facing production profile.

Release sequence:

1. Build and scan one immutable backend image; record its digest.
2. Take/verify a database backup and confirm the current schema/Flyway state.
3. Run exactly one migration task against the target database.
4. Verify `flyway_schema_history` and application schema validation.
5. Deploy the same image to the application service.
6. Run liveness/readiness checks and smoke tests.
7. If the migration fails, stop the rollout; do not run multiple concurrent
   migration jobs.

The local Compose stack demonstrates the same migration-before-backend order
with the `migrate` service. It is not a production deployment example.

## 7. Health and readiness

Actuator is a runtime dependency. Only the health endpoint is exposed:

- `GET /actuator/health/liveness` is public and does not include component
  details.
- `GET /actuator/health/readiness` is public; its aggregate status includes the
  readiness state and the database health contributor, but the database
  component is never exposed in the response body.
- Details and components are hidden from unauthenticated callers.
- Other actuator endpoints are not exposed by the base configuration.

Recommended platform probes:

| Probe | Path | Suggested settings |
| --- | --- | --- |
| Liveness | `/actuator/health/liveness` | 10s period, 3 failures, 5s timeout |
| Readiness | `/actuator/health/readiness` | 5s period, 3 failures, 3s timeout |
| Startup | `/actuator/health/liveness` | 120s grace period |

The backend image also has a Docker `HEALTHCHECK` using the liveness endpoint.
Managed platforms should use native HTTP probes rather than relying solely on
Docker health status.

## 8. CI and release automation

`.github/workflows/ci.yml` runs on pull requests, pushes to `main`, and manual
dispatch with `contents: read` permissions and concurrency cancellation:

- Backend: Java 25, Maven wrapper, isolated PostgreSQL 17 service database
  `salaryai_test`, full test suite.
- Frontend: Node 24, `npm ci`, lint, unit tests, production build.
- Containers: validates the local Compose file, builds backend and frontend
  images.

Third-party actions are pinned by commit SHA and annotated with their release
tag. The workflow does not publish images, deploy workloads, or use production
secrets. A future deployment workflow should use cloud OIDC federation rather
than long-lived cloud keys, and should promote an already-tested image digest.

## 9. Local-only Compose validation

Files:

- `deploy/compose.local.yaml`
- `deploy/.env.example`
- `deploy/production.env.template`

Local start (with Docker installed):

```bash
cp deploy/.env.example deploy/.env
# Replace the placeholder local password and HMAC key in deploy/.env.
docker compose --env-file deploy/.env -f deploy/compose.local.yaml up --build
```

The HMAC key is local-only, but it is required even by the migration job because
the backend image constructs the full Spring context. Do not reuse that value
outside the local Compose stack.

Expected endpoints:

- Frontend: `http://127.0.0.1:3000` (or `FRONTEND_PORT`)
- Backend: `http://127.0.0.1:8080` (or `BACKEND_PORT`)

The Compose file is intentionally HTTP-only and uses a local database container.
It must not be used for production. The `migrate` service explicitly sets
`DB_SSLMODE=disable` because the migration profile has a secure TLS default; the
local backend runs without a configured TLS mode. The `migrate` service runs the
migration profile before the backend starts.

`deploy/production.env.template` is a naming template only. Do not commit a
filled copy; keep real values in the cloud secret manager.

## 10. Validation status

Verified locally during the Phase 7A remediation / Phase 7B closure pass:

- Backend production compile and test compile: `./mvnw -o -B -ntp -DskipTests
  compile` and `./mvnw -o -B -ntp test-compile` both succeeded (201 main sources;
  all test sources including the new V9 limiter tests).
- Backend non-database unit tests: the selected DB-free test classes
  (including `ProductionConfigurationValidatorTest`,
  `OrganizationLoginAttemptGuardTest`, `OrganizationLoginAttemptRepositoryTest`,
  the platform-admin limiter tests, controller/CSRF unit tests, and the test
  datasource guards) passed: **205 tests, 0 failures, 0 errors, 0 skipped**.
- Backend full database-backed suite: **not re-run in the current environment.**
  The isolated `salaryai_test` database at `localhost:5432` is reachable, but
  `SALARYAI_TEST_DB_PASSWORD` is unset and the server rejects
  `salaryai_test_user` with `SQLState 28P01` (password authentication failed).
  No credential was guessed or supplied. The last recorded full-suite result
  before the final source edits was 436 tests, 0 failures, 0 errors, 1 skipped;
  it is a stale baseline and must not be reported as the closing run. The
  authoritative run is the CI backend job, which provisions its own ephemeral
  PostgreSQL service.
- Frontend: 29 test files / 198 tests passed; `tsc -b && vite build` succeeded
  (bundled `hero.png`, no external image request); lint exited 0 with only
  pre-existing `react(set-state-in-effect)` warnings.
- Tenant-isolation review: attendance, leave/holiday, corrections, payroll, and
  reports derive the tenant only from the authenticated principal; the report
  export path now also has an explicit cross-tenant `employeeId` rejection test.
- Manual structural review of the Compose file, Dockerfiles, nginx templates,
  CI workflow, and recursive `.dockerignore`; entrypoint shell syntax checked
  with `sh -n`. No hardcoded production secret was found (only clearly labelled
  local/CI placeholders). The executable `docker compose config` check is part
  of the CI containers job because Docker/Compose is unavailable here.
- Base image tags checked against the registry; `nginx:1.27-alpine` was
  inspected at the layer level and contains `/usr/bin/envsubst`, which the
  frontend entrypoint uses.
- Production validator unit tests for TLS (including duplicate, encoded, and
  verifier-override `ssl*` rejection, Hikari `jdbc-url` overrides, and alternate
  `data-source-properties` TLS keys), pool, proxy, CSRF/session cookies, HMAC,
  Flyway, and SQL-logging failures.
- Frontend API-base tests for same-origin prefix normalization and rejection of
  absolute/cross-origin values.
- Frontend nginx entrypoint validation exercised locally for accepted origins
  and rejected paths/credentials/query strings (Docker still required for the
  real image).
- Migration-profile wiring exercised with
  `--spring.main.web-application-type=none` against `salaryai_test`: the non-web
  context progressed to the Flyway bean, which correctly failed closed because
  that reused test schema is non-empty and has no schema history. A fresh
  Compose volume is empty, and a real release database must be confirmed as
  baselined first.
- Actuator liveness and readiness integration tests.
- Git working-tree preservation and Phase 7A/V1-V8 preservation checks.

Externally blocked or not performed:

- Backend full database-backed test suite in this workstation: blocked by the
  absent/incorrect `SALARYAI_TEST_DB_PASSWORD` for the isolated
  `salaryai_test` database. CI provides the ephemeral database and password.
- Docker image build and image inspection.
- Compose stack startup and browser login/CSRF flow.
- Cloud provisioning, DNS, certificates, secrets, migrations, and live
  deployment.
- Cloud provider-specific infrastructure-as-code and OIDC deployment workflow.

## 10.1 Staging requirements

Before any production decision, a staging environment must demonstrate:

- The same image digest, `prod` profile, and secret-injection path intended for
  production (never production credentials).
- A successful one-off V9 Flyway job against a baselined staging database,
  followed by application schema validation.
- Organization login throttling: the 11th attempt from one canonical source in a
  five-minute window returns `429`; a limiter outage returns `503`; a normal
  failed login still returns the generic `401`.
- Cross-tenant negative checks for employees, attendance, leave/holiday,
  corrections, payroll, and report/export endpoints using two staging tenants.
- Session stickiness across a rolling replacement, and the accepted
  re-authentication behavior when a replica is removed.
- Health probes, HTTPS/cookie flags, CSRF issuance, and the absence of secret or
  SQL-verbosity leakage in logs.

These are prerequisites, not successful validations. Do not report container
runtime success until Docker or the target CI runner builds and starts the
images.

## 11. Deployment checklist

- [ ] Provider and region selected; data residency approved.
- [ ] Private subnets and database security groups/network rules defined.
- [ ] Managed PostgreSQL provisioned with a non-owner runtime role.
- [ ] `DB_URL` contains no `ssl*` parameter; no Hikari connection/driver
      override; `DB_SSLMODE` is `verify-full` or `verify-ca`.
- [ ] V1-V9 migration state verified; backup taken.
- [ ] Secrets created in the cloud secret manager.
- [ ] `TRUSTED_PROXY_CIDRS`/`TRUSTED_PROXY_HOPS` match the actual ingress path.
- [ ] TLS certificate and DNS ready; HTTPS redirect enforced at ingress.
- [ ] Backend image digest built, scanned, and recorded; base images pinned by
      digest for the release build.
- [ ] One-off Flyway migration job succeeds.
- [ ] Backend task starts with `prod`; liveness/readiness are healthy.
- [ ] Frontend image/static host routes `/api` to the backend.
- [ ] Session stickiness configured and rollout session-loss behavior accepted.
- [ ] Login, CSRF, logout, organization isolation, and platform-admin smoke
      tests pass.
- [ ] Logs confirm no SQL verbosity or secret values.
- [ ] Alerts cover 5xx rate, readiness failures, database saturation, and task
      restarts.
- [ ] First-bootstrap flow completed and bootstrap credentials removed/rotated.
