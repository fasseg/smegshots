import { beforeEach, describe, expect, it } from 'vitest';
import { uploadAsset } from './upload';
import { ApiError } from './client';
import { makeAsset } from '../test/fixtures';
import { FakeXhr } from '../test/fakeXhr';
import type { UploadMetadata } from './upload';

const ABC_SHA = 'ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad';

describe('uploadAsset', () => {
  beforeEach(() => FakeXhr.install());

  it('posts metadata and file as multipart, reports progress and resolves created', async () => {
    const file = new File(['abc'], 'IMG_1.jpg', { type: 'image/jpeg' });
    const progress: number[] = [];
    const promise = uploadAsset(file, { onProgress: (p) => progress.push(p) });
    const xhr = await FakeXhr.sent('IMG_1.jpg');

    expect(xhr.method).toBe('POST');
    expect(xhr.url).toBe('/api/v1/assets');
    const metadataPart = xhr.body?.get('metadata');
    expect(metadataPart).toBeInstanceOf(Blob);
    expect((metadataPart as Blob).type).toBe('application/json');
    const metadata = JSON.parse(await (metadataPart as Blob).text()) as UploadMetadata;
    expect(metadata).toEqual({ checksum: ABC_SHA, fileName: 'IMG_1.jpg', mimeType: 'image/jpeg', timeZone: Intl.DateTimeFormat().resolvedOptions().timeZone });
    expect('takenAt' in metadata).toBe(false);
    expect((xhr.body?.get('file') as File).name).toBe('IMG_1.jpg');

    xhr.progress(1, 3);
    xhr.respond(201, makeAsset({ id: 'new' }));
    await expect(promise).resolves.toMatchObject({ outcome: 'created', asset: { id: 'new' } });
    expect(progress).toEqual([1 / 3]);
  });

  it('maps 200 to duplicate and 410 to tombstoned', async () => {
    const file = new File(['abc'], 'a.jpg', { type: 'image/jpeg' });
    const dup = uploadAsset(file, { checksum: ABC_SHA });
    (await FakeXhr.sent('a.jpg')).respond(200, makeAsset({ id: 'existing' }));
    await expect(dup).resolves.toMatchObject({ outcome: 'duplicate', asset: { id: 'existing' } });

    const gone = uploadAsset(new File(['abc'], 'gone.jpg', { type: 'image/jpeg' }), { checksum: ABC_SHA });
    (await FakeXhr.sent('gone.jpg')).respond(410, makeAsset({ id: 'tomb', status: 'DELETED' }));
    await expect(gone).resolves.toMatchObject({ outcome: 'tombstoned', asset: { status: 'DELETED' } });
  });

  it('rejects with the API message for other statuses', async () => {
    const promise = uploadAsset(new File(['abc'], 'a.jpg', { type: 'image/jpeg' }), { checksum: ABC_SHA });
    (await FakeXhr.sent('a.jpg')).respond(400, { error: 'BAD_REQUEST', message: 'Checksum mismatch' });
    await expect(promise).rejects.toMatchObject({ name: 'ApiError', status: 400, code: 'BAD_REQUEST', message: 'Checksum mismatch' });
  });

  it('rejects unsupported types before sending, using octet-stream for unknown types', async () => {
    await expect(uploadAsset(new File(['x'], 'notes.txt', { type: 'text/plain' }))).rejects.toBeInstanceOf(ApiError);
    await expect(uploadAsset(new File(['x'], 'unknown.bin'))).rejects.toMatchObject({ status: 415, message: expect.stringContaining('application/octet-stream') as string });
    expect(FakeXhr.instances).toHaveLength(0);
  });

  it('rejects SVG, which is a document that can run scripts, before sending', async () => {
    await expect(uploadAsset(new File(['<svg/>'], 'logo.svg', { type: 'image/svg+xml' }))).rejects.toMatchObject({ status: 415 });
    expect(FakeXhr.instances).toHaveLength(0);
  });

  it('aborts the request when the signal fires', async () => {
    const controller = new AbortController();
    const promise = uploadAsset(new File(['abc'], 'a.jpg', { type: 'image/jpeg' }), { checksum: ABC_SHA, signal: controller.signal });
    const xhr = await FakeXhr.sent('a.jpg');
    controller.abort();
    expect(xhr.aborted).toBe(true);
    await expect(promise).rejects.toMatchObject({ name: 'AbortError' });
  });
});

describe('effectiveMimeType for camera RAW files', () => {
  it('maps RAW extensions when the browser reports no usable type', async () => {
    const { effectiveMimeType } = await import('./upload');
    expect(effectiveMimeType(new File(['x'], 'DSC_0001.NEF', { type: '' }))).toBe('image/x-nikon-nef');
    expect(effectiveMimeType(new File(['x'], 'IMG_1.cr3', { type: 'application/octet-stream' }))).toBe('image/x-canon-cr3');
    expect(effectiveMimeType(new File(['x'], 'a.arw', { type: 'image/x-sony-arw' }))).toBe('image/x-sony-arw');
    expect(effectiveMimeType(new File(['x'], 'notes.txt', { type: '' }))).toBe('application/octet-stream');
  });
});
