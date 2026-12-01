package com.salaryai.salaryaiapi.admin;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ClientAddressNormalizerTest {

    @Test
    void normalizesIpv4Literals() {
        assertThat(ClientAddressNormalizer.normalize(" 203.0.113.10 "))
                .isEqualTo("203.0.113.10");
        assertThat(ClientAddressNormalizer.isIpLiteral("203.0.113.10")).isTrue();
    }

    @Test
    void normalizesBracketedAndZonedIpv6Literals() {
        String bracketed = ClientAddressNormalizer.normalize("[2001:db8::1]");
        assertThat(bracketed).doesNotContain("[", "]");
        assertThat(ClientAddressNormalizer.isIpLiteral("[2001:db8::1]")).isTrue();

        String zoned = ClientAddressNormalizer.normalize("fe80::1%eth0");
        assertThat(zoned).doesNotContain("%");
        assertThat(ClientAddressNormalizer.isIpLiteral("fe80::1%eth0")).isTrue();
    }

    @Test
    void mapsIpv4MappedIpv6ToIpv4() {
        assertThat(ClientAddressNormalizer.normalize("::ffff:192.0.2.5"))
                .isEqualTo("192.0.2.5");
    }

    @Test
    void rejectsHostnamesAndBlankValuesWithoutDnsResolution() {
        assertThat(ClientAddressNormalizer.isIpLiteral("example.com")).isFalse();
        assertThat(ClientAddressNormalizer.normalize("example.com")).isEqualTo("invalid");
        assertThat(ClientAddressNormalizer.normalize("  ")).isEqualTo("unknown");
    }
}
