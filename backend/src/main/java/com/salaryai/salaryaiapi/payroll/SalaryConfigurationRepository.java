package com.salaryai.salaryaiapi.payroll;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Organization-scoped salary configuration access. */
public interface SalaryConfigurationRepository
        extends JpaRepository<SalaryConfiguration, Long> {

    Optional<SalaryConfiguration> findByIdAndOrganizationId(Long id, Long organizationId);

    List<SalaryConfiguration> findAllByOrganizationIdAndEmployeeIdOrderByEffectiveFromDesc(
            Long organizationId, Long employeeId);

    Page<SalaryConfiguration> findByOrganizationId(Long organizationId, Pageable pageable);

    Page<SalaryConfiguration> findByOrganizationIdAndEmployeeId(
            Long organizationId, Long employeeId, Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT s FROM SalaryConfiguration s
            WHERE s.organization.id = :organizationId
              AND s.employee.id = :employeeId
              AND s.active = true
              AND s.effectiveFrom <= :to
              AND (s.effectiveTo IS NULL OR s.effectiveTo >= :from)
            ORDER BY s.effectiveFrom ASC, s.id ASC
            """)
    List<SalaryConfiguration> findActiveCoveringForUpdate(
            @Param("organizationId") Long organizationId,
            @Param("employeeId") Long employeeId,
            @Param("from") LocalDate from,
            @Param("to") LocalDate to);

    @Query("""
            SELECT s FROM SalaryConfiguration s
            WHERE s.organization.id = :organizationId
              AND s.employee.id IN :employeeIds
              AND s.active = true
              AND s.effectiveFrom <= :to
              AND (s.effectiveTo IS NULL OR s.effectiveTo >= :from)
            ORDER BY s.employee.id ASC, s.effectiveFrom ASC, s.id ASC
            """)
    List<SalaryConfiguration> findActiveCoveringForEmployees(
            @Param("organizationId") Long organizationId,
            @Param("employeeIds") Collection<Long> employeeIds,
            @Param("from") LocalDate from,
            @Param("to") LocalDate to);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT s FROM SalaryConfiguration s
            WHERE s.organization.id = :organizationId
              AND s.employee.id IN :employeeIds
              AND s.active = true
              AND s.effectiveFrom <= :to
              AND (s.effectiveTo IS NULL OR s.effectiveTo >= :from)
            ORDER BY s.employee.id ASC, s.effectiveFrom ASC, s.id ASC
            """)
    List<SalaryConfiguration> findActiveCoveringForEmployeesForUpdate(
            @Param("organizationId") Long organizationId,
            @Param("employeeIds") Collection<Long> employeeIds,
            @Param("from") LocalDate from,
            @Param("to") LocalDate to);

    @Query("""
            SELECT COUNT(s) FROM SalaryConfiguration s
            WHERE s.organization.id = :organizationId
              AND s.employee.id = :employeeId
              AND s.effectiveFrom <= :newTo
              AND (s.effectiveTo IS NULL OR s.effectiveTo >= :newFrom)
              AND (CAST(:excludeId AS long) IS NULL OR s.id <> :excludeId)
            """)
    long countOverlapping(
            @Param("organizationId") Long organizationId,
            @Param("employeeId") Long employeeId,
            @Param("newFrom") LocalDate newFrom,
            @Param("newTo") LocalDate newTo,
            @Param("excludeId") Long excludeId);

    default SalaryConfiguration saveScoped(
            SalaryConfiguration configuration, Long organizationId) {
        requireOrganization(configuration, organizationId);
        return save(configuration);
    }

    private static void requireOrganization(
            SalaryConfiguration configuration, Long organizationId) {
        Objects.requireNonNull(configuration, "configuration must not be null");
        Objects.requireNonNull(organizationId, "organizationId must not be null");
        if (configuration.getOrganization() == null
                || !organizationId.equals(configuration.getOrganization().getId())) {
            throw new IllegalStateException(
                    "Salary configuration does not belong to the authenticated organization.");
        }
    }
}
