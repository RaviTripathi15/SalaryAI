-- Phase 6 reporting and organization profile support. Forward-only and
-- additive: no earlier migration is amended and no existing data is rewritten.
-- Index names are stable so this migration is safe to re-apply on a schema
-- where an equivalent index already exists.

ALTER TABLE organizations
    ADD COLUMN IF NOT EXISTS version bigint NOT NULL DEFAULT 0;

CREATE INDEX IF NOT EXISTS idx_attendance_events_org_date_employee_time
    ON attendance_events (organization_id, work_date, employee_id, occurred_at);

CREATE INDEX IF NOT EXISTS idx_payroll_records_org_employee_period
    ON payroll_records (organization_id, employee_id, payroll_period_id);

CREATE INDEX IF NOT EXISTS idx_payroll_records_org_config_status
    ON payroll_records (organization_id, salary_configuration_id, status);

CREATE INDEX IF NOT EXISTS idx_payroll_segments_org_config
    ON payroll_record_segments (organization_id, salary_configuration_id);

CREATE INDEX IF NOT EXISTS idx_payroll_snapshot_lines_org_record
    ON payroll_snapshot_lines (organization_id, payroll_record_id);
