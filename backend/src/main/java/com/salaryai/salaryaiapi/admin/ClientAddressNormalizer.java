package com.salaryai.salaryaiapi.admin;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Locale;

/** Canonicalizes numeric IP literals without DNS resolution. */
public final class ClientAddressNormalizer {

    private static final String UNKNOWN = "unknown";
    private static final String INVALID = "invalid";

    private ClientAddressNormalizer() {
    }

    public static String normalize(String value) {
        if (!isIpLiteral(value)) {
            return value == null || value.isBlank() ? UNKNOWN : INVALID;
        }

        String literal = stripZoneAndBrackets(value.trim());
        try {
            InetAddress address = InetAddress.getByName(literal);
            if (address instanceof Inet6Address inet6) {
                String mappedIpv4 = ipv4MappedAddress(inet6);
                if (mappedIpv4 != null) {
                    return mappedIpv4;
                }
            }
            return address.getHostAddress();
        } catch (UnknownHostException exception) {
            return INVALID;
        }
    }

    public static boolean isIpLiteral(String value) {
        if (value == null || value.isBlank()) {
            return false;
        }

        String candidate = stripZoneAndBrackets(value.trim());

        if (candidate.contains(":")) {
            return candidate.matches("[0-9a-fA-F:.]+");
        }

        String[] parts = candidate.split("\\.", -1);
        if (parts.length != 4) {
            return false;
        }
        for (String part : parts) {
            if (part.isEmpty() || part.length() > 3) {
                return false;
            }
            try {
                int valuePart = Integer.parseInt(part);
                if (valuePart < 0 || valuePart > 255) {
                    return false;
                }
            } catch (NumberFormatException exception) {
                return false;
            }
        }
        return true;
    }

    private static String stripZoneAndBrackets(String value) {
        String candidate = value;
        if (candidate.startsWith("[") && candidate.endsWith("]")) {
            candidate = candidate.substring(1, candidate.length() - 1);
        }
        int zone = candidate.indexOf('%');
        return zone < 0 ? candidate : candidate.substring(0, zone);
    }

    private static String ipv4MappedAddress(Inet6Address address) {
        byte[] bytes = address.getAddress();
        if (bytes.length != 16) {
            return null;
        }
        for (int i = 0; i < 10; i++) {
            if (bytes[i] != 0) {
                return null;
            }
        }
        if (bytes[10] != (byte) 0xff || bytes[11] != (byte) 0xff) {
            return null;
        }
        return String.format(Locale.ROOT, "%d.%d.%d.%d",
                bytes[12] & 0xff,
                bytes[13] & 0xff,
                bytes[14] & 0xff,
                bytes[15] & 0xff);
    }
}
