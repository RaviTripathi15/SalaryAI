package com.salaryai.salaryaiapi.payroll;

import com.salaryai.salaryaiapi.organization.Organization;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Append-only snapshot of one earning or deduction used in finalized payroll. */
@Entity
@Table(
        name = "payroll_snapshot_lines",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_payroll_snapshot_record_type_name",
                columnNames = {"payroll_record_id", "line_type", "name"}))
public class PayrollSnapshotLine {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "organization_id",
            nullable = false,
            foreignKey = @ForeignKey(name = "fk_payroll_snapshot_organization"))
    private Organization organization;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "payroll_record_id",
            nullable = false,
            foreignKey = @ForeignKey(name = "fk_payroll_snapshot_record"))
    private PayrollRecord payrollRecord;

    @Enumerated(EnumType.STRING)
    @Column(name = "line_type", nullable = false, length = 20)
    private SalaryComponentType type;

    @Column(name = "name", nullable = false, length = 100)
    private String name;

    @Column(name = "amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    protected PayrollSnapshotLine() {
        // Required by JPA.
    }

    public PayrollSnapshotLine(
            Organization organization, SalaryComponentType type, String name, BigDecimal amount) {
        this.organization = organization;
        this.type = type;
        this.name = name;
        this.amount = amount;
        this.createdAt = LocalDateTime.now();
    }

    public Long getId() {
        return id;
    }

    public Organization getOrganization() {
        return organization;
    }

    public PayrollRecord getPayrollRecord() {
        return payrollRecord;
    }

    public SalaryComponentType getType() {
        return type;
    }

    public String getName() {
        return name;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    void attachTo(PayrollRecord payrollRecord) {
        this.payrollRecord = payrollRecord;
    }
}
