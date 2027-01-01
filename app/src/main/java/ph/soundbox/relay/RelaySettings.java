package ph.soundbox.relay;

import android.content.Context;
import android.content.SharedPreferences;
import java.net.URI;
import java.util.UUID;

record RelaySettings(String server, String topic, String token, boolean phone, String revision) {
    static final String DEMO_SERVER = "http://10.0.2.2:8765";
    static final String DEMO_TOPIC = "relay-demo";

    static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("relay", Context.MODE_PRIVATE);
    }

    static RelaySettings load(Context context) {
        SharedPreferences prefs = prefs(context);
        return new RelaySettings(prefs.getString("server", ""), prefs.getString("topic", ""),
                prefs.getString("token", ""), prefs.getBoolean("phone", false),
                prefs.getString("revision", ""));
    }

    static void save(Context context, String server, String topic, String token, boolean phone) {
        RelaySettings existing = load(context);
        if (existing.server.equals(server) && existing.topic.equals(topic)
                && existing.token.equals(token) && existing.phone == phone) return;
        prefs(context).edit().putString("server", server).putString("topic", topic)
                .putString("token", token).putBoolean("phone", phone)
                .putString("revision", UUID.randomUUID().toString()).remove("status").apply();
    }

    boolean demo() {
        return BuildConfig.DEBUG && DEMO_SERVER.equals(server) && DEMO_TOPIC.equals(topic) && token.isEmpty();
    }

    boolean live() {
        try {
            URI uri = URI.create(server);
            return server.length() <= 250 && "https".equals(uri.getScheme())
                    && uri.getHost() != null && uri.getUserInfo() == null
                    && uri.getRawQuery() == null && uri.getRawFragment() == null
                    && uri.getRawPath().isEmpty() && topic.matches("[A-Za-z0-9_-]{1,64}")
                    && token.matches("tk_[A-Za-z0-9_-]{8,128}");
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }
}
