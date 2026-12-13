const ROUTE_MAP = {
  "/house": "house",
  "/car": "car",
  "/both": "both",
};

const MAX_HMAC_SKEW_SECONDS = 300;
const HA_TIMEOUT_MS = 10_000;
const CONFIRM_POLL_ATTEMPTS = 6;
const CONFIRM_POLL_INTERVAL_MS = 3_000;

function jsonResponse(body, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      "Content-Type": "application/json; charset=utf-8",
      "Cache-Control": "no-store",
      "X-Content-Type-Options": "nosniff",
    },
  });
}

function sleep(ms) {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

async function sha256(value) {
  const data = new TextEncoder().encode(value);
  const digest = await crypto.subtle.digest("SHA-256", data);
  return new Uint8Array(digest);
}

async function timingSafeEqualStrings(a, b) {
  const [hashA, hashB] = await Promise.all([sha256(a), sha256(b)]);
  if (hashA.length !== hashB.length) return false;
  let diff = 0;
  for (let i = 0; i < hashA.length; i++) {
    diff |= hashA[i] ^ hashB[i];
  }
  return diff === 0;
}

function bytesToHex(bytes) {
  return Array.from(bytes, (b) => b.toString(16).padStart(2, "0")).join("");
}

async function verifyBearerToken(request, expectedToken) {
  const authHeader = request.headers.get("Authorization");
  if (!authHeader || !authHeader.startsWith("Bearer ")) {
    return false;
  }
  const providedToken = authHeader.slice("Bearer ".length).trim();
  if (!providedToken || !expectedToken) {
    return false;
  }
  return timingSafeEqualStrings(providedToken, expectedToken);
}

async function verifyHmacSignature(request, pathname, secret) {
  const timestampHeader = request.headers.get("X-Prewarm-Timestamp");
  const signatureHeader = request.headers.get("X-Prewarm-Signature");

  if (!timestampHeader || !signatureHeader) {
    return { ok: false, error: "Missing HMAC signature headers" };
  }

  const timestamp = Number(timestampHeader);
  if (!Number.isInteger(timestamp)) {
    return { ok: false, error: "Invalid timestamp header" };
  }

  const nowSeconds = Math.floor(Date.now() / 1000);
  if (Math.abs(nowSeconds - timestamp) > MAX_HMAC_SKEW_SECONDS) {
    return { ok: false, error: "Request timestamp expired" };
  }

  const encoder = new TextEncoder();
  const key = await crypto.subtle.importKey(
    "raw",
    encoder.encode(secret),
    { name: "HMAC", hash: "SHA-256" },
    false,
    ["sign"]
  );
  const payload = `${timestampHeader}.${request.method.toUpperCase()}.${pathname}`;
  const mac = await crypto.subtle.sign("HMAC", key, encoder.encode(payload));
  const expectedHex = bytesToHex(new Uint8Array(mac));

  const valid = await timingSafeEqualStrings(
    signatureHeader.trim().toLowerCase(),
    expectedHex
  );
  return valid ? { ok: true } : { ok: false, error: "Invalid HMAC signature" };
}

function getWebhookId(env, action) {
  switch (action) {
    case "house":
      return env.HA_WEBHOOK_HOUSE;
    case "car":
      return env.HA_WEBHOOK_CAR;
    case "both":
      return env.HA_WEBHOOK_BOTH;
  }
}

function buildHaHeaders(env, includeAuthToken) {
  const headers = {
    "Content-Type": "application/json",
    "User-Agent": "prewarm-car-and-house-worker/1.1",
  };
  if (includeAuthToken && env.HA_LONG_LIVED_TOKEN) {
    headers["Authorization"] = `Bearer ${env.HA_LONG_LIVED_TOKEN}`;
  }
  if (env.CF_ACCESS_CLIENT_ID && env.CF_ACCESS_CLIENT_SECRET) {
    headers["CF-Access-Client-Id"] = env.CF_ACCESS_CLIENT_ID;
    headers["CF-Access-Client-Secret"] = env.CF_ACCESS_CLIENT_SECRET;
  }
  if (env.HA_CUSTOM_HEADER_NAME && env.HA_CUSTOM_HEADER_VALUE) {
    headers[env.HA_CUSTOM_HEADER_NAME] = env.HA_CUSTOM_HEADER_VALUE;
  }
  return headers;
}

async function fetchHaState(baseUrl, env, entityId) {
  const controller = new AbortController();
  const timeoutId = setTimeout(() => controller.abort(), HA_TIMEOUT_MS);
  try {
    const res = await fetch(
      `${baseUrl}/api/states/${encodeURIComponent(entityId)}`,
      {
        method: "GET",
        headers: buildHaHeaders(env, true),
        signal: controller.signal,
      }
    );
    if (!res.ok) return null;
    return await res.json();
  } catch {
    return null;
  } finally {
    clearTimeout(timeoutId);
  }
}

function isEntityOn(state) {
  if (!state) return false;
  return !["off", "unknown", "unavailable"].includes(state.state.toLowerCase());
}

async function checkHouseConfirmed(baseUrl, env) {
  const nestEntity = env.HA_NEST_ENTITY ?? "climate.living_room_boiler_thermostat";
  const targetTemp = Number(env.TARGET_HOUSE_TEMP_C ?? "19.5");
  const state = await fetchHaState(baseUrl, env, nestEntity);

  if (!state) {
    return { acknowledged: false, details: "Nest unreachable" };
  }
  const setTemp = Number(state.attributes?.temperature);
  const tempOk = Number.isFinite(setTemp) && Math.abs(setTemp - targetTemp) < 0.25;
  const modeOk = isEntityOn(state);
  if (tempOk && modeOk) {
    return { acknowledged: true, details: `House ${setTemp}°C (${state.state})` };
  }
  return {
    acknowledged: false,
    details: `House pending (${state.state}, ${Number.isFinite(setTemp) ? setTemp : "?"}°C)`,
  };
}

async function checkCarConfirmed(baseUrl, env, isCold) {
  const climateEntity = env.HA_CAR_CLIMATE_ENTITY ?? "climate.nicola_tesla_climate";
  const seatEntity = env.HA_CAR_SEAT_ENTITY ?? "switch.nicola_tesla_auto_seat_climate_right";
  const wheelEntity = env.HA_CAR_WHEEL_ENTITY ?? "switch.nicola_tesla_auto_steering_wheel_heater";

  const [climateState, seatState, wheelState] = await Promise.all([
    fetchHaState(baseUrl, env, climateEntity),
    isCold ? fetchHaState(baseUrl, env, seatEntity) : Promise.resolve(null),
    isCold ? fetchHaState(baseUrl, env, wheelEntity) : Promise.resolve(null),
  ]);

  const climateOk = isEntityOn(climateState);
  const seatOk = !isCold || isEntityOn(seatState);
  const wheelOk = !isCold || isEntityOn(wheelState);

  if (climateOk && seatOk && wheelOk) {
    return {
      acknowledged: true,
      details: isCold ? "Car + seat/wheel ON" : "Car ON (seat/wheel skipped)",
    };
  }
  const pending = [];
  if (!climateOk) pending.push("climate");
  if (isCold && !seatOk) pending.push("seat");
  if (isCold && !wheelOk) pending.push("wheel");
  return { acknowledged: false, details: `Car pending: ${pending.join(", ")}` };
}

async function pollForAcknowledgement(baseUrl, env, action, initialCarTempC) {
  const coldThreshold = Number(env.COLD_THRESHOLD_C ?? "17");
  const checkHouse = action === "house" || action === "both";
  const checkCar = action === "car" || action === "both";
  const isCold = initialCarTempC !== null ? initialCarTempC < coldThreshold : true;

  let houseResult;
  let carResult;

  for (let attempt = 0; attempt < CONFIRM_POLL_ATTEMPTS; attempt++) {
    if (attempt > 0) {
      await sleep(CONFIRM_POLL_INTERVAL_MS);
    }

    const checks = [];
    if (checkHouse && !houseResult?.acknowledged) {
      checks.push(checkHouseConfirmed(baseUrl, env).then((res) => { houseResult = res; }));
    }
    if (checkCar && !carResult?.acknowledged) {
      checks.push(checkCarConfirmed(baseUrl, env, isCold).then((res) => { carResult = res; }));
    }
    await Promise.all(checks);

    const houseDone = !checkHouse || Boolean(houseResult?.acknowledged);
    const carDone = !checkCar || Boolean(carResult?.acknowledged);
    if (houseDone && carDone) {
      break;
    }
  }

  const confirmations = {};
  const parts = [];
  if (houseResult) {
    confirmations.house = houseResult;
    parts.push(houseResult.details);
  }
  if (carResult) {
    confirmations.car = carResult;
    parts.push(carResult.details);
  }

  const acknowledged =
    (!checkHouse || Boolean(houseResult?.acknowledged)) &&
    (!checkCar || Boolean(carResult?.acknowledged));

  return {
    acknowledged,
    message: acknowledged
      ? `Confirmed: ${parts.join(" | ")}`
      : `Sent, unconfirmed: ${parts.join(" | ")}`,
    confirmations,
  };
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    const pathname = url.pathname.replace(/\/+$/, "") || "/";

    if (pathname === "/health") {
      if (request.method !== "GET") {
        return jsonResponse({ error: "Method not allowed" }, 405);
      }
      return jsonResponse({ status: "ok" }, 200);
    }

    const action = ROUTE_MAP[pathname];
    if (!action) {
      return jsonResponse({ error: "Not found" }, 404);
    }

    if (request.method !== "POST") {
      return jsonResponse({ error: "Method not allowed" }, 405);
    }

    if (!env.CLIENT_API_TOKEN || !env.HA_BASE_URL) {
      console.error(JSON.stringify({ event: "config_error", reason: "missing CLIENT_API_TOKEN or HA_BASE_URL" }));
      return jsonResponse({ error: "Server misconfigured" }, 500);
    }

    const authorized = await verifyBearerToken(request, env.CLIENT_API_TOKEN);
    if (!authorized) {
      return jsonResponse({ error: "Unauthorized" }, 401);
    }

    if (env.CLIENT_HMAC_SECRET) {
      const hmacResult = await verifyHmacSignature(request, pathname, env.CLIENT_HMAC_SECRET);
      if (!hmacResult.ok) {
        return jsonResponse({ error: hmacResult.error ?? "Forbidden" }, 403);
      }
    }

    const webhookId = getWebhookId(env, action);
    if (!webhookId) {
      console.error(JSON.stringify({ event: "config_error", action, reason: "missing webhook id" }));
      return jsonResponse({ error: "Server misconfigured" }, 500);
    }

    const baseUrl = env.HA_BASE_URL.replace(/\/+$/, "");

    let initialCarTempC = null;
    if (env.HA_LONG_LIVED_TOKEN && (action === "car" || action === "both")) {
      const tempEntity = env.HA_CAR_TEMP_ENTITY ?? "sensor.nicola_tesla_inside_temperature";
      const tempState = await fetchHaState(baseUrl, env, tempEntity);
      const parsed = tempState ? Number(tempState.state) : NaN;
      if (Number.isFinite(parsed)) {
        initialCarTempC = parsed;
      }
    }

    const targetUrl = `${baseUrl}/api/webhook/${encodeURIComponent(webhookId)}`;
    const controller = new AbortController();
    const timeoutId = setTimeout(() => controller.abort(), HA_TIMEOUT_MS);

    try {
      const haResponse = await fetch(targetUrl, {
        method: "POST",
        headers: buildHaHeaders(env, false),
        body: JSON.stringify({
          source: "galaxy-watch",
          action,
          triggered_at: new Date().toISOString(),
        }),
        signal: controller.signal,
      });

      if (!haResponse.ok) {
        console.error(JSON.stringify({ event: "webhook_rejected", action, upstream_status: haResponse.status }));
        return jsonResponse(
          {
            ok: false,
            sent: false,
            acknowledged: false,
            action,
            error: "Home Assistant rejected the webhook request",
            upstream_status: haResponse.status,
          },
          502
        );
      }
    } catch (err) {
      const isTimeout = err instanceof Error && err.name === "AbortError";
      console.error(
        JSON.stringify({
          event: "webhook_failed",
          action,
          timeout: isTimeout,
          error: err instanceof Error ? err.message : String(err),
        })
      );
      return jsonResponse(
        {
          ok: false,
          sent: false,
          acknowledged: false,
          action,
          error: isTimeout ? "Home Assistant request timed out" : "Failed to reach Home Assistant",
        },
        isTimeout ? 504 : 502
      );
    } finally {
      clearTimeout(timeoutId);
    }

    if (!env.HA_LONG_LIVED_TOKEN) {
      return jsonResponse(
        {
          ok: true,
          sent: true,
          acknowledged: false,
          action,
          confirmation: "webhook_only",
          message: `Sent '${action}' (add HA_LONG_LIVED_TOKEN for live confirmation)`,
        },
        200
      );
    }

    const ack = await pollForAcknowledgement(baseUrl, env, action, initialCarTempC);
    console.log(
      JSON.stringify({
        event: "prewarm_result",
        action,
        sent: true,
        acknowledged: ack.acknowledged,
        initial_car_temp_c: initialCarTempC,
      })
    );

    return jsonResponse(
      {
        ok: true,
        sent: true,
        acknowledged: ack.acknowledged,
        action,
        initial_car_temp_c: initialCarTempC,
        confirmations: ack.confirmations,
        message: ack.message,
      },
      200
    );
  },
};
