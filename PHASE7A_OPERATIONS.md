# Phase 7A operational contract

This document records the deployment decisions that cannot be inferred from the
application code. Provider-neutral Dockerfiles, Compose and nginx artifacts now
exist and are documented in `PHASE7B_DEPLOYMENT.md`; the values below must still
be supplied by the deployment pipeline or operator.

## 1. Profiles

- Production must be started with `SPRING_PROFILES_ACTIVE=prod`.
- The packaged base configuration no longer activates `local` implicitly.
- Base defaults are non-mutating: Hibernate is `none`, Flyway is opt-in, and SQL
  logging is disabled.
- Local development must explicitly activate `local` with its own configuration.
  Existing local configuration was not inspected or changed by Phase 7A.
- Tests use the protected `test` profile and the isolated `salaryai_test`
  database only.

## 2. Bootstrap credentials

1. For a fresh installation only, set:
   - `salaryai.admin-bootstrap.enabled=true`
   - `salaryai.admin-bootstrap.email`
   - `salaryai.admin-bootstrap.password`
2. Start the application once. The log emits
   `PLATFORM_ADMIN_BOOTSTRAP_CREATED` with the administrator id and email only.
3. Confirm the V8 `platform_admin_bootstrap_state` row is consumed.
4. Redeploy immediately with bootstrap disabled and remove all bootstrap
   credential references from the deployment configuration.
5. Rotate or delete the bootstrap secret in the secret manager.

After consumption, retained bootstrap credentials fail startup closed. Deleting
all `platform_admins` rows does not re-enable bootstrap.

## 3. Limiter HMAC key

`salaryai.security.login-limiter.hmac-key` is required in production. Inject it
from `PLATFORM_ADMIN_LIMITER_HMAC_KEY`. Use at least 32 characters of random
key material; short keys fail startup validation. Do not store its value in
source control.

Rotation:

1. Generate a new key and assign a new `current-key-id`.
2. Move the old key to `PLATFORM_ADMIN_LIMITER_PREVIOUS_HMAC_KEY` and set
   `salaryai.security.login-limiter.previous-key-id` to the old id.
3. Deploy. The database function sums current and previous buckets for the same
   canonical source, so the limit is not reset by rotation.
4. After the old 5-minute window has aged out, remove the previous key and id.

Source identifiers are HMAC-SHA-256 values. Raw IP addresses are not persisted
or logged by the limiter.

Both the platform-admin and organization limiters reuse the same configured
HMAC key material. They do not share counters: the organization limiter uses
`organization_login_attempts`, `organization_login_acquire`,
`organization_login_cleanup` and its own advisory-lock namespace (added by V9).
Rotating the key therefore rotates both populations at once, while throttling
one population never consumes the other's budget. The organization limiter
policy is tuned with
`salaryai.security.organization-login-limiter.max-attempts` and
`salaryai.security.organization-login-limiter.max-active-sources`; both default
to the platform-admin values.

## 4. Trusted proxies

- `salaryai.security.trusted-proxy-cidrs`: comma-separated CIDRs of the
  immediate proxy peers the application is allowed to trust. Empty by default.
- `salaryai.security.trusted-proxy-hops`: number of trusted proxy hops to skip
  when walking `X-Forwarded-For` right-to-left. `0` by default.

If no CIDRs are configured, or the socket peer is not trusted, all forwarding
headers are ignored and the socket peer is used. The application must not be
directly reachable from untrusted networks when proxy CIDRs are configured.

## 5. CSRF and HTTPS

- Production sets `salaryai.security.csrf.cookie-secure=true`; HTTPS termination
  is therefore required.
- Cookie name remains `XSRF-TOKEN`; request header remains `X-XSRF-TOKEN`.
- The React clients obtain tokens from `GET /api/v1/csrf` and do not read the
  cookie through JavaScript, so `HttpOnly=true` is compatible with this repo.
- `SameSite=Lax` is the conservative default. Use `Strict` only if every
  supported frontend/API deployment is same-site.

## 6. Database role permissions

The application runtime role needs `SELECT` on
`platform_admin_bootstrap_state`, and DML on `platform_admins`,
`platform_admin_login_attempts` and `organization_login_attempts`. It must not
own the schema and must not have
DDL, `TRUNCATE`, or trigger-disabling privileges on security-critical objects.
The V8 triggers protect ordinary application-role operations only; a schema
owner or superuser can always bypass them.

## 7. Limiter behavior and policy

Platform-admin login:

- 10 attempts per canonical source per 5-minute fixed window.
- Successful logins consume an attempt; there is no release path.
- Storage is bounded by cleanup plus a configurable active-source cap.
- Limiter database failure returns HTTP 503 and blocks login (fail closed).

Organization login (V9):

- Applies the same fail-closed PostgreSQL limiter to `POST
  /api/v1/organizations/login` before authentication runs.
- Defaults to 10 attempts per canonical source per 5-minute fixed window, with
  an independent active-source cap.
- Both successful and failed sign-ins consume a slot; there is no release path.
- A throttled request returns HTTP 429 with a generic message and no session or
  CSRF changes. A limiter outage returns HTTP 503. Authentication failures
  remain the same generic HTTP 401 response, so tenant/account enumeration is
  unchanged.
- The source is resolved identically to the platform-admin limiter, through
  `TrustedClientAddressResolver` and `ClientAddressNormalizer`.

This is per-source throttling. It does not stop distributed attacks using many
rotating source addresses, NAT/shared egress buckets, or attacks that reach the
application through untrusted direct routes.

## 8. Password recovery

This repository has no email/SMTP/JavaMail integration and no password-reset
token store. The former "Forgot password?" placeholder link and the unwired
"Remember me" checkbox were removed rather than left as dead or misleading
controls (there is no persistent-login behavior to honor). Password recovery is
therefore an external operational dependency until a real, reviewed reset flow
(verified email delivery, single-use tokens, expiry, rate limiting and audit) is
implemented. Operators should communicate the supported recovery process for
their deployment and must not claim self-service reset exists.
