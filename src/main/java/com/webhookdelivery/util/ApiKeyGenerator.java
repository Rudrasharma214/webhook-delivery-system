package com.webhookdelivery.util;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;

/** Generates high-entropy tenant API keys and webhook signing secrets. */
public final class ApiKeyGenerator {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int TOKEN_BYTES = 32;

    private ApiKeyGenerator() {
    }

    public static String newApiKey() {
        return "whk_" + randomToken();
    }

    public static String newWebhookSecret() {
        return "whsec_" + randomToken();
    }

    /** SHA-256 hex. A plain fast hash is safe here because keys are 256-bit random, not passwords. */
    public static String hash(String apiKey) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(apiKey.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    /** Constant-time comparison of a presented key against the stored hash. */
    public static boolean matches(String apiKey, String apiKeyHash) {
        return MessageDigest.isEqual(hash(apiKey).getBytes(StandardCharsets.UTF_8),
                apiKeyHash.getBytes(StandardCharsets.UTF_8));
    }

    private static String randomToken() {
        byte[] bytes = new byte[TOKEN_BYTES];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
