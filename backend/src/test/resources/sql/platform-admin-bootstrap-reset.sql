TRUNCATE TABLE platform_admin_login_attempts;;;

ALTER TABLE platform_admins
    DISABLE TRIGGER platform_admins_mark_bootstrap_consumed;;;

TRUNCATE TABLE platform_admins;;;

ALTER TABLE platform_admins
    ENABLE TRIGGER platform_admins_mark_bootstrap_consumed;;;

TRUNCATE TABLE platform_admin_bootstrap_state;;;

INSERT INTO platform_admin_bootstrap_state (singleton, consumed, consumed_at)
VALUES (true, false, NULL);;;
