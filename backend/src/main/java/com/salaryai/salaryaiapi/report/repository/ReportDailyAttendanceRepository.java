package com.salaryai.salaryaiapi.report.repository;

import com.salaryai.salaryaiapi.attendance.AttendanceStatus;
import com.salaryai.salaryaiapi.attendance.DailyAttendance;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;

/** Report-only daily attendance reads; employee is fetched in the same query. */
public interface ReportDailyAttendanceRepository extends JpaRepository<DailyAttendance, Long> {

    @Query(value = """
            SELECT d FROM DailyAttendance d
            JOIN FETCH d.employee
            WHERE d.organization.id = :organizationId
              AND (CAST(:employeeId AS long) IS NULL OR d.employee.id = :employeeId)
              AND (CAST(:fromDate AS date) IS NULL OR d.workDate >= :fromDate)
              AND (CAST(:toDate AS date) IS NULL OR d.workDate <= :toDate)
              AND (CAST(:status AS string) IS NULL OR d.status = :status)
            """, countQuery = """
            SELECT COUNT(d) FROM DailyAttendance d
            WHERE d.organization.id = :organizationId
              AND (CAST(:employeeId AS long) IS NULL OR d.employee.id = :employeeId)
              AND (CAST(:fromDate AS date) IS NULL OR d.workDate >= :fromDate)
              AND (CAST(:toDate AS date) IS NULL OR d.workDate <= :toDate)
              AND (CAST(:status AS string) IS NULL OR d.status = :status)
            """)
    Page<DailyAttendance> findWithFilters(
            @Param("organizationId") Long organizationId,
            @Param("employeeId") Long employeeId,
            @Param("fromDate") LocalDate fromDate,
            @Param("toDate") LocalDate toDate,
            @Param("status") AttendanceStatus status,
            Pageable pageable);
}
