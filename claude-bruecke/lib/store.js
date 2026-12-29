import { createHash } from 'node:crypto';
import { getCache } from '@vercel/functions';

const KEY = /^[A-Za-z0-9_-]{43}$/;

/** The key is 32 random bytes made by the app. Only its hash is used as a name in the cache. */
export function store(key, cache = getCache()) {
  if (typeof key !== 'string' || !KEY.test(key)) return null;
  const id = createHash('sha256').update(key).digest('hex');
  const name = (part) => `bruecke:${id}:${part}`;
  return {
    get: (part) => cache.get(name(part)).then((v) => v ?? null),
    set: (part, value, ttl) => cache.set(name(part), value, { ttl }),
  };
}
