import test from 'node:test';
import assert from 'node:assert/strict';
import { createHash } from 'node:crypto';
import { store as open } from '../lib/store.js';
import { exchange } from '../lib/app.js';
import { handle, describe } from '../lib/mcp.js';

const KEY = 'a'.repeat(43);
const hash = (k) => createHash('sha256').update(k).digest('hex');
const LIST = `${hash(KEY)}, ${hash('b'.repeat(43)).toUpperCase()}`;
const store = (key, cache) => open(key, cache, LIST);
const memory = () => { const m = new Map(); return { get: async (k) => m.get(k), set: async (k, v) => { m.set(k, structuredClone(v)); } }; };
const STATUS = { connected: true, phase: 'PRINTING', file: 'Ring.gcode', job: 'j1', progress: 40, layer: 10, layers: 25, remaining: 4000, nozzle: 270, nozzleTarget: 270, bed: 100, bedTarget: 100, chamber: 38, errors: [], camera: false };
const rpc = (method, params) => ({ jsonrpc: '2.0', id: 1, method, params });

function world() {
  const box = store(KEY, memory());
  let t = 1_000_000;
  const env = { now: () => t, waitMs: 45_000, sleep: async (ms) => { t += ms; if (env.phone) await env.phone(); } };
  env.advance = (ms) => { t += ms; };
  return { box, env, call: async (name, args) => (await handle(box, rpc('tools/call', { name, arguments: args }), env)).result };
}

test('rejects bad keys and separates users', async () => {
  assert.equal(store('kurz'), null);
  assert.equal(store(null), null);
  const m = memory();
  await exchange(store(KEY, m), { status: STATUS });
  assert.equal(await store('b'.repeat(43), m).get('status'), null);
});

test('only the owner may use the server', () => {
  assert.equal(open('c'.repeat(43), memory(), LIST), false);
  assert.equal(open(KEY, memory(), ''), false);
  assert.ok(open(KEY, memory(), LIST));
});

test('protocol basics', async () => {
  const { box, env } = world();
  assert.equal((await handle(box, rpc('initialize', { protocolVersion: '2025-06-18' }), env)).result.protocolVersion, '2025-06-18');
  assert.equal(await handle(box, { jsonrpc: '2.0', method: 'notifications/initialized' }, env), null);
  const names = (await handle(box, rpc('tools/list'), env)).result.tools.map((x) => x.name);
  assert.deepEqual(names, ['druckerstatus', 'kamerabild', 'druck_pausieren', 'druck_abbrechen']);
  assert.equal((await handle(box, rpc('tools/call', { name: 'starten' }), env)).error.code, -32602);
});

test('status, fresh and old', async () => {
  const { box, env, call } = world();
  assert.match((await call('druckerstatus')).content[0].text, /noch nicht gemeldet/);
  await exchange(box, { status: STATUS }, env.now());
  const now = (await call('druckerstatus')).content[0].text;
  assert.match(now, /40 %/); assert.match(now, /10 von 25/); assert.match(now, /1 h 7 min/); assert.match(now, /erkennt seine Kamera nicht/);
  env.advance(3 * 3600_000);
  assert.match((await call('druckerstatus')).content[0].text, /veraltet.*vor 3 Stunden/);
});

test('pause reaches the phone and is confirmed', async () => {
  const { box, env, call } = world();
  await exchange(box, { status: STATUS }, env.now());
  let seen;
  env.phone = async () => {
    const { command } = await exchange(box, {}, env.now());
    if (!seen && command) { seen = command; await exchange(box, { result: { id: command.id, code: 'ok' } }, env.now()); }
  };
  assert.match((await call('druck_pausieren')).content[0].text, /bestätigt/);
  assert.equal(seen.action, 'pause'); assert.equal(seen.job, 'j1');
});

test('nothing is sent to an absent phone or an idle printer; commands expire', async () => {
  const { box, env, call } = world();
  assert.equal((await call('druck_pausieren')).isError, true);
  await exchange(box, { status: { ...STATUS, phase: 'IDLE' } }, env.now());
  assert.equal((await call('druck_pausieren')).isError, true);
  assert.deepEqual(await exchange(box, {}, env.now()), {});
  await exchange(box, { status: STATUS }, env.now());
  assert.match((await call('druck_pausieren')).content[0].text, /Unklar/);
  env.advance(20_000);
  assert.deepEqual(await exchange(box, {}, env.now()), {});
});

test('cancel needs the right file name', async () => {
  const { box, env, call } = world();
  await exchange(box, { status: STATUS }, env.now());
  assert.match((await call('druck_abbrechen', { datei: 'Falsch.gcode' })).content[0].text, /Nicht abgebrochen/);
  assert.match((await call('druck_abbrechen')).content[0].text, /Nicht abgebrochen/);
  assert.deepEqual(await exchange(box, {}, env.now()), {});
});

test('camera picture and rejection', async () => {
  const { box, env, call } = world();
  await exchange(box, { status: { ...STATUS, phase: 'IDLE' } }, env.now());
  let result = { code: 'ok', image: 'QUJD' };
  env.phone = async () => { const { command } = await exchange(box, {}, env.now()); if (command) await exchange(box, { result: { id: command.id, ...result } }, env.now()); };
  assert.equal((await call('kamerabild')).content[0].type, 'image');
  result = { code: 'no_picture' };
  assert.match((await call('kamerabild')).content[0].text, /kein Bild/);
  await exchange(box, { status: STATUS }, env.now());
  result = { code: 'rejected:1010' };
  assert.match((await call('druck_pausieren')).content[0].text, /Code 1010/);
  assert.match(describe({ at: 0, status: { connected: false } }, 0), /erreicht den Drucker gerade nicht/);
});
