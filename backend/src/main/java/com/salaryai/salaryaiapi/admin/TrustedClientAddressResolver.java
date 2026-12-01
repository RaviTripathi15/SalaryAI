package com.salaryai.salaryaiapi.admin;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.web.util.matcher.IpAddressMatcher;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Resolves the limiter source only through explicitly trusted proxy hops. */
@Component
public class TrustedClientAddressResolver {

    private final List<IpAddressMatcher> trustedProxyMatchers;
    private final int trustedProxyHops;

    public TrustedClientAddressResolver(
            @Value("${salaryai.security.trusted-proxy-cidrs:}") String cidrs,
            @Value("${salaryai.security.trusted-proxy-hops:0}") int trustedProxyHops) {

        this.trustedProxyMatchers = parseMatchers(cidrs);
        if (trustedProxyHops < 0) {
            throw new IllegalArgumentException(
                    "Trusted proxy hop configuration must not be negative.");
        }
        this.trustedProxyHops = trustedProxyHops;
    }

    public String resolve(HttpServletRequest request) {
        String peer = ClientAddressNormalizer.normalize(request.getRemoteAddr());

        if (trustedProxyMatchers.isEmpty() || trustedProxyHops == 0 || !isTrusted(peer)) {
            return peer;
        }

        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded == null || forwarded.isBlank()) {
            return peer;
        }

        List<String> hops = Arrays.stream(forwarded.split(",", -1))
                .map(String::trim)
                .toList();

        if (hops.size() <= trustedProxyHops) {
            return peer;
        }

        for (int i = hops.size() - 1; i >= hops.size() - trustedProxyHops; i--) {
            String hop = hops.get(i);
            if (!ClientAddressNormalizer.isIpLiteral(hop) || !isTrusted(normalizeLiteral(hop))) {
                return peer;
            }
        }

        String clientHop = hops.get(hops.size() - trustedProxyHops - 1);
        if (!ClientAddressNormalizer.isIpLiteral(clientHop)) {
            return peer;
        }

        return normalizeLiteral(clientHop);
    }

    private static String normalizeLiteral(String value) {
        return ClientAddressNormalizer.normalize(value);
    }

    private boolean isTrusted(String address) {
        if (!ClientAddressNormalizer.isIpLiteral(address)) {
            return false;
        }
        for (IpAddressMatcher matcher : trustedProxyMatchers) {
            if (matcher.matches(address)) {
                return true;
            }
        }
        return false;
    }

    private static List<IpAddressMatcher> parseMatchers(String cidrs) {
        if (cidrs == null || cidrs.isBlank()) {
            return List.of();
        }

        List<IpAddressMatcher> matchers = new ArrayList<>();
        for (String value : cidrs.split(",")) {
            String cidr = value.trim();
            if (!cidr.isEmpty()) {
                matchers.add(new IpAddressMatcher(cidr));
            }
        }
        return List.copyOf(matchers);
    }
}
