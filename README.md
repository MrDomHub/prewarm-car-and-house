# Prewarm Car and House

End-to-end setup to prewarm your house (Nest thermostat) and car (Nicola Tesla) from a **Samsung Galaxy Watch (Wear OS)** via a **secured Cloudflare Worker** calling **Home Assistant** at `https://homeassistant.leelodharry.com`.

```
Galaxy Watch (Wear OS)
   │  HTTPS POST /house | /car | /both
   │  Authorization: Bearer <CLIENT_API_TOKEN>
   │  (+ optional X-Prewarm-Timestamp / X-Prewarm-Signature HMAC-SHA256)
   ▼
Cloudflare Worker (prewarm-car-and-house)
   │  1. Constant-time token check (+ optional HMAC replay window)
   │  2. Snapshot car internal temp (if HA_LONG_LIVED_TOKEN is set)
   │  3. POST https://homeassistant.leelodharry.com/api/webhook/<SECRET_WEBHOOK_ID>
   │  4. Poll /api/states to confirm controls acknowledged (sent vs acknowledged)
   ▼
Home Assistant (https://homeassistant.leelodharry.com)
   ├── Prewarm: House (Nest 19.5°C)
   ├── Prewarm: Car (Nicola Tesla climate + seat/wheel if internal temp < 17°C)
   └── Prewarm: Car and House (triggers both)
```

## Repository Structure

| Path | Description |
| --- | --- |
| [`homeassistant/automations.yaml`](homeassistant/automations.yaml) | Three Home Assistant webhook automations with 45s acknowledgement wait + notifications |
| [`cloudflare-worker/`](cloudflare-worker/) | Secured TypeScript Cloudflare Worker proxy with state polling confirmation + unit tests |
| [`wearos-app/`](wearos-app/) | Samsung Galaxy Watch (Wear OS, Jetpack Compose) app with Confirmed / Sent / Error states |

## 1. Home Assistant Setup

1. Open [`homeassistant/automations.yaml`](homeassistant/automations.yaml).
2. Verify the entity IDs in **Home Assistant → Developer Tools → States**:
   - `climate.nest_thermostat` (Nest boiler thermostat)
   - `climate.nicola_tesla_climate` (Nicola Tesla climate control)
   - `sensor.nicola_tesla_inside_temperature` (internal temperature sensor, cold threshold `< 17°C`)
   - `switch.nicola_tesla_heated_seat_driver` (heated driver's seat)
   - `switch.nicola_tesla_heated_steering_wheel` (heated steering wheel)
3. Generate three random webhook IDs (e.g. `openssl rand -hex 24`) and replace:
   - `REPLACE_WITH_HOUSE_WEBHOOK_ID`
   - `REPLACE_WITH_CAR_WEBHOOK_ID`
   - `REPLACE_WITH_BOTH_WEBHOOK_ID`
4. Add the automations to Home Assistant and reload automations.
5. *(Recommended for watch confirmation)* Create a **Long-Lived Access Token** in your Home Assistant profile and store it as the `HA_LONG_LIVED_TOKEN` secret on the Cloudflare Worker.

## 2. Cloudflare Worker Setup

`HA_BASE_URL`, default entity IDs, `TARGET_HOUSE_TEMP_C = "19.5"`, and `COLD_THRESHOLD_C = "17"` are configured in [`cloudflare-worker/wrangler.toml`](cloudflare-worker/wrangler.toml).

```bash
cd cloudflare-worker
npm install
npm test
```

Configure secrets and deploy:

```bash
npx wrangler secret put CLIENT_API_TOKEN
npx wrangler secret put HA_WEBHOOK_HOUSE
npx wrangler secret put HA_WEBHOOK_CAR
npx wrangler secret put HA_WEBHOOK_BOTH

# Recommended: enables live entity-state acknowledgement back to the watch
npx wrangler secret put HA_LONG_LIVED_TOKEN

# Optional: if Home Assistant sits behind Cloudflare Access
npx wrangler secret put CF_ACCESS_CLIENT_ID
npx wrangler secret put CF_ACCESS_CLIENT_SECRET

# Optional: enable HMAC-SHA256 replay-protected request signing
npx wrangler secret put CLIENT_HMAC_SECRET

npx wrangler deploy
```

### Worker Routes & Confirmation Response

| Method | Path | Auth | Description |
| --- | --- | --- | --- |
| `GET` | `/health` | None | Health check (`{ "status": "ok" }`) |
| `POST` | `/house` | Bearer (+ optional HMAC) | Sets Nest to 19.5°C and confirms state |
| `POST` | `/car` | Bearer (+ optional HMAC) | Activates Nicola Tesla climate (+ seat/wheel if inside temp < 17°C) and confirms |
| `POST` | `/both` | Bearer (+ optional HMAC) | Triggers both automations and confirms |

Response payload includes:
- `sent`: `true` when Home Assistant accepted the webhook.
- `acknowledged`: `true` only when polled Home Assistant entity states match the requested heating controls (`false` if still pending or if `HA_LONG_LIVED_TOKEN` is not configured).
- `message`: human-readable summary shown directly on the Galaxy Watch (green = confirmed, amber = sent/unconfirmed, red = failed).

## 3. Samsung Galaxy Watch (Wear OS) App

Open [`wearos-app/`](wearos-app/) in Android Studio (with Wear OS emulator or Galaxy Watch paired over ADB/Wi-Fi debugging).

Configure the Worker URL, API Bearer token, and optional HMAC secret either:
1. **On the watch:** Tap **Settings** inside the app (stored encrypted with Android Keystore `EncryptedSharedPreferences`).
2. **At build time (gitignored):** Add to `wearos-app/local.properties`:
   ```properties
   PREWARM_WORKER_URL=https://prewarm-car-and-house.<your-subdomain>.workers.dev
   PREWARM_API_TOKEN=<same CLIENT_API_TOKEN as Worker>
   PREWARM_HMAC_SECRET=<optional CLIENT_HMAC_SECRET>
   ```
   > Treat `local.properties` and built APKs containing embedded secrets as private.
