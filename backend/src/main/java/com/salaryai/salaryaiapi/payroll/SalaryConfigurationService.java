package com.salaryai.salaryaiapi.payroll;

import com.salaryai.salaryaiapi.attendance.dto.PageResponse;
import com.salaryai.salaryaiapi.employee.Employee;
import com.salaryai.salaryaiapi.employee.EmployeeRepository;
import com.salaryai.salaryaiapi.organization.OrganizationRepository;
import com.salaryai.salaryaiapi.payroll.dto.SalaryComponentRequest;
import com.salaryai.salaryaiapi.payroll.dto.SalaryComponentResponse;
import com.salaryai.salaryaiapi.payroll.dto.SalaryConfigurationRequest;
import com.salaryai.salaryaiapi.payroll.dto.SalaryConfigurationResponse;
import com.salaryai.salaryaiapi.payroll.dto.SalaryConfigurationUpdateRequest;
import com.salaryai.salaryaiapi.payroll.exception.InvalidPayrollRequestException;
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
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/** Tenant-scoped effective-dated salary configuration management. */
@Service
@Transactional
public class SalaryConfigurationService {

    private static final int MAX_COMPONENTS = 50;
    private static final String STALE_MESSAGE = "Salary configuration changed. Please reload and retry.";

    private final SalaryConfigurationRepository configurationRepository;
    private final EmployeeRepository employeeRepository;
    private final OrganizationRepository organizationRepository;
    private final PayrollLockRepository lockRepository;

    public SalaryConfigurationService(
            SalaryConfigurationRepository configurationRepository,
            EmployeeRepository employeeRepository,
            OrganizationRepository organizationRepository,
            PayrollLockRepository lockRepository) {

        this.configurationRepository = configurationRepository;
        this.employeeRepository = employeeRepository;
        this.organizationRepository = organizationRepository;
        this.lockRepository = lockRepository;
    }

    public SalaryConfigurationResponse create(
            Long organizationId, SalaryConfigurationRequest request) {

        if (request == null || request.employeeId() == null) {
            throw new InvalidPayrollRequestException("Employee is required.");
        }
        Employee employee = employeeRepository
                .findByOrganizationIdAndId(organizationId, request.employeeId())
                .orElseThrow(PayrollNotFoundException::new);

        lockRepository.acquire("salary-config", organizationId, employee.getId());

        ValidatedValues values = validate(
                request.currency(), request.paymentFrequency(), request.basicSalary(),
                request.attendanceUnitsPerMonth(), request.effectiveFrom(),
                request.effectiveTo(), request.components());

        requireNoOverlap(
                organizationId, employee.getId(), values.effectiveFrom(), values.effectiveTo(), null);

        SalaryConfiguration configuration = new SalaryConfiguration(
                organizationRepository.getReferenceById(organizationId),
                employee,
                values.currency(),
                values.paymentFrequency(),
                values.basicSalary(),
                values.attendanceUnitsPerMonth(),
                values.effectiveFrom(),
                values.effectiveTo(),
                true);
        configuration.replaceComponents(buildComponents(organizationId, values.components()));

        return SalaryConfigurationResponse.from(flush(
                () -> configurationRepository.saveScoped(configuration, organizationId)));
    }

    public SalaryConfigurationResponse update(
            Long organizationId, Long configurationId, SalaryConfigurationUpdateRequest request) {

        if (request == null) {
            throw new InvalidPayrollRequestException("Salary configuration details are required.");
        }
        SalaryConfiguration configuration = requireConfiguration(
                organizationId, configurationId);

        lockRepository.acquire(
                "salary-config", organizationId, configuration.getEmployee().getId());

        if (request.version() == null
                || !request.version().equals(configuration.getVersion())) {
            throw new PayrollConflictException(STALE_MESSAGE);
        }

        ValidatedValues values = validate(
                request.currency(), request.paymentFrequency(), request.basicSalary(),
                request.attendanceUnitsPerMonth(), request.effectiveFrom(),
                request.effectiveTo(), request.components());

        requireNoOverlap(
                organizationId, configuration.getEmployee().getId(),
                values.effectiveFrom(), values.effectiveTo(), configuration.getId());

        configuration.update(
                values.currency(),
                values.paymentFrequency(),
                values.basicSalary(),
                values.attendanceUnitsPerMonth(),
                values.effectiveFrom(),
                values.effectiveTo(),
                true);
        configuration.replaceComponents(buildComponents(organizationId, values.components()));

        return SalaryConfigurationResponse.from(flush(
                () -> configurationRepository.saveScoped(configuration, organizationId)));
    }

    public SalaryConfigurationResponse deactivate(
            Long organizationId, Long configurationId, Long version) {

        SalaryConfiguration configuration = requireConfiguration(
                organizationId, configurationId);

        lockRepository.acquire(
                "salary-config", organizationId, configuration.getEmployee().getId());

        if (version == null || !version.equals(configuration.getVersion())) {
            throw new PayrollConflictException(STALE_MESSAGE);
        }
        configuration.deactivate();
        return SalaryConfigurationResponse.from(flush(
                () -> configurationRepository.saveScoped(configuration, organizationId)));
    }

    @Transactional(readOnly = true)
    public PageResponse<SalaryConfigurationResponse> list(
            Long organizationId, Long employeeId, int page, int size) {

        PayrollValidator.page(page, size);
        if (employeeId != null) {
            employeeRepository.findByOrganizationIdAndId(organizationId, employeeId)
                    .orElseThrow(PayrollNotFoundException::new);
        }
        PageRequest pageable = PageRequest.of(
                page, size, Sort.by(Sort.Direction.DESC, "effectiveFrom")
                        .and(Sort.by(Sort.Direction.DESC, "id")));

        Page<SalaryConfigurationResponse> mapped = (employeeId == null
                ? configurationRepository.findByOrganizationId(organizationId, pageable)
                : configurationRepository.findByOrganizationIdAndEmployeeId(
                        organizationId, employeeId, pageable))
                .map(SalaryConfigurationResponse::from);

        return new PageResponse<>(
                mapped.getContent(), mapped.getNumber(), mapped.getSize(),
                mapped.getTotalElements(), mapped.getTotalPages(),
                mapped.isFirst(), mapped.isLast());
    }

    @Transactional(readOnly = true)
    public SalaryConfigurationResponse get(
            Long organizationId, Long configurationId) {

        return SalaryConfigurationResponse.from(requireConfiguration(
                organizationId, configurationId));
    }

    private SalaryConfiguration requireConfiguration(
            Long organizationId, Long configurationId) {

        if (configurationId == null || configurationId <= 0) {
            throw new InvalidPayrollRequestException("Invalid salary configuration id.");
        }
        return configurationRepository
                .findByIdAndOrganizationId(configurationId, organizationId)
                .orElseThrow(PayrollNotFoundException::new);
    }

    private void requireNoOverlap(
            Long organizationId, Long employeeId,
            LocalDate from, LocalDate to, Long excludeId) {

        // An open-ended configuration overlaps every later start date. Using a
        // sentinel avoids NULL comparison semantics in the JPQL range query.
        LocalDate effectiveEnd = to == null ? LocalDate.of(9999, 12, 31) : to;
        if (configurationRepository.countOverlapping(
                organizationId, employeeId, from, effectiveEnd, excludeId) > 0) {
            throw new PayrollConflictException(
                    "Salary configuration overlaps an existing effective range.");
        }
    }

    private ValidatedValues validate(
            String currency,
            PaymentFrequency paymentFrequency,
            BigDecimal basicSalary,
            Integer attendanceUnitsPerMonth,
            LocalDate effectiveFrom,
            LocalDate effectiveTo,
            List<SalaryComponentRequest> components) {

        if (paymentFrequency == null) {
            throw new InvalidPayrollRequestException("Payment frequency is required.");
        }
        if (attendanceUnitsPerMonth == null) {
            throw new InvalidPayrollRequestException("Attendance units per month is required.");
        }
        PayrollValidator.dateRange(effectiveFrom, effectiveTo);
        List<ValidatedComponent> validatedComponents = validateComponents(components);

        return new ValidatedValues(
                PayrollValidator.currency(currency),
                paymentFrequency,
                PayrollValidator.amount(basicSalary, "Basic salary"),
                PayrollValidator.attendanceUnitsPerMonth(attendanceUnitsPerMonth),
                effectiveFrom,
                effectiveTo,
                validatedComponents);
    }

    private List<ValidatedComponent> validateComponents(
            List<SalaryComponentRequest> components) {

        if (components == null) {
            return List.of();
        }
        if (components.size() > MAX_COMPONENTS) {
            throw new InvalidPayrollRequestException(
                    "A salary configuration can have at most " + MAX_COMPONENTS + " components.");
        }
        List<ValidatedComponent> result = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (SalaryComponentRequest component : components) {
            if (component == null || component.type() == null) {
                throw new InvalidPayrollRequestException("Component type is required.");
            }
            String name = PayrollValidator.componentName(component.name());
            String key = component.type().name() + ":" + name.toUpperCase(Locale.ROOT);
            if (!seen.add(key)) {
                throw new InvalidPayrollRequestException(
                        "Duplicate component names are not allowed for the same type.");
            }
            result.add(new ValidatedComponent(
                    component.type(), name,
                    PayrollValidator.amount(component.amount(), "Component amount")));
        }
        return List.copyOf(result);
    }

    private List<SalaryComponent> buildComponents(
            Long organizationId, List<ValidatedComponent> components) {

        var organization = organizationRepository.getReferenceById(organizationId);
        List<SalaryComponent> result = new ArrayList<>();
        for (ValidatedComponent component : components) {
            result.add(new SalaryComponent(
                    organization, component.type(), component.name(), component.amount()));
        }
        return result;
    }

    private <T> T flush(java.util.function.Supplier<T> operation) {
        try {
            return operation.get();
        } catch (OptimisticLockingFailureException exception) {
            throw new PayrollConflictException(STALE_MESSAGE);
        } catch (DataIntegrityViolationException exception) {
            throw new PayrollConflictException(
                    "Salary configuration conflicts with an existing record.");
        }
    }

    private record ValidatedValues(
            String currency,
            PaymentFrequency paymentFrequency,
            BigDecimal basicSalary,
            int attendanceUnitsPerMonth,
            LocalDate effectiveFrom,
            LocalDate effectiveTo,
            List<ValidatedComponent> components) {
    }

    private record ValidatedComponent(
            SalaryComponentType type, String name, BigDecimal amount) {
    }
}
