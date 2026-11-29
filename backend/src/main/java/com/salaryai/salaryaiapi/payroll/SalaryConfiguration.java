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

/** Effective-dated salary structure for one employee in one organization. */
@Entity
@Table(
        name = "salary_configurations",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_salary_config_org_employee_from",
                columnNames = {"organization_id", "employee_id", "effective_from"}),
        indexes = @Index(
                name = "idx_salary_config_org_employee",
                columnList = "organization_id, employee_id, effective_from"))
public class SalaryConfiguration extends AbstractAuditedEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "organization_id",
            nullable = false,
            foreignKey = @ForeignKey(name = "fk_salary_config_organization"))
    private Organization organization;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "employee_id",
            nullable = false,
            foreignKey = @ForeignKey(name = "fk_salary_config_employee"))
    private Employee employee;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(name = "payment_frequency", nullable = false, length = 20)
    private PaymentFrequency paymentFrequency;

    @Column(name = "basic_salary", nullable = false, precision = 19, scale = 2)
    private BigDecimal basicSalary;

    @Column(name = "attendance_units_per_month", nullable = false)
    private int attendanceUnitsPerMonth;

    @Column(name = "effective_from", nullable = false)
    private LocalDate effectiveFrom;

    @Column(name = "effective_to")
    private LocalDate effectiveTo;

    @Column(name = "active", nullable = false)
    private boolean active;

    @OneToMany(mappedBy = "configuration", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<SalaryComponent> components = new ArrayList<>();

    protected SalaryConfiguration() {
        // Required by JPA.
    }

    public SalaryConfiguration(
            Organization organization,
            Employee employee,
            String currency,
            PaymentFrequency paymentFrequency,
            BigDecimal basicSalary,
            int attendanceUnitsPerMonth,
            LocalDate effectiveFrom,
            LocalDate effectiveTo,
            boolean active) {

        this.organization = organization;
        this.employee = employee;
        this.currency = currency;
        this.paymentFrequency = paymentFrequency;
        this.basicSalary = basicSalary;
        this.attendanceUnitsPerMonth = attendanceUnitsPerMonth;
        this.effectiveFrom = effectiveFrom;
        this.effectiveTo = effectiveTo;
        this.active = active;
    }

    public Organization getOrganization() {
        return organization;
    }

    public Employee getEmployee() {
        return employee;
    }

    public String getCurrency() {
        return currency;
    }

    public PaymentFrequency getPaymentFrequency() {
        return paymentFrequency;
    }

    public BigDecimal getBasicSalary() {
        return basicSalary;
    }

    public int getAttendanceUnitsPerMonth() {
        return attendanceUnitsPerMonth;
    }

    public LocalDate getEffectiveFrom() {
        return effectiveFrom;
    }

    public LocalDate getEffectiveTo() {
        return effectiveTo;
    }

    public boolean isActive() {
        return active;
    }

    public List<SalaryComponent> getComponents() {
        return List.copyOf(components);
    }

    public void update(
            String currency,
            PaymentFrequency paymentFrequency,
            BigDecimal basicSalary,
            int attendanceUnitsPerMonth,
            LocalDate effectiveFrom,
            LocalDate effectiveTo,
            boolean active) {

        this.currency = currency;
        this.paymentFrequency = paymentFrequency;
        this.basicSalary = basicSalary;
        this.attendanceUnitsPerMonth = attendanceUnitsPerMonth;
        this.effectiveFrom = effectiveFrom;
        this.effectiveTo = effectiveTo;
        this.active = active;
    }

    public void replaceComponents(List<SalaryComponent> replacements) {
        components.clear();
        for (SalaryComponent component : replacements) {
            component.attachTo(this);
            components.add(component);
        }
    }

    public void deactivate() {
        this.active = false;
    }
}
