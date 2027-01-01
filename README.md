# Sound Box Relay

The Android app listens for incoming GCash payment notifications. It publishes the exact amount and, when enabled and present, the sender’s Philippine mobile number to a private ntfy topic. The ESP32 reads the same topic over HTTPS and uses its DFPlayer Mini to speak the amount. The phone and ESP32 can use different Wi-Fi or mobile networks.

## Run the Windows simulation

Install **Python 3** and **Android Studio** with **Android SDK Platform 35**, **SDK Build-Tools 35.0.0**, **Android SDK Platform-Tools** (ADB), **Android Emulator**, and an **API 35 Google APIs x86_64 system image**. Use Android Studio’s bundled JDK. If the emulator reports that hardware acceleration is unavailable, check Windows Hypervisor Platform. [Android Studio installation](https://developer.android.com/studio/install) · [Emulator acceleration](https://developer.android.com/studio/run/emulator-acceleration)

1. Clone the repository and open it in Android Studio. Let Gradle sync, then create and start an API 35 virtual phone in **Device Manager**.
2. In PowerShell from this folder, run `python .\simulate.py`. The receiver listens on Windows loopback and uses the installed Windows speech voice. Add `--silent` to print alerts without speaking.
3. Run the **app** configuration in Android Studio. You can also install the built debug APK with `adb install -r .\app\build\outputs\apk\debug\app-debug.apk`.
4. In **Sound Box Relay**, open **Notification access** and enable the app. Return to the app, scroll to **Laptop simulation**, select **Use laptop simulator**, then **Post sample notification**. Allow it to post Android notifications if asked.
5. PowerShell should print and speak **Demo payment received, 1000 pesos and 25 centavos**. To test the optional phone number, enable **Include sender’s mobile number**, save the connection, and post another sample.

The emulator sends to `http://10.0.2.2:8765/relay-demo`, which Android Emulator maps to Windows loopback. The debug app creates a synthetic notification and processes it through its Android notification listener. Real GCash notifications require a saved HTTPS connection. The Windows simulator stands in for both ntfy and the ESP32 speaker. [Emulator networking](https://developer.android.com/studio/run/emulator-networking-address)

## Use the remote speaker

1. Provision a private ntfy server with trusted HTTPS, message caching, and anonymous access denied. Give the phone a write-only user and the ESP32 a read-only user on one topic. For a self-hosted instance, configure `auth-file` and `auth-default-access: deny-all`, then run the following on the server with the same ntfy configuration used by its service. [ntfy access control](https://docs.ntfy.sh/config/#access-control) · [Access tokens](https://docs.ntfy.sh/publish/#access-tokens)

   ```sh
   ntfy user add phone-relay
   ntfy user add speaker-relay
   ntfy access phone-relay store-speaker wo
   ntfy access speaker-relay store-speaker ro
   ntfy token add phone-relay
   ntfy token add speaker-relay
   ```

2. Install Sound Box Relay on the Android phone that receives GCash alerts. Turn on GCash notifications, grant Sound Box Relay notification access, and save the server origin, topic, and phone publisher token in the app. Enable forwarding of mobile numbers if the speaker should read them aloud. Sender names, raw notification text, balances, and reference numbers are excluded from the payload.
3. On the ESP32, open [RelaySoundBox.ino](firmware/RelaySoundBox/RelaySoundBox.ino) in Arduino IDE. Select **ESP32 Dev Module** and install **DFRobotDFPlayerMini** and **ArduinoJson 7** through Library Manager. Copy `DeviceConfig.example.h` to `DeviceConfig.h` in the sketch folder. Enter the store’s 2.4 GHz Wi-Fi details, the same HTTPS server and topic, the read-only speaker token, and the trusted CA certificate for your server. The box needs working DNS and NTP as well as internet access to the relay.
4. Leave the DFPlayer wired as in the supplied sketch. Keep clips 1–33 in their original copy order on the FAT32 card. Append [1005.mp3](firmware/audio/1005.mp3) (“and”) and [1006.mp3](firmware/audio/1006.mp3) (“centavos”), in that order. The sketch uses DFPlayer track indices, so if the indices differ, rebuild the track order on a spare card and test it before replacing the store card.
5. Upload the sketch, then send `TEST` in the Arduino Serial Monitor at **115200 baud** with **Newline** selected. The box should say the sample amount and digits. For the live check, put the phone on mobile data, keep the ESP32 on store Wi-Fi, and verify a received payment on the phone and at the speaker.

The replacement sketch parses ntfy JSON and verifies the relay’s TLS certificate. Its wire format differs from the pasted sketch, so install the replacement firmware before testing with the app. Replace the Wi-Fi password and ntfy topic or credentials shown in the pasted sketch before live use. Keep the old MacroDroid publisher disabled for this topic.

## Delivery behavior

The parser supports the supplied notification wording, including amounts with commas and centavos. It ignores outgoing notifications and other apps. Supported amounts are ₱0.01 through ₱99,999.99. The receiver allows ten minutes from the notification for delivery, and the ESP32 plays alerts in sequence. A successful app status means the relay accepted the message. It does not confirm that the speaker played it. A GCash notification is a convenience alert. Check the GCash transaction history when confirming a payment.

Live notification content can vary by GCash and device version. The local demo uses a sample notification and Windows speech. The physical ESP32, DFPlayer, SD card, and a real GCash notification require the live checks above.
