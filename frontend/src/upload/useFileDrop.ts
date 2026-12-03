import { useEffect, useState } from 'react';
import { useUploads } from './UploadContext';

function hasFiles(event: DragEvent): boolean {
  return Array.from(event.dataTransfer?.types ?? []).includes('Files');
}

/** Accepts files dropped anywhere on the page; returns whether a file drag is in progress. */
export function useFileDrop(albumId: string | null = null): boolean {
  const { add } = useUploads();
  const [dragging, setDragging] = useState(false);

  useEffect(() => {
    // dragenter/dragleave fire for every child; the depth counter settles on 0 when the drag leaves the window.
    let depth = 0;
    const blocked = () => document.querySelector('dialog[open]') !== null;
    const onDragEnter = (event: DragEvent) => {
      if (!hasFiles(event) || blocked()) return;
      event.preventDefault();
      depth += 1;
      setDragging(true);
    };
    const onDragOver = (event: DragEvent) => {
      if (!hasFiles(event) || blocked()) return;
      event.preventDefault();
    };
    const onDragLeave = (event: DragEvent) => {
      if (!hasFiles(event)) return;
      depth = Math.max(0, depth - 1);
      if (depth === 0) setDragging(false);
    };
    const onDrop = (event: DragEvent) => {
      depth = 0;
      setDragging(false);
      if (!hasFiles(event) || blocked()) return;
      event.preventDefault();
      add(Array.from(event.dataTransfer?.files ?? []), albumId);
    };
    document.addEventListener('dragenter', onDragEnter);
    document.addEventListener('dragover', onDragOver);
    document.addEventListener('dragleave', onDragLeave);
    document.addEventListener('drop', onDrop);
    return () => {
      document.removeEventListener('dragenter', onDragEnter);
      document.removeEventListener('dragover', onDragOver);
      document.removeEventListener('dragleave', onDragLeave);
      document.removeEventListener('drop', onDrop);
    };
  }, [add, albumId]);

  return dragging;
}
