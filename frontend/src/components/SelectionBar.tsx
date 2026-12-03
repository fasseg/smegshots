import type { ReactNode } from 'react';

interface SelectionBarProps {
  count: number;
  onClear: () => void;
  children: ReactNode;
}

export function SelectionBar({ count, onClear, children }: SelectionBarProps) {
  if (count === 0) return null;
  return (
    <div className="selection-bar" role="toolbar" aria-label="Selection actions">
      <button type="button" className="btn btn-ghost" onClick={onClear} aria-label="Clear selection">
        ✕
      </button>
      <span className="selection-count">{count} selected</span>
      <span className="spacer" />
      {children}
    </div>
  );
}
