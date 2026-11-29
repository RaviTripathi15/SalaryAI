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

import java.time.Instant;

/** One organization payroll month. Status transitions are explicit and forward-only. */
@Entity
@Table(
        name = "payroll_periods",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_payroll_period_org_year_month",
                columnNames = {"organization_id", "year", "month"}),
        indexes = @Index(
                name = "idx_payroll_period_org_date",
                columnList = "organization_id, year, month"))
public class PayrollPeriod extends AbstractAuditedEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "organization_id",
            nullable = false,
            foreignKey = @ForeignKey(name = "fk_payroll_period_organization"))
    private Organization organization;

    @Column(name = "year", nullable = false)
    private int year;

    @Column(name = "month", nullable = false)
    private int month;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private PayrollStatus status;

    @Column(name = "created_by", nullable = false, length = 255)
    private String createdBy;

    @Column(name = "finalized_at")
    private Instant finalizedAt;

    @Column(name = "finalized_by", length = 255)
    private String finalizedBy;

    @Column(name = "marked_paid_at")
    private Instant markedPaidAt;

    @Column(name = "marked_paid_by", length = 255)
    private String markedPaidBy;

    protected PayrollPeriod() {
        // Required by JPA.
    }

    public PayrollPeriod(Organization organization, int year, int month, String createdBy) {
        this.organization = organization;
        this.year = year;
        this.month = month;
        this.status = PayrollStatus.DRAFT;
        this.createdBy = createdBy;
    }

    public Organization getOrganization() {
        return organization;
    }

    public int getYear() {
        return year;
    }

    public int getMonth() {
        return month;
    }

    public PayrollStatus getStatus() {
        return status;
    }

    public String getCreatedBy() {
        return createdBy;
    }

    public Instant getFinalizedAt() {
        return finalizedAt;
    }

    public String getFinalizedBy() {
        return finalizedBy;
    }

    public Instant getMarkedPaidAt() {
        return markedPaidAt;
    }

    public String getMarkedPaidBy() {
        return markedPaidBy;
    }

    public void markFinalized(String actor, Instant now) {
        if (this.status != PayrollStatus.DRAFT) {
            throw new IllegalStateException("Only draft payroll periods can be finalized.");
        }
        this.status = PayrollStatus.FINALIZED;
        this.finalizedAt = now;
        this.finalizedBy = actor;
    }

    /** Marks the record as paid outside the system; no payment is performed here. */
    public void markPaid(String actor, Instant now) {
        if (this.status != PayrollStatus.FINALIZED) {
            throw new IllegalStateException("Only finalized payroll periods can be marked paid.");
        }
        this.status = PayrollStatus.PAID;
        this.markedPaidAt = now;
        this.markedPaidBy = actor;
    }
}
