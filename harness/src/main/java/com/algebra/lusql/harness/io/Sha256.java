package com.algebra.lusql.harness.io;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** SHA-256 fingerprints (lower-case hex), used to detect changed files. */
public final class Sha256 {

    private Sha256() {
    }

    public static String hex(byte[] data) {
        return hex(data, data.length);
    }

    /** The fingerprint of the first {@code length} bytes of {@code data}. */
    public static String hex(byte[] data, int length) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(data, 0, length);
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is missing from this Java installation", e);
        }
    }
}
