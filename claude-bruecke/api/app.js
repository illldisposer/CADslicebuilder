import { store } from '../lib/store.js';
import { exchange, MAX_BODY } from '../lib/app.js';

export async function POST(request) {
  const box = store((request.headers.get('authorization') ?? '').replace(/^Bearer /, ''));
  if (box === false) return Response.json({ error: 'kennung' }, { status: 403 });
  if (!box) return Response.json({ error: 'key' }, { status: 401 });
  const raw = await request.text();
  if (raw.length > MAX_BODY) return Response.json({ error: 'size' }, { status: 413 });
  let body;
  try { body = JSON.parse(raw); } catch { return Response.json({ error: 'json' }, { status: 400 }); }
  const answer = await exchange(box, body);
  return Response.json(answer, { status: answer.error ? 400 : 200 });
}
