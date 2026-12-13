import { afterEach, describe, expect, it, vi } from "vitest";
import worker, { type Env } from "./index";

const BASE_ENV: Env = {
  CLIENT_API_TOKEN: "test-secret-token-123",
  HA_BASE_URL: "https://homeassistant.leelodharry.com",
  HA_WEBHOOK_HOUSE: "wh-house-abc",
  HA_WEBHOOK_CAR: "wh-car-def",
  HA_WEBHOOK_BOTH: "wh-both-ghi",
};

describe("prewarm-car-and-house worker", () => {
  afterEach(() => {
    vi.restoreAllMocks();
  });

  it("returns ok on GET /health without authentication", async () => {
    const res = await worker.fetch(
      new Request("https://worker.example.com/health"),
      BASE_ENV
    );
    expect(res.status).toBe(200);
    expect(await res.json()).toEqual({ status: "ok" });
  });

  it("rejects unauthenticated requests with 401", async () => {
    const res = await worker.fetch(
      new Request("https://worker.example.com/house", { method: "POST" }),
      BASE_ENV
    );
    expect(res.status).toBe(401);
  });

  it("rejects wrong Bearer token with 401", async () => {
    const res = await worker.fetch(
      new Request("https://worker.example.com/car", {
        method: "POST",
        headers: { Authorization: "Bearer wrong-token" },
      }),
      BASE_ENV
    );
    expect(res.status).toBe(401);
  });

  it("rejects GET on action routes with 405", async () => {
    const res = await worker.fetch(
      new Request("https://worker.example.com/house", {
        method: "GET",
        headers: { Authorization: `Bearer ${BASE_ENV.CLIENT_API_TOKEN}` },
      }),
      BASE_ENV
    );
    expect(res.status).toBe(405);
  });

  it("reports sent=true, acknowledged=false when HA_LONG_LIVED_TOKEN is unset", async () => {
    const fetchMock = vi
      .spyOn(globalThis, "fetch")
      .mockResolvedValue(new Response("", { status: 200 }));

    const res = await worker.fetch(
      new Request("https://worker.example.com/both", {
        method: "POST",
        headers: { Authorization: `Bearer ${BASE_ENV.CLIENT_API_TOKEN}` },
      }),
      BASE_ENV
    );

    expect(res.status).toBe(200);
    const body = (await res.json()) as Record<string, unknown>;
    expect(body.sent).toBe(true);
    expect(body.acknowledged).toBe(false);
    expect(fetchMock).toHaveBeenCalledTimes(1);
    const [calledUrl] = fetchMock.mock.calls[0];
    expect(calledUrl).toBe(
      "https://homeassistant.leelodharry.com/api/webhook/wh-both-ghi"
    );
  });

  it("confirms house heating when Nest reports 19.5°C and heat", async () => {
    vi.spyOn(globalThis, "fetch").mockImplementation(async (input) => {
      const url = String(input);
      if (url.includes("/api/webhook/")) {
        return new Response("", { status: 200 });
      }
      if (url.includes("/api/states/climate.nest_thermostat")) {
        return new Response(
          JSON.stringify({
            entity_id: "climate.nest_thermostat",
            state: "heat",
            attributes: { temperature: 19.5 },
          }),
          { status: 200 }
        );
      }
      return new Response("not found", { status: 404 });
    });

    const res = await worker.fetch(
      new Request("https://worker.example.com/house", {
        method: "POST",
        headers: { Authorization: `Bearer ${BASE_ENV.CLIENT_API_TOKEN}` },
      }),
      { ...BASE_ENV, HA_LONG_LIVED_TOKEN: "ha-token" }
    );

    expect(res.status).toBe(200);
    const body = (await res.json()) as Record<string, unknown>;
    expect(body.sent).toBe(true);
    expect(body.acknowledged).toBe(true);
    expect(String(body.message)).toContain("Confirmed:");
  });

  it("skips seat/wheel expectation when car internal temp >= 17°C", async () => {
    vi.spyOn(globalThis, "fetch").mockImplementation(async (input) => {
      const url = String(input);
      if (url.includes("/api/webhook/")) {
        return new Response("", { status: 200 });
      }
      if (url.includes("sensor.nicola_tesla_inside_temperature")) {
        return new Response(
          JSON.stringify({
            entity_id: "sensor.nicola_tesla_inside_temperature",
            state: "18.5",
            attributes: {},
          }),
          { status: 200 }
        );
      }
      if (url.includes("climate.nicola_tesla_climate")) {
        return new Response(
          JSON.stringify({
            entity_id: "climate.nicola_tesla_climate",
            state: "heat_cool",
            attributes: {},
          }),
          { status: 200 }
        );
      }
      return new Response("not found", { status: 404 });
    });

    const res = await worker.fetch(
      new Request("https://worker.example.com/car", {
        method: "POST",
        headers: { Authorization: `Bearer ${BASE_ENV.CLIENT_API_TOKEN}` },
      }),
      { ...BASE_ENV, HA_LONG_LIVED_TOKEN: "ha-token" }
    );

    expect(res.status).toBe(200);
    const body = (await res.json()) as Record<string, unknown>;
    expect(body.sent).toBe(true);
    expect(body.acknowledged).toBe(true);
    expect(String(body.message)).toContain("seat/wheel skipped");
  });

  it("returns 502 when Home Assistant rejects the webhook", async () => {
    vi.spyOn(globalThis, "fetch").mockResolvedValue(
      new Response("err", { status: 500 })
    );

    const res = await worker.fetch(
      new Request("https://worker.example.com/car", {
        method: "POST",
        headers: { Authorization: `Bearer ${BASE_ENV.CLIENT_API_TOKEN}` },
      }),
      BASE_ENV
    );

    expect(res.status).toBe(502);
  });
});
