package com.salaryai.salaryaiapi.payroll;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Organization-scoped finalized payroll record access. */
public interface PayrollRecordRepository extends JpaRepository<PayrollRecord, Long> {

    Optional<PayrollRecord> findByIdAndOrganizationId(Long id, Long organizationId);

    Optional<PayrollRecord> findByOrganizationIdAndPeriodIdAndEmployeeId(
            Long organizationId, Long periodId, Long employeeId);

    List<PayrollRecord> findAllByOrganizationIdAndPeriodId(Long organizationId, Long periodId);

    Page<PayrollRecord> findByOrganizationIdAndPeriodId(
            Long organizationId, Long periodId, Pageable pageable);

    long countByOrganizationIdAndPeriodId(Long organizationId, Long periodId);

    boolean existsByOrganizationIdAndSalaryConfigurationIdAndStatusIn(
            Long organizationId,
            Long salaryConfigurationId,
            Collection<PayrollStatus> statuses);

    @Query("""
            SELECT COUNT(segment) > 0 FROM PayrollRecordSegment segment
            WHERE segment.organization.id = :organizationId
              AND segment.salaryConfigurationId = :salaryConfigurationId
              AND segment.payrollRecord.status IN :statuses
            """)
    boolean existsFinalizedSegmentByConfigurationId(
            @Param("organizationId") Long organizationId,
            @Param("salaryConfigurationId") Long salaryConfigurationId,
            @Param("statuses") Collection<PayrollStatus> statuses);

    @Query("""
            SELECT COALESCE(SUM(r.netAmount), 0) FROM PayrollRecord r
            WHERE r.organization.id = :organizationId
              AND r.period.id = :periodId
            """)
    BigDecimal sumNetAmount(
            @Param("organizationId") Long organizationId,
            @Param("periodId") Long periodId);

    default PayrollRecord saveScoped(PayrollRecord record, Long organizationId) {
        requireOrganization(record, organizationId);
        return save(record);
    }

    private static void requireOrganization(PayrollRecord record, Long organizationId) {
        Objects.requireNonNull(record, "record must not be null");
        Objects.requireNonNull(organizationId, "organizationId must not be null");
        if (record.getOrganization() == null
                || !organizationId.equals(record.getOrganization().getId())) {
            throw new IllegalStateException(
                    "Payroll record does not belong to the authenticated organization.");
        }
    }
}
