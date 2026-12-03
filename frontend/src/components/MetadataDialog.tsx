import { useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { api } from '../api/endpoints';
import { isApiError } from '../api/client';
import type { AssetMetadata, MetadataGroup } from '../api/types';
import { copyText } from '../util/clipboard';
import { Dialog } from './Dialog';
import { ErrorBlock, LoadingBlock } from './Status';
import { useToast } from './Toast';

interface MetadataDialogProps {
  open: boolean;
  assetId: string;
  fileName: string;
  onClose: () => void;
}

/** Every metadata tag of the asset's original file, fetched once the dialog opens. */
export function MetadataDialog({ open, assetId, fileName, onClose }: MetadataDialogProps) {
  return (
    <Dialog open={open} title={`Metadata: ${fileName}`} onClose={onClose} className="dialog-log">
      <MetadataView assetId={assetId} onClose={onClose} />
    </Dialog>
  );
}

/** Groups with their tags matching [filter] by name or value (case-insensitive); groups left empty are dropped. */
function filterGroups(groups: MetadataGroup[], filter: string): { group: MetadataGroup; index: number }[] {
  const needle = filter.trim().toLowerCase();
  return groups
    .map((group, index) => ({
      group: needle === '' ? group : { ...group, tags: group.tags.filter((t) => t.name.toLowerCase().includes(needle) || t.value.toLowerCase().includes(needle)) },
      index,
    }))
    .filter(({ group }) => group.tags.length > 0);
}

function MetadataView({ assetId, onClose }: { assetId: string; onClose: () => void }) {
  const toast = useToast();
  const [filter, setFilter] = useState('');
  // Group indexes the user collapsed; everything starts expanded.
  const [collapsed, setCollapsed] = useState<ReadonlySet<number>>(new Set());
  const metadata = useQuery({
    queryKey: ['asset-metadata', assetId],
    queryFn: () => api.assetMetadata(assetId),
    // The original never changes.
    staleTime: Infinity,
    retry: (count, error) => !isApiError(error) && count < 2,
  });

  const toggle = (index: number) =>
    setCollapsed((current) => {
      const next = new Set(current);
      if (next.has(index)) next.delete(index);
      else next.add(index);
      return next;
    });
  const copy = async (text: string) => {
    try {
      await copyText(text);
      toast.show('Copied');
    } catch (error) {
      toast.show(error instanceof Error ? error.message : 'Copy failed', 'error');
    }
  };

  return (
    <>
      <div className="scan-log-toolbar">
        <input
          type="search"
          className="metadata-filter"
          placeholder="Filter by name or value"
          aria-label="Filter metadata"
          value={filter}
          onChange={(event) => setFilter(event.target.value)}
        />
      </div>
      {metadata.isPending && <LoadingBlock label="Loading metadata" />}
      {metadata.isError && <ErrorBlock error={metadata.error} onRetry={() => void metadata.refetch()} />}
      {metadata.isSuccess && <MetadataGroups data={metadata.data} filter={filter} collapsed={collapsed} onToggle={toggle} onCopy={(text) => void copy(text)} />}
      <div className="dialog-actions">
        <button type="button" className="btn" onClick={onClose}>
          Close
        </button>
      </div>
    </>
  );
}

interface MetadataGroupsProps {
  data: AssetMetadata;
  filter: string;
  collapsed: ReadonlySet<number>;
  onToggle: (index: number) => void;
  onCopy: (text: string) => void;
}

function MetadataGroups({ data, filter, collapsed, onToggle, onCopy }: MetadataGroupsProps) {
  const shown = filterGroups(data.groups, filter);
  return (
    <>
      {data.errors.length > 0 && (
        <ul className="metadata-errors" aria-label="Metadata errors">
          {data.errors.map((error, index) => (
            <li key={index}>{error}</li>
          ))}
        </ul>
      )}
      {data.groups.length === 0 ? (
        <p className="muted scan-log-empty">No metadata found in this file.</p>
      ) : shown.length === 0 ? (
        <p className="muted scan-log-empty">No tags match the filter.</p>
      ) : (
        <div className="scan-log metadata-list">
          {shown.map(({ group, index }) => {
            const expanded = !collapsed.has(index);
            const bodyId = `metadata-group-${index}`;
            return (
              <section key={index} className="metadata-group" aria-label={group.name}>
                <h3>
                  <button type="button" className="metadata-group-toggle" aria-expanded={expanded} aria-controls={bodyId} onClick={() => onToggle(index)}>
                    <span aria-hidden="true">{expanded ? '▾' : '▸'}</span> {group.name} <span className="muted">({group.tags.length})</span>
                  </button>
                </h3>
                {expanded && (
                  <table id={bodyId} className="table metadata-table">
                    <tbody>
                      {group.tags.map((tag, tagIndex) => (
                        <tr key={`${tag.id}-${tag.name}-${tagIndex}`}>
                          <th scope="row">{tag.name}</th>
                          <td>
                            <code className="metadata-value">{tag.value}</code>
                          </td>
                          <td className="actions">
                            <button type="button" className="btn btn-ghost btn-small" aria-label={`Copy ${tag.name}`} onClick={() => onCopy(tag.value)}>
                              Copy
                            </button>
                          </td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                )}
              </section>
            );
          })}
        </div>
      )}
    </>
  );
}
