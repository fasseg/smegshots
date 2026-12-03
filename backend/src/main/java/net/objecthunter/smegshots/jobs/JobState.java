package net.objecthunter.smegshots.jobs;

public enum JobState {
    /** Waiting: for its worker to become free, or for {@code scheduledFor}. */
    SCHEDULED,
    RUNNING,
    SUCCEEDED,
    FAILED;

    public boolean finished() {
        return this == SUCCEEDED || this == FAILED;
    }
}
