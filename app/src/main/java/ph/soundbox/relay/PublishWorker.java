package ph.soundbox.relay;

import android.app.NotificationManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import androidx.work.Constraints;
import androidx.work.Data;
import androidx.work.ExistingWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkManager;
import androidx.work.Worker;
import androidx.work.WorkerParameters;
import java.io.IOException;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

public final class PublishWorker extends Worker {
    static void enqueue(Context context, RelaySettings settings, long timestamp,
                        String event, String payload, boolean speakerCheck) {
        Data data = new Data.Builder().putString("payload", payload).putString("event", event)
                .putBoolean("speaker_check", speakerCheck).putLong("timestamp", timestamp)
                .putString("revision", settings.revision()).build();
        Constraints constraints = new Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build();
        OneTimeWorkRequest request = new OneTimeWorkRequest.Builder(PublishWorker.class)
                .setInputData(data).setConstraints(constraints).build();
        WorkManager.getInstance(context).enqueueUniqueWork(event, ExistingWorkPolicy.KEEP, request);
    }

    public PublishWorker(Context context, WorkerParameters params) {
        super(context, params);
    }

    @Override public Result doWork() {
        Context context = getApplicationContext();
        RelaySettings settings = RelaySettings.load(context);
        boolean speakerCheck = getInputData().getBoolean("speaker_check", false);
        if (!settings.revision().equals(getInputData().getString("revision")) || !settings.live()) {
            return Result.failure();
        }
        if (!speakerCheck && !context.getSystemService(NotificationManager.class).isNotificationListenerAccessGranted(
                new ComponentName(context, PaymentListener.class))) {
            return Result.failure();
        }
        long timestamp = getInputData().getLong("timestamp", 0);
        long cutoff = System.currentTimeMillis() - PaymentListener.MAX_AGE_MS;
        if (timestamp <= cutoff) {
            status("Delivery expired after 10 minutes.");
            return Result.failure();
        }

        String event = getInputData().getString("event");
        if (event == null) return Result.failure();
        SharedPreferences sent = context.getSharedPreferences("sent_events", Context.MODE_PRIVATE);
        if (sent.contains(event)) return Result.success();
        HttpURLConnection connection = null;
        try {
            byte[] body = getInputData().getString("payload").getBytes(StandardCharsets.US_ASCII);
            connection = (HttpURLConnection) new URL(settings.server() + "/" + settings.topic()).openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(8000);
            connection.setReadTimeout(8000);
            connection.setRequestMethod("POST");
            connection.setRequestProperty("User-Agent", "SoundBoxRelay/0.3 (Android)");
            connection.setRequestProperty("Content-Type", "text/plain; charset=utf-8");
            connection.setRequestProperty("Authorization", "Bearer " + settings.token());
            connection.setDoOutput(true);
            connection.setFixedLengthStreamingMode(body.length);
            try (OutputStream output = connection.getOutputStream()) { output.write(body); }
            int code = connection.getResponseCode();
            if (code >= 200 && code < 300) {
                SharedPreferences.Editor history = sent.edit().putLong(event, timestamp);
                sent.getAll().forEach((id, time) -> { if ((Long) time <= cutoff) history.remove(id); });
                history.commit();
                status(speakerCheck ? "Speaker check accepted by the relay. Listen for “one, two, three” at the box."
                        : "Payment alert accepted by the relay.");
                return Result.success();
            }
            if (code == 408 || code == 429 || code >= 500) {
                status("Relay unavailable. Android will retry.");
                return Result.retry();
            }
            status("Relay rejected the alert (HTTP " + code + ").");
            return Result.failure();
        } catch (IOException exception) {
            status("Connection failed. Android will retry.");
            return Result.retry();
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private void status(String message) {
        Context context = getApplicationContext();
        if (RelaySettings.load(context).revision().equals(getInputData().getString("revision"))) {
            RelaySettings.prefs(context).edit().putString("status", message).apply();
        }
    }
}
