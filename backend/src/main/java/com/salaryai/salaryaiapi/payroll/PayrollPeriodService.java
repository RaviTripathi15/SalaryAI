package com.salaryai.salaryaiapi.payroll;

import com.salaryai.salaryaiapi.attendance.dto.PageResponse;
import com.salaryai.salaryaiapi.organization.OrganizationRepository;
import com.salaryai.salaryaiapi.payroll.dto.PayrollCalculationLineResponse;
import com.salaryai.salaryaiapi.payroll.dto.PayrollEmployeePreviewResponse;
import com.salaryai.salaryaiapi.payroll.dto.PayrollPeriodRequest;
import com.salaryai.salaryaiapi.payroll.dto.PayrollPeriodResponse;
import com.salaryai.salaryaiapi.payroll.dto.PayrollPreviewResponse;
import com.salaryai.salaryaiapi.payroll.dto.PayrollRecordResponse;
import com.salaryai.salaryaiapi.payroll.exception.PayrollConflictException;
import com.salaryai.salaryaiapi.payroll.exception.PayrollNotFoundException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Payroll period preview, finalization, history and payslip operations. */
@Service
@Transactional
public class PayrollPeriodService {

    private static final String STALE_MESSAGE = "Payroll period changed. Please reload and retry.";

    private final PayrollPeriodRepository periodRepository;
    private final PayrollRecordRepository recordRepository;
    private final OrganizationRepository organizationRepository;
    private final PayrollCalculationService calculationService;
    private final PayrollLockRepository lockRepository;

    public PayrollPeriodService(
            PayrollPeriodRepository periodRepository,
            PayrollRecordRepository recordRepository,
            OrganizationRepository organizationRepository,
            PayrollCalculationService calculationService,
            PayrollLockRepository lockRepository) {

        this.periodRepository = periodRepository;
        this.recordRepository = recordRepository;
        this.organizationRepository = organizationRepository;
        this.calculationService = calculationService;
        this.lockRepository = lockRepository;
    }

    @Transactional(readOnly = true)
    public PayrollPreviewResponse preview(
            Long organizationId, PayrollPeriodRequest request) {

        validateRequest(request);
        PayrollCalculationService.PeriodCalculation calculation =
                calculationService.calculate(organizationId, request.year(), request.month());
        return toPreview(calculation);
    }

    public PayrollPeriodResponse finalizePeriod(
            Long organizationId, String actor, PayrollPeriodRequest request) {

        validateRequest(request);
        lockRepository.acquire("payroll-period", organizationId, periodKey(request));

        PayrollPeriod period = periodRepository
                .findByOrganizationIdAndYearAndMonth(
                        organizationId, request.year(), request.month())
                .orElseGet(() -> createPeriod(organizationId, actor, request));

        period = periodRepository.findForUpdate(
                        organizationId, request.year(), request.month())
                .orElseThrow(PayrollNotFoundException::new);

        if (period.getStatus() != PayrollStatus.DRAFT) {
            throw new PayrollConflictException("Payroll period is already finalized.");
        }

        PayrollCalculationService.PeriodCalculation firstPass =
                calculationService.calculate(organizationId, request.year(), request.month());
        for (PayrollCalculationService.EmployeeCalculation employee : firstPass.employees()) {
            lockRepository.acquire(
                    "salary-config", organizationId, employee.employee().getId());
        }
        PayrollCalculationService.PeriodCalculation calculation =
                calculationService.calculate(organizationId, request.year(), request.month());

        YearMonth yearMonth = YearMonth.of(request.year(), request.month());
        if (calculation.attendancePayrollLockThrough() == null
                || calculation.attendancePayrollLockThrough().isBefore(
                        yearMonth.atEndOfMonth())) {
            throw new PayrollConflictException(
                    "Attendance must be payroll locked through the end of the period.");
        }
        if (calculation.hasBlockingErrors()) {
            throw new PayrollConflictException(
                    "Payroll period contains employees with missing or conflicting salary "
                            + "configuration. Review the preview before finalizing.");
        }

        period.markFinalized(actor, Instant.now());
        BigDecimal netTotal = BigDecimal.ZERO.setScale(2);

        for (PayrollCalculationService.EmployeeCalculation item : calculation.employees()) {
            PayrollCalculator.Result result = item.result();
            PayrollRecord record = new PayrollRecord(
                    organizationRepository.getReferenceById(organizationId),
                    period,
                    item.employee(),
                    PayrollStatus.FINALIZED,
                    item.configuration().getCurrency(),
                    PayrollCalculator.FORMULA_VERSION,
                    item.configuration().getId(),
                    item.configuration().getEffectiveFrom(),
                    item.configuration().getEffectiveTo(),
                    calculation.attendancePayrollLockThrough(),
                    result.basicSalary(),
                    item.configuration().getAttendanceUnitsPerMonth(),
                    item.payableUnits(),
                    item.unpaidAbsenceUnits(),
                    result.totalEarnings(),
                    result.grossEarnings(),
                    result.unpaidAbsenceDeduction(),
                    result.totalDeductions(),
                    result.netPayable(),
                    String.join(",", item.warnings()));

            for (PayrollCalculator.Component component : item.earnings()) {
                record.addSnapshotLine(new PayrollSnapshotLine(
                        organizationRepository.getReferenceById(organizationId),
                        SalaryComponentType.EARNING, component.name(), component.amount()));
            }
            for (PayrollCalculator.Component component : item.deductions()) {
                record.addSnapshotLine(new PayrollSnapshotLine(
                        organizationRepository.getReferenceById(organizationId),
                        SalaryComponentType.DEDUCTION, component.name(), component.amount()));
            }

            recordRepository.saveScoped(record, organizationId);
            netTotal = netTotal.add(result.netPayable());
        }

        try {
            periodRepository.saveAndFlush(period);
            recordRepository.flush();
        } catch (OptimisticLockingFailureException exception) {
            throw new PayrollConflictException(STALE_MESSAGE);
        } catch (DataIntegrityViolationException exception) {
            throw new PayrollConflictException(
                    "Payroll period conflicts with an existing record.");
        }

        return PayrollPeriodResponse.from(
                period, calculation.employees().size(), netTotal.setScale(2));
    }

    public PayrollPeriodResponse markPaid(
            Long organizationId, Long periodId, String actor, Long version) {

        lockRepository.acquire("payroll-period", organizationId, periodId);
        PayrollPeriod period = requirePeriod(organizationId, periodId);
        if (version == null || !version.equals(period.getVersion())) {
            throw new PayrollConflictException(STALE_MESSAGE);
        }
        if (period.getStatus() != PayrollStatus.FINALIZED) {
            throw new PayrollConflictException("Only finalized payroll periods can be marked paid.");
        }

        period.markPaid(actor, Instant.now());
        List<PayrollRecord> records =
                recordRepository.findAllByOrganizationIdAndPeriodId(organizationId, periodId);
        for (PayrollRecord record : records) {
            record.markPaid();
            recordRepository.saveScoped(record, organizationId);
        }

        try {
            periodRepository.saveAndFlush(period);
            recordRepository.flush();
        } catch (OptimisticLockingFailureException exception) {
            throw new PayrollConflictException(STALE_MESSAGE);
        }

        return periodResponse(period);
    }

    @Transactional(readOnly = true)
    public PageResponse<PayrollPeriodResponse> history(
            Long organizationId, int page, int size) {

        PayrollValidator.page(page, size);
        PageRequest pageable = PageRequest.of(
                page, size, Sort.by(Sort.Direction.DESC, "year")
                        .and(Sort.by(Sort.Direction.DESC, "month")));
        Page<PayrollPeriodResponse> mapped = periodRepository
                .findByOrganizationId(organizationId, pageable)
                .map(this::periodResponse);

        return new PageResponse<>(
                mapped.getContent(), mapped.getNumber(), mapped.getSize(),
                mapped.getTotalElements(), mapped.getTotalPages(),
                mapped.isFirst(), mapped.isLast());
    }

    @Transactional(readOnly = true)
    public PageResponse<PayrollRecordResponse> records(
            Long organizationId, Long periodId, int page, int size) {

        PayrollValidator.page(page, size);
        requirePeriod(organizationId, periodId);
        PageRequest pageable = PageRequest.of(
                page, size, Sort.by(Sort.Direction.ASC, "employee.employeeCode"));
        Page<PayrollRecordResponse> mapped = recordRepository
                .findByOrganizationIdAndPeriodId(organizationId, periodId, pageable)
                .map(PayrollRecordResponse::from);

        return new PageResponse<>(
                mapped.getContent(), mapped.getNumber(), mapped.getSize(),
                mapped.getTotalElements(), mapped.getTotalPages(),
                mapped.isFirst(), mapped.isLast());
    }

    @Transactional(readOnly = true)
    public PayrollRecordResponse payslip(Long organizationId, Long recordId) {
        if (recordId == null || recordId <= 0) {
            throw new PayrollNotFoundException();
        }
        return PayrollRecordResponse.from(recordRepository
                .findByIdAndOrganizationId(recordId, organizationId)
                .orElseThrow(PayrollNotFoundException::new));
    }

    private PayrollPeriod createPeriod(
            Long organizationId, String actor, PayrollPeriodRequest request) {

        try {
            return periodRepository.saveAndFlush(new PayrollPeriod(
                    organizationRepository.getReferenceById(organizationId),
                    request.year(), request.month(), actor));
        } catch (DataIntegrityViolationException exception) {
            return periodRepository.findByOrganizationIdAndYearAndMonth(
                            organizationId, request.year(), request.month())
                    .orElseThrow(() -> new PayrollConflictException(
                            "Payroll period conflicts with an existing record."));
        }
    }

    private PayrollPeriod requirePeriod(Long organizationId, Long periodId) {
        if (periodId == null || periodId <= 0) {
            throw new PayrollNotFoundException();
        }
        return periodRepository.findByIdAndOrganizationId(periodId, organizationId)
                .orElseThrow(PayrollNotFoundException::new);
    }

    private PayrollPeriodResponse periodResponse(PayrollPeriod period) {
        long count = recordRepository.countByOrganizationIdAndPeriodId(
                period.getOrganization().getId(), period.getId());
        BigDecimal total = recordRepository.sumNetAmount(
                period.getOrganization().getId(), period.getId());
        return PayrollPeriodResponse.from(
                period, (int) count,
                total == null ? BigDecimal.ZERO.setScale(2) : total.setScale(2));
    }

    private static void validateRequest(PayrollPeriodRequest request) {
        if (request == null) {
            throw new com.salaryai.salaryaiapi.payroll.exception.InvalidPayrollRequestException(
                    "Payroll period is required.");
        }
        PayrollValidator.yearMonth(request.year(), request.month());
    }

    private static long periodKey(PayrollPeriodRequest request) {
        return (long) request.year() * 12L + request.month();
    }

    private static PayrollPreviewResponse toPreview(
            PayrollCalculationService.PeriodCalculation calculation) {

        List<PayrollEmployeePreviewResponse> employees = new ArrayList<>();
        for (PayrollCalculationService.EmployeeCalculation item : calculation.employees()) {
            List<PayrollCalculationLineResponse> lines = new ArrayList<>();
            for (PayrollCalculator.Component component : item.earnings()) {
                lines.add(new PayrollCalculationLineResponse(
                        SalaryComponentType.EARNING.name(),
                        component.name(), component.amount()));
            }
            for (PayrollCalculator.Component component : item.deductions()) {
                lines.add(new PayrollCalculationLineResponse(
                        SalaryComponentType.DEDUCTION.name(),
                        component.name(), component.amount()));
            }

            PayrollCalculator.Result result = item.result();
            String currency = item.configuration() == null
                    ? "" : item.configuration().getCurrency();
            int unitsPerMonth = item.configuration() == null
                    ? 0 : item.configuration().getAttendanceUnitsPerMonth();

            employees.add(new PayrollEmployeePreviewResponse(
                    item.employee().getId(),
                    item.employee().getEmployeeCode(),
                    item.employee().getFirstName() + " " + item.employee().getLastName(),
                    item.errors().isEmpty() ? "READY" : "BLOCKED",
                    currency,
                    result.basicSalary(),
                    unitsPerMonth,
                    item.payableUnits(),
                    item.unpaidAbsenceUnits(),
                    result.totalEarnings(),
                    result.grossEarnings(),
                    result.unpaidAbsenceDeduction(),
                    result.totalDeductions(),
                    result.netPayable(),
                    java.util.Map.copyOf(item.statusCounts()),
                    List.copyOf(lines),
                    item.warnings(),
                    item.errors()));
        }

        return new PayrollPreviewResponse(
                calculation.year(),
                calculation.month(),
                PayrollCalculator.FORMULA_VERSION,
                PayrollCalculationService.FORMULA_DESCRIPTION,
                calculation.attendancePayrollLockThrough(),
                calculation.employeeCount(),
                List.copyOf(employees),
                calculation.periodWarnings());
    }
}
