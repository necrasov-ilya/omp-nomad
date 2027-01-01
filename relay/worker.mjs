// Access tokens are channel identifiers. Only the two endpoints have the
// random encryption key. Neither room URLs nor the roster live in storage.
const plain = (status, msg) => new Response(msg, {status, headers:{"Cache-Control":"no-store"}});
const valid = /^[A-Za-z0-9_-]{22}\.[A-Za-z0-9_-]{39,}$/;

export default {
  async fetch(req, env) {
    const url = new URL(req.url);
    if (url.protocol !== "https:" || url.search || req.headers.has("Origin")) return plain(403,"");
    if (req.method !== "GET") return plain(405,"");
    if (url.pathname === "/health") return plain(200, "bivak-v1");
    if (!["/v1/desktop","/v1/phone"].includes(url.pathname)) return plain(404,"");
    if (req.headers.get("Upgrade")?.toLowerCase() !== "websocket") return plain(426,"");
    const auth = req.headers.get("Authorization");
    if (!/^Bearer [A-Za-z0-9_-]{43}$/.test(auth ?? "")) return plain(401,"");
    const id = env.PAIRS.idFromName(auth.slice(7));
    return env.PAIRS.get(id).fetch(req);
  }
};

export class Pair {
  constructor(ctx) { this.ctx = ctx; }
  live(tag) { return this.ctx.getWebSockets(tag).filter(ws=>ws.readyState===1); }
  async fetch(req) {
    const desktop = new URL(req.url).pathname === "/v1/desktop";
    if (!desktop && this.live("desktop").length === 0) return plain(503,"offline");
    if (!desktop && this.live("phone").length >= 8) return plain(429,"busy");
    if (desktop) {
      // Replace a stale socket after sleep or a network switch.
      for (const ws of this.live("desktop")) ws.close(4001,"Replaced");
      for (const ws of this.live("phone")) ws.close(4002,"Reconnecting");
    }
    const [client, server] = Object.values(new WebSocketPair());
    const role = desktop ? "desktop" : "phone";
    this.ctx.acceptWebSocket(server,[role]);
    server.serializeAttachment({role});
    return new Response(null,{status:101,webSocket:client});
  }
  webSocketMessage(ws, message) {
    const info = ws.deserializeAttachment();
    const desktop = info.role === "desktop";
    if (typeof message !== "string" || message.length > (desktop ? 131072 : 4096) ||
        !valid.test(message)) return ws.close(1008,"Invalid frame");
    const nonce = message.slice(0,22);
    if (desktop) {
      if (!this.live("desktop").includes(ws)) return;
      const peer = this.live("phone").find(p=>p.deserializeAttachment().nonce===nonce);
      if (peer) { peer.send(message); peer.close(1000,"Done"); }
      return;
    }
    if (info.nonce || this.live("phone").some(p=>p.deserializeAttachment().nonce===nonce))
      return ws.close(1008,"Duplicate");
    const host = this.live("desktop")[0];
    if (!host) return ws.close(4002,"Offline");
    ws.serializeAttachment({role:"phone",nonce});
    host.send(message);
  }
  webSocketClose(ws, code) {
    if (ws.readyState < 2) ws.close(code===1000 ? 1000 : 4000,"Closed");
    if (ws.deserializeAttachment()?.role==="desktop" && !this.live("desktop").length)
      for (const p of this.live("phone")) p.close(4002,"Offline");
  }
  webSocketError(ws) { this.webSocketClose(ws,4000); }
}
