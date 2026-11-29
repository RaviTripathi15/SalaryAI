package com.salaryai.salaryaiapi.payroll;

import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Repository;

/** Transaction-scoped advisory locks used to serialize payroll writes. */
@Repository
public class PayrollLockRepository {

    private final EntityManager entityManager;

    public PayrollLockRepository(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    public void acquire(String scope, Long organizationId, Long subjectId) {
        entityManager.createNativeQuery("SELECT pg_advisory_xact_lock(:lockKey)")
                .setParameter("lockKey", key(scope, organizationId, subjectId))
                .getSingleResult();
    }

    static long key(String scope, Long organizationId, Long subjectId) {
        long base = scope.hashCode() * 1_000_003L;
        base += organizationId == null ? 0L : organizationId;
        base *= 1_000_003L;
        base += subjectId == null ? 0L : subjectId;
        return base;
    }
}
