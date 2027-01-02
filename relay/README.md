# Deploy the private Cloudflare relay

The Android app publishes with one token. The ESP32 polls with a different token. D1 holds the messages while the box is offline or playing another alert. The relay accepts both payment alerts and **Check remote speaker** requests from Sound Box Relay. It expires an alert ten minutes after the phone posted it and runs a cleanup job every five minutes.

## 1. Prepare Cloudflare

Use a Cloudflare account on the **Workers Free** plan. In **Workers & Pages**, set your free `workers.dev` account subdomain if you do not already have one. This gives the Worker an HTTPS address without a domain purchase. The commands below are for Windows PowerShell with Node.js 22.19 or newer. You only need the computer while setting up or updating the relay. [Cloudflare subdomain setup](https://developers.cloudflare.com/workers/configuration/routing/workers-dev/) · [Free plan limits](https://developers.cloudflare.com/workers/platform/limits/)

From the Sound Box Relay project folder, run:

```powershell
cd relay
npm.cmd ci
npx.cmd wrangler login
Copy-Item wrangler.example.jsonc wrangler.jsonc
```

Approve the Wrangler login in your browser. Run the rest of the terminal commands from this `relay` folder.

## 2. Create D1 and deploy

```powershell
npx.cmd wrangler d1 create soundbox-relay --update-config=false
```

Copy the database ID from the output. In your local `wrangler.jsonc`, replace the placeholder `database_id` with that ID. Leave `binding` as `DB` and `RELAY_TOPIC` as `store-speaker` for the example below. The local config is ignored by Git. [Cloudflare D1 setup](https://developers.cloudflare.com/d1/get-started/)

```powershell
npx.cmd wrangler d1 migrations apply DB --remote
npx.cmd wrangler deploy
```

Confirm Wrangler's remote migration prompt. Copy the Worker URL printed by the deploy command, such as `https://soundbox-relay.my-account.workers.dev`. The deployed Worker rejects publishing and polling until both tokens are set.

## 3. Create and install the two tokens

Run these commands once. They generate two separate random tokens on your computer and save them as Cloudflare Worker secrets. Check that both uploads succeeded before proceeding. [Cloudflare Worker secrets](https://developers.cloudflare.com/workers/configuration/secrets/)

```powershell
$phoneToken = node -e "console.log('tk_' + require('node:crypto').randomBytes(32).toString('hex'))"
$speakerToken = node -e "console.log('tk_' + require('node:crypto').randomBytes(32).toString('hex'))"
$phoneToken | npx.cmd wrangler secret put PUBLISH_TOKEN
$speakerToken | npx.cmd wrangler secret put SPEAKER_TOKEN
npx.cmd wrangler secret list
```

Use `$phoneToken` and `$speakerToken` in that PowerShell window to display each value when filling in your devices. Save them in your password manager. Cloudflare lists the secret names and hides their values. Keep the tokens out of GitHub and shared screenshots.

Optional check before configuring the ESP32. A poll with no token should return HTTP **401**. The speaker token should return HTTP **200**. An empty body means the queue is clear.

```powershell
$relayUrl = Read-Host "Paste the Worker URL without a trailing slash"
$since = [DateTimeOffset]::UtcNow.ToUnixTimeSeconds() - 600
$pollUrl = "$relayUrl/store-speaker/json?poll=1&since=$since"
curl.exe -i -A "SoundBoxRelay/0.3 (setup)" "$pollUrl"
curl.exe -i -A "SoundBoxRelay/0.3 (setup)" -H "Authorization: Bearer $speakerToken" "$pollUrl"
```

## 4. Configure the phone and ESP32

Install or update **Sound Box Relay 0.3.0** on the Android phone. In the app, enter the **Worker URL** by itself, **Private topic** `store-speaker`, and **Publisher token** `$phoneToken`. Tap **Save connection**.

Copy [DeviceConfig.example.h](../firmware/RelaySoundBox/DeviceConfig.example.h) to `DeviceConfig.h` beside the sketch. Put the store's **2.4 GHz Wi-Fi** details in `WIFI_SSID` and `WIFI_PASSWORD`. Use the Worker URL in `NTFY_URL`, `store-speaker` in `NTFY_TOPIC`, and `$speakerToken` in `NTFY_READ_TOKEN`. Paste the actual token value in the C++ string. Leave `ROOT_CA` empty so the updated firmware uses the ESP32's public CA bundle to verify Cloudflare's HTTPS certificate.

Use **Arduino IDE**, Arduino-ESP32 board package **3.3.12**, board **ESP32 Dev Module**, and the **DFRobotDFPlayerMini** and **ArduinoJson 7** libraries. Flash [RelaySoundBox.ino](../firmware/RelaySoundBox/RelaySoundBox.ino) over USB. If the box is already at the store, someone there needs to do this step. The ESP32 needs internet access and time synchronization. The existing voice clips 1, 2, and 3 are enough for the speaker check. [Full SD-card setup](../README.md#configure-the-esp32)

## 5. Verify the real speaker

1. Turn off Wi-Fi on the phone and leave the ESP32 on store Wi-Fi.
2. Tap **Check remote speaker**. The app should report that the relay accepted the check. Ask someone near the box to confirm it says **“one, two, three.”**
3. Enable **Notification access** on the Android phone. Receive a real GCash payment and compare the amount in GCash history with the speaker announcement.

If the phone reports HTTP **401**, verify it has the publisher token and the ESP32 has the speaker token. If the phone reports success but the speaker stays quiet, check ESP32 Serial Monitor at **115200 baud**. An HTTP **401** there points to its token. A negative HTTP status points to a connection or TLS problem. Check store Wi-Fi, DNS, and internet time synchronization. If serial reports `Remote speaker check started.` and you hear nothing, check the DFPlayer, its SD card, speaker wiring, and clips 1–3. Cloudflare's `workers.dev` address applies Browser Integrity Check, so use the updated clients, which send descriptive application identifiers. [Cloudflare automated clients](https://developers.cloudflare.com/workers/configuration/routing/workers-dev/#browser-integrity-check-on-workersdev)
