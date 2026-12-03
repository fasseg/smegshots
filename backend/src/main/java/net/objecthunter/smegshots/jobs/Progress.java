package net.objecthunter.smegshots.jobs;

/** Receives how far a long task has come. */
@FunctionalInterface
public interface Progress {

    /** For callers nobody watches, e.g. tests. */
    Progress NONE = (done, total) -> {
    };

    /** {@code total} is null when the amount of work is not known. */
    void report(int done, Integer total);
}
