package com.salaryai.salaryaiapi.report.repository;

import com.salaryai.salaryaiapi.payroll.PayrollRecord;
import com.salaryai.salaryaiapi.payroll.PayrollStatus;
import com.salaryai.salaryaiapi.payroll.SalaryComponentType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;

/** Read-only payroll snapshot queries for reports. */
public interface ReportPayrollRecordRepository extends JpaRepository<PayrollRecord, Long> {

    @Query("""
            SELECT COUNT(r) AS employeeCount,
                   COALESCE(SUM(r.grossAmount), 0) AS grossTotal,
                   COALESCE(SUM(r.totalDeductions), 0) AS deductionsTotal,
                   COALESCE(SUM(r.netAmount), 0) AS netTotal
            FROM PayrollRecord r
            WHERE r.organization.id = :organizationId
              AND r.period.year = :year
              AND r.period.month = :month
              AND r.status IN :statuses
            """)
    PayrollTotals totals(
            @Param("organizationId") Long organizationId,
            @Param("year") int year,
            @Param("month") int month,
            @Param("statuses") Collection<PayrollStatus> statuses);

    @Query("""
            SELECT r.status AS status, COUNT(r) AS total
            FROM PayrollRecord r
            WHERE r.organization.id = :organizationId
              AND r.period.year = :year
              AND r.period.month = :month
              AND r.status IN :statuses
            GROUP BY r.status
            """)
    List<PayrollStatusCount> countByStatus(
            @Param("organizationId") Long organizationId,
            @Param("year") int year,
            @Param("month") int month,
            @Param("statuses") Collection<PayrollStatus> statuses);

    @Query(value = """
            SELECT r FROM PayrollRecord r
            WHERE r.organization.id = :organizationId
              AND r.period.year = :year
              AND r.period.month = :month
              AND r.status IN :statuses
            """, countQuery = """
            SELECT COUNT(r) FROM PayrollRecord r
            WHERE r.organization.id = :organizationId
              AND r.period.year = :year
              AND r.period.month = :month
              AND r.status IN :statuses
            """)
    Page<PayrollRecord> findByPeriodWithFilters(
            @Param("organizationId") Long organizationId,
            @Param("year") int year,
            @Param("month") int month,
            @Param("statuses") Collection<PayrollStatus> statuses,
            Pageable pageable);

    @Query("""
            SELECT line.type AS type, line.name AS name,
                   COALESCE(SUM(line.amount), 0) AS amount,
                   COUNT(line) AS lineCount
            FROM PayrollSnapshotLine line
            WHERE line.organization.id = :organizationId
              AND line.payrollRecord.period.year = :year
              AND line.payrollRecord.period.month = :month
              AND line.payrollRecord.status IN :statuses
            GROUP BY line.type, line.name
            ORDER BY line.type, line.name
            """)
    List<PayrollComponentAggregate> aggregateComponents(
            @Param("organizationId") Long organizationId,
            @Param("year") int year,
            @Param("month") int month,
            @Param("statuses") Collection<PayrollStatus> statuses,
            Pageable pageable);

    /** One grouped query replaces a totals lookup per page row. */
    @Query("""
            SELECT r.period.id AS periodId,
                   COUNT(r) AS employeeCount,
                   COALESCE(SUM(r.netAmount), 0) AS netTotal
            FROM PayrollRecord r
            WHERE r.organization.id = :organizationId
              AND r.period.id IN :periodIds
              AND r.status IN :statuses
            GROUP BY r.period.id
            """)
    List<PeriodTotals> totalsByPeriodIds(
            @Param("organizationId") Long organizationId,
            @Param("periodIds") Collection<Long> periodIds,
            @Param("statuses") Collection<PayrollStatus> statuses);

    interface PayrollTotals {
        long getEmployeeCount();

        BigDecimal getGrossTotal();

        BigDecimal getDeductionsTotal();

        BigDecimal getNetTotal();
    }

    interface PayrollStatusCount {
        PayrollStatus getStatus();

        long getTotal();
    }

    interface PayrollComponentAggregate {
        SalaryComponentType getType();

        String getName();

        BigDecimal getAmount();

        long getLineCount();
    }

    interface PeriodTotals {
        Long getPeriodId();

        long getEmployeeCount();

        BigDecimal getNetTotal();
    }
}
