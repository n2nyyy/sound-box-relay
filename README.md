# Sound Box Relay

Sound Box Relay forwards incoming GCash payment notifications from an Android phone to an ESP32 and DFPlayer Mini. The phone and sound box can be on different networks. Both connect to a private HTTPS relay. This project includes a Cloudflare Workers and D1 relay that you can deploy on the Free plan without a VPS or a domain.

## Install on your Android phone

1. Open **SoundBoxRelay.apk** on the phone that receives GCash notifications. If Android asks, allow the browser or file manager you used to install apps from that source. The app requires Android 8.1 or newer. [Android install instructions](https://support.google.com/pixelphone/answer/7391672)
2. Open **Sound Box Relay**, enter the HTTPS server address, private topic, and phone publisher token, and tap **Save connection**.
3. For live GCash alerts, turn on GCash notifications. In Sound Box Relay, tap **Open notification access** and enable the app. **Include sender’s mobile number** is optional. The app forwards the amount and, when enabled and present, the number. It excludes names, references, balances, and raw notification text.

## Deploy the relay

Follow the [Cloudflare deployment guide](relay/README.md) to create the Worker and D1 database, generate the two tokens, and configure your phone and ESP32. An existing private ntfy service with caching also supports the same publish and poll requests.

## Configure the ESP32

1. Open [RelaySoundBox.ino](firmware/RelaySoundBox/RelaySoundBox.ino) in Arduino IDE. Use the **Arduino-ESP32 3.3.12** board package, select **ESP32 Dev Module**, and install **DFRobotDFPlayerMini** and **ArduinoJson 7** in Library Manager. Copy `DeviceConfig.example.h` to `DeviceConfig.h`. Set the store’s 2.4 GHz Wi-Fi details, relay origin and topic, and read-only speaker token. Leave `ROOT_CA` empty for the built-in public CA bundle, or set it to the trusted PEM for a private CA. The ESP32 needs working DNS and NTP.
2. Keep the DFPlayer wiring and clips 1–33 from the original sound box. Append [1005.mp3](firmware/audio/1005.mp3) (“and”) and [1006.mp3](firmware/audio/1006.mp3) (“centavos”), in that order, to the FAT32 card. Playback uses DFPlayer track indexes.
3. Flash the updated sketch to the ESP32. If the box is already at the store, someone there needs to connect the ESP32 by USB and flash it. Replace the Wi-Fi password and relay credentials exposed in the original sketch before using this setup.

## Test the real speaker from your phone

1. Put the phone on mobile data and leave the ESP32 connected to store Wi-Fi. In the app, tap **Check remote speaker**. No GCash transaction or notification access is needed for this check.
2. The app should report that the relay accepted the check. Ask someone within earshot of the ESP32 to confirm the box says **“one, two, three.”** This verifies playback at the far end.
3. To test payment detection, have the phone receive a real GCash payment. Compare the amount on the notification, the speaker announcement, and the entry in GCash transaction history.

The parser supports the supplied GCash wording and amounts from ₱0.01 through ₱99,999.99, including centavos. Alerts expire ten minutes after posting. The app reports relay acceptance, and the person at the speaker confirms playback. Use GCash transaction history to confirm a payment.
