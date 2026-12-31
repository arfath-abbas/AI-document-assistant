package io.github.arfathabbas.docassist.storage;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.regex.Pattern;

/** Builds object storage keys. */
public final class StorageKeys {

    private static final Pattern SAFE = Pattern.compile("[A-Za-z0-9-]{1,64}");

    private StorageKeys() {
    }

    /**
     * A folder name for a user. Keycloak user ids are UUIDs and used as they are; anything
     * else (it comes from a token, so treat it as untrusted) becomes its SHA-256, so it can
     * never contain "/" or ".." and reach another user's folder.
     */
    public static String userFolder(String userId) {
        if (SAFE.matcher(userId).matches()) {
            return userId;
        }
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(userId.getBytes(StandardCharsets.UTF_8));
            return "h-" + HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
