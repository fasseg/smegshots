import { useEffect, useRef, type ReactNode } from 'react';

interface DialogProps {
  open: boolean;
  title: string;
  onClose: () => void;
  /** Wider box for multi-section content such as the profile. */
  wide?: boolean;
  /** Extra class on the dialog box, e.g. for a wider log view. */
  className?: string;
  children: ReactNode;
}

/** Modal `<dialog>` whose contents mount only while open; Escape calls onClose. */
export function Dialog({ open, title, onClose, wide = false, className, children }: DialogProps) {
  const ref = useRef<HTMLDialogElement>(null);

  useEffect(() => {
    const dialog = ref.current;
    if (dialog === null) return;
    if (open && !dialog.open) dialog.showModal();
    else if (!open && dialog.open) dialog.close();
  }, [open]);

  return (
    <dialog ref={ref} className={['dialog', wide ? 'dialog-wide' : '', className ?? ''].filter((c) => c !== '').join(' ')} aria-label={title} onCancel={(e) => { e.preventDefault(); onClose(); }}>
      {open && (
        <>
          <h2>{title}</h2>
          {children}
        </>
      )}
    </dialog>
  );
}
