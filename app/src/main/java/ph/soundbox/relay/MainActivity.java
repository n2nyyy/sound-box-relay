package ph.soundbox.relay;

import android.app.Activity;
import android.app.NotificationManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import java.util.UUID;

public final class MainActivity extends Activity {
    private static final int INK = Color.rgb(20, 41, 38);
    private static final int MUTED = Color.rgb(69, 90, 84);
    private static final int GREEN = Color.rgb(0, 101, 76);
    private static final int PAPER = Color.rgb(244, 249, 246);
    private EditText server, topic, token;
    private Switch sharePhone;
    private TextView access, delivery;
    private LinearLayout content;
    private final SharedPreferences.OnSharedPreferenceChangeListener changes = (prefs, key) -> {
        if ("status".equals(key)) showDelivery();
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(PAPER);
        scroll.setFillViewport(true);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(content);
        setContentView(scroll);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        scroll.setOnApplyWindowInsetsListener((view, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                var bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                content.setPadding(dp(22) + bars.left, dp(22) + bars.top,
                        dp(22) + bars.right, dp(24) + bars.bottom);
            }
            return insets;
        });
        content.setPadding(dp(22), dp(22), dp(22), dp(24));

        text("Sound Box Relay", 30, INK, true);
        text("Announce incoming GCash payments on your store speaker.", 16, MUTED, false);
        section("Notification access");
        access = text("", 15, GREEN, true);
        text("Allow Android notification access so the relay can read incoming GCash alerts.", 15, MUTED, false);
        button("Open notification access", false, () ->
                startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)));

        section("Relay connection");
        server = field("Server address", "https://relay.example.com", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        topic = field("Private topic", "store-speaker", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        token = field("Publisher token", "tk_…", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        sharePhone = new Switch(this);
        sharePhone.setText("Include sender’s mobile number");
        sharePhone.setTextSize(15);
        sharePhone.setTextColor(INK);
        sharePhone.setMinHeight(dp(48));
        add(sharePhone, 6);
        text("When enabled, the speaker reads the number aloud if GCash includes it.", 14, MUTED, false);
        button("Save connection", true, this::saveConnection);
        button("Check remote speaker", false, this::checkSpeaker);
        delivery = text("", 15, MUTED, false);
        delivery.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);

        showSettings();
        RelaySettings.prefs(this).registerOnSharedPreferenceChangeListener(changes);
    }

    @Override protected void onResume() {
        super.onResume();
        access.setText(hasAccess() ? "Access enabled" : "Access needed");
        showDelivery();
    }

    @Override protected void onDestroy() {
        RelaySettings.prefs(this).unregisterOnSharedPreferenceChangeListener(changes);
        super.onDestroy();
    }

    private boolean hasAccess() {
        return getSystemService(NotificationManager.class).isNotificationListenerAccessGranted(
                new ComponentName(this, PaymentListener.class));
    }

    private void saveConnection() {
        String address = server.getText().toString().trim().replaceFirst("/+$", "");
        String channel = topic.getText().toString().trim();
        String credential = token.getText().toString().trim();
        RelaySettings candidate = new RelaySettings(address, channel, credential, sharePhone.isChecked(), "");
        if (!candidate.live()) {
            delivery.setText("Enter an HTTPS server address, a topic with letters, digits, underscores or hyphens, and an ntfy publisher token.");
            return;
        }
        RelaySettings.save(this, address, channel, credential, candidate.phone());
        showSettings();
        delivery.setText("Connection saved. Waiting for a matching notification.");
    }

    private void showSettings() {
        RelaySettings saved = RelaySettings.load(this);
        server.setText(saved.server());
        topic.setText(saved.topic());
        token.setText(saved.token());
        sharePhone.setChecked(saved.phone());
    }

    private void showDelivery() {
        RelaySettings settings = RelaySettings.load(this);
        if (!settings.live()) {
            delivery.setText("Save a connection to start.");
            return;
        }
        delivery.setText(RelaySettings.prefs(this).getString("status", "Ready for an incoming GCash notification."));
    }

    private void checkSpeaker() {
        RelaySettings settings = RelaySettings.load(this);
        if (!settings.live()) {
            delivery.setText("Save your relay connection before checking the speaker.");
            return;
        }
        long timestamp = System.currentTimeMillis();
        String event = UUID.randomUUID().toString();
        String payload = "relay-test-v1/" + timestamp / 1000 + "/" + event + "/0/-";
        RelaySettings.prefs(this).edit().putString("status", "Speaker check queued.").apply();
        PublishWorker.enqueue(this, settings, timestamp, event, payload, true);
    }

    private EditText field(String label, String hint, int inputType) {
        TextView caption = text(label, 14, INK, true);
        EditText field = new EditText(this);
        field.setId(View.generateViewId());
        caption.setLabelFor(field.getId());
        field.setHint(hint);
        field.setTextSize(16);
        field.setInputType(inputType);
        field.setSingleLine();
        field.setSaveEnabled(false);
        add(field, 0);
        return field;
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        add(view, 6);
        return view;
    }

    private void section(String title) {
        TextView heading = text(title, 21, INK, true);
        LinearLayout.LayoutParams layout = (LinearLayout.LayoutParams) heading.getLayoutParams();
        layout.topMargin = dp(24);
        if (Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
    }

    private void button(String label, boolean primary, Runnable action) {
        Button button = new Button(this);
        button.setText(label);
        button.setAllCaps(false);
        button.setTextSize(15);
        button.setTextColor(primary ? Color.WHITE : GREEN);
        GradientDrawable background = new GradientDrawable();
        background.setCornerRadius(dp(12));
        background.setColor(primary ? GREEN : Color.rgb(225, 239, 232));
        button.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x22000000), background, null));
        button.setMinHeight(dp(48));
        button.setOnClickListener(view -> action.run());
        add(button, 10);
    }

    private void add(View view, int gap) {
        LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(-1, -2);
        layout.topMargin = dp(gap);
        content.addView(view, layout);
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
}
