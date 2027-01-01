package ph.soundbox.relay;

import android.app.Notification;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import androidx.work.Constraints;
import androidx.work.Data;
import androidx.work.ExistingWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkManager;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

public final class PaymentListener extends NotificationListenerService {
    static final String DEMO_TAG = "relay-demo-payment";
    static final long MAX_AGE_MS = 10 * 60_000L;
    private static final String GCASH = "com.globe.gcash.android";

    @Override public void onNotificationPosted(StatusBarNotification posted) {
        String source = posted.getPackageName();
        boolean demo = BuildConfig.DEBUG && getPackageName().equals(source) && DEMO_TAG.equals(posted.getTag());
        if (!demo && !GCASH.equals(source)) return;

        RelaySettings settings = RelaySettings.load(this);
        if (demo ? !settings.demo() : !settings.live()) return;
        Notification notification = posted.getNotification();
        if ((notification.flags & Notification.FLAG_GROUP_SUMMARY) != 0) return;
        Bundle extras = notification.extras;
        if (extras == null) return;
        Payment payment = Payment.parse(extras.getCharSequence(Notification.EXTRA_BIG_TEXT));
        if (payment == null) payment = Payment.parse(extras.getCharSequence(Notification.EXTRA_TEXT));
        if (payment == null) return;

        long timestamp = posted.getPostTime();
        long age = System.currentTimeMillis() - timestamp;
        if (age > MAX_AGE_MS || age < -60_000) return;
        long notificationTime = notification.when > 0 ? notification.when : timestamp;
        String identity = posted.getKey() + "/" + notificationTime + "/" + payment.centavos();
        String event = UUID.nameUUIDFromBytes(identity.getBytes(StandardCharsets.UTF_8)).toString();
        String phone = settings.phone() && payment.phone() != null ? payment.phone() : "-";
        String payload = "relay-v1/" + timestamp / 1000 + "/" + event + "/" + payment.centavos() + "/" + phone;
        Data data = new Data.Builder().putString("payload", payload).putString("event", event).putBoolean("demo", demo)
                .putLong("timestamp", timestamp).putString("revision", settings.revision()).build();
        Constraints constraints = new Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build();
        OneTimeWorkRequest request = new OneTimeWorkRequest.Builder(PublishWorker.class)
                .setInputData(data).setConstraints(constraints).build();
        WorkManager.getInstance(this).enqueueUniqueWork(event, ExistingWorkPolicy.KEEP, request);
    }
}
