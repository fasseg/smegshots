import type { Asset } from '../api/types';
import { useAssetPages } from '../hooks/useAssetPages';
import type { Area } from '../map/geo';
import { plural } from '../util/format';
import { AssetGrid } from './AssetGrid';
import { EmptyBlock, ErrorBlock, LoadingBlock } from './Status';

interface PlacePanelProps {
  /** The bounds of the marker that was opened. */
  area: Area;
  onOpen: (asset: Asset) => void;
  onClose: () => void;
}

/** The items taken within one marker's bounds, newest first. */
export function PlacePanel({ area, onOpen, onClose }: PlacePanelProps) {
  const pages = useAssetPages({ place: area });
  return (
    <aside className="place-panel" aria-label="Taken here">
      <header className="place-panel-header">
        <h2>Taken here</h2>
        {pages.isSuccess && (
          <span className="muted">{pages.hasNextPage ? `more than ${plural(pages.items.length, 'item')}` : plural(pages.items.length, 'item')}</span>
        )}
        <span className="spacer" />
        <button type="button" className="btn btn-ghost btn-small" onClick={onClose} aria-label="Close">
          ✕
        </button>
      </header>
      <div className="place-panel-body">
        {pages.isPending && <LoadingBlock />}
        {pages.isError && <ErrorBlock error={pages.error} onRetry={() => void pages.refetch()} />}
        {pages.isSuccess && pages.items.length === 0 && <EmptyBlock>Nothing was taken here.</EmptyBlock>}
        {pages.items.length > 0 && (
          <AssetGrid
            assets={pages.items}
            selectable={false}
            onOpen={onOpen}
            hasMore={pages.hasNextPage}
            loadingMore={pages.isFetchingNextPage}
            onLoadMore={() => void pages.fetchNextPage()}
          />
        )}
      </div>
    </aside>
  );
}
