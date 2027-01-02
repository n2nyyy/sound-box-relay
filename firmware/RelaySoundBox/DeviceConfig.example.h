#pragma once

constexpr char WIFI_SSID[] = "YOUR_2_4_GHZ_WIFI";
constexpr char WIFI_PASSWORD[] = "YOUR_WIFI_PASSWORD";
constexpr char NTFY_URL[] = "https://relay.example.com";
constexpr char NTFY_TOPIC[] = "store-speaker";
constexpr char NTFY_READ_TOKEN[] = "tk_REPLACE_WITH_SUBSCRIBER_TOKEN";

// Empty uses the ESP32's built-in public CA bundle. Set a PEM for a private CA.
constexpr char ROOT_CA[] = "";
