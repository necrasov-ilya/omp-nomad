// After deploy: npm install --no-save ws@8 && node smoke.mjs https://YOUR.workers.dev
import { randomBytes } from "node:crypto";
import { once } from "node:events";
import { setTimeout as sleep } from "node:timers/promises";
import WebSocket from "ws";

const origin = process.argv[2]?.replace(/\/$/, "");
if (!/^https:\/\/[a-z0-9.-]+\.workers\.dev$/i.test(origin ?? "")) {
  console.error("Expected an HTTPS workers.dev origin.");
  process.exit(2);
}

const random = size => randomBytes(size).toString("base64url");
const deadline = Date.now() + 45_000;
let stage;

async function probe(timeout) {
  const sockets = [];
  const controller = new AbortController();
  const { signal } = controller;
  const stop = () => controller.abort();
  const timer = setTimeout(stop, timeout);
  const headers = { Authorization: "Bearer " + random(32) };
  async function connect(role) {
    stage = role;
    const ws = new WebSocket(origin.replace("https:", "wss:") + "/v1/" + role, {
      headers, handshakeTimeout: 5000, perMessageDeflate: false, maxPayload: 4096,
    });
    sockets.push(ws);
    ws.on("error", stop);
    ws.on("close", stop);
    await once(ws, "open", { signal });
    return ws;
  }
  const nonce = random(16);
  async function forward(from, to) {
    const frame = nonce + "." + random(48);
    const received = once(to, "message", { signal });
    from.send(frame);
    const [data, binary] = await received;
    if (binary || data.toString() !== frame) throw new Error("Frame mismatch");
  }
  try {
    stage = "health";
    const health = await fetch(origin + "/health", { signal, redirect: "error" });
    if (health.status !== 200 || await health.text() !== "bivak-v1") throw new Error("Not ready");
    const desktop = await connect("desktop");
    const phone = await connect("phone");
    stage = "phone to desktop";
    await forward(phone, desktop);
    stage = "desktop to phone";
    await forward(desktop, phone);
  } finally {
    clearTimeout(timer);
    for (const ws of sockets) ws.terminate();
  }
}

for (;;) {
  try {
    await probe(Math.max(1, Math.min(12_000, deadline - Date.now())));
    console.log("Bivak relay OK. Health and both WebSocket directions passed.");
    break;
  } catch {
    const remaining = deadline - Date.now();
    if (remaining < 1000) {
      console.error("Bivak relay failed at " + stage + ".");
      process.exitCode = 1;
      break;
    }
    await sleep(Math.min(2000, remaining - 500));
  }
}
