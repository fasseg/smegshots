import { describe, expect, it } from 'vitest';
import { inBatches, MAX_IDS_PER_REQUEST } from './endpoints';

describe('inBatches', () => {
  it('splits large id lists into requests of at most 1000 ids, in order', async () => {
    const ids = Array.from({ length: 2700 }, (_, i) => `id-${i}`);
    const sent: number[] = [];
    const results = await inBatches(ids, (batch) => {
      sent.push(batch.length);
      return Promise.resolve(batch[0]);
    });
    expect(MAX_IDS_PER_REQUEST).toBe(1000);
    expect(sent).toEqual([1000, 1000, 700]);
    expect(results).toEqual(['id-0', 'id-1000', 'id-2000']);
  });

  it('sends a single request for small lists', async () => {
    const sent: string[][] = [];
    await inBatches(['a', 'b'], (batch) => {
      sent.push(batch);
      return Promise.resolve();
    });
    expect(sent).toEqual([['a', 'b']]);
  });
});
