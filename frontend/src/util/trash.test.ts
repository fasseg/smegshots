import { describe, expect, it } from 'vitest';
import { trashMessage } from './trash';
import { makeAsset } from '../test/fixtures';

const upload = (id: string) => makeAsset({ id });
const external = (id: string) => makeAsset({ id, source: 'EXTERNAL', libraryId: 'lib-1', deletable: false });

describe('trashMessage', () => {
  it('promises permanent deletion only for uploads', () => {
    expect(trashMessage([upload('a'), upload('b')])).toBe('2 items will be moved to the trash and deleted permanently after 30 days.');
    expect(trashMessage([upload('a')], 'a.jpg')).toBe('a.jpg will be moved to the trash and deleted permanently after 30 days.');
  });

  it('says that read-only library items stay in the trash', () => {
    expect(trashMessage([external('x'), external('y')])).toBe(
      '2 items will be moved to the trash and stay there until restored, as files of a read-only library cannot be deleted from here.',
    );
    expect(trashMessage([upload('a'), upload('b'), external('x')])).toBe(
      '3 items will be moved to the trash. 1 read-only library item will stay there until restored, as files of a read-only library cannot be deleted from here; the rest will be deleted permanently after 30 days.',
    );
    expect(trashMessage([external('x')], 'x.jpg')).toBe(
      'x.jpg will be moved to the trash and stays there until restored, as files of a read-only library cannot be deleted from here.',
    );
  });
});
