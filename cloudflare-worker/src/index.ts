export interface Env {
  CLIENT_API_TOKEN: string;
  HA_BASE_URL: string;
  HA_WEBHOOK_HOUSE: string;
  HA_WEBHOOK_CAR: string;
  HA_WEBHOOK_BOTH: string;
  CF_ACCESS_CLIENT_ID?: string;
  CF_ACCESS_CLIENT_SECRET?: string;
  CLIENT_HMAC_SECRET?: string;
}

type ActionKey = "house" | "car" | "both";

const ROUTE_MAP: Record<string, ActionKey> = {
  "/house": "house",
  "/car": "car",
  "/both": "both",
};

const MAX_HMAC_SKEW_SECONDS = 300;
const HA_TIMEOUT_MS = 10_000;

function jsonResponse(body: Record<string, unknown>, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      "Content-Type": "application/json; charset=utf-8",
      "Cache-Control": "no-store",
      "X-Content-Type-Options": "nosniff",
    },
  });
}

async function sha256(value: string): Promise<Uint8Array> {
  const data = new TextEncoder().encode(value);
  const digest = await crypto.subtle.digest("SHA-256", data);
  return new Uint8Array(digest);
}

/**
 * Constant-time string comparison by hashing both inputs to fixed-length
 * SHA-256 digests so neither length nor prefix mismatches leak via timing.
 */
async function timingSafeEqualStrings(a: string, b: string): Promise<boolean> {
  const [hashA, hashB] = await Promise.all([sha256(a), sha256(b)]);
  if (hashA.length !== hashB.length) return false;
  let diff = 0;
  for (let i = 0; i < hashA.length; i++) {
    diff |= hashA[i] ^ hashB[i];
  }
  return diff === 0;
}

function bytesToHex(bytes: Uint8Array): string {
  return Array.from(bytes, (b) => b.toString(16).padStart(2, "0")).join("");
}

async function verifyBearerToken(
  request: Request,
  expectedToken: string
): Promise<boolean> {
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

/**
 * Optional HMAC-SHA256 replay protection when CLIENT_HMAC_SECRET is set.
 * Signature payload format: `${timestamp}.${method}.${pathname}`
 * Expected headers:
 *   X-Prewarm-Timestamp: Unix epoch seconds
 *   X-Prewarm-Signature: hex-encoded HMAC-SHA256
 */
async function verifyHmacSignature(
  request: Request,
  pathname: string,
  secret: string
): Promise<{ ok: boolean; error?: string }> {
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

function getWebhookId(env: Env, action: ActionKey): string {
  switch (action) {
    case "house":
      return env.HA_WEBHOOK_HOUSE;
    case "car":
      return env.HA_WEBHOOK_CAR;
    case "both":
      return env.HA_WEBHOOK_BOTH;
  }
}

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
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
      console.error("Worker misconfigured: missing CLIENT_API_TOKEN or HA_BASE_URL");
      return jsonResponse({ error: "Server misconfigured" }, 500);
    }

    const authorized = await verifyBearerToken(request, env.CLIENT_API_TOKEN);
    if (!authorized) {
      return jsonResponse({ error: "Unauthorized" }, 401);
    }

    if (env.CLIENT_HMAC_SECRET) {
      const hmacResult = await verifyHmacSignature(
        request,
        pathname,
        env.CLIENT_HMAC_SECRET
      );
      if (!hmacResult.ok) {
        return jsonResponse({ error: hmacResult.error ?? "Forbidden" }, 403);
      }
    }

    const webhookId = getWebhookId(env, action);
    if (!webhookId) {
      console.error(`Worker misconfigured: missing webhook ID for action '${action}'`);
      return jsonResponse({ error: "Server misconfigured" }, 500);
    }

    const baseUrl = env.HA_BASE_URL.replace(/\/+$/, "");
    const targetUrl = `${baseUrl}/api/webhook/${encodeURIComponent(webhookId)}`;

    const headers: Record<string, string> = {
      "Content-Type": "application/json",
      "User-Agent": "prewarm-car-and-house-worker/1.0",
    };

    if (env.CF_ACCESS_CLIENT_ID && env.CF_ACCESS_CLIENT_SECRET) {
      headers["CF-Access-Client-Id"] = env.CF_ACCESS_CLIENT_ID;
      headers["CF-Access-Client-Secret"] = env.CF_ACCESS_CLIENT_SECRET;
    }

    const controller = new AbortController();
    const timeoutId = setTimeout(() => controller.abort(), HA_TIMEOUT_MS);

    try {
      const haResponse = await fetch(targetUrl, {
        method: "POST",
        headers,
        body: JSON.stringify({
          source: "galaxy-watch",
          action,
          triggered_at: new Date().toISOString(),
        }),
        signal: controller.signal,
      });

      if (!haResponse.ok) {
        console.error(
          `Home Assistant returned ${haResponse.status} for action '${action}'`
        );
        return jsonResponse(
          {
            ok: false,
            action,
            error: "Home Assistant rejected the webhook request",
            upstream_status: haResponse.status,
          },
          502
        );
      }

      return jsonResponse(
        {
          ok: true,
          action,
          message: `Triggered '${action}' automation`,
        },
        200
      );
    } catch (err) {
      const isTimeout = err instanceof Error && err.name === "AbortError";
      console.error(
        `Failed calling Home Assistant for action '${action}': ${
          err instanceof Error ? err.message : String(err)
        }`
      );
      return jsonResponse(
        {
          ok: false,
          action,
          error: isTimeout
            ? "Home Assistant request timed out"
            : "Failed to reach Home Assistant",
        },
        isTimeout ? 504 : 502
      );
    } finally {
      clearTimeout(timeoutId);
    }
  },
};
