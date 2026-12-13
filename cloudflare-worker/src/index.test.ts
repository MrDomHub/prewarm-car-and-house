import { afterEach, describe, expect, it, vi } from "vitest";
import worker, { type Env } from "./index";

const BASE_ENV: Env = {
  CLIENT_API_TOKEN: "test-secret-token-123",
  HA_BASE_URL: "https://ha.example.com",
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

  it("forwards authorized POST /both to the Home Assistant webhook", async () => {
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
    expect(fetchMock).toHaveBeenCalledTimes(1);
    const [calledUrl, init] = fetchMock.mock.calls[0];
    expect(calledUrl).toBe("https://ha.example.com/api/webhook/wh-both-ghi");
    expect((init as RequestInit).method).toBe("POST");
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
