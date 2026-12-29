import { store } from '../lib/store.js';
import { handle } from '../lib/mcp.js';

export async function POST(request) {
  const box = store(new URL(request.url).searchParams.get('key'));
  if (!box) return new Response('Not found', { status: 404 });
  const raw = await request.text();
  if (raw.length > 100_000) return new Response('Too large', { status: 413 });
  let message;
  try { message = JSON.parse(raw); } catch {
    return Response.json({ jsonrpc: '2.0', id: null, error: { code: -32700, message: 'Parse error' } }, { status: 400 });
  }
  const answer = await handle(box, message);
  return answer ? Response.json(answer) : new Response(null, { status: 202 });
}

const notAllowed = () => new Response(null, { status: 405, headers: { Allow: 'POST' } });
export const GET = notAllowed;
export const DELETE = notAllowed;
