import type { MouseEvent } from 'react';
import { assetUrl } from '../api/endpoints';
import type { Asset } from '../api/types';
import { formatDuration } from '../util/format';
import { stars, starsLabel } from '../util/rating';
import { READ_ONLY_TRASH_NOTE, permanentlyDeletable } from '../util/trash';
import { EyeOffIcon } from './HideIcon';

interface AssetTileProps {
  asset: Asset;
  /** False in a list without selection: no checkbox, a click always opens. */
  selectable?: boolean;
  selected: boolean;
  selectionMode: boolean;
  /** `shift` is true for shift+click, which selects a range. */
  onToggle: (id: string, shift: boolean) => void;
  /** Called on tile click outside selection mode; omit to make clicks toggle selection. */
  onOpen?: ((asset: Asset) => void) | undefined;
}

export function AssetTile({ asset, selectable: listSelectable = true, selected, selectionMode, onToggle, onOpen }: AssetTileProps) {
  const isVideo = asset.mediaKind === 'VIDEO';
  // Shared (another user's) items are read-only: never selected, a click always opens them.
  const selectable = listSelectable && !asset.shared;
  const handleClick = (event: MouseEvent) => {
    if (!selectable) onOpen?.(asset);
    // Shift+click always selects, also to start a selection.
    else if (event.shiftKey || selectionMode || onOpen === undefined) onToggle(asset.id, event.shiftKey);
    else onOpen(asset);
  };
  // Keeps the browser from selecting page text on shift+click.
  const blockTextSelection = (event: MouseEvent) => {
    if (event.shiftKey) event.preventDefault();
  };

  return (
    <div className={`tile${selected ? ' tile-selected' : ''}`} data-testid="asset-tile" data-asset-id={asset.id}>
      <button type="button" className="tile-main" onClick={handleClick} onMouseDown={blockTextSelection} aria-label={asset.fileName}>
        {asset.hasThumbnail ? (
          <img src={assetUrl.thumbnail(asset.id, asset.contentVersion)} alt="" loading="lazy" decoding="async" />
        ) : (
          <div className="tile-placeholder">
            <span>{isVideo ? 'VIDEO' : 'PHOTO'}</span>
          </div>
        )}
        {asset.source === 'EXTERNAL' && (
          <span className="tile-badge tile-badge-external" aria-label="External library" title="Read-only library">
            <LibraryIcon />
          </span>
        )}
        {asset.status === 'TRASHED' && !permanentlyDeletable(asset) && (
          <span className="tile-badge tile-badge-undeletable" role="img" aria-label={READ_ONLY_TRASH_NOTE} title={READ_ONLY_TRASH_NOTE}>
            <WarningIcon />
          </span>
        )}
        {asset.rating > 0 && (
          <span className="tile-badge tile-badge-rating" role="img" aria-label={`Rated ${starsLabel(asset.rating)}`} title={`Rated ${starsLabel(asset.rating)}`}>
            {stars(asset.rating)}
          </span>
        )}
        {asset.shared && (
          <span className="tile-badge tile-badge-owner" aria-label={`Shared by ${ownerLabel(asset)}`} title={`Shared by ${ownerLabel(asset)}`}>
            {ownerLabel(asset).charAt(0).toUpperCase()}
          </span>
        )}
        {asset.hidden && (
          <span className="tile-badge tile-badge-hidden" aria-label="Hidden" title="Hidden">
            <EyeOffIcon />
          </span>
        )}
        {asset.edited && (
          <span className="tile-badge tile-badge-edited" aria-label="Edited" title="Edited">
            <PencilIcon />
          </span>
        )}
        {isVideo && (
          <span className="tile-badge" aria-label="Video">
            <PlayIcon />
            {asset.durationMs !== null && <span>{formatDuration(asset.durationMs)}</span>}
          </span>
        )}
      </button>
      {selectable && (
        <label className={`tile-check${selectionMode ? ' tile-check-visible' : ''}`}>
          <input
            type="checkbox"
            checked={selected}
            readOnly
            onClick={(event) => onToggle(asset.id, event.shiftKey)}
            onMouseDown={blockTextSelection}
            aria-label={`Select ${asset.fileName}`}
          />
        </label>
      )}
    </div>
  );
}

const ownerLabel = (asset: Asset) => asset.ownerName ?? 'another user';

/** Exclamation mark in a triangle. */
function WarningIcon() {
  return (
    <svg width="22" height="22" viewBox="0 0 24 24" aria-hidden="true">
      <path d="M12 3 1.5 21h21L12 3Z" fill="#f5c542" stroke="#1b1d21" strokeWidth="1.5" strokeLinejoin="round" />
      <path d="M12 10v5" stroke="#1b1d21" strokeWidth="2.2" strokeLinecap="round" />
      <circle cx="12" cy="18" r="1.3" fill="#1b1d21" />
    </svg>
  );
}

function LibraryIcon() {
  return (
    <svg width="11" height="11" viewBox="0 0 12 12" aria-hidden="true">
      <path d="M1 2.5h3.5l1 1H11v6H1z" fill="none" stroke="currentColor" strokeWidth="1.2" strokeLinejoin="round" />
    </svg>
  );
}

function PencilIcon() {
  return (
    <svg width="11" height="11" viewBox="0 0 12 12" aria-hidden="true">
      <path d="M8 1.5l2.5 2.5L4 10.5H1.5V8z" fill="none" stroke="currentColor" strokeWidth="1.2" strokeLinejoin="round" />
    </svg>
  );
}

function PlayIcon() {
  return (
    <svg width="12" height="12" viewBox="0 0 12 12" aria-hidden="true">
      <path d="M2 1.5v9l8-4.5z" fill="currentColor" />
    </svg>
  );
}
