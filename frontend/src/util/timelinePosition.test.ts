import { describe, expect, it } from 'vitest';
import { clearPosition, consumeResume, readPosition, resetResume, resumePending, resumeTarget, writePosition, type TimelinePosition } from './timelinePosition';

const position: TimelinePosition = { assetId: 'a1', day: '2025-03-12', listDay: '2025-04-10', viewed: true };

describe('timeline position', () => {
  it('is stored per user and survives only as a valid record', () => {
    expect(readPosition('user-1')).toBeNull();
    writePosition('user-1', position);
    expect(readPosition('user-1')).toEqual(position);
    expect(readPosition('user-2')).toBeNull();
    expect(readPosition(null)).toBeNull();

    localStorage.setItem('smegshots.timelinePosition.user-2', '{"assetId":"a1","day":"soon"}');
    expect(readPosition('user-2')).toBeNull();
    localStorage.setItem('smegshots.timelinePosition.user-2', 'not json');
    expect(readPosition('user-2')).toBeNull();
    localStorage.setItem('smegshots.timelinePosition.user-2', '{"assetId":"a1","day":"2025-03-12"}');
    expect(readPosition('user-2')).toEqual({ assetId: 'a1', day: '2025-03-12', listDay: null, viewed: false });

    clearPosition('user-1');
    expect(readPosition('user-1')).toBeNull();
  });

  it('resumes on the plain timeline, in the list it was recorded in and at its own day; another day wins', () => {
    expect(resumeTarget(position, null)).toBe(position);
    expect(resumeTarget(position, '2025-04-10')).toBe(position);
    expect(resumeTarget(position, '2025-03-12')).toBe(position);
    expect(resumeTarget(position, '2024-01-01')).toBeNull();
    expect(resumeTarget(null, null)).toBeNull();
  });

  it('resumes once per page load', () => {
    expect(resumePending()).toBe(true);
    consumeResume();
    expect(resumePending()).toBe(false);
    resetResume();
    expect(resumePending()).toBe(true);
  });
});
