package com.xmrlab.android.activation;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Button;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import com.xmrlab.android.R;

/**
 * Shown instead of MainActivity whenever ActivationGateActivity's
 * checkActivation() call comes back unauthorized. Explains why in plain
 * language and points the user at the website to pay/wait/contact support,
 * matching backend/routes/activation.ts's "reason" values:
 * not_registered | pending | rejected.
 */
public class ActivationFailedActivity extends AppCompatActivity {

    public static final String EXTRA_REASON = "reason";
    public static final String EXTRA_DEVICE_ID = "device_id";

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_activation_failed);

        String reason = getIntent().getStringExtra(EXTRA_REASON);
        String deviceId = getIntent().getStringExtra(EXTRA_DEVICE_ID);
        if (reason == null) {
            reason = "not_registered";
        }

        TextView title = findViewById(R.id.failed_title);
        TextView message = findViewById(R.id.failed_message);
        TextView deviceIdView = findViewById(R.id.failed_device_id);

        switch (reason) {
            case "pending":
                title.setText(R.string.gate_failed_pending_title);
                message.setText(R.string.gate_failed_pending_message);
                break;
            case "rejected":
                title.setText(R.string.gate_failed_rejected_title);
                message.setText(R.string.gate_failed_rejected_message);
                break;
            case "not_registered":
            default:
                title.setText(R.string.gate_failed_not_registered_title);
                message.setText(R.string.gate_failed_not_registered_message);
                break;
        }

        if (deviceId != null) {
            deviceIdView.setText(getString(R.string.gate_failed_device_id_format, deviceId));
        } else {
            deviceIdView.setVisibility(android.view.View.GONE);
        }

        Button openWebsite = findViewById(R.id.failed_open_website_button);
        openWebsite.setOnClickListener(v -> {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse("https://xmrlablandingpage.onrender.com/devices"));
            startActivity(intent);
        });

        Button signOut = findViewById(R.id.failed_sign_out_button);
        signOut.setOnClickListener(v -> {
            new ActivationStore(this).clear();
            ActivationSession.clear();
            Intent intent = new Intent(this, ActivationGateActivity.class);
            intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            startActivity(intent);
            finish();
        });

        Button retry = findViewById(R.id.failed_retry_button);
        retry.setOnClickListener(v -> {
            Intent intent = new Intent(this, ActivationGateActivity.class);
            intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            startActivity(intent);
            finish();
        });
    }

    @Override
    public void onBackPressed() {
        finishAffinity();
    }
}
