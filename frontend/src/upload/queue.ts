import { uploadAsset, type UploadOutcome } from '../api/upload';
import type { Asset } from '../api/types';
import { sha256Hex } from '../util/checksum';
import { errorMessage } from '../util/errors';

export const MAX_CONCURRENT = 3;

export type UploadStatus =
  | { kind: 'queued' }
  | { kind: 'hashing' }
  | { kind: 'uploading'; progress: number }
  | { kind: 'done'; outcome: UploadOutcome; asset: Asset }
  | { kind: 'failed'; message: string }
  | { kind: 'cancelled' };

export interface UploadItem {
  readonly id: number;
  readonly file: File;
  /** Album the upload was started from; stored and duplicate assets are added to it afterwards. */
  readonly albumId: string | null;
  readonly status: UploadStatus;
}

export interface QueueHooks {
  /** An item reached done, failed or cancelled. */
  onSettled?: (item: UploadItem) => void;
  /** No item is queued, hashing or uploading any more; receives everything settled since the last drain. */
  onDrained?: (settled: readonly UploadItem[]) => void;
}

export function isActive(item: UploadItem): boolean {
  return item.status.kind === 'queued' || item.status.kind === 'hashing' || item.status.kind === 'uploading';
}

/** Overall progress 0..1 across all items still listed; finished items count as complete. */
export function overallProgress(items: readonly UploadItem[]): number {
  if (items.length === 0) return 0;
  const sum = items.reduce((acc, item) => {
    if (item.status.kind === 'uploading') return acc + item.status.progress;
    return acc + (isActive(item) ? 0 : 1);
  }, 0);
  return sum / items.length;
}

/**
 * Upload queue running up to MAX_CONCURRENT hash+upload jobs. Framework-free so it
 * can be driven from useSyncExternalStore and tested directly.
 */
export class UploadQueue {
  private items: readonly UploadItem[] = [];
  private readonly controllers = new Map<number, AbortController>();
  private readonly listeners = new Set<() => void>();
  private settledSinceDrain: UploadItem[] = [];
  private nextId = 1;
  private running = 0;

  constructor(private hooks: QueueHooks = {}) {}

  /** Replaces the callbacks, e.g. when the owning component re-renders with new dependencies. */
  setHooks(hooks: QueueHooks): void {
    this.hooks = hooks;
  }

  readonly subscribe = (listener: () => void): (() => void) => {
    this.listeners.add(listener);
    return () => this.listeners.delete(listener);
  };

  readonly getSnapshot = (): readonly UploadItem[] => this.items;

  add(files: Iterable<File>, albumId: string | null = null): void {
    const added: UploadItem[] = Array.from(files, (file) => ({ id: this.nextId++, file, albumId, status: { kind: 'queued' } }));
    if (added.length === 0) return;
    this.items = [...this.items, ...added];
    this.emit();
    this.pump();
  }

  cancel(id: number): void {
    const item = this.items.find((i) => i.id === id);
    if (item === undefined || !isActive(item)) return;
    this.controllers.get(id)?.abort();
    this.settle(id, { kind: 'cancelled' });
  }

  clearFinished(): void {
    this.items = this.items.filter(isActive);
    this.emit();
  }

  private pump(): void {
    while (this.running < MAX_CONCURRENT) {
      const next = this.items.find((i) => i.status.kind === 'queued');
      if (next === undefined) break;
      this.running += 1;
      void this.run(next.id, next.file);
    }
  }

  private async run(id: number, file: File): Promise<void> {
    const controller = new AbortController();
    this.controllers.set(id, controller);
    try {
      this.update(id, { kind: 'hashing' });
      const checksum = await sha256Hex(file, controller.signal);
      if (controller.signal.aborted) return;
      this.update(id, { kind: 'uploading', progress: 0 });
      const result = await uploadAsset(file, {
        checksum,
        signal: controller.signal,
        onProgress: (progress) => this.update(id, { kind: 'uploading', progress }),
      });
      this.settle(id, { kind: 'done', outcome: result.outcome, asset: result.asset });
    } catch (error) {
      if (!controller.signal.aborted) this.settle(id, { kind: 'failed', message: errorMessage(error) });
    } finally {
      this.controllers.delete(id);
      this.running -= 1;
      this.pump();
      if (this.running === 0 && !this.items.some(isActive)) this.drain();
    }
  }

  /** Replaces the status of a still-active item; settled items keep their final state. */
  private update(id: number, status: UploadStatus): void {
    let changed = false;
    this.items = this.items.map((item) => {
      if (item.id !== id || !isActive(item)) return item;
      changed = true;
      return { ...item, status };
    });
    if (changed) this.emit();
  }

  private settle(id: number, status: UploadStatus): void {
    this.update(id, status);
    const item = this.items.find((i) => i.id === id);
    if (item === undefined) return;
    this.settledSinceDrain.push(item);
    this.hooks.onSettled?.(item);
    // A cancel of a queued item never enters run(), so drain from here as well.
    if (this.running === 0 && !this.items.some(isActive)) this.drain();
  }

  private drain(): void {
    const settled = this.settledSinceDrain;
    if (settled.length === 0) return;
    this.settledSinceDrain = [];
    this.hooks.onDrained?.(settled);
  }

  private emit(): void {
    this.listeners.forEach((listener) => listener());
  }
}
