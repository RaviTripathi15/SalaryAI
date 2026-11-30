package com.salaryai.salaryaiapi.report.repository;

import com.salaryai.salaryaiapi.payroll.PayrollPeriod;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Bounded payroll period history queries. */
public interface ReportPayrollPeriodRepository extends JpaRepository<PayrollPeriod, Long> {

    @Query(value = """
            SELECT p FROM PayrollPeriod p
            WHERE p.organization.id = :organizationId
              AND (p.year > :fromYear
                   OR (p.year = :fromYear AND p.month >= :fromMonth))
              AND (p.year < :toYear
                   OR (p.year = :toYear AND p.month <= :toMonth))
            """, countQuery = """
            SELECT COUNT(p) FROM PayrollPeriod p
            WHERE p.organization.id = :organizationId
              AND (p.year > :fromYear
                   OR (p.year = :fromYear AND p.month >= :fromMonth))
              AND (p.year < :toYear
                   OR (p.year = :toYear AND p.month <= :toMonth))
            """)
    Page<PayrollPeriod> findByYearMonthRange(
            @Param("organizationId") Long organizationId,
            @Param("fromYear") int fromYear,
            @Param("fromMonth") int fromMonth,
            @Param("toYear") int toYear,
            @Param("toMonth") int toMonth,
            Pageable pageable);
}
