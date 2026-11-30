package com.salaryai.salaryaiapi.lock;

import com.salaryai.salaryaiapi.lock.BusinessLockService.Resource;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Regression coverage for the single typed advisory-lock namespace. */
class BusinessLockServiceKeyTest {

    @Test
    void keysAreDeterministicAndSeparateEveryLockDimension() {
        long governance = BusinessLockService.key(
                0, Resource.ORGANIZATION_GOVERNANCE, 7L, 0L);
        long period = BusinessLockService.key(
                1, Resource.PERIOD, 7L, 2026L * 12L + 6L);
        long salary = BusinessLockService.key(
                2, Resource.SALARY_CONFIG, 7L, 11L);
        long settings = BusinessLockService.key(
                2, Resource.SETTINGS, 7L, 7L);
        long punch = BusinessLockService.key(
                3, Resource.PUNCH, 7L, 11L);
        long otherTenant = BusinessLockService.key(
                2, Resource.SALARY_CONFIG, 8L, 11L);

        assertThat(governance).isNotEqualTo(period);
        assertThat(period).isNotEqualTo(salary);
        assertThat(salary).isNotEqualTo(settings);
        assertThat(salary).isNotEqualTo(punch);
        assertThat(salary).isNotEqualTo(otherTenant);
        assertThat(BusinessLockService.key(
                2, Resource.SALARY_CONFIG, 7L, 11L)).isEqualTo(salary);
    }

    @Test
    void keysRejectMissingOrOversizedIdentifiers() {
        assertThatThrownBy(() -> BusinessLockService.key(
                2, Resource.SALARY_CONFIG, null, 11L))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> BusinessLockService.key(
                2, Resource.SALARY_CONFIG, 7L, 0x01_000_000L))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
