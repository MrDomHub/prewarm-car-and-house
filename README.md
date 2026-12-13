# Prewarm Car and House

End-to-end setup to prewarm your house and car from a **Samsung Galaxy Watch (Wear OS)** via a **secured Cloudflare Worker** calling **Home Assistant webhooks**.

```
Galaxy Watch (Wear OS)
   │  HTTPS POST /house | /car | /both
   │  Authorization: Bearer <CLIENT_API_TOKEN>
   │  (+ optional X-Prewarm-Timestamp / X-Prewarm-Signature HMAC-SHA256)
   ▼
Cloudflare Worker (prewarm-car-and-house)
   │  Constant-time token check (+ optional HMAC replay window)
   │  POST <HA_BASE_URL>/api/webhook/<SECRET_WEBHOOK_ID>
   ▼
Home Assistant
   ├── Prewarm: House (19.5°C)
   ├── Prewarm: Car (Climate + heated driver's seat & wheel if < 10°C)
   └── Prewarm: Car and House (triggers both)
```

## Repository Structure

| Path | Description |
| --- | --- |
| [`homeassistant/automations.yaml`](homeassistant/automations.yaml) | Three Home Assistant webhook automations |
| [`cloudflare-worker/`](cloudflare-worker/) | Secured TypeScript Cloudflare Worker proxy + unit tests |
| [`wearos-app/`](wearos-app/) | Samsung Galaxy Watch (Wear OS, Jetpack Compose) app |

## 1. Home Assistant Setup

1. Open [`homeassistant/automations.yaml`](homeassistant/automations.yaml).
2. Replace the placeholder entity IDs with your actual entities:
   - `climate.boiler_thermostat`
   - `climate.car_climate`
   - `switch.car_heated_seat_driver`
   - `switch.car_heated_steering_wheel`
   - `sensor.car_outside_temperature` (adjust the `below: 10` threshold if desired)
3. Generate three random webhook IDs (for example with `openssl rand -hex 24`) and replace:
   - `REPLACE_WITH_HOUSE_WEBHOOK_ID`
   - `REPLACE_WITH_CAR_WEBHOOK_ID`
   - `REPLACE_WITH_BOTH_WEBHOOK_ID`
4. Add the automations to Home Assistant and reload automations.

## 2. Cloudflare Worker Setup

```bash
cd cloudflare-worker
npm install
npm test
```

Configure secrets and deploy:

```bash
npx wrangler secret put CLIENT_API_TOKEN
npx wrangler secret put HA_BASE_URL
npx wrangler secret put HA_WEBHOOK_HOUSE
npx wrangler secret put HA_WEBHOOK_CAR
npx wrangler secret put HA_WEBHOOK_BOTH

# Optional: if Home Assistant sits behind Cloudflare Access
npx wrangler secret put CF_ACCESS_CLIENT_ID
npx wrangler secret put CF_ACCESS_CLIENT_SECRET

# Optional: enable HMAC-SHA256 replay-protected request signing
npx wrangler secret put CLIENT_HMAC_SECRET

npx wrangler deploy
```

### Worker Routes

| Method | Path | Auth | Description |
| --- | --- | --- | --- |
| `GET` | `/health` | None | Health check (`{ "status": "ok" }`) |
| `POST` | `/house` | Bearer (+ optional HMAC) | Triggers house boiler to 19.5°C |
| `POST` | `/car` | Bearer (+ optional HMAC) | Triggers car climate (+ seat & wheel if cold) |
| `POST` | `/both` | Bearer (+ optional HMAC) | Triggers both automations |

## 3. Samsung Galaxy Watch (Wear OS) App

Open [`wearos-app/`](wearos-app/) in Android Studio (with Wear OS emulator or Galaxy Watch paired over ADB/Wi-Fi debugging).

You can configure the Worker URL, API Bearer token, and optional HMAC secret in two ways:
1. **On the watch:** Tap **Settings** inside the app. Values are stored encrypted with Android Keystore (`EncryptedSharedPreferences`).
2. **At build time (gitignored):** Add to `wearos-app/local.properties`:
   ```properties
   PREWARM_WORKER_URL=https://prewarm-car-and-house.<your-subdomain>.workers.dev
   PREWARM_API_TOKEN=<same CLIENT_API_TOKEN as Worker>
   PREWARM_HMAC_SECRET=<optional CLIENT_HMAC_SECRET>
   ```
   > **Note:** Treat `local.properties` and built APKs containing embedded secrets as private.

## Security Notes

- The Worker never exposes your Home Assistant URL or webhook IDs to clients or logs.
- Bearer tokens are verified in constant time using SHA-256 digests (`crypto.subtle`).
- Optional HMAC-SHA256 signing adds a 5-minute replay window (`X-Prewarm-Timestamp` + `X-Prewarm-Signature`).
- Cleartext HTTP traffic is disabled in the Wear OS app (`usesCleartextTraffic="false"`).
- `android:allowBackup="false"` prevents credentials from being backed up off the watch.
