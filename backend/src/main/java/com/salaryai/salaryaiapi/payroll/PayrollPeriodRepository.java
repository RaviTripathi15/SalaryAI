package com.salaryai.salaryaiapi.payroll;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Organization-scoped payroll period access. */
public interface PayrollPeriodRepository extends JpaRepository<PayrollPeriod, Long> {

    Optional<PayrollPeriod> findByIdAndOrganizationId(Long id, Long organizationId);

    Optional<PayrollPeriod> findByOrganizationIdAndYearAndMonth(
            Long organizationId, int year, int month);

    Page<PayrollPeriod> findByOrganizationId(Long organizationId, Pageable pageable);

    List<PayrollPeriod> findByOrganizationIdAndStatusIn(
            Long organizationId, Collection<PayrollStatus> statuses);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT p FROM PayrollPeriod p
            WHERE p.organization.id = :organizationId
              AND p.year = :year
              AND p.month = :month
            """)
    Optional<PayrollPeriod> findForUpdate(
            @Param("organizationId") Long organizationId,
            @Param("year") int year,
            @Param("month") int month);

    default PayrollPeriod saveScoped(PayrollPeriod period, Long organizationId) {
        requireOrganization(period, organizationId);
        return save(period);
    }

    private static void requireOrganization(PayrollPeriod period, Long organizationId) {
        Objects.requireNonNull(period, "period must not be null");
        Objects.requireNonNull(organizationId, "organizationId must not be null");
        if (period.getOrganization() == null
                || !organizationId.equals(period.getOrganization().getId())) {
            throw new IllegalStateException(
                    "Payroll period does not belong to the authenticated organization.");
        }
    }
}
