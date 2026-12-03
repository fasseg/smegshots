import { useCallback, useState } from 'react';
import { Link, useParams, useSearchParams } from 'react-router';
import { isApiError } from '../api/client';
import { AlbumCard } from '../components/AlbumCard';
import { AssetGrid } from '../components/AssetGrid';
import { JumpToDateDialog } from '../components/JumpToDateDialog';
import { EmptyBlock, ErrorBlock, FilteredEmptyBlock, LoadingBlock } from '../components/Status';
import { RatingFilterControl } from '../components/RatingFilterControl';
import { KindFilterControl } from '../components/KindFilterControl';
import { useAssetPages } from '../hooks/useAssetPages';
import { useDayJump, useScrollToJumpedDay } from '../hooks/useDayJump';
import { listScrollKey, useListScroll } from '../hooks/useListScroll';
import { useRatingFilter } from '../hooks/useRatingFilter';
import { useKindFilter } from '../hooks/useKindFilter';
import { useIncomingShares, useSharedAlbums } from '../hooks/useSharing';
import { timelinePath } from '../util/days';
import { formatDayHeader } from '../util/format';
import { filteredEmptyMessage, isFiltered } from '../util/kind';
import { topVisibleTile } from '../util/visibleTile';

const NO_SELECTION: ReadonlySet<string> = new Set();
const noop = () => undefined;

/** Another user's library shared with the caller, read-only: photos (with jump to month, kind and rating filter) and albums. */
export function PartnerPage() {
  const { ownerId = '' } = useParams();
  const [params] = useSearchParams();
  const tab = params.get('tab') === 'albums' ? 'albums' : 'photos';
  const base = `/shared/${ownerId}`;
  const incoming = useIncomingShares();
  const share = incoming.data?.find((s) => s.owner.id === ownerId);
  const others = incoming.data?.filter((s) => s.owner.id !== ownerId) ?? [];
  const name = share?.owner.displayName ?? 'Shared';
  // The incoming list is authoritative; a 404 from the shared lists means the same.
  const gone = incoming.isSuccess && share === undefined;

  if (gone) return <NoLongerShared />;

  return (
    <>
      <div className="page-header">
        <div>
          <p className="muted">Shared with you</p>
          <h1>{name}</h1>
        </div>
        <span className="spacer" />
        {others.length > 0 && (
          <nav className="partner-switch" aria-label="Other shared libraries">
            {others.map((s) => (
              <Link key={s.owner.id} className="btn btn-small" to={`/shared/${s.owner.id}`}>
                {s.owner.displayName}
              </Link>
            ))}
          </nav>
        )}
        <div className="segmented" role="group" aria-label="View">
          <Link className="segmented-option" to={base} aria-current={tab === 'photos' ? 'page' : undefined}>
            Photos
          </Link>
          <Link className="segmented-option" to={`${base}?tab=albums`} aria-current={tab === 'albums' ? 'page' : undefined}>
            Albums
          </Link>
        </div>
      </div>
      {tab === 'photos' ? <PartnerPhotos key={ownerId} ownerId={ownerId} base={base} /> : <PartnerAlbums ownerId={ownerId} base={base} />}
    </>
  );
}

function NoLongerShared() {
  return (
    <div className="status-block status-empty">
      <span>No longer shared with you.</span>
      <Link to="/sharing" className="btn">
        Sharing
      </Link>
    </div>
  );
}

function PartnerPhotos({ ownerId, base }: { ownerId: string; base: string }) {
  const [rating, setRating] = useRatingFilter('shared');
  const [kind, setKind] = useKindFilter('shared');
  const { day, jumps, jump, backToNewest } = useDayJump(base);
  const source = { shared: ownerId };
  const pages = useAssetPages(source, rating, kind, true, day);
  const scrollKey = listScrollKey(base, rating, kind, ...(day === null ? [] : [day]));
  const openViewer = useListScroll(scrollKey, timelinePath(day, base), pages.isSuccess);
  useScrollToJumpedDay(day === null ? null : `${scrollKey}#${jumps}`, scrollKey, pages.data);
  // The day in view when the jump dialog opened, or null while it is closed.
  const [jumpFrom, setJumpFrom] = useState<{ day: string | null } | null>(null);
  const { fetchNextPage, fetchPreviousPage } = pages;
  const loadOlder = useCallback(() => void fetchNextPage(), [fetchNextPage]);
  const loadNewer = useCallback(() => void fetchPreviousPage(), [fetchPreviousPage]);

  if (isApiError(pages.error, 404)) return <NoLongerShared />;

  const toolbar = (
    <div className="page-header timeline-header">
      <span className="spacer" />
      <button type="button" className="btn btn-small" onClick={() => setJumpFrom({ day: topVisibleTile()?.day ?? day })}>
        Jump to month
      </button>
      <KindFilterControl value={kind} onChange={setKind} />
      <RatingFilterControl value={rating} onChange={setRating} />
      {day !== null && (
        <button type="button" className="btn btn-small back-to-newest" onClick={backToNewest}>
          ↑ Back to newest
        </button>
      )}
      <JumpToDateDialog
        open={jumpFrom !== null}
        source={source}
        rating={rating}
        kind={kind}
        current={jumpFrom?.day ?? null}
        onJump={(target) => {
          setJumpFrom(null);
          jump(target);
        }}
        onNewest={() => {
          setJumpFrom(null);
          backToNewest();
        }}
        onClose={() => setJumpFrom(null)}
      />
    </div>
  );

  if (pages.isPending) return <>{toolbar}<LoadingBlock label="Loading photos" /></>;
  if (pages.isError) return <>{toolbar}<ErrorBlock error={pages.error} onRetry={() => void pages.refetch()} /></>;
  if (pages.items.length === 0) {
    return (
      <>
        {toolbar}
        {day !== null ? (
          <EmptyBlock>{filteredEmptyMessage(rating, kind, '', `on or before ${formatDayHeader(day)}`)}</EmptyBlock>
        ) : isFiltered(rating, kind) ? (
          <FilteredEmptyBlock
            message={filteredEmptyMessage(rating, kind)}
            onShowAll={() => {
              setRating('all');
              setKind('all');
            }}
          />
        ) : (
          <EmptyBlock>No photos shared yet.</EmptyBlock>
        )}
      </>
    );
  }

  return (
    <>
      {toolbar}
      <AssetGrid
        assets={pages.items}
        selected={NO_SELECTION}
        onToggle={noop}
        onSelectDay={noop}
        onOpen={(asset) => openViewer(`${base}/photos/${asset.id}`, asset.id)}
        hasMore={pages.hasNextPage}
        loadingMore={pages.isFetchingNextPage}
        onLoadMore={loadOlder}
        hasPrevious={pages.hasPreviousPage}
        loadingPrevious={pages.isFetchingPreviousPage}
        onLoadPrevious={loadNewer}
      />
    </>
  );
}

function PartnerAlbums({ ownerId, base }: { ownerId: string; base: string }) {
  const albums = useSharedAlbums(ownerId);
  if (isApiError(albums.error, 404)) return <NoLongerShared />;
  if (albums.isPending) return <LoadingBlock label="Loading albums" />;
  if (albums.isError) return <ErrorBlock error={albums.error} onRetry={() => void albums.refetch()} />;
  if (albums.data.length === 0) return <EmptyBlock>No albums shared yet.</EmptyBlock>;
  return (
    <ul className="album-grid" aria-label="Albums">
      {albums.data.map((album) => (
        <li key={album.id}>
          <AlbumCard album={album} to={`${base}/albums/${album.id}`} />
        </li>
      ))}
    </ul>
  );
}
