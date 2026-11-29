-- Phase 4.1 correctness remediation. Forward-only, additive columns only.
-- Existing rows are left untouched; new attendance rows capture the calculation
-- inputs that applied at the time of calculation so later configuration changes
-- cannot silently rewrite historical attendance.

ALTER TABLE daily_attendance
    ADD COLUMN IF NOT EXISTS calculation_time_zone_id varchar(64),
    ADD COLUMN IF NOT EXISTS calculation_grace_minutes integer,
    ADD COLUMN IF NOT EXISTS calculation_policy varchar(30),
    ADD COLUMN IF NOT EXISTS calculation_break_minutes integer,
    ADD COLUMN IF NOT EXISTS schedule_name varchar(100),
    ADD COLUMN IF NOT EXISTS schedule_working_days varchar(64),
    ADD COLUMN IF NOT EXISTS schedule_start_time time,
    ADD COLUMN IF NOT EXISTS schedule_end_time time,
    ADD COLUMN IF NOT EXISTS schedule_overnight boolean;

ALTER TABLE attendance_corrections
    ADD COLUMN IF NOT EXISTS corrected_worked_minutes integer,
    ADD COLUMN IF NOT EXISTS corrected_late_minutes integer;
