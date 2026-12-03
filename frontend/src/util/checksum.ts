import { sha256 } from '@noble/hashes/sha2.js';
import { bytesToHex } from '@noble/hashes/utils.js';

const CHUNK_BYTES = 8 * 1024 * 1024;

/**
 * SHA-256 hex digest of a file, as the upload API expects in `checksum`.
 *
 * Pure JavaScript instead of `crypto.subtle`, which browsers only expose on
 * HTTPS or localhost; home servers are usually reached over plain HTTP. The
 * file is hashed in 8 MiB slices, so memory stays flat even for large videos.
 */
export async function sha256Hex(file: Blob, signal?: AbortSignal): Promise<string> {
  const hash = sha256.create();
  for (let offset = 0; offset < file.size; offset += CHUNK_BYTES) {
    signal?.throwIfAborted();
    const chunk = await file.slice(offset, offset + CHUNK_BYTES).arrayBuffer();
    hash.update(new Uint8Array(chunk));
  }
  return bytesToHex(hash.digest());
}
