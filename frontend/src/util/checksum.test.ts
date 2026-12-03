import { sha256 } from '@noble/hashes/sha2.js';
import { bytesToHex } from '@noble/hashes/utils.js';
import { describe, expect, it } from 'vitest';
import { sha256Hex } from './checksum';

describe('sha256Hex', () => {
  it('matches the FIPS 180 "abc" vector', async () => {
    const file = new File(['abc'], 'abc.txt', { type: 'text/plain' });
    await expect(sha256Hex(file)).resolves.toBe('ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad');
  });

  it('hashes an empty file', async () => {
    await expect(sha256Hex(new Blob([]))).resolves.toBe('e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855');
  });
});

describe('sha256Hex across chunk boundaries', () => {
  it('matches the digest of the same bytes hashed in one go', async () => {
    const size = 8 * 1024 * 1024 + 123;
    const bytes = new Uint8Array(size);
    for (let i = 0; i < size; i++) bytes[i] = i % 251;
    const whole = await sha256Hex(new Blob([bytes]));
    const reference = bytesToHex(sha256(bytes));
    expect(whole).toBe(reference);
  });

  it('stops when aborted', async () => {
    const controller = new AbortController();
    controller.abort();
    await expect(sha256Hex(new Blob([new Uint8Array(10)]), controller.signal)).rejects.toThrow();
  });
});

