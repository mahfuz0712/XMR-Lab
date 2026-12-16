package com.xmrlab.android.activation;

/**
 * Process-wide, in-memory-only holder for the current short-lived access
 * token. Mirrors the website frontend's lib/api.ts: the access token is
 * never written to disk, only to this static field, so it disappears the
 * moment the app process dies and a fresh ActivationApi.refresh() call
 * (using the persisted refresh token, see ActivationStore) is required.
 */
public final class ActivationSession {

    private static volatile String accessToken;

    private ActivationSession() {
    }

    public static void setAccessToken(String token) {
        accessToken = token;
    }

    public static String getAccessToken() {
        return accessToken;
    }

    public static boolean hasAccessToken() {
        return accessToken != null && !accessToken.isEmpty();
    }

    public static void clear() {
        accessToken = null;
    }
}
