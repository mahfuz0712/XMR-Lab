package com.xmrlab.android.activation;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.gms.auth.api.signin.GoogleSignIn;
import com.google.android.gms.auth.api.signin.GoogleSignInAccount;
import com.google.android.gms.auth.api.signin.GoogleSignInClient;
import com.google.android.gms.auth.api.signin.GoogleSignInOptions;
import com.google.android.gms.common.api.ApiException;
import com.google.android.gms.tasks.Task;
import com.xmrlab.android.MainActivity;
import com.xmrlab.android.R;

import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * App launcher entry point (see AndroidManifest.xml -- this activity, not
 * MainActivity, now owns the MAIN/LAUNCHER intent filter). Nothing past this
 * screen is reachable until the signed-in account's device is approved.
 *
 * Flow:
 *  1. If a refresh token is already stored (ActivationStore), try a silent
 *     refresh + activation check first -- returning users should never have
 *     to sign in again.
 *  2. Otherwise show the sign-in choices: "Sign in with Google" (matches the
 *     website's Google button) or "Sign in with XMR ID" (email+password
 *     account created on the website's /signup page -- account creation
 *     itself is deliberately website-only; see BUILDING.md).
 *  3. If the account has 2FA enabled, the login call comes back with a
 *     pendingToken instead of a session -- this screen then asks for the
 *     authenticator code before continuing.
 *  4. Once signed in, checkActivation() decides whether to continue into
 *     MainActivity or divert to ActivationFailedActivity.
 */
public class ActivationGateActivity extends AppCompatActivity {

    private final ExecutorService io = Executors.newSingleThreadExecutor();

    private View loadingGroup;
    private View loginGroup;
    private View twoFactorGroup;

    private TextView loadingLabel;
    private TextView loginError;
    private EditText xmrIdInput;
    private EditText passwordInput;
    private TextView twoFactorError;
    private EditText twoFactorCodeInput;

    private ActivationStore store;
    private GoogleSignInClient googleSignInClient;
    private ActivityResultLauncher<Intent> googleSignInLauncher;

    /** Set while a login call is waiting on a 2FA code. */
    private String pendingToken;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_activation_gate);

        store = new ActivationStore(this);

        loadingGroup = findViewById(R.id.gate_loading_group);
        loginGroup = findViewById(R.id.gate_login_group);
        twoFactorGroup = findViewById(R.id.gate_2fa_group);
        loadingLabel = findViewById(R.id.gate_loading_label);
        loginError = findViewById(R.id.gate_login_error);
        xmrIdInput = findViewById(R.id.gate_xmrid_input);
        passwordInput = findViewById(R.id.gate_password_input);
        twoFactorError = findViewById(R.id.gate_2fa_error);
        twoFactorCodeInput = findViewById(R.id.gate_2fa_code_input);

        findViewById(R.id.gate_google_button).setOnClickListener(v -> startGoogleSignIn());
        findViewById(R.id.gate_xmrid_login_button).setOnClickListener(v -> onXmrIdLoginClicked());
        findViewById(R.id.gate_signup_link).setOnClickListener(v -> openSignUpPage());
        findViewById(R.id.gate_2fa_verify_button).setOnClickListener(v -> onTwoFactorVerifyClicked());
        findViewById(R.id.gate_2fa_back_button).setOnClickListener(v -> {
            pendingToken = null;
            showGroup(loginGroup);
        });

        GoogleSignInOptions gso = new GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
                .requestIdToken(ActivationConfig.GOOGLE_WEB_CLIENT_ID)
                .requestEmail()
                .build();
        googleSignInClient = GoogleSignIn.getClient(this, gso);
        googleSignInLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(), this::onGoogleSignInResult);

        if (store.hasSession()) {
            showGroup(loadingGroup);
            loadingLabel.setText(R.string.gate_loading_restoring);
            restoreSessionThenCheck();
        } else {
            showGroup(loginGroup);
        }
    }

    private void showGroup(View group) {
        loadingGroup.setVisibility(group == loadingGroup ? View.VISIBLE : View.GONE);
        loginGroup.setVisibility(group == loginGroup ? View.VISIBLE : View.GONE);
        twoFactorGroup.setVisibility(group == twoFactorGroup ? View.VISIBLE : View.GONE);
    }

    // ---------------------------------------------------------------
    // Returning users: silent refresh + activation check
    // ---------------------------------------------------------------

    private void restoreSessionThenCheck() {
        String refreshToken = store.getRefreshToken();
        io.execute(() -> {
            try {
                ActivationApi.LoginResult result = ActivationApi.refresh(refreshToken);
                // A refresh response is always a finished session -- 2FA only
                // gates the initial login, never a token refresh.
                ActivationSession.setAccessToken(result.accessToken);
                if (result.refreshToken != null) {
                    store.updateRefreshToken(result.refreshToken);
                }
                checkActivationThenRoute();
            } catch (IOException e) {
                // Stored refresh token is gone/expired/revoked -- fall back
                // to asking the user to sign in again, same as the website.
                store.clear();
                ActivationSession.clear();
                runOnUiThread(() -> showGroup(loginGroup));
            }
        });
    }

    // ---------------------------------------------------------------
    // Google sign-in
    // ---------------------------------------------------------------

    private void startGoogleSignIn() {
        loginError.setVisibility(View.GONE);
        googleSignInLauncher.launch(googleSignInClient.getSignInIntent());
    }

    private void onGoogleSignInResult(androidx.activity.result.ActivityResult result) {
        Task<GoogleSignInAccount> task = GoogleSignIn.getSignedInAccountFromIntent(result.getData());
        try {
            GoogleSignInAccount account = task.getResult(ApiException.class);
            String idToken = account.getIdToken();
            if (TextUtils.isEmpty(idToken)) {
                showLoginError(getString(R.string.gate_error_google_no_token));
                return;
            }
            showGroup(loadingGroup);
            loadingLabel.setText(R.string.gate_loading_signing_in);
            io.execute(() -> {
                try {
                    ActivationApi.LoginResult loginResult = ActivationApi.signInWithGoogle(idToken);
                    onLoginResult(loginResult, null);
                } catch (IOException e) {
                    runOnUiThread(() -> {
                        showGroup(loginGroup);
                        showLoginError(e.getMessage());
                    });
                }
            });
        } catch (ApiException e) {
            // Status code 12501/16 etc. just mean "user cancelled" -- not an
            // error worth alarming them with.
            showGroup(loginGroup);
        }
    }

    // ---------------------------------------------------------------
    // XMR ID sign-in
    // ---------------------------------------------------------------

    private void onXmrIdLoginClicked() {
        String xmrId = xmrIdInput.getText().toString().trim();
        String password = passwordInput.getText().toString();
        if (TextUtils.isEmpty(xmrId) || TextUtils.isEmpty(password)) {
            showLoginError(getString(R.string.gate_error_fill_both_fields));
            return;
        }

        showGroup(loadingGroup);
        loadingLabel.setText(R.string.gate_loading_signing_in);
        io.execute(() -> {
            try {
                ActivationApi.LoginResult result = ActivationApi.signInWithXmrId(xmrId, password);
                onLoginResult(result, null);
            } catch (IOException e) {
                runOnUiThread(() -> {
                    showGroup(loginGroup);
                    showLoginError(e.getMessage());
                });
            }
        });
    }

    private void openSignUpPage() {
        // Account creation (name, email, password, phone, recovery options,
        // addresses, OTP verification) is a long form best done on the
        // website -- see BUILDING.md for why this app only signs in with an
        // existing XMR ID rather than re-implementing /signup natively.
        Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse("https://xmrlablandingpage.onrender.com/signup"));
        startActivity(intent);
    }

    // ---------------------------------------------------------------
    // Shared login-result handling (Google and XMR ID both funnel here)
    // ---------------------------------------------------------------

    private void onLoginResult(ActivationApi.LoginResult result, @Nullable String fallbackEmail) {
        if (result.twoFactorRequired) {
            pendingToken = result.pendingToken;
            runOnUiThread(() -> {
                twoFactorCodeInput.setText("");
                twoFactorError.setVisibility(View.GONE);
                showGroup(twoFactorGroup);
            });
            return;
        }

        ActivationSession.setAccessToken(result.accessToken);
        if (result.refreshToken != null) {
            store.saveSession(result.refreshToken, result.email != null ? result.email : fallbackEmail, result.xmrId);
        }
        checkActivationThenRoute();
    }

    private void onTwoFactorVerifyClicked() {
        String code = twoFactorCodeInput.getText().toString().trim();
        if (TextUtils.isEmpty(code)) {
            twoFactorError.setText(R.string.gate_error_enter_code);
            twoFactorError.setVisibility(View.VISIBLE);
            return;
        }
        String token = pendingToken;
        if (token == null) {
            showGroup(loginGroup);
            return;
        }

        showGroup(loadingGroup);
        loadingLabel.setText(R.string.gate_loading_signing_in);
        io.execute(() -> {
            try {
                ActivationApi.LoginResult result = ActivationApi.verifyTwoFactorLogin(token, code);
                onLoginResult(result, null);
            } catch (IOException e) {
                runOnUiThread(() -> {
                    showGroup(twoFactorGroup);
                    twoFactorError.setText(e.getMessage());
                    twoFactorError.setVisibility(View.VISIBLE);
                });
            }
        });
    }

    // ---------------------------------------------------------------
    // Device activation check -- the actual gate
    // ---------------------------------------------------------------

    private void checkActivationThenRoute() {
        runOnUiThread(() -> {
            showGroup(loadingGroup);
            loadingLabel.setText(R.string.gate_loading_checking_device);
        });
        DeviceIdentity device = DeviceIdentity.read(this);
        io.execute(() -> {
            try {
                ActivationApi.ActivationResult result =
                        ActivationApi.checkActivation(ActivationSession.getAccessToken(), device);
                if (result.authorized) {
                    runOnUiThread(() -> {
                        startActivity(new Intent(this, MainActivity.class));
                        finish();
                    });
                } else {
                    runOnUiThread(() -> {
                        Intent intent = new Intent(this, ActivationFailedActivity.class);
                        intent.putExtra(ActivationFailedActivity.EXTRA_REASON, result.reason);
                        intent.putExtra(ActivationFailedActivity.EXTRA_DEVICE_ID, device.deviceId);
                        startActivity(intent);
                        finish();
                    });
                }
            } catch (IOException e) {
                runOnUiThread(() -> {
                    showGroup(loginGroup);
                    showLoginError(e.getMessage());
                });
            }
        });
    }

    private void showLoginError(@Nullable String message) {
        loginError.setText(TextUtils.isEmpty(message) ? getString(R.string.gate_error_generic) : message);
        loginError.setVisibility(View.VISIBLE);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        io.shutdownNow();
    }
}
