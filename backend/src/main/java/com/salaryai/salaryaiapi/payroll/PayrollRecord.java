package com.salaryai.salaryaiapi.payroll;

import com.salaryai.salaryaiapi.attendance.AbstractAuditedEntity;
import com.salaryai.salaryaiapi.employee.Employee;
import com.salaryai.salaryaiapi.organization.Organization;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** Immutable finalized calculation snapshot for one employee and payroll month. */
@Entity
@Table(
        name = "payroll_records",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_payroll_record_org_period_employee",
                columnNames = {"organization_id", "payroll_period_id", "employee_id"}),
        indexes = @Index(
                name = "idx_payroll_record_org_period",
                columnList = "organization_id, payroll_period_id"))
public class PayrollRecord extends AbstractAuditedEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "organization_id",
            nullable = false,
            foreignKey = @ForeignKey(name = "fk_payroll_record_organization"))
    private Organization organization;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "payroll_period_id",
            nullable = false,
            foreignKey = @ForeignKey(name = "fk_payroll_record_period"))
    private PayrollPeriod period;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "employee_id",
            nullable = false,
            foreignKey = @ForeignKey(name = "fk_payroll_record_employee"))
    private Employee employee;

    @Column(name = "employee_code", nullable = false, length = 50)
    private String employeeCode;

    @Column(name = "employee_name", nullable = false, length = 250)
    private String employeeName;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private PayrollStatus status;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Column(name = "formula_version", nullable = false, length = 20)
    private String formulaVersion;

    @Column(name = "salary_configuration_id", nullable = false)
    private Long salaryConfigurationId;

    @Column(name = "salary_effective_from", nullable = false)
    private LocalDate salaryEffectiveFrom;

    @Column(name = "salary_effective_to")
    private LocalDate salaryEffectiveTo;

    @Column(name = "attendance_payroll_lock_through")
    private LocalDate attendancePayrollLockThrough;

    @Column(name = "basic_salary", nullable = false, precision = 19, scale = 2)
    private BigDecimal basicSalary;

    @Column(name = "attendance_units_per_month", nullable = false)
    private int attendanceUnitsPerMonth;

    @Column(name = "payable_units", nullable = false, precision = 7, scale = 2)
    private BigDecimal payableUnits;

    @Column(name = "unpaid_absence_units", nullable = false, precision = 7, scale = 2)
    private BigDecimal unpaidAbsenceUnits;

    @Column(name = "paid_leave_units", nullable = false, precision = 7, scale = 2)
    private BigDecimal paidLeaveUnits;

    @Column(name = "unpaid_leave_units", nullable = false, precision = 7, scale = 2)
    private BigDecimal unpaidLeaveUnits;

    @Column(name = "total_earnings", nullable = false, precision = 19, scale = 2)
    private BigDecimal totalEarnings;

    @Column(name = "gross_amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal grossAmount;

    @Column(name = "unpaid_absence_deduction", nullable = false, precision = 19, scale = 2)
    private BigDecimal unpaidAbsenceDeduction;

    @Column(name = "total_deductions", nullable = false, precision = 19, scale = 2)
    private BigDecimal totalDeductions;

    @Column(name = "net_amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal netAmount;

    @Column(name = "warnings", nullable = false, length = 2000)
    private String warnings;

    @OneToMany(mappedBy = "payrollRecord", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<PayrollSnapshotLine> snapshotLines = new ArrayList<>();

    @OneToMany(mappedBy = "payrollRecord", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<PayrollRecordSegment> segments = new ArrayList<>();

    protected PayrollRecord() {
        // Required by JPA.
    }

    public PayrollRecord(
            Organization organization,
            PayrollPeriod period,
            Employee employee,
            String employeeCode,
            String employeeName,
            PayrollStatus status,
            String currency,
            String formulaVersion,
            Long salaryConfigurationId,
            LocalDate salaryEffectiveFrom,
            LocalDate salaryEffectiveTo,
            LocalDate attendancePayrollLockThrough,
            BigDecimal basicSalary,
            int attendanceUnitsPerMonth,
            BigDecimal payableUnits,
            BigDecimal unpaidAbsenceUnits,
            BigDecimal paidLeaveUnits,
            BigDecimal unpaidLeaveUnits,
            BigDecimal totalEarnings,
            BigDecimal grossAmount,
            BigDecimal unpaidAbsenceDeduction,
            BigDecimal totalDeductions,
            BigDecimal netAmount,
            String warnings) {

        this.organization = organization;
        this.period = period;
        this.employee = employee;
        this.employeeCode = employeeCode;
        this.employeeName = employeeName;
        this.status = status;
        this.currency = currency;
        this.formulaVersion = formulaVersion;
        this.salaryConfigurationId = salaryConfigurationId;
        this.salaryEffectiveFrom = salaryEffectiveFrom;
        this.salaryEffectiveTo = salaryEffectiveTo;
        this.attendancePayrollLockThrough = attendancePayrollLockThrough;
        this.basicSalary = basicSalary;
        this.attendanceUnitsPerMonth = attendanceUnitsPerMonth;
        this.payableUnits = payableUnits;
        this.unpaidAbsenceUnits = unpaidAbsenceUnits;
        this.paidLeaveUnits = paidLeaveUnits;
        this.unpaidLeaveUnits = unpaidLeaveUnits;
        this.totalEarnings = totalEarnings;
        this.grossAmount = grossAmount;
        this.unpaidAbsenceDeduction = unpaidAbsenceDeduction;
        this.totalDeductions = totalDeductions;
        this.netAmount = netAmount;
        this.warnings = warnings;
    }

    public Organization getOrganization() {
        return organization;
    }

    public PayrollPeriod getPeriod() {
        return period;
    }

    public Employee getEmployee() {
        return employee;
    }

    public String getEmployeeCode() {
        return employeeCode;
    }

    public String getEmployeeName() {
        return employeeName;
    }

    public PayrollStatus getStatus() {
        return status;
    }

    public String getCurrency() {
        return currency;
    }

    public String getFormulaVersion() {
        return formulaVersion;
    }

    public Long getSalaryConfigurationId() {
        return salaryConfigurationId;
    }

    public LocalDate getSalaryEffectiveFrom() {
        return salaryEffectiveFrom;
    }

    public LocalDate getSalaryEffectiveTo() {
        return salaryEffectiveTo;
    }

    public LocalDate getAttendancePayrollLockThrough() {
        return attendancePayrollLockThrough;
    }

    public BigDecimal getBasicSalary() {
        return basicSalary;
    }

    public int getAttendanceUnitsPerMonth() {
        return attendanceUnitsPerMonth;
    }

    public BigDecimal getPayableUnits() {
        return payableUnits;
    }

    public BigDecimal getUnpaidAbsenceUnits() {
        return unpaidAbsenceUnits;
    }

    public BigDecimal getPaidLeaveUnits() {
        return paidLeaveUnits;
    }

    public BigDecimal getUnpaidLeaveUnits() {
        return unpaidLeaveUnits;
    }

    public BigDecimal getTotalEarnings() {
        return totalEarnings;
    }

    public BigDecimal getGrossAmount() {
        return grossAmount;
    }

    public BigDecimal getUnpaidAbsenceDeduction() {
        return unpaidAbsenceDeduction;
    }

    public BigDecimal getTotalDeductions() {
        return totalDeductions;
    }

    public BigDecimal getNetAmount() {
        return netAmount;
    }

    public String getWarnings() {
        return warnings;
    }

    public List<PayrollSnapshotLine> getSnapshotLines() {
        return List.copyOf(snapshotLines);
    }

    public List<PayrollRecordSegment> getSegments() {
        return List.copyOf(segments);
    }

    public void addSnapshotLine(PayrollSnapshotLine line) {
        line.attachTo(this);
        snapshotLines.add(line);
    }

    public void addSegment(PayrollRecordSegment segment) {
        segment.attachTo(this);
        segments.add(segment);
    }

    public void markPaid() {
        if (this.status != PayrollStatus.FINALIZED) {
            throw new IllegalStateException("Only finalized payroll records can be marked paid.");
        }
        this.status = PayrollStatus.PAID;
    }
}
