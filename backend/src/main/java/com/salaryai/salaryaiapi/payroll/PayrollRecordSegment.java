package com.salaryai.salaryaiapi.payroll;

import com.salaryai.salaryaiapi.attendance.AbstractAuditedEntity;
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

import java.math.BigDecimal;
import java.time.LocalDate;

/** Immutable audit record of one effective-dated salary slice used in payroll. */
@Entity
@Table(
        name = "payroll_record_segments",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_payroll_record_segment_sequence",
                columnNames = {"payroll_record_id", "sequence"}),
        indexes = @Index(
                name = "idx_payroll_segment_org_record",
                columnList = "organization_id, payroll_record_id"))
public class PayrollRecordSegment extends AbstractAuditedEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "organization_id",
            nullable = false,
            foreignKey = @ForeignKey(name = "fk_payroll_segment_organization"))
    private Organization organization;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "payroll_record_id",
            nullable = false,
            foreignKey = @ForeignKey(name = "fk_payroll_segment_record"))
    private PayrollRecord payrollRecord;

    @Column(name = "sequence", nullable = false)
    private int sequence;

    @Column(name = "segment_from", nullable = false)
    private LocalDate from;

    @Column(name = "segment_to", nullable = false)
    private LocalDate to;

    @Column(name = "salary_configuration_id", nullable = false)
    private Long salaryConfigurationId;

    @Column(name = "salary_configuration_version", nullable = false)
    private long salaryConfigurationVersion;

    @Column(name = "salary_effective_from", nullable = false)
    private LocalDate salaryEffectiveFrom;

    @Column(name = "salary_effective_to")
    private LocalDate salaryEffectiveTo;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(name = "payment_frequency", nullable = false, length = 20)
    private PaymentFrequency paymentFrequency;

    @Column(name = "monthly_basic_salary", nullable = false, precision = 19, scale = 2)
    private BigDecimal monthlyBasicSalary;

    @Column(name = "attendance_units_per_month", nullable = false)
    private int attendanceUnitsPerMonth;

    @Column(name = "chargeable_units", nullable = false, precision = 7, scale = 2)
    private BigDecimal chargeableUnits;

    @Column(name = "payable_units", nullable = false, precision = 7, scale = 2)
    private BigDecimal payableUnits;

    @Column(name = "unpaid_absence_units", nullable = false, precision = 7, scale = 2)
    private BigDecimal unpaidAbsenceUnits;

    @Column(name = "paid_leave_units", nullable = false, precision = 7, scale = 2)
    private BigDecimal paidLeaveUnits;

    @Column(name = "unpaid_leave_units", nullable = false, precision = 7, scale = 2)
    private BigDecimal unpaidLeaveUnits;

    @Column(name = "basic_salary", nullable = false, precision = 19, scale = 2)
    private BigDecimal basicSalary;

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

    @Column(name = "errors", nullable = false, length = 2000)
    private String errors;

    protected PayrollRecordSegment() {
        // Required by JPA.
    }

    public PayrollRecordSegment(
            Organization organization,
            int sequence,
            LocalDate from,
            LocalDate to,
            Long salaryConfigurationId,
            long salaryConfigurationVersion,
            LocalDate salaryEffectiveFrom,
            LocalDate salaryEffectiveTo,
            String currency,
            PaymentFrequency paymentFrequency,
            BigDecimal monthlyBasicSalary,
            int attendanceUnitsPerMonth,
            BigDecimal chargeableUnits,
            BigDecimal payableUnits,
            BigDecimal unpaidAbsenceUnits,
            BigDecimal paidLeaveUnits,
            BigDecimal unpaidLeaveUnits,
            BigDecimal basicSalary,
            BigDecimal totalEarnings,
            BigDecimal grossAmount,
            BigDecimal unpaidAbsenceDeduction,
            BigDecimal totalDeductions,
            BigDecimal netAmount,
            String warnings,
            String errors) {

        this.organization = organization;
        this.sequence = sequence;
        this.from = from;
        this.to = to;
        this.salaryConfigurationId = salaryConfigurationId;
        this.salaryConfigurationVersion = salaryConfigurationVersion;
        this.salaryEffectiveFrom = salaryEffectiveFrom;
        this.salaryEffectiveTo = salaryEffectiveTo;
        this.currency = currency;
        this.paymentFrequency = paymentFrequency;
        this.monthlyBasicSalary = monthlyBasicSalary;
        this.attendanceUnitsPerMonth = attendanceUnitsPerMonth;
        this.chargeableUnits = chargeableUnits;
        this.payableUnits = payableUnits;
        this.unpaidAbsenceUnits = unpaidAbsenceUnits;
        this.paidLeaveUnits = paidLeaveUnits;
        this.unpaidLeaveUnits = unpaidLeaveUnits;
        this.basicSalary = basicSalary;
        this.totalEarnings = totalEarnings;
        this.grossAmount = grossAmount;
        this.unpaidAbsenceDeduction = unpaidAbsenceDeduction;
        this.totalDeductions = totalDeductions;
        this.netAmount = netAmount;
        this.warnings = warnings;
        this.errors = errors;
    }

    public int getSequence() {
        return sequence;
    }

    public LocalDate getFrom() {
        return from;
    }

    public LocalDate getTo() {
        return to;
    }

    public Long getSalaryConfigurationId() {
        return salaryConfigurationId;
    }

    public long getSalaryConfigurationVersion() {
        return salaryConfigurationVersion;
    }

    public LocalDate getSalaryEffectiveFrom() {
        return salaryEffectiveFrom;
    }

    public LocalDate getSalaryEffectiveTo() {
        return salaryEffectiveTo;
    }

    public String getCurrency() {
        return currency;
    }

    public PaymentFrequency getPaymentFrequency() {
        return paymentFrequency;
    }

    public BigDecimal getMonthlyBasicSalary() {
        return monthlyBasicSalary;
    }

    public int getAttendanceUnitsPerMonth() {
        return attendanceUnitsPerMonth;
    }

    public BigDecimal getChargeableUnits() {
        return chargeableUnits;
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

    public BigDecimal getBasicSalary() {
        return basicSalary;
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

    public String getErrors() {
        return errors;
    }

    void attachTo(PayrollRecord payrollRecord) {
        this.payrollRecord = payrollRecord;
    }
}
