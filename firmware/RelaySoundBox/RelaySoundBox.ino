#include <ArduinoJson.h>
#include <DFRobotDFPlayerMini.h>
#include <HTTPClient.h>
#include <Preferences.h>
#include <WiFi.h>
#include <WiFiClientSecure.h>
#include <time.h>

#if __has_include("DeviceConfig.h")
#include "DeviceConfig.h"
#else
#include "DeviceConfig.example.h"
#endif

constexpr unsigned long POLL_INTERVAL_MS = 6000;
constexpr unsigned long CLIP_TIMEOUT_MS = 6000;
constexpr time_t ALERT_LIFETIME_SECONDS = 600;
constexpr int MAX_CLIPS = 32;
constexpr int HISTORY_SIZE = 128;

DFRobotDFPlayerMini player;
Preferences storage;
char announced[HISTORY_SIZE][37] = {};
bool storageReady = false;
String cursor;
time_t cursorTime = 0;
unsigned int nextHistory = 0;
uint8_t clips[MAX_CLIPS];
int clipCount = 0;
int nextClip = 0;
bool playing = false;
unsigned long clipStarted = 0;
unsigned long lastPoll = 0;

void addClip(uint8_t index) {
  if (clipCount < MAX_CLIPS) clips[clipCount++] = index;
}

void addUnder100(int amount) {
  if (amount >= 20) {
    addClip(18 + amount / 10);
    amount %= 10;
  }
  if (amount > 0) addClip(amount);
}

void addPesos(long amount) {
  if (amount == 0) addClip(33);
  if (amount >= 1000) {
    addUnder100(amount / 1000);
    addClip(29);
    amount %= 1000;
  }
  if (amount >= 100) {
    addUnder100(amount / 100);
    addClip(28);
    amount %= 100;
  }
  addUnder100(amount);
}

void playNext() {
  playing = nextClip < clipCount;
  if (!playing) return;
  player.play(clips[nextClip++]);
  clipStarted = millis();
}

void announce(long centavos, const char* phone) {
  clipCount = 0;
  nextClip = 0;
  addClip(30);
  addPesos(centavos / 100);
  addClip(31);
  if (centavos % 100 != 0) {
    addClip(34);
    addUnder100(centavos % 100);
    addClip(35);
  }
  if (phone[0] != '-') {
    addClip(32);
    for (const char* digit = phone; *digit; digit++) addClip(*digit == '0' ? 33 : *digit - '0');
  }
  playNext();
}

bool digitsOnly(const char* value) {
  if (!*value) return false;
  for (; *value; value++) if (*value < '0' || *value > '9') return false;
  return true;
}

bool validPhone(const char* phone) {
  return strcmp(phone, "-") == 0 ||
    (strlen(phone) == 11 && phone[0] == '0' && phone[1] == '9' && digitsOnly(phone));
}

bool validEvent(const char* event) {
  if (strlen(event) != 36) return false;
  for (int i = 0; i < 36; i++) {
    char character = event[i];
    if (i == 8 || i == 13 || i == 18 || i == 23) {
      if (character != '-') return false;
    } else if (!isxdigit(static_cast<unsigned char>(character))) {
      return false;
    }
  }
  return true;
}

bool handleAlert(const char* message, time_t now) {
  if (strlen(message) >= 96) return false;
  char body[96];
  strcpy(body, message);
  char* fields[5];
  fields[0] = body;
  for (int i = 1; i < 5; i++) {
    char* separator = strchr(fields[i - 1], '/');
    if (!separator) return false;
    *separator = '\0';
    fields[i] = separator + 1;
  }
  const char* timestamp = fields[1];
  const char* event = fields[2];
  const char* amount = fields[3];
  const char* phone = fields[4];
  const bool speakerCheck = strcmp(fields[0], "relay-test-v1") == 0;
  if ((!speakerCheck && strcmp(fields[0], "relay-v1") != 0) || strlen(timestamp) != 10 || !digitsOnly(timestamp)
      || !validEvent(event) || strlen(amount) > 7 || !digitsOnly(amount) || !validPhone(phone)) return false;

  const time_t posted = strtoll(timestamp, nullptr, 10);
  const long centavos = atol(amount);
  if (posted <= now - ALERT_LIFETIME_SECONDS || posted > now + 60) return false;
  if (speakerCheck ? (strcmp(amount, "0") != 0 || strcmp(phone, "-") != 0)
                   : (centavos < 1 || centavos > 9999999)) return false;
  for (const auto& previous : announced) if (strcmp(previous, event) == 0) return false;

  char indexKey[8];
  snprintf(indexKey, sizeof(indexKey), "e%u", nextHistory);
  if (storage.putString(indexKey, event) == 0) return false;
  strcpy(announced[nextHistory], event);
  nextHistory = (nextHistory + 1) % HISTORY_SIZE;
  storage.putUInt("next", nextHistory);
  if (speakerCheck) {
    clipCount = 0;
    nextClip = 0;
    addClip(1);
    addClip(2);
    addClip(3);
    playNext();
    Serial.println("Remote speaker check started.");
  } else {
    announce(centavos, phone);
  }
  return true;
}

void pollRelay(time_t now) {
  WiFiClientSecure client;
  if (ROOT_CA[0] != '\0') client.setCACert(ROOT_CA);
  else client.useBuiltinCACertBundle();
  HTTPClient http;
  http.setUserAgent("SoundBoxRelay/0.3 (ESP32)");
  http.setConnectTimeout(4000);
  http.setTimeout(4000);
  http.setFollowRedirects(HTTPC_DISABLE_FOLLOW_REDIRECTS);
  String url = String(NTFY_URL) + "/" + NTFY_TOPIC + "/json?poll=1&since=";
  if (cursor.isEmpty() || cursorTime <= now - ALERT_LIFETIME_SECONDS)
    url += String(static_cast<unsigned long>(now - ALERT_LIFETIME_SECONDS));
  else url += cursor;
  if (!http.begin(client, url)) return;
  http.addHeader("Authorization", String("Bearer ") + NTFY_READ_TOKEN);
  int status = http.GET();
  if (status != 200) {
    Serial.printf("Relay polling failed (%d).\n", status);
    http.end();
    return;
  }
  String response = http.getString();
  http.end();

  int start = 0;
  while (start < response.length()) {
    int end = response.indexOf('\n', start);
    // A partial final record can occur if the connection drops. Fetch it on the next poll.
    if (end < 0) break;
    JsonDocument data;
    auto error = deserializeJson(data, response.c_str() + start, end - start);
    start = end + 1;
    if (error || strcmp(data["event"] | "", "message") != 0) continue;
    const char* id = data["id"] | "";
    if (strlen(id) != 12 || strspn(id, "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789") != 12) continue;
    cursor = id;
    cursorTime = data["time"] | now;
    if (handleAlert(data["message"] | "", now)) break;
  }
}

void setup() {
  Serial.begin(115200);
  Serial2.begin(9600, SERIAL_8N1, 16, 17);
  delay(1500);
  if (!player.begin(Serial2, false)) Serial.println("Check the DFPlayer wiring and SD card.");
  player.volume(25);
  delay(300);
  player.EQ(DFPLAYER_EQ_NORMAL);

  storageReady = storage.begin("relay-alerts", false);
  if (storageReady) {
    nextHistory = storage.getUInt("next", 0) % HISTORY_SIZE;
    for (int i = 0; i < HISTORY_SIZE; i++) {
      char key[8];
      snprintf(key, sizeof(key), "e%d", i);
      if (storage.isKey(key)) storage.getString(key, announced[i], sizeof(announced[i]));
    }
  } else {
    Serial.println("Could not open alert history. Remote playback disabled.");
  }
  WiFi.mode(WIFI_STA);
  WiFi.setAutoReconnect(true);
  WiFi.begin(WIFI_SSID, WIFI_PASSWORD);
  configTime(0, 0, "pool.ntp.org", "time.nist.gov");
  Serial.println("Sound box ready. Use Check remote speaker on the phone.");
}

void loop() {
  if (player.available() && player.readType() == DFPlayerPlayFinished && playing) playNext();
  if (playing && millis() - clipStarted > CLIP_TIMEOUT_MS) playNext();
  if (playing || !storageReady || WiFi.status() != WL_CONNECTED || millis() - lastPoll < POLL_INTERVAL_MS) return;
  time_t now = time(nullptr);
  if (now < 1700000000) return;
  lastPoll = millis();
  pollRelay(now);
}
