package com.salaryai.salaryaiapi.admin;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PlatformAdminSourceKeyGeneratorTest {

    private static final String KEY = "unit-test-hmac-key-not-a-production-secret";

    @Test
    void generatesStableKeyedIdentifiersWithoutPersistingTheKey() {
        PlatformAdminSourceKeyGenerator generator =
                new PlatformAdminSourceKeyGenerator(KEY, null, "current", "previous");

        PlatformAdminSourceKeys first = generator.forCanonicalSource("203.0.113.10");
        PlatformAdminSourceKeys second = generator.forCanonicalSource("203.0.113.10");
        PlatformAdminSourceKeys other = generator.forCanonicalSource("203.0.113.11");

        assertThat(first.currentKeyId()).isEqualTo("current");
        assertThat(first.currentHmac()).hasSize(32).isEqualTo(second.currentHmac());
        assertThat(first.currentHmac()).isNotEqualTo(other.currentHmac());
        assertThat(first.previousHmac()).isNull();
        assertThat(first.toString()).doesNotContain(KEY);
    }

    @Test
    void supportsRotationWithDistinctPreviousKey() {
        PlatformAdminSourceKeyGenerator generator = new PlatformAdminSourceKeyGenerator(
                KEY, "unit-test-previous-hmac-key-with-length", "2026-12", "2026-11");

        PlatformAdminSourceKeys keys = generator.forCanonicalSource("2001:db8::1");

        assertThat(keys.currentKeyId()).isEqualTo("2026-12");
        assertThat(keys.previousKeyId()).isEqualTo("2026-11");
        assertThat(keys.currentHmac()).hasSize(32).isNotEqualTo(keys.previousHmac());
    }

    @Test
    void rejectsMissingKeyOrCollidingKeyIds() {
        assertThatThrownBy(() ->
                new PlatformAdminSourceKeyGenerator("", null, "current", "previous"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("HMAC key configuration is required")
                .hasMessageNotContaining(KEY);

        assertThatThrownBy(() ->
                new PlatformAdminSourceKeyGenerator(
                        KEY, "unit-test-previous-hmac-key-with-length", "same", "same"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("key ids must differ");

        assertThatThrownBy(() ->
                new PlatformAdminSourceKeyGenerator("short-key", null, "current", "previous"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("HMAC key configuration is too short")
                .hasMessageNotContaining("short-key");

        assertThatThrownBy(() -> new PlatformAdminSourceKeyGenerator(
                KEY, "short-previous-key", "current", "previous"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("previous HMAC key configuration is too short")
                .hasMessageNotContaining("short-previous-key");
    }
}
