package com.xmrlab.android.activation;

import android.annotation.SuppressLint;
import android.content.Context;
import android.os.Build;
import android.provider.Settings;

/**
 * What identifies THIS device to the activation backend.
 *
 * Deliberately not IMEI or Build.getSerial():
 *  - most XMR Lab installs are WiFi-only tablets with no modem/SIM at all,
 *    so there is no IMEI to read in the first place;
 *  - Android 10+ blocks reading the hardware serial number for any
 *    non-privileged app regardless (SecurityException without
 *    READ_PRIVILEGED_PHONE_STATE, which a normal app can't hold).
 *
 * Settings.Secure.ANDROID_ID has neither problem: no special permission,
 * works on every Android version this app supports, and is stable across
 * reinstalls of this same signed app (it only changes on a factory reset).
 * See backend/README.md in the xmrLabLandingPage repo for the full
 * reasoning -- the backend's Device.deviceId field is this same value.
 */
public final class DeviceIdentity {

    public final String deviceId;
    public final String model;
    public final String buildNumber;

    private DeviceIdentity(String deviceId, String model, String buildNumber) {
        this.deviceId = deviceId;
        this.model = model;
        this.buildNumber = buildNumber;
    }

    @SuppressLint("HardwareIds")
    public static DeviceIdentity read(Context context) {
        String androidId = Settings.Secure.getString(context.getContentResolver(), Settings.Secure.ANDROID_ID);
        if (androidId == null || androidId.trim().isEmpty() || "9774d56d682e549c".equals(androidId)) {
            // Settings.Secure.ANDROID_ID is null/blank on some ancient/broken
            // OEM builds, and "9774d56d682e549c" is a long-standing known-bad
            // value some old emulators/ROMs shipped hardcoded. Either way,
            // treat it as "no device id" rather than letting two unrelated
            // devices collide on the same registration.
            androidId = "unknown-" + Build.MODEL + "-" + Build.DEVICE;
        }
        // Build.DISPLAY is what Settings > About tablet > "Build number" shows
        // on stock Android -- a public field, no permission needed, any API level.
        return new DeviceIdentity(androidId, Build.MODEL, Build.DISPLAY);
    }
}
