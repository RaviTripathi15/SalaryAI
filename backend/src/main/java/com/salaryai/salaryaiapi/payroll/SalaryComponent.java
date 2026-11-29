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

/** Configured earning or deduction. No statutory meaning is implied. */
@Entity
@Table(
        name = "salary_components",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_salary_component_config_type_name",
                columnNames = {"salary_configuration_id", "component_type", "name"}))
public class SalaryComponent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "organization_id",
            nullable = false,
            foreignKey = @ForeignKey(name = "fk_salary_component_organization"))
    private Organization organization;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "salary_configuration_id",
            nullable = false,
            foreignKey = @ForeignKey(name = "fk_salary_component_configuration"))
    private SalaryConfiguration configuration;

    @Enumerated(EnumType.STRING)
    @Column(name = "component_type", nullable = false, length = 20)
    private SalaryComponentType type;

    @Column(name = "name", nullable = false, length = 100)
    private String name;

    @Column(name = "amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    protected SalaryComponent() {
        // Required by JPA.
    }

    public SalaryComponent(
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

    public SalaryConfiguration getConfiguration() {
        return configuration;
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

    void attachTo(SalaryConfiguration configuration) {
        this.configuration = configuration;
    }
}
