package com.salaryai.salaryaiapi.report;

import com.salaryai.salaryaiapi.attendance.AttendanceQueryService;
import com.salaryai.salaryaiapi.attendance.AttendanceQueryService.DerivedAbsence;
import com.salaryai.salaryaiapi.attendance.AttendanceStatus;
import com.salaryai.salaryaiapi.attendance.DailyAttendance;
import com.salaryai.salaryaiapi.attendance.DailyAttendanceRepository;
import com.salaryai.salaryaiapi.attendance.dto.MonthlySummaryResponse;
import com.salaryai.salaryaiapi.attendance.dto.PageResponse;
import com.salaryai.salaryaiapi.employee.Employee;
import com.salaryai.salaryaiapi.employee.EmployeeRepository;
import com.salaryai.salaryaiapi.employee.EmploymentStatus;
import com.salaryai.salaryaiapi.payroll.PayrollPeriod;
import com.salaryai.salaryaiapi.payroll.PayrollPeriodRepository;
import com.salaryai.salaryaiapi.payroll.PayrollRecord;
import com.salaryai.salaryaiapi.payroll.PayrollStatus;
import com.salaryai.salaryaiapi.report.dto.AttendanceDailyReportRow;
import com.salaryai.salaryaiapi.report.dto.AttendanceSummaryResponse;
import com.salaryai.salaryaiapi.report.dto.DepartmentSummaryResponse;
import com.salaryai.salaryaiapi.report.dto.EmployeeReportRow;
import com.salaryai.salaryaiapi.report.dto.EmployeeSummaryResponse;
import com.salaryai.salaryaiapi.report.dto.PayrollComponentReportRow;
import com.salaryai.salaryaiapi.report.dto.PayrollHistoryReportRow;
import com.salaryai.salaryaiapi.report.dto.PayrollRecordReportRow;
import com.salaryai.salaryaiapi.report.dto.PayrollSummaryResponse;
import com.salaryai.salaryaiapi.report.exception.ReportExportTooLargeException;
import com.salaryai.salaryaiapi.report.exception.ReportNotFoundException;
import com.salaryai.salaryaiapi.report.repository.ReportDailyAttendanceRepository;
import com.salaryai.salaryaiapi.report.repository.ReportEmployeeRepository;
import com.salaryai.salaryaiapi.report.repository.ReportPayrollPeriodRepository;
import com.salaryai.salaryaiapi.report.repository.ReportPayrollRecordRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Read-only, tenant-scoped report queries and bounded XLSX generation. */
@Service
@Transactional(readOnly = true)
public class ReportService {

    private static final List<PayrollStatus> SNAPSHOT_STATUSES =
            List.of(PayrollStatus.FINALIZED, PayrollStatus.PAID);
    /** Grouped report results are finite even when a tenant has many departments or lines. */
    private static final int MAX_GROUPED_ROWS = ReportValidator.MAX_LIST_SIZE;

    private final ReportEmployeeRepository reportEmployeeRepository;
    private final EmployeeRepository employeeRepository;
    private final ReportDailyAttendanceRepository reportDailyAttendanceRepository;
    private final DailyAttendanceRepository dailyAttendanceRepository;
    private final AttendanceQueryService attendanceQueryService;
    private final PayrollPeriodRepository payrollPeriodRepository;
    private final ReportPayrollPeriodRepository reportPayrollPeriodRepository;
    private final ReportPayrollRecordRepository reportPayrollRecordRepository;
    private final XlsxReportWriter writer;

    public ReportService(
            ReportEmployeeRepository reportEmployeeRepository,
            EmployeeRepository employeeRepository,
            ReportDailyAttendanceRepository reportDailyAttendanceRepository,
            DailyAttendanceRepository dailyAttendanceRepository,
            AttendanceQueryService attendanceQueryService,
            PayrollPeriodRepository payrollPeriodRepository,
            ReportPayrollPeriodRepository reportPayrollPeriodRepository,
            ReportPayrollRecordRepository reportPayrollRecordRepository,
            XlsxReportWriter writer) {

        this.reportEmployeeRepository = reportEmployeeRepository;
        this.employeeRepository = employeeRepository;
        this.reportDailyAttendanceRepository = reportDailyAttendanceRepository;
        this.dailyAttendanceRepository = dailyAttendanceRepository;
        this.attendanceQueryService = attendanceQueryService;
        this.payrollPeriodRepository = payrollPeriodRepository;
        this.reportPayrollPeriodRepository = reportPayrollPeriodRepository;
        this.reportPayrollRecordRepository = reportPayrollRecordRepository;
        this.writer = writer;
    }

    public EmployeeSummaryResponse employeeSummary(Long organizationId) {
        long total = reportEmployeeRepository.countByOrganizationId(organizationId);
        long active = reportEmployeeRepository.countByOrganizationIdAndStatus(
                organizationId, EmploymentStatus.ACTIVE);
        return new EmployeeSummaryResponse(total, active, total - active);
    }

    public List<DepartmentSummaryResponse> departmentSummary(Long organizationId) {
        Map<String, long[]> grouped = new LinkedHashMap<>();
        for (ReportEmployeeRepository.DepartmentCount row
                : reportEmployeeRepository.countByDepartment(
                        organizationId, EmploymentStatus.ACTIVE,
                        PageRequest.of(0, MAX_GROUPED_ROWS))) {

            String department = ReportValidator.displayDepartment(row.getDepartment());
            long[] counts = grouped.computeIfAbsent(department, key -> new long[2]);
            counts[0] += row.getTotal();
            counts[1] += row.getActive();
        }
        return grouped.entrySet().stream()
                .map(entry -> new DepartmentSummaryResponse(
                        entry.getKey(), entry.getValue()[0], entry.getValue()[1],
                        entry.getValue()[0] - entry.getValue()[1]))
                .toList();
    }

    public PageResponse<EmployeeReportRow> employees(
            Long organizationId,
            String search,
            EmploymentStatus status,
            String department,
            LocalDate fromDate,
            LocalDate toDate,
            int page,
            int size) {

        ReportValidator.page(page, size);
        ReportValidator.dateRange(fromDate, toDate, false);
        EmployeeFilters filters = employeeFilters(
                search, status, department, fromDate, toDate);

        Page<EmployeeReportRow> mapped = reportEmployeeRepository.findWithFilters(
                        organizationId,
                        filters.search(), filters.status(), filters.department(),
                        filters.unknownDepartment(), filters.fromDate(), filters.toDate(),
                        PageRequest.of(page, size, Sort.by(Sort.Direction.ASC, "id")))
                .map(ReportService::toEmployeeRow);

        return toPage(mapped);
    }

    public byte[] exportEmployees(
            Long organizationId,
            String search,
            EmploymentStatus status,
            String department,
            LocalDate fromDate,
            LocalDate toDate) throws IOException {

        ReportValidator.dateRange(fromDate, toDate, false);
        EmployeeFilters filters = employeeFilters(
                search, status, department, fromDate, toDate);
        long total = reportEmployeeRepository.findWithFilters(
                        organizationId,
                        filters.search(), filters.status(), filters.department(),
                        filters.unknownDepartment(), filters.fromDate(), filters.toDate(),
                        PageRequest.of(0, 1))
                .getTotalElements();
        ReportValidator.exportRows(total);

        List<EmployeeReportRow> rows = reportEmployeeRepository.findWithFilters(
                        organizationId,
                        filters.search(), filters.status(), filters.department(),
                        filters.unknownDepartment(), filters.fromDate(), filters.toDate(),
                        PageRequest.of(0, ReportExportTooLargeException.MAX_EXPORT_ROWS,
                                Sort.by(Sort.Direction.ASC, "id")))
                .getContent()
                .stream()
                .map(ReportService::toEmployeeRow)
                .toList();
        return writer.writeEmployees(rows);
    }

    public AttendanceSummaryResponse attendanceSummary(
            Long organizationId,
            LocalDate fromDate,
            LocalDate toDate,
            Long employeeId,
            AttendanceStatus status) {

        ReportValidator.dateRange(fromDate, toDate, false);
        DateWindow window = attendanceWindow(fromDate, toDate);
        requireEmployee(organizationId, employeeId);

        List<DerivedAbsence> derived = deriveAbsences(
                organizationId, employeeId, window);
        Map<AttendanceStatus, Long> counts = fullAttendanceCounts(
                organizationId, employeeId, window, derived);

        // Percentage basis is the complete distribution, never the filtered view.
        long chargeableDays = 0;
        for (Map.Entry<AttendanceStatus, Long> entry : counts.entrySet()) {
            if (entry.getKey() != AttendanceStatus.HOLIDAY
                    && entry.getKey() != AttendanceStatus.WEEK_OFF) {
                chargeableDays += entry.getValue();
            }
        }
        long presentEquivalent = counts.get(AttendanceStatus.PRESENT)
                + counts.get(AttendanceStatus.LATE)
                + counts.get(AttendanceStatus.HALF_DAY);
        BigDecimal percentage = chargeableDays == 0 ? null
                : BigDecimal.valueOf(presentEquivalent)
                        .multiply(BigDecimal.valueOf(100))
                        .divide(BigDecimal.valueOf(chargeableDays), 2, RoundingMode.HALF_UP);

        long unfilteredTotal = counts.values().stream().mapToLong(Long::longValue).sum();
        if (status != null) {
            for (AttendanceStatus value : AttendanceStatus.values()) {
                if (value != status) {
                    counts.put(value, 0L);
                }
            }
        }
        long displayedTotal = status == null ? unfilteredTotal : counts.get(status);

        return new AttendanceSummaryResponse(
                window.fromDate(),
                window.toDate(),
                displayedTotal,
                counts.get(AttendanceStatus.PRESENT),
                counts.get(AttendanceStatus.ABSENT),
                counts.get(AttendanceStatus.LATE),
                counts.get(AttendanceStatus.HALF_DAY),
                counts.get(AttendanceStatus.INCOMPLETE),
                counts.get(AttendanceStatus.ON_LEAVE),
                counts.get(AttendanceStatus.HOLIDAY),
                counts.get(AttendanceStatus.WEEK_OFF),
                percentage,
                status == null ? null : status.name(),
                unfilteredTotal,
                chargeableDays,
                presentEquivalent,
                derived.size());
    }

    public PageResponse<AttendanceDailyReportRow> attendanceDaily(
            Long organizationId,
            LocalDate fromDate,
            LocalDate toDate,
            Long employeeId,
            AttendanceStatus status,
            int page,
            int size) {

        ReportValidator.page(page, size);
        ReportValidator.dateRange(fromDate, toDate, false);
        DateWindow window = attendanceWindow(fromDate, toDate);
        requireEmployee(organizationId, employeeId);

        Page<AttendanceDailyReportRow> mapped = reportDailyAttendanceRepository
                .findWithFilters(
                        organizationId, employeeId, window.fromDate(), window.toDate(), status,
                        PageRequest.of(page, size, Sort.by(Sort.Direction.ASC, "workDate")))
                .map(ReportService::toAttendanceRow);

        return toPage(mapped);
    }

    public MonthlySummaryResponse attendanceMonthly(
            Long organizationId, Long employeeId, int year, int month) {

        ReportValidator.yearMonth(year, month);
        requireEmployee(organizationId, employeeId);
        return attendanceQueryService.monthlySummary(
                organizationId, employeeId, year, month);
    }

    public byte[] exportAttendance(
            Long organizationId,
            LocalDate fromDate,
            LocalDate toDate,
            Long employeeId,
            AttendanceStatus status) throws IOException {

        ReportValidator.dateRange(fromDate, toDate, false);
        DateWindow window = attendanceWindow(fromDate, toDate);
        requireEmployee(organizationId, employeeId);

        long recorded = reportDailyAttendanceRepository.findWithFilters(
                        organizationId, employeeId, window.fromDate(), window.toDate(), status,
                        PageRequest.of(0, 1))
                .getTotalElements();
        List<DerivedAbsence> derived = status == null || status == AttendanceStatus.ABSENT
                ? deriveAbsences(organizationId, employeeId, window) : List.of();
        ReportValidator.exportRows(recorded + derived.size());

        List<AttendanceDailyReportRow> rows = reportDailyAttendanceRepository
                .findWithFilters(
                        organizationId, employeeId, window.fromDate(), window.toDate(), status,
                        PageRequest.of(0, ReportExportTooLargeException.MAX_EXPORT_ROWS,
                                Sort.by(Sort.Direction.ASC, "workDate")))
                .getContent()
                .stream()
                .map(ReportService::toAttendanceRow)
                .collect(java.util.stream.Collectors.toCollection(java.util.ArrayList::new));
        for (DerivedAbsence absence : derived) {
            rows.add(toDerivedAttendanceRow(absence));
        }
        rows.sort(Comparator
                .comparing(AttendanceDailyReportRow::workDate)
                .thenComparing(AttendanceDailyReportRow::employeeCode));
        return writer.writeAttendance(rows);
    }

    public PayrollSummaryResponse payrollSummary(
            Long organizationId, int year, int month) {

        ReportValidator.yearMonth(year, month);
        PayrollPeriod period = payrollPeriodRepository
                .findByOrganizationIdAndYearAndMonth(organizationId, year, month)
                .orElse(null);
        ReportPayrollRecordRepository.PayrollTotals totals =
                reportPayrollRecordRepository.totals(
                        organizationId, year, month, SNAPSHOT_STATUSES);

        // These are record counts only. A draft period is exposed as a period flag.
        Map<String, Long> statusCounts = new LinkedHashMap<>();
        statusCounts.put(PayrollStatus.FINALIZED.name(), 0L);
        statusCounts.put(PayrollStatus.PAID.name(), 0L);
        for (ReportPayrollRecordRepository.PayrollStatusCount row
                : reportPayrollRecordRepository.countByStatus(
                        organizationId, year, month, SNAPSHOT_STATUSES)) {
            statusCounts.put(row.getStatus().name(), row.getTotal());
        }

        return new PayrollSummaryResponse(
                year,
                month,
                period == null ? null : period.getStatus().name(),
                period != null && period.getStatus() == PayrollStatus.DRAFT,
                totals.getEmployeeCount(),
                money(totals.getGrossTotal()),
                money(totals.getDeductionsTotal()),
                money(totals.getNetTotal()),
                statusCounts);
    }

    public PageResponse<PayrollRecordReportRow> payrollRecords(
            Long organizationId, int year, int month, int page, int size) {

        ReportValidator.yearMonth(year, month);
        ReportValidator.page(page, size);
        PayrollPeriod period = payrollPeriodRepository
                .findByOrganizationIdAndYearAndMonth(organizationId, year, month)
                .orElse(null);
        String periodStatus = period == null ? null : period.getStatus().name();

        Page<PayrollRecordReportRow> mapped = reportPayrollRecordRepository
                .findByPeriodWithFilters(
                        organizationId, year, month, SNAPSHOT_STATUSES,
                        PageRequest.of(page, size, Sort.by(Sort.Direction.ASC, "id")))
                .map(record -> toPayrollRow(record, periodStatus));

        return toPage(mapped);
    }

    public List<PayrollComponentReportRow> payrollComponents(
            Long organizationId, int year, int month) {

        ReportValidator.yearMonth(year, month);
        return reportPayrollRecordRepository.aggregateComponents(
                        organizationId, year, month, SNAPSHOT_STATUSES,
                        PageRequest.of(0, MAX_GROUPED_ROWS))
                .stream()
                .map(row -> new PayrollComponentReportRow(
                        row.getType().name(),
                        row.getName(),
                        money(row.getAmount()),
                        row.getLineCount()))
                .sorted(Comparator
                        .comparingInt((PayrollComponentReportRow row) ->
                                "EARNING".equals(row.type()) ? 0 : 1)
                        .thenComparing(PayrollComponentReportRow::name))
                .toList();
    }

    public PageResponse<PayrollHistoryReportRow> payrollHistory(
            Long organizationId,
            int fromYear, int fromMonth,
            int toYear, int toMonth,
            int page, int size) {

        ReportValidator.yearMonthRange(fromYear, fromMonth, toYear, toMonth);
        ReportValidator.page(page, size);

        Page<PayrollPeriod> periods = reportPayrollPeriodRepository
                .findByYearMonthRange(
                        organizationId, fromYear, fromMonth, toYear, toMonth,
                        PageRequest.of(page, size,
                                Sort.by(Sort.Direction.DESC, "year")
                                        .and(Sort.by(Sort.Direction.DESC, "month"))));

        List<Long> periodIds = periods.getContent().stream()
                .map(PayrollPeriod::getId).toList();
        Map<Long, ReportPayrollRecordRepository.PeriodTotals> totalsByPeriod = new HashMap<>();
        if (!periodIds.isEmpty()) {
            for (ReportPayrollRecordRepository.PeriodTotals totals
                    : reportPayrollRecordRepository.totalsByPeriodIds(
                            organizationId, periodIds, SNAPSHOT_STATUSES)) {
                totalsByPeriod.put(totals.getPeriodId(), totals);
            }
        }

        Page<PayrollHistoryReportRow> mapped = periods.map(period -> {
            ReportPayrollRecordRepository.PeriodTotals totals = totalsByPeriod.get(period.getId());
            return new PayrollHistoryReportRow(
                    period.getYear(),
                    period.getMonth(),
                    period.getStatus().name(),
                    totals == null ? 0L : totals.getEmployeeCount(),
                    money(totals == null ? null : totals.getNetTotal()));
        });

        return toPage(mapped);
    }

    public byte[] exportPayroll(Long organizationId, int year, int month)
            throws IOException {

        ReportValidator.yearMonth(year, month);
        PayrollPeriod period = payrollPeriodRepository
                .findByOrganizationIdAndYearAndMonth(organizationId, year, month)
                .orElse(null);
        String periodStatus = period == null ? null : period.getStatus().name();

        long total = reportPayrollRecordRepository.findByPeriodWithFilters(
                        organizationId, year, month, SNAPSHOT_STATUSES,
                        PageRequest.of(0, 1))
                .getTotalElements();
        ReportValidator.exportRows(total);

        List<PayrollRecordReportRow> rows = reportPayrollRecordRepository
                .findByPeriodWithFilters(
                        organizationId, year, month, SNAPSHOT_STATUSES,
                        PageRequest.of(0, ReportExportTooLargeException.MAX_EXPORT_ROWS,
                                Sort.by(Sort.Direction.ASC, "id")))
                .getContent()
                .stream()
                .map(record -> toPayrollRow(record, periodStatus))
                .toList();
        return writer.writePayroll(rows);
    }

    private List<DerivedAbsence> deriveAbsences(
            Long organizationId, Long employeeId, DateWindow window) {

        return attendanceQueryService.deriveAbsences(
                organizationId,
                employeeId == null ? null : List.of(employeeId),
                window.fromDate(), window.toDate());
    }

    private Map<AttendanceStatus, Long> fullAttendanceCounts(
            Long organizationId,
            Long employeeId,
            DateWindow window,
            List<DerivedAbsence> derived) {

        Map<AttendanceStatus, Long> counts = new EnumMap<>(AttendanceStatus.class);
        for (AttendanceStatus value : AttendanceStatus.values()) {
            counts.put(value, 0L);
        }
        for (DailyAttendanceRepository.StatusCount row
                : dailyAttendanceRepository.countByStatus(
                        organizationId, employeeId, window.fromDate(), window.toDate())) {
            counts.put(row.getStatus(), row.getTotal());
        }
        if (!derived.isEmpty()) {
            counts.put(AttendanceStatus.ABSENT,
                    counts.get(AttendanceStatus.ABSENT) + derived.size());
        }
        return counts;
    }

    private static DateWindow attendanceWindow(LocalDate fromDate, LocalDate toDate) {
        LocalDate to;
        if (toDate != null) {
            to = toDate;
        } else if (fromDate != null) {
            to = fromDate.plusDays(ReportValidator.MAX_RANGE_DAYS - 1);
        } else {
            to = LocalDate.now();
        }
        if (to.isAfter(ReportValidator.MAX_DATE)) {
            to = ReportValidator.MAX_DATE;
        }
        LocalDate from = fromDate != null
                ? fromDate : to.minusDays(ReportValidator.MAX_RANGE_DAYS - 1);
        if (from.isBefore(ReportValidator.MIN_DATE)) {
            from = ReportValidator.MIN_DATE;
        }
        return new DateWindow(from, to);
    }

    private EmployeeFilters employeeFilters(
            String search,
            EmploymentStatus status,
            String department,
            LocalDate fromDate,
            LocalDate toDate) {

        boolean unknown = ReportValidator.unknownDepartment(department);
        return new EmployeeFilters(
                ReportValidator.searchPattern(search),
                status,
                unknown ? null : ReportValidator.departmentFilter(department),
                unknown,
                fromDate,
                toDate);
    }

    private void requireEmployee(Long organizationId, Long employeeId) {
        if (employeeId == null) {
            return;
        }
        if (employeeRepository.findByOrganizationIdAndId(organizationId, employeeId).isEmpty()) {
            throw new ReportNotFoundException();
        }
    }

    private static EmployeeReportRow toEmployeeRow(Employee employee) {
        return new EmployeeReportRow(
                employee.getId(),
                employee.getEmployeeCode(),
                employee.getFirstName() + " " + employee.getLastName(),
                employee.getWorkEmail(),
                ReportValidator.displayDepartment(employee.getDepartment()),
                employee.getDesignation(),
                employee.getEmploymentStatus().name(),
                employee.getJoiningDate());
    }

    private static AttendanceDailyReportRow toAttendanceRow(DailyAttendance record) {
        return new AttendanceDailyReportRow(
                record.getWorkDate(),
                record.getEmployee().getEmployeeCode(),
                record.getEmployee().getFirstName() + " " + record.getEmployee().getLastName(),
                record.getStatus().name(),
                record.getWorkedMinutes(),
                record.getLateMinutes(),
                record.getBreakMinutes(),
                record.getCalculationPolicy() == null
                        ? "UNKNOWN" : record.getCalculationPolicy().name());
    }

    private static AttendanceDailyReportRow toDerivedAttendanceRow(DerivedAbsence absence) {
        return new AttendanceDailyReportRow(
                absence.workDate(),
                absence.employeeCode(),
                absence.fullName(),
                AttendanceStatus.ABSENT.name(),
                0, 0, 0, "UNKNOWN");
    }

    private static PayrollRecordReportRow toPayrollRow(
            PayrollRecord record, String payrollPeriodStatus) {

        return new PayrollRecordReportRow(
                record.getEmployeeCode(),
                record.getEmployeeName(),
                record.getStatus().name(),
                money(record.getGrossAmount()),
                money(record.getTotalDeductions()),
                money(record.getNetAmount()),
                record.getCurrency(),
                payrollPeriodStatus == null ? "UNKNOWN" : payrollPeriodStatus);
    }

    private static String money(BigDecimal amount) {
        return amount == null
                ? "0.00" : amount.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    private static <T> PageResponse<T> toPage(Page<T> page) {
        return new PageResponse<>(
                page.getContent(),
                page.getNumber(),
                page.getSize(),
                page.getTotalElements(),
                page.getTotalPages(),
                page.isFirst(),
                page.isLast());
    }

    private record EmployeeFilters(
            String search,
            EmploymentStatus status,
            String department,
            boolean unknownDepartment,
            LocalDate fromDate,
            LocalDate toDate) {
    }

    private record DateWindow(LocalDate fromDate, LocalDate toDate) {
    }
}
