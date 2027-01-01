import test from 'node:test';
import assert from 'node:assert/strict';
import worker, {Pair} from './worker.mjs';
function socket(role) {
  return {role,info:{role},readyState:1,sent:[],deserializeAttachment(){return this.info},
    serializeAttachment(i){this.info=i},close(code){this.readyState=3;this.code=code},send(m){this.sent.push(m)}};
}
function pair(...sockets) { return new Pair({getWebSockets: tag=>sockets.filter(s=>s.role===tag)}); }
const frame = c=>c.repeat(22)+'.'+'a'.repeat(64);
test('routing is per request, including after hibernation',()=>{
  const d=socket('desktop'),a=socket('phone'),b=socket('phone');
  pair(d,a,b).webSocketMessage(a,frame('a'));
  pair(d,a,b).webSocketMessage(b,frame('b'));
  assert.deepEqual(d.sent,[frame('a'),frame('b')]);
  pair(d,a,b).webSocketMessage(d,frame('b'));
  assert.deepEqual(a.sent,[]);assert.deepEqual(b.sent,[frame('b')]);assert.equal(b.code,1000);
  pair(d,a,b).webSocketMessage(d,frame('c'));assert.deepEqual(a.sent,[]);
  d.readyState=3;pair(d,a,b).webSocketClose(d,4000);assert.equal(a.code,4002);
});
test('reject invalid, oversized and repeated frames',()=>{
  for (const m of [frame('z'),frame('x')+'y'.repeat(4096),'bad',new Uint8Array(4)]) {
    const d=socket('desktop'),p=socket('phone'),r=pair(d,p);
    r.webSocketMessage(p,frame('a'));r.webSocketMessage(p,m);
    assert.equal(p.code,1008);assert.equal(d.sent.length,1);
  }
});
test('closed channel, browser origins and credentials in URL are rejected',async()=>{
  const request=(path,headers={})=>new Request('https://worker.example'+path,{headers});
  assert.equal((await worker.fetch(request('/health'))).status,200);
  assert.equal((await worker.fetch(request('/v1/phone?key=url'))).status,403);
  assert.equal((await worker.fetch(request('/v1/phone',{Origin:'https://example.com'}))).status,403);
  assert.equal((await worker.fetch(request('/v1/phone',{Upgrade:'websocket'}))).status,401);
  assert.equal((await pair().fetch(request('/v1/phone'))).status,503);
});
