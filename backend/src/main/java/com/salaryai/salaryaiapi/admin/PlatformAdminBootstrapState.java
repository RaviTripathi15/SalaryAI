package com.salaryai.salaryaiapi.admin;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

/** Durable singleton marker for one-time platform-administrator bootstrap. */
@Entity
@Table(name = "platform_admin_bootstrap_state")
public class PlatformAdminBootstrapState {

    @Id
    @Column(name = "singleton", nullable = false)
    private boolean singleton = true;

    @Column(name = "consumed", nullable = false)
    private boolean consumed;

    @Column(name = "consumed_at")
    private Instant consumedAt;

    protected PlatformAdminBootstrapState() {
        // Required by JPA.
    }

    public boolean isConsumed() {
        return consumed;
    }

    public Instant getConsumedAt() {
        return consumedAt;
    }
}
