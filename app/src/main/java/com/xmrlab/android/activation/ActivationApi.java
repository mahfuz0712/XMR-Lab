package com.xmrlab.android.activation;

import com.xmrlab.android.ota.Net;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;

import okhttp3.MediaType;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * Thin client for the activation backend's REST API (see
 * backend/README.md in the mahfuz0712/xmrLabLandingPage repo, "Authentication
 * model" section, for the full access/refresh token + 2FA design this
 * mirrors). Every method here is blocking -- callers must run it off the
 * main thread (ActivationGateActivity does this via an ExecutorService).
 */
public final class ActivationApi {

    private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");

    private ActivationApi() {
    }

    /**
     * Result of any login call (Google idToken, XMR ID password, or the 2FA
     * verify-login step). Exactly one of the two shapes the backend can
     * return: either a finished session, or a short-lived pendingToken that
     * still needs a TOTP/backup code via verifyTwoFactorLogin().
     */
    public static final class LoginResult {
        public final boolean twoFactorRequired;
        /** Only set when twoFactorRequired is true. */
        public final String pendingToken;
        /** Only set when twoFactorRequired is false. */
        public final String accessToken;
        public final String refreshToken;
        public final String email;
        public final String xmrId;

        private LoginResult(boolean twoFactorRequired, String pendingToken, String accessToken,
                             String refreshToken, String email, String xmrId) {
            this.twoFactorRequired = twoFactorRequired;
            this.pendingToken = pendingToken;
            this.accessToken = accessToken;
            this.refreshToken = refreshToken;
            this.email = email;
            this.xmrId = xmrId;
        }
    }

    public static final class ActivationResult {
        public final boolean authorized;
        /** "approved" | "pending" | "rejected" | "not_registered" */
        public final String reason;

        ActivationResult(boolean authorized, String reason) {
            this.authorized = authorized;
            this.reason = reason;
        }
    }

    /** Exchanges a Google ID token for a session (or a 2FA pending token). */
    public static LoginResult signInWithGoogle(String googleIdToken) throws IOException {
        JSONObject payload = new JSONObject();
        try {
            payload.put("idToken", googleIdToken);
        } catch (JSONException e) {
            throw new IOException("Could not build sign-in request", e);
        }
        return parseLoginResult(post("/api/auth/google", null, payload));
    }

    /** Signs in with an XMR ID + password (the account created on the website's /signup page). */
    public static LoginResult signInWithXmrId(String xmrId, String password) throws IOException {
        JSONObject payload = new JSONObject();
        try {
            payload.put("xmrId", xmrId);
            payload.put("password", password);
        } catch (JSONException e) {
            throw new IOException("Could not build sign-in request", e);
        }
        return parseLoginResult(post("/api/auth/xmrid/login", null, payload));
    }

    /** Finishes a login that came back with twoFactorRequired=true. */
    public static LoginResult verifyTwoFactorLogin(String pendingToken, String code) throws IOException {
        JSONObject payload = new JSONObject();
        try {
            payload.put("pendingToken", pendingToken);
            payload.put("code", code);
        } catch (JSONException e) {
            throw new IOException("Could not build 2FA request", e);
        }
        return parseLoginResult(post("/api/auth/2fa/verify-login", null, payload));
    }

    /**
     * Trades the persisted refresh token for a new short-lived access token
     * (and a rotated refresh token -- the old one stops working immediately,
     * so the caller MUST persist the new one via ActivationStore). The
     * backend reads the refresh token from this JSON body field for
     * cookie-less clients like this app -- see utils/sessionTokens.ts
     * (readRefreshToken) in the backend repo.
     */
    public static LoginResult refresh(String refreshToken) throws IOException {
        JSONObject payload = new JSONObject();
        try {
            payload.put("refreshToken", refreshToken);
        } catch (JSONException e) {
            throw new IOException("Could not build refresh request", e);
        }
        return parseLoginResult(post("/api/auth/refresh", null, payload));
    }

    /** Checks whether this device is registered to the signed-in account and approved. */
    public static ActivationResult checkActivation(String accessToken, DeviceIdentity device) throws IOException {
        JSONObject payload = new JSONObject();
        try {
            payload.put("deviceId", device.deviceId);
            payload.put("model", device.model);
            payload.put("buildNumber", device.buildNumber);
        } catch (JSONException e) {
            throw new IOException("Could not build activation request", e);
        }

        JSONObject body = post("/api/activation/check", accessToken, payload);
        boolean authorized = body.optBoolean("authorized", false);
        String reason = body.optString("reason", "not_registered");
        return new ActivationResult(authorized, reason);
    }

    private static LoginResult parseLoginResult(JSONObject body) throws IOException {
        try {
            boolean twoFactorRequired = body.optBoolean("twoFactorRequired", false);
            if (twoFactorRequired) {
                return new LoginResult(true, body.getString("pendingToken"), null, null, null, null);
            }
            String accessToken = body.getString("accessToken");
            String refreshToken = body.optString("refreshToken", null);
            JSONObject user = body.getJSONObject("user");
            String email = user.optString("email", null);
            String xmrId = user.isNull("xmrId") ? null : user.optString("xmrId", null);
            return new LoginResult(false, null, accessToken, refreshToken, email, xmrId);
        } catch (JSONException e) {
            throw new IOException("Unexpected login response", e);
        }
    }

    private static JSONObject post(String path, String bearerToken, JSONObject payload) throws IOException {
        Request.Builder builder = new Request.Builder()
                .url(ActivationConfig.API_BASE + path)
                .header("User-Agent", Net.userAgent())
                .post(RequestBody.create(payload.toString(), JSON));
        if (bearerToken != null) {
            builder.header("Authorization", "Bearer " + bearerToken);
        }

        try (Response response = Net.client().newCall(builder.build()).execute()) {
            ResponseBody responseBody = response.body();
            String text = responseBody == null ? "" : responseBody.string();
            JSONObject json;
            try {
                json = text.isEmpty() ? new JSONObject() : new JSONObject(text);
            } catch (JSONException e) {
                throw new IOException("Server returned an invalid response (HTTP " + response.code() + ")");
            }

            if (!response.isSuccessful()) {
                // nexus-backend's errorMiddleware responds {success:false, message, errors}.
                // Fall back to older/other shapes ("error") and finally the HTTP status
                // so this keeps working even against an endpoint that isn't wrapped.
                String error = json.optString("message", json.optString("error", "HTTP " + response.code()));
                throw new IOException(error);
            }

            // nexus-backend's successResponse() wraps every success body as
            // {success:true, data, message}. Unwrap "data" when present so every
            // call site below can keep reading its fields directly off the root,
            // same as before this backend started using that envelope.
            JSONObject data = json.optJSONObject("data");
            return data != null ? data : json;
        }
    }
}
