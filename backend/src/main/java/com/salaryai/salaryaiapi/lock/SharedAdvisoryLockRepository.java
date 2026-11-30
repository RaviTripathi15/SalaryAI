package com.salaryai.salaryaiapi.lock;

import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Repository;

/** PostgreSQL transaction-scoped advisory locks shared by payroll and attendance. */
@Repository
public class SharedAdvisoryLockRepository {

    private final EntityManager entityManager;

    public SharedAdvisoryLockRepository(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    public void acquireExclusive(long lockKey) {
        entityManager.createNativeQuery("SELECT pg_advisory_xact_lock(:lockKey)")
                .setParameter("lockKey", lockKey)
                .getSingleResult();
    }

    public void acquireShared(long lockKey) {
        entityManager.createNativeQuery("SELECT pg_advisory_xact_lock_shared(:lockKey)")
                .setParameter("lockKey", lockKey)
                .getSingleResult();
    }
}
