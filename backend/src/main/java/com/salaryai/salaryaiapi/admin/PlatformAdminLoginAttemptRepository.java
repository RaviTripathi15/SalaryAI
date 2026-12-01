package com.salaryai.salaryaiapi.admin;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Query;
import org.springframework.stereotype.Repository;

import java.time.Duration;

/** PostgreSQL-backed limiter operations. All decisions are made in SQL. */
@Repository
public class PlatformAdminLoginAttemptRepository {

    private static final String ACQUIRE_SQL =
            "select platform_admin_login_acquire("
                    + ":currentKeyId, :currentHmac, "
                    + ":previousKeyId, :previousHmac, "
                    + ":windowSeconds, :maxAttempts, :maxSources)";

    private static final String CLEANUP_SQL =
            "select platform_admin_login_cleanup(:windowSeconds)";

    @PersistenceContext
    EntityManager entityManager;

    public boolean acquire(
            PlatformAdminSourceKeys keys,
            Duration window,
            int maxAttempts,
            int maxSources) {

        Query query = entityManager.createNativeQuery(ACQUIRE_SQL);
        query.setParameter("currentKeyId", keys.currentKeyId());
        query.setParameter("currentHmac", keys.currentHmac());
        query.setParameter("previousKeyId", keys.previousKeyId());
        query.setParameter("previousHmac", keys.previousHmac());
        query.setParameter("windowSeconds", (int) window.toSeconds());
        query.setParameter("maxAttempts", maxAttempts);
        query.setParameter("maxSources", maxSources);

        return Boolean.TRUE.equals(query.getSingleResult());
    }

    public long cleanup(Duration window) {
        Query query = entityManager.createNativeQuery(CLEANUP_SQL);
        query.setParameter("windowSeconds", (int) window.toSeconds());
        Object result = query.getSingleResult();
        return result instanceof Number number ? number.longValue() : 0L;
    }
}
