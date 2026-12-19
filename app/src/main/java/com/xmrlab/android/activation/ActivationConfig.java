package com.xmrlab.android.activation;

/**
 * Configuration for the device-activation gate (see ActivationGateActivity).
 *
 * The app talks to the XMR Lab activation backend (mahfuz0712/xmrLabLandingPage,
 * backend/ folder) to check whether this device is registered to the signed-in
 * Google account and has been approved by an admin. See that repo's
 * backend/README.md for the full picture (Device model, bKash flow, admin
 * dashboard) and for how to create the Google OAuth Web client ID below.
 */
public final class ActivationConfig {

    /** Base URL of the deployed activation backend (Express + MongoDB). */
    public static final String API_BASE = "https://xmrlabbackend.onrender.com";

    /**
     * Google Cloud OAuth 2.0 "Web application" client ID -- the SAME value as
     * the backend's GOOGLE_WEB_CLIENT_ID and the website's VITE_GOOGLE_CLIENT_ID
     * env vars. This is not a secret (it's baked into every app that uses
     * Google Sign-In), but it IS specific to a Google Cloud project, so the
     * placeholder below must be replaced with a real client ID before this
     * screen will work -- see backend/README.md in the landing-page repo for
     * the step-by-step Google Cloud Console walkthrough ("Why Device ID and
     * not IMEI or hardware Serial Number" section covers the Android client
     * entry too, which is what actually needs the release/debug keystore's
     * SHA-1 fingerprint registered -- this client ID here does not).
     */
    public static final String GOOGLE_WEB_CLIENT_ID =
            "732184984112-amlsd7oh8us2msf9jj2t9rthc6tfbd3e.apps.googleusercontent.com";

    /**
     * Name of the encrypted SharedPreferences file (see ActivationStore) that
     * holds the long-lived refresh token and a couple of display fields.
     * The short-lived access token is NEVER written here -- it only ever
     * lives in memory (ActivationSession), the same "memory, not storage"
     * rule the website's frontend follows for its own access token.
     */
    public static final String PREFS = "xmr_lab_activation";
    public static final String PREF_REFRESH_TOKEN = "refresh_token";
    public static final String PREF_ACCOUNT_EMAIL = "account_email";
    public static final String PREF_ACCOUNT_XMR_ID = "account_xmr_id";

    private ActivationConfig() {
    }
}
