import { randomUUID } from 'node:crypto';

const VERSIONS = ['2025-11-25', '2025-06-18', '2025-03-26', '2024-11-05'];
const FRESH_MS = 90_000;

const PHASES = {
  IDLE: 'bereit, kein Druck', BUSY: 'beschäftigt', PREPARING: 'bereitet den Druck vor', HEATING: 'heizt auf',
  HOMING: 'fährt in die Nullposition', LEVELING: 'vermisst das Bett', PRINTING: 'druckt', PAUSING: 'geht in Pause',
  PAUSED: 'pausiert', RESUMING: 'macht weiter', STOPPING: 'bricht ab', STOPPED: 'abgebrochen', FINISHED: 'fertig',
  EMERGENCY: 'Notabschaltung',
};
const ACTIVE = new Set(['PREPARING', 'HEATING', 'HOMING', 'LEVELING', 'PRINTING', 'PAUSING', 'PAUSED', 'RESUMING', 'STOPPING']);

const CODES = {
  busy: 'Die App führt gerade einen anderen Befehl aus. Nichts geändert.',
  other_print: 'Auf dem Drucker läuft inzwischen ein anderer Druck. Nichts geändert.',
  not_printing: 'Es läuft kein Druck, bei dem das möglich ist. Nichts geändert.',
  no_connection: 'Die App hat gerade keine Verbindung zum Drucker.',
  no_answer: 'Der Drucker hat nicht geantwortet. Unklar, ob der Befehl ausgeführt wurde: druckerstatus abfragen.',
  no_picture: 'Die Kamera liefert kein Bild.',
  unknown: 'Diese App-Version kennt den Befehl nicht.',
};

export const TOOLS = [
  {
    name: 'druckerstatus',
    title: 'Druckerstatus',
    description: 'Zeigt, was der 3D-Drucker gerade macht: Zustand, Datei, Fortschritt, Schicht, Restzeit, Temperaturen, Fehlercodes. Nur lesen.',
    inputSchema: { type: 'object', properties: {}, additionalProperties: false },
    annotations: { readOnlyHint: true, openWorldHint: false },
  },
  {
    name: 'kamerabild',
    title: 'Kamerabild',
    description: 'Holt ein einzelnes aktuelles Bild der Druckerkamera. Nur lesen.',
    inputSchema: { type: 'object', properties: {}, additionalProperties: false },
    annotations: { readOnlyHint: true, openWorldHint: false },
  },
  {
    name: 'druck_pausieren',
    title: 'Druck pausieren',
    description: 'Pausiert den laufenden Druck. Nur aufrufen, wenn der Nutzer es ausdrücklich verlangt. Weitermachen geht nur in der App oder am Drucker.',
    inputSchema: { type: 'object', properties: {}, additionalProperties: false },
    annotations: { readOnlyHint: false, destructiveHint: false, idempotentHint: true, openWorldHint: false },
  },
  {
    name: 'druck_abbrechen',
    title: 'Druck abbrechen',
    description: 'Bricht den laufenden Druck endgültig ab; er lässt sich nicht fortsetzen. Nur aufrufen, wenn der Nutzer den Abbruch ausdrücklich verlangt.',
    inputSchema: {
      type: 'object',
      properties: { datei: { type: 'string', description: 'Dateiname des laufenden Drucks, genau wie in druckerstatus' } },
      required: ['datei'],
      additionalProperties: false,
    },
    annotations: { readOnlyHint: false, destructiveHint: true, idempotentHint: true, openWorldHint: false },
  },
];

const text = (value, isError = false) => ({ content: [{ type: 'text', text: value }], ...(isError ? { isError } : {}) });

function ago(ms) {
  const s = Math.round(ms / 1000);
  if (s < 90) return `${s} Sekunden`;
  const min = Math.round(s / 60);
  if (min < 90) return `${min} Minuten`;
  const h = Math.round(min / 60);
  return h < 48 ? `${h} Stunden` : `${Math.round(h / 24)} Tagen`;
}

function duration(seconds) {
  const min = Math.ceil(seconds / 60);
  return min < 60 ? `${min} min` : `${Math.floor(min / 60)} h ${min % 60} min`;
}

export function describe(entry, now = Date.now()) {
  if (!entry) return 'Die App hat sich noch nicht gemeldet. In CADslicebuilder muss im Druckfenster „Claude darf den Drucker sehen“ an sein, und das Handy muss mit dem Drucker im WLAN sein.';
  const s = entry.status;
  const age = now - entry.at;
  const lines = [];
  if (age > FRESH_MS) lines.push(`Achtung, veraltet: letzte Meldung der App vor ${ago(age)}. Handy nicht im WLAN, App geschlossen oder kein Druck im Hintergrund. Das hier ist der Stand von damals.`);
  else lines.push(`Stand: vor ${ago(age)}`);
  if (s.connected === false) lines.push('Die App erreicht den Drucker gerade nicht.');
  if (!s.phase) return lines.concat('Noch keine Daten vom Drucker.').join('\n');
  lines.push(`Zustand: ${PHASES[s.phase] ?? s.phase}`);
  if (s.file) lines.push(`Datei: ${s.file}`);
  if (ACTIVE.has(s.phase)) {
    lines.push(`Fortschritt: ${s.progress} %`);
    if (s.layers > 0) lines.push(`Schicht: ${s.layer} von ${s.layers}`);
    if (s.remaining > 0) lines.push(`Restzeit: ${duration(s.remaining)}`);
  }
  const temp = (name, value, target) => { if (value != null) lines.push(`${name}: ${value} °C${target > 0 ? ` (Ziel ${target} °C)` : ''}`); };
  temp('Düse', s.nozzle, s.nozzleTarget);
  temp('Bett', s.bed, s.bedTarget);
  temp('Bauraum', s.chamber, 0);
  if (s.errors?.length) lines.push(`Fehlercodes: ${s.errors.join(', ')}`);
  if (s.camera === false) lines.push('Der Drucker erkennt seine Kamera nicht.');
  return lines.join('\n');
}

async function command(store, action, env) {
  const { now, sleep, waitMs } = env;
  const entry = await store.get('status');
  if (!entry || now() - entry.at > FRESH_MS || entry.status.connected === false) {
    return text(`Nicht ausgeführt, die App ist gerade nicht erreichbar.\n${describe(entry, now())}`, true);
  }
  if (action !== 'picture' && !ACTIVE.has(entry.status.phase)) return text(CODES.not_printing, true);
  const id = randomUUID();
  await store.set('command', { id, action, job: entry.status.job ?? '', file: entry.status.file ?? '', at: now() }, 60);
  const end = now() + waitMs;
  while (now() < end) {
    await sleep(1500);
    const result = await store.get('result');
    if (result?.id !== id) continue;
    if (result.code === 'ok') {
      if (action === 'picture') return result.image
        ? { content: [{ type: 'image', data: result.image, mimeType: 'image/jpeg' }] }
        : text(CODES.no_picture, true);
      return text(action === 'pause' ? 'Der Drucker hat die Pause bestätigt.' : 'Der Drucker hat den Abbruch bestätigt.');
    }
    const rejected = /^rejected:(-?\d+)$/.exec(result.code);
    return text(rejected ? `Der Drucker hat abgelehnt (Code ${rejected[1]}).` : CODES[result.code] ?? `Fehlgeschlagen: ${result.code}`, true);
  }
  return text(action === 'picture' ? 'Kein Bild erhalten, die App hat nicht rechtzeitig geantwortet.'
    : 'Noch keine Bestätigung. Unklar, ob der Befehl ausgeführt wurde: in einer Minute druckerstatus abfragen, nicht sofort wiederholen.', true);
}

async function call(store, name, args, env) {
  switch (name) {
    case 'druckerstatus': return text(describe(await store.get('status'), env.now()));
    case 'kamerabild': return command(store, 'picture', env);
    case 'druck_pausieren': return command(store, 'pause', env);
    case 'druck_abbrechen': {
      const entry = await store.get('status');
      if (!args?.datei || args.datei !== entry?.status.file) {
        return text(`Nicht abgebrochen: Der Dateiname passt nicht zum laufenden Druck.\n${describe(entry, env.now())}`, true);
      }
      return command(store, 'cancel', env);
    }
    default: return null;
  }
}

const defaults = { now: Date.now, sleep: (ms) => new Promise((r) => setTimeout(r, ms)), waitMs: 45_000 };

/** One JSON-RPC message; null for notifications. */
export async function handle(store, message, env = defaults) {
  const id = message?.id;
  const fail = (code, msg) => ({ jsonrpc: '2.0', id: id ?? null, error: { code, message: msg } });
  if (message?.jsonrpc !== '2.0' || typeof message.method !== 'string') return fail(-32600, 'Invalid Request');
  if (id === undefined || id === null) return null;
  const ok = (result) => ({ jsonrpc: '2.0', id, result });
  switch (message.method) {
    case 'initialize': {
      const wanted = message.params?.protocolVersion;
      return ok({
        protocolVersion: VERSIONS.includes(wanted) ? wanted : VERSIONS[1],
        capabilities: { tools: {} },
        serverInfo: { name: 'cadslicebuilder', title: '3D-Drucker (CADslicebuilder)', version: '1.0.0' },
        instructions: 'Verbindung zum 3D-Drucker des Nutzers über die App CADslicebuilder auf seinem Handy. Drucke starten ist nicht möglich.',
      });
    }
    case 'ping': return ok({});
    case 'tools/list': return ok({ tools: TOOLS });
    case 'tools/call': {
      const result = await call(store, message.params?.name, message.params?.arguments, env);
      return result ? ok(result) : fail(-32602, 'Unknown tool');
    }
    default: return fail(-32601, 'Method not found');
  }
}
