import { ApiError, errorFromBody, notifyUnauthorized } from './client';
import { BASE } from './endpoints';
import type { Asset } from './types';
import { sha256Hex } from '../util/checksum';
import { rawMimeTypeFor } from '../util/mediaTypes';

/** 201 -> created, 200 -> identical content already stored, 410 -> deleted on the server earlier. */
export type UploadOutcome = 'created' | 'duplicate' | 'tombstoned';

export interface UploadResult {
  outcome: UploadOutcome;
  asset: Asset;
}

export interface UploadOptions {
  /** Precomputed SHA-256 hex; hashed here when omitted. */
  checksum?: string;
  /** Upload progress as a fraction 0..1. */
  onProgress?: (fraction: number) => void;
  signal?: AbortSignal;
}

/** JSON `metadata` part of the multipart upload; `takenAt` is left out so the server reads EXIF. */
export interface UploadMetadata {
  checksum: string;
  fileName: string;
  mimeType: string;
  timeZone: string;
}

const FALLBACK_MIME = 'application/octet-stream';

/** Photos and videos only. SVG and other document formats are refused, as on the server: a browser runs the scripts in them. */
export function isSupportedMimeType(mimeType: string): boolean {
  if (!mimeType.startsWith('image/') && !mimeType.startsWith('video/')) return false;
  return !/svg|xml|html/i.test(mimeType);
}

/** RAW files by extension (browsers report them as empty or octet-stream), else the browser's type, else the generic fallback. */
export function effectiveMimeType(file: File): string {
  const raw = rawMimeTypeFor(file.name);
  if (raw !== undefined && !isSupportedMimeType(file.type)) return raw;
  return file.type === '' ? FALLBACK_MIME : file.type;
}

const OUTCOMES: Record<number, UploadOutcome> = { 201: 'created', 200: 'duplicate', 410: 'tombstoned' };

function abortError(): DOMException {
  return new DOMException('Upload cancelled', 'AbortError');
}

/**
 * Uploads one photo or video with XMLHttpRequest (fetch exposes no upload progress).
 * Resolves for 201/200/410, rejects with ApiError for other statuses, with an
 * AbortError when the signal fires, and with a 415 ApiError before sending when
 * the file is neither image/* nor video/*.
 */
export async function uploadAsset(file: File, options: UploadOptions = {}): Promise<UploadResult> {
  const { signal } = options;
  if (signal?.aborted) throw abortError();
  const mimeType = effectiveMimeType(file);
  if (!isSupportedMimeType(mimeType)) {
    throw new ApiError(415, 'UNSUPPORTED_MEDIA_TYPE', `Only image and video files can be uploaded (${file.name} is ${mimeType})`);
  }
  const checksum = options.checksum ?? (await sha256Hex(file));
  if (signal?.aborted) throw abortError();

  const metadata: UploadMetadata = {
    checksum,
    fileName: file.name,
    mimeType,
    timeZone: Intl.DateTimeFormat().resolvedOptions().timeZone,
  };
  const form = new FormData();
  form.append('metadata', new Blob([JSON.stringify(metadata)], { type: 'application/json' }));
  form.append('file', file, file.name);

  return new Promise<UploadResult>((resolve, reject) => {
    const xhr = new XMLHttpRequest();
    const onAbort = () => xhr.abort();
    const finish = () => signal?.removeEventListener('abort', onAbort);

    xhr.upload.addEventListener('progress', (event) => {
      if (event.lengthComputable && event.total > 0) options.onProgress?.(event.loaded / event.total);
    });
    xhr.addEventListener('load', () => {
      finish();
      const outcome = OUTCOMES[xhr.status];
      if (outcome !== undefined) {
        try {
          resolve({ outcome, asset: JSON.parse(xhr.responseText) as Asset });
        } catch (error) {
          reject(error instanceof Error ? error : new Error('Invalid upload response'));
        }
        return;
      }
      if (xhr.status === 401) notifyUnauthorized();
      reject(errorFromBody(xhr.status, xhr.statusText, xhr.responseText));
    });
    xhr.addEventListener('error', () => {
      finish();
      reject(new Error('Network error during upload'));
    });
    xhr.addEventListener('abort', () => {
      finish();
      reject(abortError());
    });
    signal?.addEventListener('abort', onAbort);

    // Same-origin request: the session cookie is sent without withCredentials.
    xhr.open('POST', `${BASE}/assets`);
    xhr.setRequestHeader('Accept', 'application/json');
    xhr.send(form);
  });
}
