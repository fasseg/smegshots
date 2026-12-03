import { describe, expect, it } from 'vitest';
import { attemptsKey, createLocalPin, DEFAULT_SCRYPT, failureMessage, lockoutMs, MAX_LOCKOUT_MS, pinKey, showHiddenKey, type KeyValueStore } from './localPin';

function memoryStorage(): KeyValueStore & { map: Map<string, string> } {
  const map = new Map<string, string>();
  return {
    map,
    getItem: (key) => map.get(key) ?? null,
    setItem: (key, value) => void map.set(key, value),
    removeItem: (key) => void map.delete(key),
  };
}

/** Cheap scrypt params keep the logic tests fast; the defaults are timed separately. */
function setup() {
  const storage = memoryStorage();
  let time = 1_000_000;
  const clock = { advance: (ms: number) => void (time += ms), now: () => time };
  const make = () => createLocalPin({ storage, now: clock.now, scrypt: { N: 16, r: 8, p: 1 } });
  return { storage, clock, pin: make(), make };
}

describe('localPin', () => {
  it('stores only a salted scrypt verifier with its params, a fresh salt each time', async () => {
    const { storage, pin } = setup();
    expect(pin.hasPin('u')).toBe(false);

    await pin.set('u', '123456');
    const first = JSON.parse(storage.getItem(pinKey('u')) ?? '') as Record<string, unknown>;
    expect(first).toEqual({ N: 16, r: 8, p: 1, salt: expect.stringMatching(/^[0-9a-f]{32}$/), hash: expect.stringMatching(/^[0-9a-f]{64}$/) });
    expect(JSON.stringify([...storage.map])).not.toContain('123456');
    expect(pin.hasPin('u')).toBe(true);
    expect(pin.hasPin('other')).toBe(false);

    await pin.set('u', '123456');
    const second = JSON.parse(storage.getItem(pinKey('u')) ?? '') as Record<string, unknown>;
    expect(second.salt).not.toBe(first.salt);
    expect(second.hash).not.toBe(first.hash);
  });

  it('rejects PINs that are not 4 to 12 digits', async () => {
    const { pin } = setup();
    for (const bad of ['123', '1234567890123', '12a4', '']) await expect(pin.set('u', bad)).rejects.toThrow('4 to 12 digits');
    expect(pin.hasPin('u')).toBe(false);
  });

  it('verifies the right PIN and counts wrong ones down to the lockout', async () => {
    const { pin } = setup();
    expect(await pin.verify('u', 'anything')).toEqual({ status: 'ok' });
    await pin.set('u', '1234');

    expect(await pin.verify('u', '1234')).toEqual({ status: 'ok' });
    for (const left of [4, 3, 2, 1]) expect(await pin.verify('u', '0000')).toEqual({ status: 'wrong', attemptsLeft: left });
    // A correct PIN resets the count.
    expect(await pin.verify('u', '1234')).toEqual({ status: 'ok' });
    expect(await pin.verify('u', '0000')).toEqual({ status: 'wrong', attemptsLeft: 4 });
  });

  it('locks out after 5 wrong PINs for 30 s doubling up to 30 min, persisted and refusing even the right PIN', async () => {
    const { clock, pin, make } = setup();
    await pin.set('u', '1234');
    for (let i = 0; i < 4; i++) await pin.verify('u', '0000');

    expect(await pin.verify('u', '0000')).toEqual({ status: 'locked', until: clock.now() + 30_000 });
    expect(await pin.verify('u', '1234')).toEqual({ status: 'locked', until: clock.now() + 30_000 });
    // Another tab or a reload sees the same lockout.
    expect(make().lockedUntil('u')).toBe(clock.now() + 30_000);

    clock.advance(30_000);
    expect(pin.lockedUntil('u')).toBeNull();
    expect(await pin.verify('u', '0000')).toEqual({ status: 'locked', until: clock.now() + 60_000 });
    clock.advance(60_000);
    expect(await pin.verify('u', '0000')).toEqual({ status: 'locked', until: clock.now() + 120_000 });

    clock.advance(120_000);
    expect(await pin.verify('u', '1234')).toEqual({ status: 'ok' });
    expect(await pin.verify('u', '0000')).toEqual({ status: 'wrong', attemptsLeft: 4 });
  });

  it('computes the lockout ladder', () => {
    expect([1, 4, 5, 6, 7, 10, 11, 50].map(lockoutMs)).toEqual([0, 0, 30_000, 60_000, 120_000, 960_000, MAX_LOCKOUT_MS, MAX_LOCKOUT_MS]);
  });

  it('changes and removes the PIN only with the current one', async () => {
    const { pin } = setup();
    await pin.set('u', '1234');

    expect(await pin.change('u', '9999', '5678')).toEqual({ status: 'wrong', attemptsLeft: 4 });
    expect(await pin.change('u', '1234', '5678')).toEqual({ status: 'ok' });
    expect((await pin.verify('u', '1234')).status).toBe('wrong');
    expect(await pin.verify('u', '5678')).toEqual({ status: 'ok' });

    expect((await pin.remove('u', '1234')).status).toBe('wrong');
    expect(pin.hasPin('u')).toBe(true);
    expect(await pin.remove('u', '5678')).toEqual({ status: 'ok' });
    expect(pin.hasPin('u')).toBe(false);
  });

  it('persists the toggle per user and wipes PIN, lockout and toggle of one user', async () => {
    const { storage, pin } = setup();
    pin.writeShowHidden('u', true);
    pin.writeShowHidden('v', true);
    expect(pin.readShowHidden('u')).toBe(true);
    await pin.set('u', '1234');
    await pin.set('v', '1234');
    await pin.verify('u', '0000');
    expect(storage.getItem(attemptsKey('u'))).not.toBeNull();

    pin.wipe('u');
    for (const key of [pinKey('u'), attemptsKey('u'), showHiddenKey('u')]) expect(storage.getItem(key)).toBeNull();
    expect(pin.readShowHidden('v')).toBe(true);
    expect(pin.hasPin('v')).toBe(true);

    pin.writeShowHidden('v', false);
    expect(pin.readShowHidden('v')).toBe(false);
  });

  it('ignores corrupt storage entries', async () => {
    const { storage, pin } = setup();
    storage.setItem(pinKey('u'), '{oops');
    storage.setItem(attemptsKey('u'), '"x"');
    expect(pin.hasPin('u')).toBe(false);
    expect(pin.lockedUntil('u')).toBeNull();
    expect(await pin.verify('u', '1')).toEqual({ status: 'ok' });
  });

  it('words failures', () => {
    expect(failureMessage({ status: 'wrong', attemptsLeft: 2 }, 0)).toBe('Wrong PIN (2 more before a lockout)');
    expect(failureMessage({ status: 'locked', until: 29_500 }, 0)).toBe('Too many wrong PINs. Try again in 30 s.');
    expect(failureMessage({ status: 'locked', until: 90_000 }, 0)).toBe('Too many wrong PINs. Try again in 2 min.');
  });

  it('uses scrypt N=2^15, r=8, p=1 by default, which takes noticeable but bounded time', async () => {
    expect(DEFAULT_SCRYPT).toEqual({ N: 2 ** 15, r: 8, p: 1 });
    const pin = createLocalPin({ storage: memoryStorage(), now: () => 0, scrypt: DEFAULT_SCRYPT });
    await pin.set('u', '1234');
    const start = performance.now();
    expect(await pin.verify('u', '1234')).toEqual({ status: 'ok' });
    const ms = performance.now() - start;
    // Loose bounds only: test machines vary a lot.
    expect(ms).toBeGreaterThan(10);
    expect(ms).toBeLessThan(5000);
  });
});
