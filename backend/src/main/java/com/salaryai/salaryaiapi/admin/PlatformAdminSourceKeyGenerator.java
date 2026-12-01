package com.salaryai.salaryaiapi.admin;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Locale;

/** Produces keyed HMAC source identifiers; keys are supplied by deployment. */
@Component
public class PlatformAdminSourceKeyGenerator {

    private static final String HMAC_ALGORITHM = "HmacSHA256";
    private static final int MIN_KEY_LENGTH = 32;
    private static final int MAX_KEY_ID_LENGTH = 64;

    private final byte[] currentKey;
    private final byte[] previousKey;
    private final String currentKeyId;
    private final String previousKeyId;

    public PlatformAdminSourceKeyGenerator(
            @Value("${salaryai.security.login-limiter.hmac-key:}") String currentKey,
            @Value("${salaryai.security.login-limiter.previous-hmac-key:}") String previousKey,
            @Value("${salaryai.security.login-limiter.current-key-id:current}") String currentKeyId,
            @Value("${salaryai.security.login-limiter.previous-key-id:previous}") String previousKeyId) {

        if (currentKey == null || currentKey.isBlank()) {
            throw new IllegalStateException(
                    "Platform-admin login limiter HMAC key configuration is required.");
        }
        if (currentKey.length() < MIN_KEY_LENGTH) {
            throw new IllegalStateException(
                    "Platform-admin login limiter HMAC key configuration is too short.");
        }
        if (previousKey != null && !previousKey.isBlank()
                && previousKey.length() < MIN_KEY_LENGTH) {
            throw new IllegalStateException(
                    "Platform-admin login limiter previous HMAC key configuration is too short.");
        }
        this.currentKey = currentKey.getBytes(StandardCharsets.UTF_8);
        this.previousKey = previousKey == null || previousKey.isBlank()
                ? null
                : previousKey.getBytes(StandardCharsets.UTF_8);

        this.currentKeyId = requireKeyId(currentKeyId, "current");
        this.previousKeyId = this.previousKey == null
                ? null
                : requireKeyId(previousKeyId, "previous");

        if (this.previousKeyId != null && this.previousKeyId.equals(this.currentKeyId)) {
            throw new IllegalStateException(
                    "Platform-admin login limiter HMAC key ids must differ during rotation.");
        }
    }

    public PlatformAdminSourceKeys forCanonicalSource(String canonicalSource) {
        String source = canonicalSource == null ? "unknown" : canonicalSource;
        byte[] currentHmac = hmac(currentKey, source);
        byte[] previousHmac = previousKey == null ? null : hmac(previousKey, source);
        return new PlatformAdminSourceKeys(
                currentKeyId, currentHmac, previousKeyId, previousHmac);
    }

    private static String requireKeyId(String value, String label) {
        if (value == null || value.isBlank() || value.length() > MAX_KEY_ID_LENGTH) {
            throw new IllegalStateException(
                    "Platform-admin login limiter " + label
                            + " HMAC key id configuration is invalid.");
        }
        return value.toLowerCase(Locale.ROOT);
    }

    private static byte[] hmac(byte[] key, String value) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(new SecretKeySpec(key, HMAC_ALGORITHM));
            return mac.doFinal(value.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("HMAC-SHA-256 is unavailable.", exception);
        }
    }
}
