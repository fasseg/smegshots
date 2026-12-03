const DAY_PATTERN = /^(\d{4})-(\d{2})-(\d{2})$/;

const pad = (n: number) => String(n).padStart(2, '0');

/** True for a real calendar day written as "YYYY-MM-DD". */
export function isDayKey(value: string | null | undefined): value is string {
  const m = DAY_PATTERN.exec(value ?? '');
  if (m === null) return false;
  const [, y, mo, d] = m;
  const date = new Date(Number(y), Number(mo) - 1, Number(d));
  return date.getFullYear() === Number(y) && date.getMonth() === Number(mo) - 1 && date.getDate() === Number(d);
}

/** Last day of a month (1-12) as "YYYY-MM-DD", the jump target that lands on the newest item of that month. */
export function lastDayOfMonth(year: number, month: number): string {
  return `${year}-${pad(month)}-${pad(new Date(year, month, 0).getDate())}`;
}

/** Today in the browser zone as "YYYY-MM-DD". */
export function todayKey(now = new Date()): string {
  return `${now.getFullYear()}-${pad(now.getMonth() + 1)}-${pad(now.getDate())}`;
}

/** Timeline path (or another list path like "/shared/<id>") showing the newest items, or starting at a jumped-to day. */
export const timelinePath = (day: string | null, base = '/') => (day === null ? base : `${base}?day=${day}`);

/** The jumped-to day of a timeline path or search string ("/?day=2026-05-01"), or null. */
export function jumpDayOf(path: string | null): string | null {
  if (path === null) return null;
  const query = path.includes('?') ? path.slice(path.indexOf('?')) : '';
  const day = new URLSearchParams(query).get('day');
  return isDayKey(day) ? day : null;
}

export interface MonthCount {
  /** 1-12. */
  month: number;
  count: number;
}

export interface YearMonths {
  year: number;
  /** Months with items, newest first. */
  months: MonthCount[];
}

/** Sums per-day counts ("YYYY-MM-DD") into months grouped by year, both newest first. */
export function monthsWithCounts(days: readonly { day: string; count: number }[]): YearMonths[] {
  const totals = new Map<string, number>();
  for (const { day, count } of days) {
    const key = day.slice(0, 7);
    totals.set(key, (totals.get(key) ?? 0) + count);
  }
  const years: YearMonths[] = [];
  for (const key of [...totals.keys()].sort().reverse()) {
    const year = Number(key.slice(0, 4));
    const entry: MonthCount = { month: Number(key.slice(5, 7)), count: totals.get(key) ?? 0 };
    const last = years[years.length - 1];
    if (last !== undefined && last.year === year) last.months.push(entry);
    else years.push({ year, months: [entry] });
  }
  return years;
}
