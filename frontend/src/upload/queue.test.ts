import { beforeEach, describe, expect, it, vi } from 'vitest';
import { MAX_CONCURRENT, UploadQueue, type UploadItem } from './queue';
import { makeAsset } from '../test/fixtures';
import { FakeXhr } from '../test/fakeXhr';

const image = (name: string) => new File([name], name, { type: 'image/jpeg' });
const statuses = (queue: UploadQueue) => queue.getSnapshot().map((item) => item.status.kind);
const waitForStatus = (queue: UploadQueue, index: number, kind: UploadItem['status']['kind']) =>
  vi.waitFor(() => expect(queue.getSnapshot()[index]?.status.kind).toBe(kind));

describe('UploadQueue', () => {
  beforeEach(() => FakeXhr.install());

  it('moves one file through hashing, uploading with progress and done (created)', async () => {
    const seen: string[] = [];
    const queue = new UploadQueue();
    queue.subscribe(() => seen.push(statuses(queue).join()));
    queue.add([image('a.jpg')]);

    expect(statuses(queue)).toEqual(['hashing']);
    const xhr = await FakeXhr.sent('a.jpg');
    expect(queue.getSnapshot()[0]?.status).toEqual({ kind: 'uploading', progress: 0 });
    xhr.progress(50, 100);
    expect(queue.getSnapshot()[0]?.status).toEqual({ kind: 'uploading', progress: 0.5 });
    xhr.respond(201, makeAsset({ id: 'new' }));
    await waitForStatus(queue, 0, 'done');
    expect(queue.getSnapshot()[0]?.status).toMatchObject({ kind: 'done', outcome: 'created', asset: { id: 'new' } });
    expect(seen).toEqual(['queued', 'hashing', 'uploading', 'uploading', 'done']);
  });

  it('reports duplicate, tombstoned and failed outcomes and calls the hooks', async () => {
    const settled: UploadItem[] = [];
    const drained = vi.fn();
    const queue = new UploadQueue({ onSettled: (item) => settled.push(item), onDrained: drained });
    queue.add([image('dup.jpg'), image('gone.jpg'), image('bad.jpg')], 'album-1');

    (await FakeXhr.sent('dup.jpg')).respond(200, makeAsset({ id: 'existing' }));
    (await FakeXhr.sent('gone.jpg')).respond(410, makeAsset({ id: 'tomb', status: 'DELETED' }));
    (await FakeXhr.sent('bad.jpg')).respond(400, { error: 'BAD_REQUEST', message: 'Checksum mismatch' });

    await vi.waitFor(() => expect(drained).toHaveBeenCalledTimes(1));
    expect(queue.getSnapshot().map((i) => i.status)).toEqual([
      { kind: 'done', outcome: 'duplicate', asset: expect.objectContaining({ id: 'existing' }) as unknown },
      { kind: 'done', outcome: 'tombstoned', asset: expect.objectContaining({ id: 'tomb' }) as unknown },
      { kind: 'failed', message: 'Checksum mismatch' },
    ]);
    expect(settled.map((i) => i.file.name)).toEqual(['dup.jpg', 'gone.jpg', 'bad.jpg']);
    expect(settled.every((i) => i.albumId === 'album-1')).toBe(true);
    expect(drained.mock.calls[0]?.[0]).toHaveLength(3);
  });

  it('runs at most three uploads at once and starts the next when one finishes', async () => {
    const queue = new UploadQueue();
    queue.add(['a', 'b', 'c', 'd', 'e'].map((n) => image(`${n}.jpg`)));

    await FakeXhr.sent('c.jpg');
    expect(FakeXhr.instances).toHaveLength(MAX_CONCURRENT);
    expect(statuses(queue)).toEqual(['uploading', 'uploading', 'uploading', 'queued', 'queued']);

    (await FakeXhr.sent('b.jpg')).respond(201, makeAsset({ id: 'b' }));
    await FakeXhr.sent('d.jpg');
    expect(FakeXhr.instances).toHaveLength(MAX_CONCURRENT + 1);
    expect(statuses(queue)).toEqual(['uploading', 'done', 'uploading', 'uploading', 'queued']);
  });

  it('cancels a running upload via AbortController and a queued one before it starts', async () => {
    const drained = vi.fn();
    const queue = new UploadQueue({ onDrained: drained });
    queue.add(['a', 'b', 'c', 'd'].map((n) => image(`${n}.jpg`)));
    const first = await FakeXhr.sent('a.jpg');
    await FakeXhr.sent('c.jpg');

    const [a, , , d] = queue.getSnapshot();
    queue.cancel(d?.id ?? -1);
    queue.cancel(a?.id ?? -1);
    expect(first.aborted).toBe(true);
    expect(statuses(queue)).toEqual(['cancelled', 'uploading', 'uploading', 'cancelled']);

    // A cancelled slot frees up; nothing else was queued so no fourth request is sent.
    (await FakeXhr.sent('b.jpg')).respond(201, makeAsset({ id: 'b' }));
    (await FakeXhr.sent('c.jpg')).respond(201, makeAsset({ id: 'c' }));
    await vi.waitFor(() => expect(drained).toHaveBeenCalledTimes(1));
    expect(FakeXhr.instances).toHaveLength(3);
    expect(statuses(queue)).toEqual(['cancelled', 'done', 'done', 'cancelled']);
  });

  it('marks a network failure and unsupported files as failed and clears finished items', async () => {
    const queue = new UploadQueue();
    queue.add([image('a.jpg'), new File(['x'], 'notes.txt', { type: 'text/plain' })]);
    await waitForStatus(queue, 1, 'failed');
    expect(queue.getSnapshot()[1]?.status).toMatchObject({ kind: 'failed', message: expect.stringContaining('Only image and video files') as string });

    (await FakeXhr.sent('a.jpg')).fail();
    await waitForStatus(queue, 0, 'failed');
    expect(queue.getSnapshot()[0]?.status).toEqual({ kind: 'failed', message: 'Network error during upload' });

    queue.add([image('late.jpg')]);
    queue.clearFinished();
    expect(queue.getSnapshot().map((i) => i.file.name)).toEqual(['late.jpg']);
  });
});
