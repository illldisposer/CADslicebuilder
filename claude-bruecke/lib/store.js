import { createHash } from 'node:crypto';
import { getCache } from '@vercel/functions';

const KEY = /^[A-Za-z0-9_-]{43}$/;

/** Only the owner of this server may use it: BRUECKE_KENNUNG holds the hash the app shows, several with commas. */
export function allowed(id, list = process.env.BRUECKE_KENNUNG ?? '') {
  return list.toLowerCase().split(/[\s,;]+/).includes(id);
}

/** The key is 32 random bytes made by the app. Only its hash is used as a name in the cache. */
export function store(key, cache = getCache(), list = undefined) {
  if (typeof key !== 'string' || !KEY.test(key)) return null;
  const id = createHash('sha256').update(key).digest('hex');
  if (!allowed(id, list)) return false;
  const name = (part) => `bruecke:${id}:${part}`;
  return {
    get: (part) => cache.get(name(part)).then((v) => v ?? null),
    set: (part, value, ttl) => cache.set(name(part), value, { ttl }),
  };
}
