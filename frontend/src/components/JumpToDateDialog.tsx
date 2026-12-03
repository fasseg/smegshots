import { useEffect, useRef, useState, type FormEvent } from 'react';
import { useQuery } from '@tanstack/react-query';
import { api, type AssetScope, type KindFilter, type OriginFilter, type RatingFilter } from '../api/endpoints';
import { isApiError } from '../api/client';
import type { DayCount } from '../api/types';
import { withHiddenKey } from '../auth/hiddenKeys';
import { ASSET_DAYS_KEY } from '../hooks/useAssetPages';
import { isDayKey, lastDayOfMonth, monthsWithCounts, todayKey } from '../util/days';
import { formatDayHeader, plural } from '../util/format';
import { Dialog } from './Dialog';

/** Own timeline feed (with hidden items for 'all'), or another user's shared library. */
export type DaysSource = AssetScope | { shared: string };

const daysQuery = (source: DaysSource, rating: RatingFilter, kind: KindFilter, origin: OriginFilter) =>
  typeof source === 'string'
    ? {
        queryKey: withHiddenKey([ASSET_DAYS_KEY, 'own', rating, kind, ...(origin === 'all' ? [] : [{ origin }])], source === 'all'),
        queryFn: () => api.assetDays(source, rating, kind, origin),
      }
    : { queryKey: [ASSET_DAYS_KEY, 'shared', source.shared, rating, kind], queryFn: () => api.sharedAssetDays(source.shared, rating, kind) };

const MONTHS = ['January', 'February', 'March', 'April', 'May', 'June', 'July', 'August', 'September', 'October', 'November', 'December'];

interface Month {
  year: number;
  /** 1-12. */
  month: number;
}

const monthOf = (day: string): Month => ({ year: Number(day.slice(0, 4)), month: Number(day.slice(5, 7)) });
const monthPrefix = ({ year, month }: Month) => `${year}-${String(month).padStart(2, '0')}-`;
const shortDay = (day: string) =>
  new Intl.DateTimeFormat('en-GB', { weekday: 'short', day: 'numeric' }).format(new Date(Number(day.slice(0, 4)), Number(day.slice(5, 7)) - 1, Number(day.slice(8, 10))));

interface JumpToDateDialogProps {
  open: boolean;
  /** Feed and filters of the timeline, so the counts match what the jump will show. */
  source: DaysSource;
  rating: RatingFilter;
  kind: KindFilter;
  /** Origin filter of the own timeline. */
  origin?: OriginFilter;
  /** Day in view (or jumped to): its month is marked and the day preselected. */
  current: string | null;
  onJump: (day: string) => void;
  /** Back to the newest items. */
  onNewest: () => void;
  onClose: () => void;
}

/** Months with photos, newest first with their counts, plus "Pick exact day…" with a date picker and the days of a month. */
export function JumpToDateDialog({ open, source, rating, kind, origin = 'all', current, onJump, onNewest, onClose }: JumpToDateDialogProps) {
  return (
    <Dialog open={open} title="Jump to month" onClose={onClose}>
      <JumpForm source={source} rating={rating} kind={kind} origin={origin} current={current} onJump={onJump} onNewest={onNewest} onClose={onClose} />
    </Dialog>
  );
}

function JumpForm({ source, rating, kind, origin = 'all', current, onJump, onNewest, onClose }: Omit<JumpToDateDialogProps, 'open'>) {
  const days = useQuery({
    ...daysQuery(source, rating, kind, origin),
    retry: (count, error) => !isApiError(error) && count < 2,
    staleTime: 60_000,
  });
  const list: DayCount[] = days.data ?? [];
  const years = monthsWithCounts(list);
  const inView = current === null ? null : monthOf(current);
  // Opens with the month in view scrolled into the list.
  const currentRow = useRef<HTMLButtonElement>(null);
  const loaded = days.isSuccess;
  useEffect(() => {
    if (loaded) currentRow.current?.scrollIntoView?.({ block: 'center' });
  }, [loaded]);

  return (
    <div className="dialog-form jump-form">
      <section aria-label="Months with photos">
        {days.isPending ? (
          <p className="hint">Loading months…</p>
        ) : days.isError ? (
          <p className="hint">Months with photos are unavailable.</p>
        ) : (
          <div className="jump-months">
            <button type="button" className="jump-month-row" onClick={onNewest}>
              Newest
            </button>
            {years.map(({ year, months }) => (
              <section key={year} aria-label={String(year)}>
                <h3 className="album-picker-heading">{year}</h3>
                <ul>
                  {months.map(({ month, count }) => {
                    const isCurrent = inView !== null && inView.year === year && inView.month === month;
                    return (
                      <li key={month}>
                        <button
                          type="button"
                          ref={isCurrent ? currentRow : undefined}
                          className="jump-month-row"
                          aria-current={isCurrent ? 'true' : undefined}
                          aria-label={`${MONTHS[month - 1] ?? ''} ${year}, ${plural(count, 'item')}`}
                          onClick={() => onJump(lastDayOfMonth(year, month))}
                        >
                          <span>{MONTHS[month - 1]}</span>
                          <span className="jump-month-count">{count}</span>
                        </button>
                      </li>
                    );
                  })}
                </ul>
              </section>
            ))}
          </div>
        )}
      </section>
      <details className="jump-exact">
        <summary>Pick exact day…</summary>
        <ExactDay list={list} pending={days.isPending} failed={days.isError} current={current} onJump={onJump} />
      </details>
      <div className="dialog-actions">
        <button type="button" className="btn" onClick={onClose}>
          Cancel
        </button>
      </div>
    </div>
  );
}

interface ExactDayProps {
  list: readonly DayCount[];
  pending: boolean;
  failed: boolean;
  current: string | null;
  onJump: (day: string) => void;
}

/** Date picker plus the days with photos of a chosen month. */
function ExactDay({ list, pending, failed, current, onJump }: ExactDayProps) {
  const [date, setDate] = useState(current ?? '');
  // Null until the user picks: follows the newest day with photos.
  const [picked, setPicked] = useState<Month | null>(current === null ? null : monthOf(current));
  const shown = picked ?? monthOf(list[0]?.day ?? todayKey());

  const years = [...new Set([...list.map((d) => Number(d.day.slice(0, 4))), shown.year])].sort((a, b) => b - a);
  const monthCounts = new Map<number, number>();
  for (const d of list) {
    if (Number(d.day.slice(0, 4)) === shown.year) {
      const month = Number(d.day.slice(5, 7));
      monthCounts.set(month, (monthCounts.get(month) ?? 0) + d.count);
    }
  }
  const prefix = monthPrefix(shown);
  const inMonth = list.filter((d) => d.day.startsWith(prefix));
  const monthName = `${MONTHS[shown.month - 1] ?? ''} ${shown.year}`;

  const submit = (event: FormEvent) => {
    event.preventDefault();
    if (isDayKey(date)) onJump(date);
  };
  const changeDate = (value: string) => {
    setDate(value);
    if (isDayKey(value)) setPicked(monthOf(value));
  };

  return (
    <form className="dialog-form jump-exact-form" onSubmit={submit}>
      <div className="jump-month">
        <label className="field">
          Date
          <input type="date" value={date} onChange={(e) => changeDate(e.target.value)} />
        </label>
        <button type="submit" className="btn btn-primary" disabled={!isDayKey(date)}>
          Jump
        </button>
      </div>
      <div className="jump-month">
        <label className="field">
          Year
          <select value={shown.year} onChange={(e) => setPicked({ ...shown, year: Number(e.target.value) })}>
            {years.map((year) => (
              <option key={year} value={year}>
                {year}
              </option>
            ))}
          </select>
        </label>
        <label className="field">
          Month
          <select value={shown.month} onChange={(e) => setPicked({ ...shown, month: Number(e.target.value) })}>
            {MONTHS.map((name, index) => {
              const count = monthCounts.get(index + 1);
              return (
                <option key={name} value={index + 1}>
                  {count === undefined ? name : `${name} (${count})`}
                </option>
              );
            })}
          </select>
        </label>
      </div>
      <section aria-label="Days with photos">
        <h3 className="album-picker-heading">Days with photos in {monthName}</h3>
        {pending ? (
          <p className="hint">Loading days…</p>
        ) : failed ? (
          <p className="hint">Days with photos are unavailable.</p>
        ) : inMonth.length === 0 ? (
          <p className="hint">None. Jumping there lands on the closest earlier day with photos.</p>
        ) : (
          <ul className="jump-days">
            {inMonth.map((d) => (
              <li key={d.day}>
                <button
                  type="button"
                  className={`btn btn-small${d.day === current ? ' jump-day-current' : ''}`}
                  aria-label={`${formatDayHeader(d.day)}, ${plural(d.count, 'item')}`}
                  title={plural(d.count, 'item')}
                  onClick={() => onJump(d.day)}
                >
                  {shortDay(d.day)} <span className="jump-day-count">{d.count}</span>
                </button>
              </li>
            ))}
          </ul>
        )}
      </section>
    </form>
  );
}
