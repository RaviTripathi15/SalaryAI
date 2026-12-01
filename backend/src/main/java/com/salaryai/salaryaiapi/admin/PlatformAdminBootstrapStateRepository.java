package com.salaryai.salaryaiapi.admin;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;

/** Tenant-independent, singleton bootstrap-state access. */
public interface PlatformAdminBootstrapStateRepository
        extends JpaRepository<PlatformAdminBootstrapState, Boolean> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from PlatformAdminBootstrapState s where s.singleton = true")
    Optional<PlatformAdminBootstrapState> findForUpdate();

    @Query("select s.consumed from PlatformAdminBootstrapState s where s.singleton = true")
    boolean findConsumed();
}
