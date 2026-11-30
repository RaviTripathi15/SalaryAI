package com.salaryai.salaryaiapi.report.repository;

import com.salaryai.salaryaiapi.employee.Employee;
import com.salaryai.salaryaiapi.employee.EmploymentStatus;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

/** Read-side employee filters for reports; every query is organization-scoped. */
public interface ReportEmployeeRepository
        extends JpaRepository<Employee, Long>, ReportEmployeeRepositoryCustom {

    @Query("SELECT COUNT(e) FROM Employee e WHERE e.organization.id = :organizationId")
    long countByOrganizationId(@Param("organizationId") Long organizationId);

    @Query("""
            SELECT COUNT(e) FROM Employee e
            WHERE e.organization.id = :organizationId
              AND e.employmentStatus = :status
            """)
    long countByOrganizationIdAndStatus(
            @Param("organizationId") Long organizationId,
            @Param("status") EmploymentStatus status);

    /** Grouped counts, bounded by the supplied pageable to keep results finite. */
    @Query("""
            SELECT e.department AS department,
                   COUNT(e) AS total,
                   SUM(CASE WHEN e.employmentStatus = :activeStatus THEN 1 ELSE 0 END) AS active
            FROM Employee e
            WHERE e.organization.id = :organizationId
            GROUP BY e.department
            ORDER BY e.department
            """)
    List<DepartmentCount> countByDepartment(
            @Param("organizationId") Long organizationId,
            @Param("activeStatus") EmploymentStatus activeStatus,
            Pageable pageable);

    interface DepartmentCount {
        String getDepartment();

        long getTotal();

        long getActive();
    }
}
