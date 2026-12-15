# SalaryAI

SalaryAI is a tenant-isolated workforce management and payroll application. An
organization administrator signs in to manage employees, attendance schedules,
leave and holidays, payroll configuration and periods, reports, XLSX exports,
and organization profile/settings. A separate platform administrator reviews
organization registration requests. The API is session-based, uses CSRF tokens
for mutations, and derives the tenant from the authenticated principal.

This repository is a development-stage implementation with a provider-neutral
deployment foundation. It is not deployed to staging or production and is not
production-ready.

## Technology stack

- Backend: Spring Boot 4.0.8, Java 25, Spring Security 7, Spring Data JPA,
  Flyway, PostgreSQL 17, Apache POI for XLSX reports.
- Frontend: React 19, TypeScript 6, Vite 8, React Router 7, Vitest.
- Containers: multi-stage backend and frontend Dockerfiles, nginx 1.27 for the
  SPA, local-only Docker Compose stack.
- CI: `.github/workflows/ci.yml` with backend, frontend, and container jobs.

## Project structure

```text
backend/
  src/main/java/                 Backend controllers, services, repositories, security
  src/main/resources/db/migration Flyway migrations V1-V9
  src/main/resources/             Base, test, migration, and prod property contracts
  src/test/java/                 Unit, integration, security, and migration tests
frontend/
  src/api/                       Typed API clients, CSRF and same-origin helpers
  src/components/                Shared UI, including the route SessionGate
  src/pages/                     Organization and platform-admin pages
  nginx/                         nginx config, security headers, entrypoint
deploy/
  compose.local.yaml             Local-only validation stack
  .env.example                   Local placeholder values only
  production.env.template        Production variable names only
.github/workflows/ci.yml         CI pipeline
PHASE7A_OPERATIONS.md            Phase 7A security operational contract
PHASE7B_DEPLOYMENT.md            Deployment contract and validation status
```

## Prerequisites

- Java 25 (the Maven wrapper manages Maven 3.10.0).
- Node 24 and npm 11.
- PostgreSQL 17 only for database-backed tests, in an explicitly isolated
  `salaryai_test` database.
- Docker with Compose v2 for image builds or local Compose startup. Docker is
  not required for the DB-free backend checks or the frontend checks.

## Safe local development setup

1. Never use the development database for automated tests.
2. Never inspect or commit `application-local.properties`.
3. Supply configuration through environment variables. Use placeholders or
   secret-manager references in committed files; never commit real values.
4. Activate Spring profiles explicitly. The base profile does not activate
   `local`, does not run Flyway, and uses `spring.jpa.hibernate.ddl-auto=none`.
5. For local frontend/backend development without Docker, run each process
   separately as below. The Vite dev server proxies `/api` to localhost:8080.

Environment variable names used by this repository include:

- `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`
- `DB_SSLMODE`, `DB_POOL_SIZE`, `DB_POOL_MIN_IDLE`
- `SALARYAI_TEST_DB_PASSWORD`
- `PLATFORM_ADMIN_LIMITER_HMAC_KEY`,
  `PLATFORM_ADMIN_LIMITER_PREVIOUS_HMAC_KEY`
- `PLATFORM_ADMIN_LIMITER_CURRENT_KEY_ID`,
  `PLATFORM_ADMIN_LIMITER_PREVIOUS_KEY_ID`
- `TRUSTED_PROXY_CIDRS`, `TRUSTED_PROXY_HOPS`
- `SPRING_PROFILES_ACTIVE`, `VITE_API_BASE_URL`
- `POSTGRES_DB`, `POSTGRES_USER`, `POSTGRES_PASSWORD` for local Compose only

No secret values are stored in this README.

## Backend startup

For an explicitly isolated local database:

```bash
cd backend
export SPRING_PROFILES_ACTIVE=local
./mvnw -B -ntp -DskipTests spring-boot:run
```

Base defaults are non-mutating. Flyway runs only with the `migration` or `prod`
profile. Production startup must use `SPRING_PROFILES_ACTIVE=prod` and must pass
`ProductionConfigurationValidator`; see `PHASE7A_OPERATIONS.md`.

## Frontend startup

```bash
cd frontend
npm ci
npm run dev
```

The development server runs at `http://localhost:5173` and proxies `/api` to
`http://localhost:8080`, as configured in `frontend/vite.config.ts`.

## Test execution

Backend compile and test-source compile are safe without a database:

```bash
cd backend
./mvnw -B -ntp -DskipTests test-compile
```

A DB-free backend subset can be run without database credentials:

```bash
./mvnw -B -ntp -Dtest='AttendanceDomainSupportBatchTest,BusinessLockServiceKeyTest,ClientAddressNormalizerTest,EmployeeErrorHandlingTest,EmployeeServiceTest,LeaveTypeUpdateAuditTest,MigrationConfigurationTest,OrganizationApprovalAuthorizationManagerTest,OrganizationAuthenticationProviderTest,OrganizationAuthenticationServiceTest,OrganizationLoginAttemptGuardTest,OrganizationLoginAttemptRepositoryTest,OrganizationLoginCsrfLifecycleTest,OrganizationProfileAuditTest,OrganizationServiceTest,OrganizationServiceUnitTest,PayrollCalculatorRegressionTest,PayrollCalculatorTest,PayrollLockRangeTest,PayrollValidatorRegressionTest,PlatformAdminAuthControllerTest,PlatformAdminBootstrapRunnerTest,PlatformAdminLoginAttemptGuardTest,PlatformAdminLoginAttemptRepositoryTest,PlatformAdminServiceDuplicateEmailTest,PlatformAdminSourceKeyGeneratorTest,ProductionConfigurationValidatorTest,ReportValidatorTest,SecurityConfigCsrfCookieTest,TestDatasourceBeanDefinitionGuardTest,TestDatasourceGuardEnvironmentPostProcessorTest,TestDatasourceGuardRegistrationTest,TestDatasourceStartupOrderTest,TrustedClientAddressResolverTest,XlsxExportSafetyTest' test
```

The full backend suite requires an isolated test database and credentials:

```bash
export SALARYAI_TEST_DB_PASSWORD='<supplied-by-isolated-test-environment>'
cd backend
./mvnw -B -ntp test
```

`backend/src/test/resources/application-test.properties` targets only
`jdbc:postgresql://localhost:5432/salaryai_test` with user
`salaryai_test_user`. Guard tests reject alternate URLs, drivers, and late
overrides before a connection is made. Do not run the full suite against
`salaryai_db` or any development/production database. CI provisions its own
ephemeral `salaryai_test` service with CI-only credentials.

Frontend checks:

```bash
cd frontend
npm ci
./node_modules/.bin/tsc -b --pretty false
npm run lint
npm test
npm run build
```

With npm 11.19, a host-specific `npm_config_allow_scripts` value can make
project-scoped `npm ci` fail with `EALLOWSCRIPTS`. If that happens, unset it for
that command only:

```bash
env -u npm_config_allow_scripts npm ci
```

No repository npm configuration was weakened to run this check.

## Database isolation rules

- Test database: `salaryai_test`; test user: `salaryai_test_user`.
- Verify the URL, database name, and profile before any database-backed run.
- `SALARYAI_TEST_DB_PASSWORD` must be supplied externally; never guess it.
- Never reset, truncate, migrate, or delete an existing development database.
- Do not use `docker compose down -v` or broad Docker prune commands.
- Flyway migrations V1-V9 are forward-only. Existing migrations must not be
  edited. New schema changes require a reviewed additive migration.
- Existing databases must be inspected and baselined before Flyway adoption;
  `baseline-on-migrate=false` and `validate-on-migrate=true` are deliberate.

## Local Docker setup

Docker is not installed in the verification workstation, so image builds and
Compose startup remain unverified locally. With Docker available:

```bash
cp deploy/.env.example deploy/.env
# Replace only local-only placeholders in deploy/.env. Never reuse them.
docker compose --env-file deploy/.env -f deploy/compose.local.yaml config --quiet
docker compose --env-file deploy/.env -f deploy/compose.local.yaml up --build
```

The stack uses a disposable local `postgres:17-alpine` container, runs the
`migrate` service to completion before starting the backend, then starts the
frontend. Services bind to loopback ports only. Expected entry points are
`http://127.0.0.1:8080` for the API and `http://127.0.0.1:3000` for the SPA.
Shut down with `docker compose --env-file deploy/.env -f deploy/compose.local.yaml down`;
do not add `-v` unless the disposable volume is explicitly being discarded.

## Deployment architecture

The provider-neutral design is documented in `PHASE7B_DEPLOYMENT.md`:

- Browser → managed TLS ingress → frontend nginx container serving the SPA.
- The frontend calls same-origin `/api/v1/...`; nginx may proxy `/api/` to the
  backend. Cross-origin API use is not supported by the shipped configuration.
- Spring Boot backend runs with `SPRING_PROFILES_ACTIVE=prod`.
- A one-off job runs Flyway before the application rollout.
- Managed PostgreSQL uses TLS with `DB_SSLMODE=verify-full` by default.
- Secrets are injected from a cloud secret manager, never baked into images.
- In-memory servlet sessions require sticky routing; replica replacement can
  invalidate sessions. A shared session store is future work.
- No cloud provider, infrastructure-as-code, registry publish, CD workflow,
  staging environment, or production deployment is included in this milestone.

## Current limitations

- No password recovery, email/SMTP, notification, or employee self-service flow.
- No payment execution; marking payroll `PAID` records an external payment
  status only and is not a bank transfer.
- No subscription/billing or international payroll tax/statutory rules.
- Payslips are stored JSON snapshots shown in the UI, not generated PDFs.
- No overtime calculation. Currency is stored as configuration data; no FX
  conversion exists.
- Organization settings page is a profile/settings summary; not every setting
  is editable.
- Audit events cover attendance, leave, organization, and salary configuration;
  there is no dedicated append-only event for payroll finalization or mark-paid.
- Some legacy database integrity hardening remains open; see
  `PHASE7B_DEPLOYMENT.md`.
- The language selector and Privacy/Terms links on the sign-in page are
  placeholders; no localization or legal-content flow is implemented.
- Four pre-existing lint warnings remain in page components; lint exits 0.

## Production blockers

Before production, a controlled staging environment must verify:

1. Cloud provider/region, private networking, managed PostgreSQL, non-owner
   runtime role, DNS, TLS, and secret injection.
2. Built image digests, Compose/runtime smoke tests, and an authoritative full
   DB-backed CI run.
3. Flyway V1-V9 on a fresh or correctly baselined staging database, plus
   `flyway_schema_history` and Hibernate schema validation.
4. Login, logout, CSRF, rate limiting, two-tenant negative checks, and health
   probes through the real ingress topology.
5. Digest-pinned release builds, CD/OIDC, monitoring, alerts, backups, restore
   drills, DR targets, and operational runbooks.
6. A decision on sticky sessions versus a shared session store.
7. Security review of residual findings, including public registration abuse
   control and database-level tenant integrity constraints.
