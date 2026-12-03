import { useCallback, useEffect, useRef, useState } from 'react';
import { Navigate, useSearchParams } from 'react-router';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { api } from '../api/endpoints';
import { AlbumPickerDialog } from '../components/AlbumPickerDialog';
import { AssetGrid } from '../components/AssetGrid';
import { ConfirmDialog } from '../components/ConfirmDialog';
import { DropOverlay } from '../components/DropOverlay';
import { JumpToDateDialog } from '../components/JumpToDateDialog';
import { SelectionBar } from '../components/SelectionBar';
import { EmptyBlock, ErrorBlock, FilteredEmptyBlock, LoadingBlock } from '../components/Status';
import { RateMenu } from '../components/RateMenu';
import { RatingFilterControl } from '../components/RatingFilterControl';
import { KindFilterControl } from '../components/KindFilterControl';
import { OriginFilterControl } from '../components/OriginFilterControl';
import { EyeIcon, EyeOffIcon } from '../components/HideIcon';
import { useAuth } from '../auth/AuthContext';
import { useShowHidden } from '../auth/ShowHiddenContext';
import { errorMessage } from '../util/errors';
import { useToast } from '../components/Toast';
import { invalidateAlbums } from '../hooks/useAlbums';
import { useHideAssets, useUnhideAssets } from '../hooks/useHidden';
import { removeFromAllAlbumPages, removeFromTimelines, useAssetPages } from '../hooks/useAssetPages';
import { useDayJump, useScrollToJumpedDay, type ResumeTile } from '../hooks/useDayJump';
import { listScrollKey, useListScroll, useRevealTile } from '../hooks/useListScroll';
import { useSelection } from '../hooks/useSelection';
import { useRateAssets } from '../hooks/useRating';
import { useRatingFilter } from '../hooks/useRatingFilter';
import { useKindFilter } from '../hooks/useKindFilter';
import { useOriginFilter } from '../hooks/useOriginFilter';
import { useTrackPosition } from '../hooks/useTrackPosition';
import { isDayKey, timelinePath } from '../util/days';
import { formatDayHeader, plural } from '../util/format';
import { trashMessage } from '../util/trash';
import { rateToast } from '../util/rating';
import { filteredEmptyMessage, isFiltered } from '../util/kind';
import { nextAfter } from '../util/listOrder';
import { describeOrigin } from '../util/origin';
import { clearPosition, consumeResume, readPosition, resumePending, resumeTarget, type TimelinePosition } from '../util/timelinePosition';
import { topVisibleTile } from '../util/visibleTile';

/**
 * The timeline. The first visit after a page load reopens it where the user last was (remembered per user across
 * reloads and restarts): at that photo's day, scrolled to its tile.
 */
export function TimelinePage() {
  const { user } = useAuth();
  const userId = user?.id ?? null;
  const [params] = useSearchParams();
  const raw = params.get('day');
  const urlDay = isDayKey(raw) ? raw : null;
  const [resume, setResume] = useState<{ position: TimelinePosition; arrived: boolean } | null>(() => {
    const position = resumePending() ? resumeTarget(readPosition(userId), urlDay) : null;
    return position === null ? null : { position, arrived: false };
  });
  useEffect(consumeResume, []);
  // One redirect to the remembered day; afterwards the URL is the user's again ("Back to newest").
  if (resume !== null && !resume.arrived && urlDay === resume.position.day) setResume({ ...resume, arrived: true });
  const [tile] = useState<ResumeTile | null>(() => (resume === null ? null : { assetId: resume.position.assetId, flash: resume.position.viewed }));
  if (resume !== null && !resume.arrived) {
    return urlDay === resume.position.day ? null : <Navigate replace to={timelinePath(resume.position.day)} />;
  }
  return <TimelineView userId={userId} resume={tile} />;
}

function TimelineView({ userId, resume }: { userId: string | null; resume: ResumeTile | null }) {
  const queryClient = useQueryClient();
  const toast = useToast();
  const { showHidden } = useShowHidden();
  const [rating, setRating] = useRatingFilter('timeline');
  const [kind, setKind] = useKindFilter('timeline');
  const { origin, setOrigin, libraries } = useOriginFilter('timeline');
  // "Show hidden" mixes hidden items in, cached and scrolled apart from the plain feed.
  const feed = showHidden ? 'with-hidden' : 'assets';
  // "Jump to month" opens a separate list starting at that day (`/?day=`); filter and feed changes keep the day.
  const { day, jumps, jump, backToNewest } = useDayJump();
  const pages = useAssetPages('assets', rating, kind, true, day, origin);
  const scrollKey = listScrollKey('/', feed, rating, kind, ...(origin === 'all' ? [] : [origin]), ...(day === null ? [] : [day]));
  const openViewer = useListScroll(scrollKey, timelinePath(day), pages.isSuccess);
  useScrollToJumpedDay(day === null ? null : `${scrollKey}#${jumps}`, scrollKey, pages.data, resume);
  useTrackPosition(userId, day, pages.isSuccess);
  const revealAfterChange = useRevealTile(pages.items);
  const selection = useSelection();
  const [confirmOpen, setConfirmOpen] = useState(false);
  const [albumsOpen, setAlbumsOpen] = useState(false);
  // The day in view when the jump dialog opened, or null while it is closed.
  const [jumpFrom, setJumpFrom] = useState<{ day: string | null } | null>(null);
  // The remembered day has nothing left (filters, deletions): forget it and start at the newest items.
  const [resumedDay] = useState(() => (resume === null ? null : day));
  const deadEnd = resumedDay !== null && day === resumedDay && pages.isSuccess && pages.items.length === 0;
  useEffect(() => {
    if (deadEnd) clearPosition(userId);
  }, [deadEnd, userId]);
  const { fetchNextPage, fetchPreviousPage } = pages;
  const loadOlder = useCallback(() => void fetchNextPage(), [fetchNextPage]);
  const loadNewer = useCallback(() => void fetchPreviousPage(), [fetchPreviousPage]);

  // Partners' items are never selected, so everything selected can go to the trash, read-only library items too.
  const selectedAssets = pages.items.filter((a) => selection.selected.has(a.id));
  // Hidden items ("Show hidden") get "Unhide" instead of "Hide".
  const hideIds = selectedAssets.filter((a) => !a.hidden).map((a) => a.id);
  const unhideIds = selectedAssets.filter((a) => a.hidden).map((a) => a.id);

  const trash = useMutation({
    mutationFn: (ids: string[]) => api.trashAssets(ids),
    onSuccess: (result) => {
      const moved = result.filter((a) => a.status === 'TRASHED');
      removeFromTimelines(queryClient, moved.map((a) => a.id));
      removeFromAllAlbumPages(queryClient, moved.map((a) => a.id));
      void queryClient.invalidateQueries({ queryKey: ['trash'] });
      invalidateAlbums(queryClient);
      toast.show(`Moved ${plural(moved.length, 'item')} to trash`);
      selection.clear();
      setConfirmOpen(false);
    },
    onError: (error) => toast.show(errorMessage(error), 'error'),
  });
  // After hiding, the first photo after the last hidden one comes into view.
  const hideTarget = useRef<string | null>(null);
  const hide = useHideAssets(() => {
    selection.clear();
    revealAfterChange(hideTarget.current);
  });
  const unhide = useUnhideAssets(selection.clear);
  const hideSelection = () => {
    hideTarget.current = nextAfter(pages.items.map((a) => a.id), new Set(hideIds));
    hide.mutate(hideIds);
  };
  const toNewest = () => {
    clearPosition(userId);
    backToNewest();
  };
  const showAll = () => {
    setRating('all');
    setKind('all');
    setOrigin('all');
  };
  const originWords = describeOrigin(origin, libraries);
  const rate = useRateAssets((assets, { rating: stars }) => {
    toast.show(rateToast(assets.length, stars));
    selection.clear();
  });

  const header = (
    <div className="page-header timeline-header">
      <span className="spacer" />
      <button type="button" className="btn btn-small" onClick={() => setJumpFrom({ day: topVisibleTile()?.day ?? day })}>
        Jump to month
      </button>
      <OriginFilterControl value={origin} libraries={libraries} onChange={setOrigin} />
      <KindFilterControl value={kind} onChange={setKind} />
      <RatingFilterControl value={rating} onChange={setRating} />
      {day !== null && (
        <button type="button" className="btn btn-small back-to-newest" onClick={toNewest}>
          ↑ Back to newest
        </button>
      )}
      <JumpToDateDialog
        open={jumpFrom !== null}
        source={showHidden ? 'all' : 'visible'}
        rating={rating}
        kind={kind}
        origin={origin}
        current={jumpFrom?.day ?? null}
        onJump={(target) => {
          setJumpFrom(null);
          selection.clear();
          jump(target);
        }}
        onNewest={() => {
          setJumpFrom(null);
          selection.clear();
          toNewest();
        }}
        onClose={() => setJumpFrom(null)}
      />
    </div>
  );

  if (pages.isPending) return <>{header}<LoadingBlock label="Loading photos" /></>;
  if (pages.isError) return <>{header}<ErrorBlock error={pages.error} onRetry={() => void pages.refetch()} /></>;
  if (deadEnd) return <Navigate replace to="/" />;
  if (pages.items.length === 0 && day !== null) {
    return (
      <>
        {header}
        <EmptyBlock>{filteredEmptyMessage(rating, kind, '', [originWords, `on or before ${formatDayHeader(day)}`].filter((w) => w !== '').join(' '))}</EmptyBlock>
        <DropOverlay />
      </>
    );
  }
  if (pages.items.length === 0 && isFiltered(rating, kind, origin)) {
    return (
      <>
        {header}
        <FilteredEmptyBlock message={filteredEmptyMessage(rating, kind, '', originWords)} onShowAll={showAll} />
        <DropOverlay />
      </>
    );
  }
  if (pages.items.length === 0) {
    return (
      <>
        {header}
        <EmptyBlock>No photos yet. Drop files here, use Upload, or back up from the Android app.</EmptyBlock>
        <DropOverlay />
      </>
    );
  }

  return (
    <>
      {header}
      <DropOverlay />
      <SelectionBar count={selection.selected.size} onClear={selection.clear}>
        <RateMenu disabled={rate.isPending} onRate={(stars) => rate.mutate({ ids: selection.ids, rating: stars })} />
        <button type="button" className="btn" onClick={() => setAlbumsOpen(true)}>
          Add to album
        </button>
        {hideIds.length > 0 && (
          <button type="button" className="btn" disabled={hide.isPending} onClick={hideSelection}>
            <EyeOffIcon /> Hide
          </button>
        )}
        {unhideIds.length > 0 && (
          <button type="button" className="btn" disabled={unhide.isPending} onClick={() => unhide.mutate(unhideIds)}>
            <EyeIcon /> Unhide
          </button>
        )}
        <button type="button" className="btn btn-danger" onClick={() => setConfirmOpen(true)}>
          Move to trash
        </button>
      </SelectionBar>
      <AssetGrid
        assets={pages.items}
        selected={selection.selected}
        onToggle={selection.toggle}
        onSelectDay={selection.addAll}
        onOpen={(asset) => openViewer(`/photos/${asset.id}`, asset.id)}
        hasMore={pages.hasNextPage}
        loadingMore={pages.isFetchingNextPage}
        onLoadMore={loadOlder}
        hasPrevious={pages.hasPreviousPage}
        loadingPrevious={pages.isFetchingPreviousPage}
        onLoadPrevious={loadNewer}
      />
      <ConfirmDialog
        open={confirmOpen}
        title="Move to trash?"
        message={trashMessage(selectedAssets)}
        confirmLabel="Move to trash"
        busy={trash.isPending}
        onConfirm={() => trash.mutate(selection.ids)}
        onCancel={() => setConfirmOpen(false)}
      />
      <AlbumPickerDialog open={albumsOpen} assetIds={selection.ids} onClose={() => setAlbumsOpen(false)} onApplied={selection.clear} />
    </>
  );
}
