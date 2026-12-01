package com.salaryai.salaryaiapi.admin;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.assertj.core.api.Assertions.assertThat;

class TrustedClientAddressResolverTest {

    @Test
    void ignoresForwardingHeadersWhenNoProxyIsConfigured() {
        TrustedClientAddressResolver resolver =
                new TrustedClientAddressResolver("", 0);
        MockHttpServletRequest request = request("192.0.2.10", "198.51.100.99");

        assertThat(resolver.resolve(request)).isEqualTo("192.0.2.10");
    }

    @Test
    void ignoresForwardingHeadersFromUntrustedPeer() {
        TrustedClientAddressResolver resolver =
                new TrustedClientAddressResolver("10.0.0.0/8", 1);
        MockHttpServletRequest request = request("192.0.2.10", "198.51.100.99");

        assertThat(resolver.resolve(request)).isEqualTo("192.0.2.10");
    }

    @Test
    void walksExactlyTheConfiguredTrustedHops() {
        TrustedClientAddressResolver oneHop =
                new TrustedClientAddressResolver("10.0.0.0/8", 1);
        assertThat(oneHop.resolve(request("10.0.0.5",
                "198.51.100.99, 10.0.0.5"))).isEqualTo("198.51.100.99");

        TrustedClientAddressResolver twoHops =
                new TrustedClientAddressResolver("10.0.0.0/8", 2);
        assertThat(twoHops.resolve(request("10.0.0.5",
                "198.51.100.99, 10.0.0.6, 10.0.0.5"))).isEqualTo("198.51.100.99");
    }

    @Test
    void rejectsMalformedOrTooShortForwardingChains() {
        TrustedClientAddressResolver resolver =
                new TrustedClientAddressResolver("10.0.0.0/8", 1);

        assertThat(resolver.resolve(request("10.0.0.5", "not-an-ip")))
                .isEqualTo("10.0.0.5");
        assertThat(resolver.resolve(request("10.0.0.5", "198.51.100.99")))
                .isEqualTo("10.0.0.5");
        assertThat(resolver.resolve(request("10.0.0.5", "198.51.100.99, example.com")))
                .isEqualTo("10.0.0.5");
    }

    @Test
    void rejectsNegativeHopConfiguration() {
        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
                new TrustedClientAddressResolver("10.0.0.0/8", -1))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static MockHttpServletRequest request(String peer, String forwarded) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr(peer);
        request.addHeader("X-Forwarded-For", forwarded);
        return request;
    }
}
