/** What the phone sends every few seconds: maybe a status, maybe the result of a command. */
export const MAX_BODY = 1_900_000;
export const COMMAND_SECONDS = 60;

export async function exchange(store, body, now = Date.now()) {
  if (body === null || typeof body !== 'object' || Array.isArray(body)) return { error: 'body' };
  if (body.status && typeof body.status === 'object') {
    if (JSON.stringify(body.status).length > 4000) return { error: 'status' };
    await store.set('status', { at: now, status: body.status }, 7 * 86400);
  }
  if (body.result && typeof body.result === 'object') {
    const { id, code, image } = body.result;
    await store.set('result', { id: String(id).slice(0, 64), code: String(code).slice(0, 64), image: typeof image === 'string' ? image : null }, 120);
  }
  const command = await store.get('command');
  if (!command || now - command.at > COMMAND_SECONDS * 1000) return {};
  return { command: { id: command.id, action: command.action, job: command.job, file: command.file } };
}
