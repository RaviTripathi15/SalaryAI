package com.salaryai.salaryaiapi.payroll;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

/** Tenant-scoped access to salary component rows with a deterministic order. */
public interface SalaryComponentRepository extends JpaRepository<SalaryComponent, Long> {

    @Query("""
            SELECT c FROM SalaryComponent c
            WHERE c.organization.id = :organizationId
              AND c.configuration.id IN :configurationIds
            ORDER BY c.configuration.id ASC, c.type ASC, c.name ASC
            """)
    List<SalaryComponent> findByConfigurationIdsInOrder(
            @Param("organizationId") Long organizationId,
            @Param("configurationIds") Collection<Long> configurationIds);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT c FROM SalaryComponent c
            WHERE c.organization.id = :organizationId
              AND c.configuration.id IN :configurationIds
            ORDER BY c.configuration.id ASC, c.type ASC, c.name ASC
            """)
    List<SalaryComponent> findByConfigurationIdsInOrderForUpdate(
            @Param("organizationId") Long organizationId,
            @Param("configurationIds") Collection<Long> configurationIds);
}
