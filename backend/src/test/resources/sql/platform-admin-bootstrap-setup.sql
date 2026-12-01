-- Test-only reconstruction of the V8 database guards after Hibernate's
-- create-drop has rebuilt the isolated test schema. Full V8 SQL is verified by
-- Phase7aSecurityMigrationTest and AttendanceMigrationTest.

CREATE OR REPLACE FUNCTION platform_admin_test_bootstrap_state_guard()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'platform admin bootstrap state is immutable';
    END IF;

    IF OLD.consumed
       AND (NEW.consumed IS DISTINCT FROM true
            OR NEW.consumed_at IS DISTINCT FROM OLD.consumed_at) THEN
        RAISE EXCEPTION 'platform admin bootstrap consumption cannot be reset';
    END IF;

    RETURN NEW;
END;
$$;;;

DROP TRIGGER IF EXISTS platform_admin_bootstrap_state_immutable
    ON platform_admin_bootstrap_state;;;

CREATE TRIGGER platform_admin_bootstrap_state_immutable
BEFORE UPDATE OR DELETE ON platform_admin_bootstrap_state
FOR EACH ROW EXECUTE FUNCTION platform_admin_test_bootstrap_state_guard();;;

CREATE OR REPLACE FUNCTION platform_admin_test_mark_bootstrap_consumed()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    UPDATE platform_admin_bootstrap_state
       SET consumed = true,
           consumed_at = now()
     WHERE singleton = true
       AND consumed = false;

    RETURN NEW;
END;
$$;;;

DROP TRIGGER IF EXISTS platform_admins_mark_bootstrap_consumed
    ON platform_admins;;;

CREATE TRIGGER platform_admins_mark_bootstrap_consumed
AFTER INSERT ON platform_admins
FOR EACH ROW EXECUTE FUNCTION platform_admin_test_mark_bootstrap_consumed();;;

CREATE TABLE IF NOT EXISTS platform_admin_login_attempts (
    key_id          varchar(64) NOT NULL,
    source_hmac     bytea       NOT NULL,
    window_start    timestamptz NOT NULL,
    attempt_count   integer     NOT NULL,
    last_attempt_at timestamptz NOT NULL,
    CONSTRAINT pk_platform_admin_login_attempts_test
        PRIMARY KEY (key_id, source_hmac, window_start),
    CONSTRAINT ck_platform_admin_login_attempts_hmac_len_test
        CHECK (octet_length(source_hmac) = 32),
    CONSTRAINT ck_platform_admin_login_attempts_count_test
        CHECK (attempt_count BETWEEN 1 AND 100)
);;;
