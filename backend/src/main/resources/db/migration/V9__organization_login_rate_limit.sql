-- Phase 7B forward-only migration.
-- V1-V8 are intentionally untouched.
--
-- Adds a bounded, atomic, PostgreSQL-backed fixed-window limiter for
-- organization sign-in. It deliberately mirrors the V8 platform-admin limiter
-- but uses its own table, SQL functions and advisory-lock namespace so the two
-- populations never share a counter or lock.
--
-- Rollback/compatibility notes:
--   * This migration is additive. It does not alter any existing column,
--     constraint, index or row.
--   * Rolling back the application binary is safe: older code simply never
--     calls the new table or functions.
--   * If the migration itself must be reverted, drop
--     organization_login_acquire, organization_login_cleanup,
--     organization_login_attempts and idx_organization_login_attempts_window_start
--     in that order. No other object depends on them.

-- ---------------------------------------------------------------------------
-- Shared, bounded organization login attempt limiter.
--
-- source_hmac is HMAC-SHA-256 over a canonical source address using the same
-- deployment-managed key material as the platform-admin limiter. Raw addresses
-- are never stored here. The table is intentionally separate from
-- platform_admin_login_attempts so throttling one population cannot throttle
-- the other.
-- ---------------------------------------------------------------------------
CREATE TABLE organization_login_attempts (
    key_id           varchar(64)  NOT NULL,
    source_hmac      bytea        NOT NULL,
    window_start     timestamptz  NOT NULL,
    attempt_count    integer      NOT NULL,
    last_attempt_at  timestamptz  NOT NULL,

    CONSTRAINT pk_organization_login_attempts
        PRIMARY KEY (key_id, source_hmac, window_start),

    CONSTRAINT organization_login_attempts_key_id_chk
        CHECK (key_id <> ''),

    CONSTRAINT organization_login_attempts_hmac_len_chk
        CHECK (octet_length(source_hmac) = 32),

    CONSTRAINT organization_login_attempts_count_chk
        CHECK (attempt_count BETWEEN 1 AND 100)
);

COMMENT ON TABLE organization_login_attempts IS
    'Shared fixed-window organization login limiter. Stores keyed HMAC source identifiers only; cleanup is atomic and bounded.';

CREATE INDEX idx_organization_login_attempts_window_start
    ON organization_login_attempts (window_start);

CREATE FUNCTION organization_login_cleanup(p_window_seconds integer DEFAULT 300)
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

    DELETE FROM organization_login_attempts
     WHERE window_start < v_cutoff;

    GET DIAGNOSTICS v_deleted = ROW_COUNT;
    RETURN v_deleted;
END;
$$;

-- Atomically reserve one organization sign-in attempt slot. Returns true when
-- permitted, false when throttled or when the global source cap is exhausted.
-- All time and concurrency decisions are made in PostgreSQL. The advisory lock
-- namespace is separate from the platform-admin limiter.
CREATE FUNCTION organization_login_acquire(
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
        'organization-login-source:'
        || p_current_key_id || ':'
        || encode(p_current_hmac, 'hex') || ':'
        || coalesce(p_previous_key_id || ':' || encode(p_previous_hmac, 'hex'), ''),
        0)::bigint;
    v_cap_lock_key := hashtextextended('organization-login-source-cap', 0)::bigint;

    -- Consistent lock order for every caller: source bucket, then global cap.
    PERFORM pg_advisory_xact_lock(v_source_lock_key);
    PERFORM pg_advisory_xact_lock(v_cap_lock_key);

    v_window := to_timestamp(
            floor(extract(epoch from now()) / p_window_seconds) * p_window_seconds);
    v_cutoff := v_window - make_interval(secs => p_window_seconds);

    DELETE FROM organization_login_attempts
     WHERE window_start < v_cutoff;

    SELECT coalesce(sum(a.attempt_count), 0)
      INTO v_total
      FROM organization_login_attempts a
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
          FROM organization_login_attempts a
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
          FROM organization_login_attempts a
         WHERE a.window_start >= v_cutoff;

        IF v_active_sources >= p_max_sources THEN
            RETURN false;
        END IF;
    END IF;

    INSERT INTO organization_login_attempts AS t
        (key_id, source_hmac, window_start, attempt_count, last_attempt_at)
    VALUES
        (p_current_key_id, p_current_hmac, v_window, 1, now())
    ON CONFLICT (key_id, source_hmac, window_start) DO UPDATE
       SET attempt_count = t.attempt_count + 1,
           last_attempt_at = now();

    RETURN true;
END;
$$;
