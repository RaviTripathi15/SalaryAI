package com.salaryai.salaryaiapi.attendance;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/** Immutable, organization-scoped attendance event access. */
public interface AttendanceEventRepository extends JpaRepository<AttendanceEvent, Long> {

    Optional<AttendanceEvent> findByIdAndOrganizationId(Long id, Long organizationId);

    Optional<AttendanceEvent> findByOrganizationIdAndIdempotencyKey(
            Long organizationId, String idempotencyKey);

    /** Serializes punch processing for one employee inside the current transaction. */
    @Query(value = "SELECT pg_advisory_xact_lock(:lockKey)", nativeQuery = true)
    void acquirePunchLock(@Param("lockKey") long lockKey);

    /** Tenant- and subject-namespaced transaction lock for configuration changes. */
    @Query(value = "SELECT pg_advisory_xact_lock(:tenantKey, :subjectKey)", nativeQuery = true)
    void acquireScopedLock(
            @Param("tenantKey") int tenantKey, @Param("subjectKey") int subjectKey);

    List<AttendanceEvent> findByOrganizationIdAndEmployeeIdAndWorkDateOrderByOccurredAtAsc(
            Long organizationId, Long employeeId, LocalDate workDate);

    @Query(value = """
            SELECT e FROM AttendanceEvent e
            WHERE e.organization.id = :organizationId
              AND (CAST(:employeeId AS long) IS NULL OR e.employee.id = :employeeId)
              AND (CAST(:fromDate AS date) IS NULL OR e.workDate >= :fromDate)
              AND (CAST(:toDate AS date) IS NULL OR e.workDate <= :toDate)
            """, countQuery = """
            SELECT COUNT(e) FROM AttendanceEvent e
            WHERE e.organization.id = :organizationId
              AND (CAST(:employeeId AS long) IS NULL OR e.employee.id = :employeeId)
              AND (CAST(:fromDate AS date) IS NULL OR e.workDate >= :fromDate)
              AND (CAST(:toDate AS date) IS NULL OR e.workDate <= :toDate)
            """)
    Page<AttendanceEvent> findByOrganizationIdWithFilters(
            @Param("organizationId") Long organizationId,
            @Param("employeeId") Long employeeId,
            @Param("fromDate") LocalDate fromDate,
            @Param("toDate") LocalDate toDate,
            Pageable pageable);
}
