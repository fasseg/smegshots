import { useEffect, useRef, useState, type KeyboardEvent } from 'react';
import type { Rating } from '../api/types';
import { RATINGS, stars, starsLabel } from '../util/rating';

interface RateMenuProps {
  onRate: (rating: Rating) => void;
  disabled?: boolean;
}

/** "Rate" dropdown for the selection bar: ★ to ★★★★★ or Clear. */
export function RateMenu({ onRate, disabled = false }: RateMenuProps) {
  const [open, setOpen] = useState(false);
  const rootRef = useRef<HTMLDivElement>(null);
  const buttonRef = useRef<HTMLButtonElement>(null);

  useEffect(() => {
    if (!open) return;
    const onPointerDown = (event: PointerEvent) => {
      if (!rootRef.current?.contains(event.target as Node)) setOpen(false);
    };
    const onKeyDown = (event: globalThis.KeyboardEvent) => {
      if (event.key === 'Escape') {
        setOpen(false);
        buttonRef.current?.focus();
      }
    };
    document.addEventListener('pointerdown', onPointerDown);
    document.addEventListener('keydown', onKeyDown);
    rootRef.current?.querySelector<HTMLElement>('[role="menuitem"]')?.focus();
    return () => {
      document.removeEventListener('pointerdown', onPointerDown);
      document.removeEventListener('keydown', onKeyDown);
    };
  }, [open]);

  const onMenuKeyDown = (event: KeyboardEvent<HTMLUListElement>) => {
    const items = Array.from(event.currentTarget.querySelectorAll<HTMLElement>('[role="menuitem"]'));
    const index = items.indexOf(document.activeElement as HTMLElement);
    const moves: Record<string, number> = { ArrowDown: index + 1, ArrowUp: index - 1, Home: 0, End: items.length - 1 };
    const next = moves[event.key];
    if (next === undefined || items.length === 0) return;
    event.preventDefault();
    items[(next + items.length) % items.length]?.focus();
  };

  const choose = (rating: Rating) => {
    setOpen(false);
    onRate(rating);
  };

  return (
    <div className="rate-menu" ref={rootRef}>
      <button
        ref={buttonRef}
        type="button"
        className="btn"
        aria-haspopup="menu"
        aria-expanded={open}
        disabled={disabled}
        onClick={() => setOpen((value) => !value)}
      >
        ★ Rate
      </button>
      {open && (
        <ul role="menu" aria-label="Rate" className="menu" onKeyDown={onMenuKeyDown}>
          {RATINGS.map((n) => (
            <li key={n} role="none">
              <button type="button" role="menuitem" className="menu-item rate-menu-stars" aria-label={starsLabel(n)} onClick={() => choose(n)}>
                {stars(n)}
              </button>
            </li>
          ))}
          <li role="none">
            <button type="button" role="menuitem" className="menu-item" onClick={() => choose(0)}>
              Clear
            </button>
          </li>
        </ul>
      )}
    </div>
  );
}
