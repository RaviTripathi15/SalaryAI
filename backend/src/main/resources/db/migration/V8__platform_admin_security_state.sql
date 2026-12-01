-- Phase 7A forward-only security migration.
-- V1-V7 are intentionally untouched.

-- ---------------------------------------------------------------------------
-- Persistent one-time platform-admin bootstrap state.
--
-- Runtime permission assumption:
--   the application runtime role must have SELECT on this table and must NOT
--   own the schema or have DDL/TRUNCATE privileges on security-critical
--   objects. A schema owner or superuser can always bypass these guards; the
--   triggers protect ordinary application-role DELETE/UPDATE operations only.
-- ---------------------------------------------------------------------------
CREATE TABLE platform_admin_bootstrap_state (
    singleton   boolean      PRIMARY KEY DEFAULT true,
    consumed    boolean      NOT NULL DEFAULT false,
    consumed_at timestamptz  NULL,

    CONSTRAINT platform_admin_bootstrap_state_singleton_chk
        CHECK (singleton),

    CONSTRAINT platform_admin_bootstrap_state_consumed_chk
        CHECK ((consumed AND consumed_at IS NOT NULL)
            OR (NOT consumed AND consumed_at IS NULL))
);

COMMENT ON TABLE platform_admin_bootstrap_state IS
    'Singleton, durable marker for one-time platform-admin bootstrap. Runtime role must not have DDL or TRUNCATE rights.';

-- Existing installations with any administrator are already bootstrapped.
INSERT INTO platform_admin_bootstrap_state (singleton, consumed, consumed_at)
SELECT true,
       EXISTS (SELECT 1 FROM platform_admins),
       CASE WHEN EXISTS (SELECT 1 FROM platform_admins) THEN now() END;

CREATE FUNCTION platform_admin_bootstrap_state_guard()
RETURNS trigger
LANGUAGE plpgsql
SET search_path FROM CURRENT
AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'platform admin bootstrap state is immutable';
    END IF;

    IF NEW.singleton IS DISTINCT FROM true THEN
        RAISE EXCEPTION 'platform admin bootstrap state must remain a singleton';
    END IF;

    IF OLD.consumed
       AND (NEW.consumed IS DISTINCT FROM true
            OR NEW.consumed_at IS DISTINCT FROM OLD.consumed_at) THEN
        RAISE EXCEPTION 'platform admin bootstrap consumption cannot be reset';
    END IF;

    RETURN NEW;
END;
$$;

CREATE TRIGGER platform_admin_bootstrap_state_immutable
BEFORE UPDATE OR DELETE ON platform_admin_bootstrap_state
FOR EACH ROW EXECUTE FUNCTION platform_admin_bootstrap_state_guard();

-- The database trigger owns the consumed-state transition for every admin
-- insert, including inserts outside the bootstrap service. The service holds
-- the advisory lock and state-row lock, then verifies the transition.
CREATE FUNCTION platform_admin_bootstrap_mark_consumed()
RETURNS trigger
LANGUAGE plpgsql
SET search_path FROM CURRENT
AS $$
BEGIN
    UPDATE platform_admin_bootstrap_state
       SET consumed = true,
           consumed_at = now()
     WHERE singleton = true
       AND consumed = false;

    RETURN NEW;
END;
$$;

CREATE TRIGGER platform_admins_mark_bootstrap_consumed
AFTER INSERT ON platform_admins
FOR EACH ROW EXECUTE FUNCTION platform_admin_bootstrap_mark_consumed();

-- ---------------------------------------------------------------------------
-- Shared, bounded platform-admin login attempt limiter.
--
-- source_hmac is HMAC-SHA-256 over a canonical source address using a
-- deployment-managed key. Raw addresses are never stored here.
-- ---------------------------------------------------------------------------
CREATE TABLE platform_admin_login_attempts (
    key_id           varchar(64)  NOT NULL,
    source_hmac      bytea        NOT NULL,
    window_start     timestamptz  NOT NULL,
    attempt_count    integer      NOT NULL,
    last_attempt_at  timestamptz  NOT NULL,

    CONSTRAINT pk_platform_admin_login_attempts
        PRIMARY KEY (key_id, source_hmac, window_start),

    CONSTRAINT platform_admin_login_attempts_key_id_chk
        CHECK (key_id <> ''),

    CONSTRAINT platform_admin_login_attempts_hmac_len_chk
        CHECK (octet_length(source_hmac) = 32),

    CONSTRAINT platform_admin_login_attempts_count_chk
        CHECK (attempt_count BETWEEN 1 AND 100)
);

COMMENT ON TABLE platform_admin_login_attempts IS
    'Shared fixed-window limiter. Stores keyed HMAC source identifiers only; cleanup is atomic and bounded.';

CREATE INDEX idx_platform_admin_login_attempts_window_start
    ON platform_admin_login_attempts (window_start);

CREATE FUNCTION platform_admin_login_cleanup(p_window_seconds integer DEFAULT 300)
RETURNS bigint
LANGUAGE plpgsql
SET search_path FROM CURRENT
AS $$
DECLARE
    v_cutoff timestamptz;
    v_deleted bigint;
BEGIN
    IF p_window_seconds IS NULL OR p_window_seconds <= 0 THEN
        RAISE EXCEPTION 'invalid limiter window';
    END IF;

    v_cutoff := to_timestamp(
            floor(extract(epoch from now()) / p_window_seconds) * p_window_seconds)
            - make_interval(secs => p_window_seconds);

    DELETE FROM platform_admin_login_attempts
     WHERE window_start < v_cutoff;

    GET DIAGNOSTICS v_deleted = ROW_COUNT;
    RETURN v_deleted;
END;
$$;

-- Atomically reserve one attempt slot. Returns true when permitted, false
-- when throttled or when the global source cap is exhausted. All time and
-- concurrency decisions are made in PostgreSQL.
CREATE FUNCTION platform_admin_login_acquire(
    p_current_key_id text,
    p_current_hmac bytea,
    p_previous_key_id text,
    p_previous_hmac bytea,
    p_window_seconds integer,
    p_max_attempts integer,
    p_max_sources integer
)
RETURNS boolean
LANGUAGE plpgsql
SET search_path FROM CURRENT
AS $$
DECLARE
    v_window timestamptz;
    v_cutoff timestamptz;
    v_source_lock_key bigint;
    v_cap_lock_key bigint;
    v_total integer;
    v_existing boolean;
    v_active_sources bigint;
BEGIN
    IF p_current_key_id IS NULL OR p_current_key_id = ''
       OR p_current_hmac IS NULL OR octet_length(p_current_hmac) <> 32
       OR p_window_seconds IS NULL OR p_window_seconds <= 0
       OR p_max_attempts IS NULL OR p_max_attempts <= 0
       OR p_max_sources IS NULL OR p_max_sources <= 0 THEN
        RAISE EXCEPTION 'invalid limiter request';
    END IF;

    v_source_lock_key := hashtextextended(
        'platform-admin-login-source:'
        || p_current_key_id || ':'
        || encode(p_current_hmac, 'hex') || ':'
        || coalesce(p_previous_key_id || ':' || encode(p_previous_hmac, 'hex'), ''),
        0)::bigint;
    v_cap_lock_key := hashtextextended('platform-admin-login-source-cap', 0)::bigint;

    -- Consistent lock order for every caller: source bucket, then global cap.
    PERFORM pg_advisory_xact_lock(v_source_lock_key);
    PERFORM pg_advisory_xact_lock(v_cap_lock_key);

    v_window := to_timestamp(
            floor(extract(epoch from now()) / p_window_seconds) * p_window_seconds);
    v_cutoff := v_window - make_interval(secs => p_window_seconds);

    DELETE FROM platform_admin_login_attempts
     WHERE window_start < v_cutoff;

    SELECT coalesce(sum(a.attempt_count), 0)
      INTO v_total
      FROM platform_admin_login_attempts a
     WHERE a.window_start = v_window
       AND (
            (a.key_id = p_current_key_id AND a.source_hmac = p_current_hmac)
            OR (
                p_previous_hmac IS NOT NULL
                AND p_previous_key_id IS NOT NULL
                AND p_previous_key_id <> p_current_key_id
                AND a.key_id = p_previous_key_id
                AND a.source_hmac = p_previous_hmac
            )
       );

    IF v_total >= p_max_attempts THEN
        RETURN false;
    END IF;

    SELECT EXISTS (
        SELECT 1
          FROM platform_admin_login_attempts a
         WHERE a.window_start >= v_cutoff
           AND (
                (a.key_id = p_current_key_id AND a.source_hmac = p_current_hmac)
                OR (
                    p_previous_hmac IS NOT NULL
                    AND p_previous_key_id IS NOT NULL
                    AND p_previous_key_id <> p_current_key_id
                    AND a.key_id = p_previous_key_id
                    AND a.source_hmac = p_previous_hmac
                )
           )
    ) INTO v_existing;

    IF NOT v_existing THEN
        SELECT count(DISTINCT a.key_id || ':' || encode(a.source_hmac, 'hex'))
          INTO v_active_sources
          FROM platform_admin_login_attempts a
         WHERE a.window_start >= v_cutoff;

        IF v_active_sources >= p_max_sources THEN
            RETURN false;
        END IF;
    END IF;

    INSERT INTO platform_admin_login_attempts AS t
        (key_id, source_hmac, window_start, attempt_count, last_attempt_at)
    VALUES
        (p_current_key_id, p_current_hmac, v_window, 1, now())
    ON CONFLICT (key_id, source_hmac, window_start) DO UPDATE
       SET attempt_count = t.attempt_count + 1,
           last_attempt_at = now();

    RETURN true;
END;
$$;
