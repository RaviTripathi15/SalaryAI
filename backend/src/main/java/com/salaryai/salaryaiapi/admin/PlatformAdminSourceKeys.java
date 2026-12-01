package com.salaryai.salaryaiapi.admin;

/** Keyed source identifiers used by the shared limiter. */
public record PlatformAdminSourceKeys(
        String currentKeyId,
        byte[] currentHmac,
        String previousKeyId,
        byte[] previousHmac) {

    public PlatformAdminSourceKeys {
        currentHmac = currentHmac == null ? null : currentHmac.clone();
        previousHmac = previousHmac == null ? null : previousHmac.clone();
    }

    @Override
    public byte[] currentHmac() {
        return currentHmac == null ? null : currentHmac.clone();
    }

    @Override
    public byte[] previousHmac() {
        return previousHmac == null ? null : previousHmac.clone();
    }
}
