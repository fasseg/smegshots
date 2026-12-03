import { useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { api } from '../api/endpoints';
import { isApiError } from '../api/client';
import type { Job, JobState } from '../api/types';
import { JOBS_KEY } from '../hooks/jobs';
import { formatDuration, formatInstant } from '../util/format';
import { ErrorBlock, LoadingBlock } from './Status';

/** The server never lists more jobs than this. */
const MAX_JOBS = 100;
const ACTIVE_POLL_MS = 2000;
const IDLE_POLL_MS = 15000;

type StateFilter = 'all' | JobState;

const FILTERS: readonly { value: StateFilter; label: string }[] = [
  { value: 'all', label: 'All' },
  { value: 'RUNNING', label: 'Running' },
  { value: 'SCHEDULED', label: 'Scheduled' },
  { value: 'SUCCEEDED', label: 'Completed' },
  { value: 'FAILED', label: 'Failed' },
];
const STATE_LABEL: Record<JobState, string> = { RUNNING: 'Running', SCHEDULED: 'Scheduled', SUCCEEDED: 'Completed', FAILED: 'Failed' };
const numbers = new Intl.NumberFormat('en-GB');

/** Work in progress or waiting for its worker changes within seconds; a job waiting for its time does not. */
const changesSoon = (job: Job) => job.state === 'RUNNING' || (job.state === 'SCHEDULED' && job.scheduledFor === null);

/** "1,234 of 5,000"; only the count while the total is unknown or was an estimate that fell short. */
function progressText(job: Job): string {
  if (job.done === null) return '';
  if (job.total === null || job.done > job.total) return `${numbers.format(job.done)} so far`;
  return `${numbers.format(job.done)} of ${numbers.format(job.total)}`;
}

function when(job: Job): string {
  if (job.state === 'SCHEDULED') {
    return job.scheduledFor === null ? `waiting since ${formatInstant(job.createdAt)}` : `due ${formatInstant(job.scheduledFor)}`;
  }
  if (job.state === 'RUNNING' || job.startedAt === null || job.finishedAt === null) {
    return job.startedAt === null ? '' : `started ${formatInstant(job.startedAt)}`;
  }
  const took = new Date(job.finishedAt).getTime() - new Date(job.startedAt).getTime();
  return `${formatInstant(job.finishedAt)}, took ${formatDuration(took)}`;
}

function JobProgress({ job }: { job: Job }) {
  if (job.state !== 'RUNNING') return null;
  const text = progressText(job);
  const known = job.done !== null && job.total !== null && job.total > 0 && job.done <= job.total;
  return (
    <span className="job-progress">
      {known ? (
        <progress value={job.done ?? 0} max={job.total ?? 1} aria-label={`Progress of ${job.title}`} />
      ) : (
        <progress aria-label={`Progress of ${job.title}`} />
      )}
      {text !== '' && <span className="nowrap">{text}</span>}
    </span>
  );
}

/** The server's background jobs: running, scheduled and the most recent finished ones. */
export function JobsSection() {
  const [filter, setFilter] = useState<StateFilter>('all');
  const jobs = useQuery({
    queryKey: JOBS_KEY,
    queryFn: api.listJobs,
    retry: (count, error) => !isApiError(error) && count < 2,
    refetchInterval: (query) => (query.state.data?.some(changesSoon) ? ACTIVE_POLL_MS : IDLE_POLL_MS),
  });
  const all = jobs.data ?? [];
  const shown = filter === 'all' ? all : all.filter((job) => job.state === filter);
  const count = (value: StateFilter) => (value === 'all' ? all.length : all.filter((job) => job.state === value).length);

  return (
    <section className="card" aria-labelledby="jobs-heading">
      <h2 id="jobs-heading">Jobs</h2>
      <p className="hint">
        Background work on the server: what is running, what is scheduled and the most recent jobs that completed or failed, at most {MAX_JOBS}{' '}
        entries. The history starts empty after a server restart.
      </p>
      {jobs.isPending && <LoadingBlock label="Loading jobs" />}
      {jobs.isError && <ErrorBlock error={jobs.error} onRetry={() => void jobs.refetch()} />}
      {jobs.isSuccess && (
        <>
          <div className="segmented" role="group" aria-label="Job filter">
            {FILTERS.map((option) => (
              <button key={option.value} type="button" className="segmented-option" aria-pressed={filter === option.value} onClick={() => setFilter(option.value)}>
                {option.label} ({count(option.value)})
              </button>
            ))}
          </div>
          {shown.length === 0 ? (
            <p className="muted">{all.length === 0 ? 'No jobs yet.' : 'No jobs in this state.'}</p>
          ) : (
            <div className="job-list">
              <table className="table">
                <thead>
                  <tr>
                    <th>Job</th>
                    <th>Status</th>
                    <th>Progress</th>
                    <th>When</th>
                    <th>Result</th>
                  </tr>
                </thead>
                <tbody>
                  {shown.map((job) => (
                    <tr key={job.id}>
                      <td>{job.title}</td>
                      <td>
                        <span className={`kind-badge job-${job.state.toLowerCase()}`}>{STATE_LABEL[job.state]}</span>
                      </td>
                      <td>
                        <JobProgress job={job} />
                      </td>
                      <td className="nowrap">{when(job)}</td>
                      <td className={job.state === 'FAILED' ? 'error-text' : undefined}>{job.message ?? ''}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </>
      )}
    </section>
  );
}
