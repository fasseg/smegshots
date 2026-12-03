import type { Asset } from '../api/types';
import { plural } from './format';

/** Shown wherever a read-only library item sits in the trash. */
export const READ_ONLY_TRASH_NOTE = 'Read-only library: the file cannot be deleted from here';

/** Whether an item's files can be deleted for good; read-only library items only ever sit in the trash. */
export const permanentlyDeletable = (asset: Asset): boolean => asset.deletable;

/** Confirmation text for moving `assets` to the trash; says what happens to read-only library items among them. */
export function trashMessage(assets: readonly Asset[], subject: string = plural(assets.length, 'item')): string {
  const readOnly = assets.filter((a) => !permanentlyDeletable(a)).length;
  if (readOnly === 0) return `${subject} will be moved to the trash and deleted permanently after 30 days.`;
  const stays = 'until restored, as files of a read-only library cannot be deleted from here';
  if (readOnly === assets.length) return `${subject} will be moved to the trash and ${assets.length === 1 ? 'stays' : 'stay'} there ${stays}.`;
  return `${subject} will be moved to the trash. ${plural(readOnly, 'read-only library item')} will stay there ${stays}; the rest will be deleted permanently after 30 days.`;
}
