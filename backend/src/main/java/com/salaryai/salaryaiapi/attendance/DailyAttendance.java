package com.salaryai.salaryaiapi.attendance;

import com.salaryai.salaryaiapi.employee.Employee;
import com.salaryai.salaryaiapi.organization.Organization;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;

/** Authoritative calculated daily attendance state. */
@Entity
@Table(
        name = "daily_attendance",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_daily_attendance_org_employee_date",
                columnNames = {"organization_id", "employee_id", "work_date"}),
        indexes = @Index(
                name = "idx_daily_attendance_org_date_status",
                columnList = "organization_id, work_date, status"))
public class DailyAttendance extends AbstractAuditedEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "organization_id", nullable = false,
            foreignKey = @ForeignKey(name = "fk_daily_attendance_organization"))
    private Organization organization;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "employee_id", nullable = false,
            foreignKey = @ForeignKey(name = "fk_daily_attendance_employee"))
    private Employee employee;

    @Column(name = "work_date", nullable = false)
    private LocalDate workDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private AttendanceStatus status;

    @Column(name = "scheduled_start")
    private Instant scheduledStart;

    @Column(name = "scheduled_end")
    private Instant scheduledEnd;

    @Column(name = "first_check_in")
    private Instant firstCheckIn;

    @Column(name = "last_check_out")
    private Instant lastCheckOut;

    @Column(name = "worked_minutes", nullable = false)
    private int workedMinutes;

    @Column(name = "late_minutes", nullable = false)
    private int lateMinutes;

    @Column(name = "break_minutes", nullable = false)
    private int breakMinutes;

    // Snapshot of the calculation inputs that applied to this work date. Legacy
    // rows can have null values; new rows always capture them.
    @Column(name = "calculation_time_zone_id", length = 64)
    private String calculationTimeZoneId;

    @Column(name = "calculation_grace_minutes")
    private Integer calculationGraceMinutes;

    @Enumerated(EnumType.STRING)
    @Column(name = "calculation_policy", length = 30)
    private CalculationPolicy calculationPolicy;

    @Column(name = "calculation_break_minutes")
    private Integer calculationBreakMinutes;

    @Column(name = "schedule_name", length = 100)
    private String scheduleName;

    @Column(name = "schedule_working_days", length = 64)
    private String scheduleWorkingDays;

    @Column(name = "schedule_start_time")
    private LocalTime scheduleStartTime;

    @Column(name = "schedule_end_time")
    private LocalTime scheduleEndTime;

    @Column(name = "schedule_overnight")
    private Boolean scheduleOvernight;

    protected DailyAttendance() {
        // Required by JPA.
    }

    public DailyAttendance(
            Organization organization,
            Employee employee,
            LocalDate workDate,
            AttendanceStatus status) {

        this.organization = organization;
        this.employee = employee;
        this.workDate = workDate;
        this.status = status;
    }

    public Organization getOrganization() {
        return organization;
    }

    public Employee getEmployee() {
        return employee;
    }

    public LocalDate getWorkDate() {
        return workDate;
    }

    public AttendanceStatus getStatus() {
        return status;
    }

    public Instant getScheduledStart() {
        return scheduledStart;
    }

    public Instant getScheduledEnd() {
        return scheduledEnd;
    }

    public Instant getFirstCheckIn() {
        return firstCheckIn;
    }

    public Instant getLastCheckOut() {
        return lastCheckOut;
    }

    public int getWorkedMinutes() {
        return workedMinutes;
    }

    public int getLateMinutes() {
        return lateMinutes;
    }

    public int getBreakMinutes() {
        return breakMinutes;
    }

    public String getCalculationTimeZoneId() {
        return calculationTimeZoneId;
    }

    public Integer getCalculationGraceMinutes() {
        return calculationGraceMinutes;
    }

    public CalculationPolicy getCalculationPolicy() {
        return calculationPolicy;
    }

    public Integer getCalculationBreakMinutes() {
        return calculationBreakMinutes;
    }

    public String getScheduleName() {
        return scheduleName;
    }

    public String getScheduleWorkingDays() {
        return scheduleWorkingDays;
    }

    public LocalTime getScheduleStartTime() {
        return scheduleStartTime;
    }

    public LocalTime getScheduleEndTime() {
        return scheduleEndTime;
    }

    public Boolean getScheduleOvernight() {
        return scheduleOvernight;
    }

    /** Captures historical calculation inputs once; later configuration changes never overwrite them. */
    public void captureCalculationSnapshot(
            String timeZoneId,
            int gracePeriodMinutes,
            CalculationPolicy policy,
            int breakMinutes,
            String scheduleName,
            String workingDays,
            LocalTime startTime,
            LocalTime endTime,
            boolean overnight) {

        if (this.calculationTimeZoneId == null) {
            this.calculationTimeZoneId = timeZoneId;
        }
        if (this.calculationGraceMinutes == null) {
            this.calculationGraceMinutes = gracePeriodMinutes;
        }
        if (this.calculationPolicy == null) {
            this.calculationPolicy = policy;
        }
        if (this.calculationBreakMinutes == null) {
            this.calculationBreakMinutes = breakMinutes;
        }
        if (this.scheduleName == null) {
            this.scheduleName = scheduleName;
        }
        if (this.scheduleWorkingDays == null) {
            this.scheduleWorkingDays = workingDays;
        }
        if (this.scheduleStartTime == null) {
            this.scheduleStartTime = startTime;
        }
        if (this.scheduleEndTime == null) {
            this.scheduleEndTime = endTime;
        }
        if (this.scheduleOvernight == null) {
            this.scheduleOvernight = overnight;
        }
    }

    public void applyCalculation(
            AttendanceStatus status,
            Instant scheduledStart,
            Instant scheduledEnd,
            Instant firstCheckIn,
            Instant lastCheckOut,
            int workedMinutes,
            int lateMinutes,
            int breakMinutes) {

        this.status = status;
        this.scheduledStart = scheduledStart;
        this.scheduledEnd = scheduledEnd;
        this.firstCheckIn = firstCheckIn;
        this.lastCheckOut = lastCheckOut;
        this.workedMinutes = workedMinutes;
        this.lateMinutes = lateMinutes;
        this.breakMinutes = breakMinutes;
    }
}
