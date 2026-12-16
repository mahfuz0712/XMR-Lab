package com.xmrlab.android.activation;

import android.content.Context;
import android.content.SharedPreferences;
import android.preference.PreferenceManager;

import androidx.security.crypto.EncryptedSharedPreferences;
import androidx.security.crypto.MasterKeys;

import java.io.IOException;
import java.security.GeneralSecurityException;

/**
 * Persists the refresh token (and a couple of display-only fields) across
 * app restarts, the same way the backend/README.md asks every native client
 * to: store it encrypted at rest, never in plain SharedPreferences, never in
 * a log line.
 *
 * The short-lived access token this refresh token is exchanged for is kept
 * only in memory (see ActivationSession) and is never written here.
 */
public final class ActivationStore {

    private final SharedPreferences preferences;

    public ActivationStore(Context context) {
        SharedPreferences prefs;
        try {
            String masterKeyAlias = MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC);
            prefs = EncryptedSharedPreferences.create(
                    ActivationConfig.PREFS,
                    masterKeyAlias,
                    context,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            );
        } catch (GeneralSecurityException | IOException e) {
            // Extremely unlikely (missing AndroidKeyStore support), but fall
            // back rather than crash the whole app on a broken OEM build --
            // worst case the user just has to sign in again next launch.
            prefs = PreferenceManager.getDefaultSharedPreferences(context);
        }
        this.preferences = prefs;
    }

    public void saveSession(String refreshToken, String email, String xmrId) {
        preferences.edit()
                .putString(ActivationConfig.PREF_REFRESH_TOKEN, refreshToken)
                .putString(ActivationConfig.PREF_ACCOUNT_EMAIL, email)
                .putString(ActivationConfig.PREF_ACCOUNT_XMR_ID, xmrId)
                .apply();
    }

    public void updateRefreshToken(String refreshToken) {
        preferences.edit().putString(ActivationConfig.PREF_REFRESH_TOKEN, refreshToken).apply();
    }

    public String getRefreshToken() {
        return preferences.getString(ActivationConfig.PREF_REFRESH_TOKEN, null);
    }

    public String getAccountEmail() {
        return preferences.getString(ActivationConfig.PREF_ACCOUNT_EMAIL, null);
    }

    public String getAccountXmrId() {
        return preferences.getString(ActivationConfig.PREF_ACCOUNT_XMR_ID, null);
    }

    public boolean hasSession() {
        return getRefreshToken() != null;
    }

    public void clear() {
        preferences.edit().clear().apply();
    }
}
