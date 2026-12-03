import { scryptAsync } from '@noble/hashes/scrypt.js';
import { bytesToHex, hexToBytes, randomBytes } from '@noble/hashes/utils.js';

/*
 * Optional "Show hidden" PIN, local to this browser and never sent to the server. Only a verifier is stored:
 * a random salt plus scrypt(PIN, salt). Pure JavaScript scrypt because crypto.subtle needs HTTPS. Anyone with
 * access to the browser storage can remove it; it guards against casual use of an unlocked device.
 */

/** The subset of Storage used here; injectable for tests. */
export type KeyValueStore = Pick<Storage, 'getItem' | 'setItem' | 'removeItem'>;

export interface ScryptParams {
  N: number;
  r: number;
  p: number;
}

/** About 70-90 ms in Node, roughly 100-300 ms in browsers; 32 MiB of memory. */
export const DEFAULT_SCRYPT: ScryptParams = { N: 2 ** 15, r: 8, p: 1 };
export const PIN_PATTERN = /^\d{4,12}$/;
export const PIN_RULE = 'The PIN must be 4 to 12 digits';
export const FORGOT_PIN_HINT = 'Forgot the PIN? Log out: that removes it from this browser and turns "Show hidden" off.';
/** Wrong PINs allowed before the first lockout. */
export const FREE_ATTEMPTS = 5;
export const FIRST_LOCKOUT_MS = 30_000;
export const MAX_LOCKOUT_MS = 30 * 60_000;

const SALT_BYTES = 16;
const KEY_BYTES = 32;

export const pinKey = (userId: string) => `smegshots.hiddenPin.${userId}`;
export const attemptsKey = (userId: string) => `smegshots.hiddenPinAttempts.${userId}`;
export const showHiddenKey = (userId: string) => `smegshots.showHidden.${userId}`;

interface Verifier extends ScryptParams {
  salt: string;
  hash: string;
}

interface Attempts {
  failures: number;
  lockedUntil: number;
}

export type VerifyResult = { status: 'ok' } | { status: 'wrong'; attemptsLeft: number } | { status: 'locked'; until: number };

export interface LocalPinDeps {
  storage: KeyValueStore;
  now: () => number;
  scrypt: ScryptParams;
}

/** Lockout after the given number of wrong PINs: none up to FREE_ATTEMPTS - 1, then 30 s doubling up to 30 min. */
export function lockoutMs(failures: number): number {
  if (failures < FREE_ATTEMPTS) return 0;
  return Math.min(FIRST_LOCKOUT_MS * 2 ** Math.min(failures - FREE_ATTEMPTS, 20), MAX_LOCKOUT_MS);
}

/** User-facing text for a failed verification. */
export function failureMessage(result: Exclude<VerifyResult, { status: 'ok' }>, now: number): string {
  if (result.status === 'wrong') return result.attemptsLeft > 0 ? `Wrong PIN (${String(result.attemptsLeft)} more before a lockout)` : 'Wrong PIN';
  const seconds = Math.max(1, Math.ceil((result.until - now) / 1000));
  const wait = seconds < 60 ? `${String(seconds)} s` : `${String(Math.ceil(seconds / 60))} min`;
  return `Too many wrong PINs. Try again in ${wait}.`;
}

function parse<T>(raw: string | null, valid: (value: Partial<T>) => boolean): T | null {
  if (raw === null) return null;
  try {
    const value = JSON.parse(raw) as Partial<T> | null;
    return value !== null && typeof value === 'object' && valid(value) ? (value as T) : null;
  } catch {
    return null;
  }
}

const isNum = (v: unknown): v is number => typeof v === 'number' && Number.isFinite(v);

function equalBytes(a: Uint8Array, b: Uint8Array): boolean {
  if (a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i++) diff |= (a[i] ?? 0) ^ (b[i] ?? 0);
  return diff === 0;
}

export function createLocalPin({ storage, now, scrypt }: LocalPinDeps) {
  const derive = (pin: string, salt: Uint8Array, params: ScryptParams) =>
    scryptAsync(pin, salt, { N: params.N, r: params.r, p: params.p, dkLen: KEY_BYTES });

  const readVerifier = (userId: string) =>
    parse<Verifier>(storage.getItem(pinKey(userId)), (v) => typeof v.salt === 'string' && typeof v.hash === 'string' && isNum(v.N) && isNum(v.r) && isNum(v.p));

  const readAttempts = (userId: string): Attempts =>
    parse<Attempts>(storage.getItem(attemptsKey(userId)), (v) => isNum(v.failures) && isNum(v.lockedUntil)) ?? { failures: 0, lockedUntil: 0 };

  const hasPin = (userId: string) => readVerifier(userId) !== null;

  /** End of the current lockout, or null when a PIN may be tried. */
  const lockedUntil = (userId: string): number | null => {
    const { lockedUntil: until } = readAttempts(userId);
    return until > now() ? until : null;
  };

  /** Checks the PIN; counts wrong ones and refuses to hash during a lockout. Without a PIN anything passes. */
  const verify = async (userId: string, pin: string): Promise<VerifyResult> => {
    const verifier = readVerifier(userId);
    if (verifier === null) return { status: 'ok' };
    const locked = lockedUntil(userId);
    if (locked !== null) return { status: 'locked', until: locked };
    const hash = await derive(pin, hexToBytes(verifier.salt), verifier);
    if (equalBytes(hash, hexToBytes(verifier.hash))) {
      storage.removeItem(attemptsKey(userId));
      return { status: 'ok' };
    }
    // Re-read: another tab may have counted meanwhile.
    const failures = readAttempts(userId).failures + 1;
    const wait = lockoutMs(failures);
    const attempts: Attempts = { failures, lockedUntil: wait > 0 ? now() + wait : 0 };
    storage.setItem(attemptsKey(userId), JSON.stringify(attempts));
    return wait > 0 ? { status: 'locked', until: attempts.lockedUntil } : { status: 'wrong', attemptsLeft: FREE_ATTEMPTS - failures };
  };

  /** Stores a fresh verifier and clears the attempt counter; throws for an invalid PIN or unusable storage. */
  const set = async (userId: string, pin: string): Promise<void> => {
    if (!PIN_PATTERN.test(pin)) throw new Error(PIN_RULE);
    const salt = randomBytes(SALT_BYTES);
    const hash = await derive(pin, salt, scrypt);
    const verifier: Verifier = { ...scrypt, salt: bytesToHex(salt), hash: bytesToHex(hash) };
    storage.setItem(pinKey(userId), JSON.stringify(verifier));
    storage.removeItem(attemptsKey(userId));
  };

  const change = async (userId: string, current: string, next: string): Promise<VerifyResult> => {
    const result = await verify(userId, current);
    if (result.status === 'ok') await set(userId, next);
    return result;
  };

  const remove = async (userId: string, current: string): Promise<VerifyResult> => {
    const result = await verify(userId, current);
    if (result.status === 'ok') {
      storage.removeItem(pinKey(userId));
      storage.removeItem(attemptsKey(userId));
    }
    return result;
  };

  const readShowHidden = (userId: string) => storage.getItem(showHiddenKey(userId)) === 'true';

  const writeShowHidden = (userId: string, on: boolean) => {
    try {
      if (on) storage.setItem(showHiddenKey(userId), 'true');
      else storage.removeItem(showHiddenKey(userId));
    } catch {
      // Storage full or blocked: the toggle still works for this page load.
    }
  };

  /** Logout: forgets PIN, lockout and toggle of this user in this browser. */
  const wipe = (userId: string) => {
    for (const key of [pinKey(userId), attemptsKey(userId), showHiddenKey(userId)]) storage.removeItem(key);
  };

  return { hasPin, lockedUntil, verify, set, change, remove, readShowHidden, writeShowHidden, wipe };
}

export type LocalPin = ReturnType<typeof createLocalPin>;

/** localStorage that reads as empty when blocked; writes still throw so a PIN is never silently lost. */
const browserStorage: KeyValueStore = {
  getItem: (key) => {
    try {
      return localStorage.getItem(key);
    } catch {
      return null;
    }
  },
  setItem: (key, value) => localStorage.setItem(key, value),
  removeItem: (key) => {
    try {
      localStorage.removeItem(key);
    } catch {
      // Blocked storage holds nothing to remove.
    }
  },
};

export const localPin: LocalPin = createLocalPin({ storage: browserStorage, now: () => Date.now(), scrypt: DEFAULT_SCRYPT });
