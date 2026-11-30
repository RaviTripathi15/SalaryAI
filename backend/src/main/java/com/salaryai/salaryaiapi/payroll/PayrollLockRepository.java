package com.salaryai.salaryaiapi.payroll;

import com.salaryai.salaryaiapi.lock.BusinessLockService;
import com.salaryai.salaryaiapi.lock.BusinessLockService.Resource;
import org.springframework.stereotype.Repository;

/**
 * Payroll-facing facade over the shared advisory-lock protocol.
 *
 * <p>Every method here acquires locks in hierarchy order: organization freeze,
 * then period, then salary configuration. Callers must not acquire a lower-level
 * payroll lock before calling these methods.</p>
 */
@Repository
public class PayrollLockRepository {

    private final BusinessLockService locks;

    public PayrollLockRepository(BusinessLockService locks) {
        this.locks = locks;
    }

    public void acquireFinalization(Long organizationId) {
        locks.acquireOrganizationGovernance(organizationId, true);
    }

    public void acquirePayrollMutation(Long organizationId) {
        locks.acquireOrganizationGovernance(organizationId, false);
    }

    public void acquirePeriod(Long organizationId, int year, int month) {
        locks.acquirePeriod(organizationId, year, month);
    }

    public void acquireSalaryConfiguration(Long organizationId, Long employeeId) {
        locks.acquireConfiguration(organizationId, Resource.SALARY_CONFIG, employeeId);
    }

    public void acquireSettings(Long organizationId) {
        locks.acquireConfiguration(organizationId, Resource.SETTINGS, organizationId);
    }
}
