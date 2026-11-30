package com.salaryai.salaryaiapi.lock;

import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * The single advisory-lock protocol for payroll and attendance mutations.
 *
 * <p>All keys use one {@code bigint} namespace. A key is assembled from a
 * hierarchy level, a resource code, the tenant id and a subject id, so the old
 * {@code (int,int)} attendance keys and the old string-hash payroll keys can no
 * longer collide or fail to serialize against each other.</p>
 *
 * <p>Lock order is strict and must never be reversed:</p>
 * <ol>
 *   <li>organization governance (shared for fact writers, exclusive for
 *       finalization, settings and period status changes);</li>
 *   <li>period (finalization and mark-paid);</li>
 *   <li>configuration (salary config, settings, schedules, leave types);</li>
 *   <li>attendance subject (punch, correction, leave, assignment, holiday).</li>
 * </ol>
 * <p>No operation upgrades or downgrades the organization-mode lock.</p>
 */
@Service
public class BusinessLockService {

    public enum Resource {
        ORGANIZATION_GOVERNANCE(0),
        PERIOD(1),
        SETTINGS(2),
        SALARY_CONFIG(3),
        SCHEDULE(4),
        LEAVE_TYPE(5),
        PUNCH(6),
        CORRECTION(7),
        LEAVE(8),
        ASSIGNMENT(9),
        HOLIDAY(10);

        private final int code;

        Resource(int code) {
            this.code = code;
        }
    }

    private static final int LEVEL_ORGANIZATION = 0;
    private static final int LEVEL_PERIOD = 1;
    private static final int LEVEL_CONFIGURATION = 2;
    private static final int LEVEL_ATTENDANCE_SUBJECT = 3;
    private static final long ID_MASK = 0x00FF_FFFFL;

    private final SharedAdvisoryLockRepository lockRepository;

    public BusinessLockService(SharedAdvisoryLockRepository lockRepository) {
        this.lockRepository = lockRepository;
    }

    /** Organization-wide freeze. Finalization and settings use exclusive mode. */
    public void acquireOrganizationGovernance(Long organizationId, boolean exclusive) {
        requireTransaction();
        long key = key(LEVEL_ORGANIZATION, Resource.ORGANIZATION_GOVERNANCE, organizationId, 0L);
        if (exclusive) {
            lockRepository.acquireExclusive(key);
        } else {
            lockRepository.acquireShared(key);
        }
    }

    /** Period lock shared by finalization and mark-paid. */
    public void acquirePeriod(Long organizationId, int year, int month) {
        requireTransaction();
        lockRepository.acquireExclusive(key(
                LEVEL_PERIOD, Resource.PERIOD, organizationId, year * 12L + month));
    }

    /** Configuration lock. Callers must already hold the organization lock. */
    public void acquireConfiguration(
            Long organizationId, Resource resource, Long subjectId) {

        requireTransaction();
        requireConfigurationResource(resource);
        lockRepository.acquireExclusive(key(
                LEVEL_CONFIGURATION, resource, organizationId, subjectId));
    }

    /** Attendance fact lock. Callers must already hold the organization lock. */
    public void acquireAttendanceSubject(
            Long organizationId, Resource resource, Long subjectId) {

        requireTransaction();
        requireAttendanceResource(resource);
        lockRepository.acquireExclusive(key(
                LEVEL_ATTENDANCE_SUBJECT, resource, organizationId, subjectId));
    }

    /** Configuration lock by legacy subject name. */
    public void acquireConfiguration(Long organizationId, String subject, Long subjectId) {
        Resource resource = resource(subject);
        requireConfigurationResource(resource);
        acquireConfiguration(organizationId, resource, subjectId);
    }

    /** Attendance fact lock by legacy subject name. */
    public void acquireAttendanceSubject(
            Long organizationId, String subject, Long subjectId) {

        acquireAttendanceSubject(organizationId, resource(subject), subjectId);
    }

    static long key(
            int level, Resource resource, Long organizationId, Long subjectId) {

        if (organizationId == null || organizationId < 1
                || subjectId == null || subjectId < 0
                || organizationId > ID_MASK || subjectId > ID_MASK) {
            throw new IllegalArgumentException("Lock identifiers must be positive 24-bit values.");
        }
        return ((long) level << 56L)
                | ((long) resource.code << 48L)
                | ((organizationId & ID_MASK) << 24L)
                | (subjectId & ID_MASK);
    }

    private static Resource resource(String subject) {
        if (subject == null) {
            throw new IllegalArgumentException("Lock subject is required.");
        }
        return switch (subject) {
            case "punch" -> Resource.PUNCH;
            case "correction" -> Resource.CORRECTION;
            case "leave" -> Resource.LEAVE;
            case "assignment" -> Resource.ASSIGNMENT;
            case "settings" -> Resource.SETTINGS;
            case "schedule" -> Resource.SCHEDULE;
            case "leaveType" -> Resource.LEAVE_TYPE;
            case "holiday" -> Resource.HOLIDAY;
            default -> throw new IllegalArgumentException("Unknown lock subject: " + subject);
        };
    }

    private static void requireConfigurationResource(Resource resource) {
        if (resource != Resource.SETTINGS && resource != Resource.SALARY_CONFIG
                && resource != Resource.SCHEDULE && resource != Resource.LEAVE_TYPE) {
            throw new IllegalArgumentException("Not a configuration lock resource: " + resource);
        }
    }

    private static void requireAttendanceResource(Resource resource) {
        if (resource != Resource.PUNCH && resource != Resource.CORRECTION
                && resource != Resource.LEAVE && resource != Resource.ASSIGNMENT
                && resource != Resource.HOLIDAY) {
            throw new IllegalArgumentException("Not an attendance lock resource: " + resource);
        }
    }

    private static void requireTransaction() {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException(
                    "Advisory locks require an active Spring transaction.");
        }
    }
}
