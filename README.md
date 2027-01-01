# Sound Box Relay

Sound Box Relay forwards incoming GCash payment notifications from an Android phone to an ESP32 and DFPlayer Mini. The phone and sound box can be on different networks. Both connect to the same private ntfy relay over HTTPS.

## Install on your Android phone

1. On the phone that receives GCash notifications, sign in to GitHub and download **SoundBoxRelay.apk** from the [latest release](https://github.com/n2nyyy/sound-box-relay/releases/latest). Open the downloaded APK to install it. If Android asks, allow the browser or file manager you used to install apps from that source. The app requires Android 8.1 or newer. [Android install instructions](https://support.google.com/pixelphone/answer/7391672)
2. Open **Sound Box Relay**, enter the HTTPS server address, private topic, and phone publisher token, and tap **Save connection**.
3. For live GCash alerts, turn on GCash notifications. In Sound Box Relay, tap **Open notification access** and enable the app. **Include sender’s mobile number** is optional. The app forwards the amount and, when enabled and present, the number. It excludes names, references, balances, and raw notification text.

## Configure the relay and ESP32

1. Set up a private ntfy server with trusted HTTPS, message caching, and anonymous access denied. For a self-hosted instance, configure `auth-file` and `auth-default-access: deny-all`, then run these commands with the same ntfy configuration used by its service. [ntfy access control](https://docs.ntfy.sh/config/#access-control) · [Access tokens](https://docs.ntfy.sh/publish/#access-tokens)

   ```sh
   ntfy user add phone-relay
   ntfy user add speaker-relay
   ntfy access phone-relay store-speaker wo
   ntfy access speaker-relay store-speaker ro
   ntfy token add phone-relay
   ntfy token add speaker-relay
   ```

2. Open [RelaySoundBox.ino](firmware/RelaySoundBox/RelaySoundBox.ino) in Arduino IDE. Select **ESP32 Dev Module** and install **DFRobotDFPlayerMini** and **ArduinoJson 7** in Library Manager. Copy `DeviceConfig.example.h` to `DeviceConfig.h` in the sketch folder. Set the store’s 2.4 GHz Wi-Fi details, relay origin and topic, read-only speaker token, and trusted CA certificate for your relay. The ESP32 needs working DNS and NTP.
3. Keep the DFPlayer wiring and clips 1–33 from the original sound box. Append [1005.mp3](firmware/audio/1005.mp3) (“and”) and [1006.mp3](firmware/audio/1006.mp3) (“centavos”), in that order, to the FAT32 card. Playback uses DFPlayer track indexes.
4. Flash the updated sketch to the ESP32. If the original sketch is still installed and the box is already at the store, someone there needs to connect the ESP32 by USB and flash it. Replace the Wi-Fi password and relay credentials exposed in the original sketch before using this setup.

## Test the real speaker from your phone

1. Put the phone on mobile data and leave the ESP32 connected to store Wi-Fi. In the app, tap **Check remote speaker**. No GCash transaction or notification access is needed for this check.
2. The app should report that the relay accepted the check. Ask someone within earshot of the ESP32 to confirm the box says **“one, two, three.”** This verifies playback at the far end.
3. To test payment detection, have the phone receive a real GCash payment. Compare the amount on the notification, the speaker announcement, and the entry in GCash transaction history.

The parser supports the supplied GCash wording and amounts from ₱0.01 through ₱99,999.99, including centavos. Alerts expire ten minutes after posting. The app reports relay acceptance, and the person at the speaker confirms playback. Use GCash transaction history to confirm a payment.
