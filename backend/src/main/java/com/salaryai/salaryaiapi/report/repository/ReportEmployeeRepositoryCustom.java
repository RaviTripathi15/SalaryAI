package com.salaryai.salaryaiapi.report.repository;

import com.salaryai.salaryaiapi.employee.Employee;
import com.salaryai.salaryaiapi.employee.EmploymentStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.time.LocalDate;

/**
 * Criteria-based employee report filters. Nullable filters are omitted from the
 * generated predicates instead of being bound as untyped SQL parameters.
 */
public interface ReportEmployeeRepositoryCustom {

    Page<Employee> findWithFilters(
            Long organizationId,
            String searchPattern,
            EmploymentStatus status,
            String department,
            boolean unknownDepartment,
            LocalDate fromDate,
            LocalDate toDate,
            Pageable pageable);
}
