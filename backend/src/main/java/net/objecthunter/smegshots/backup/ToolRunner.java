package net.objecthunter.smegshots.backup;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import org.springframework.stereotype.Component;

/**
 * Runs restic and its helpers. Unlike the media tools these may run for days, report line by line and must be
 * stoppable, and they get a trimmed environment plus their secrets.
 */
@Component
public class ToolRunner {

    /** Lines kept of each stream when nobody consumes them; errors sit at the end. */
    private static final int KEPT_LINES = 200;

    /** {@code output} and {@code errors} hold the last lines of stdout and stderr. */
    public record Result(int exitCode, List<String> output, List<String> errors) {

        public boolean success() {
            return exitCode == 0;
        }
    }

    /** Lets another thread stop the process that is running. */
    public static final class Handle {

        private final AtomicReference<Process> process = new AtomicReference<>();
        private volatile boolean stopped;

        /** Asks the running process to end (restic then exits cleanly) and makes later runs fail at once. */
        public void stop() {
            stopped = true;
            final Process running = process.get();
            if (running != null) {
                running.destroy();
            }
        }

        public boolean stopped() {
            return stopped;
        }
    }

    /**
     * @param environment added to the server's environment, minus the server's own settings
     * @param onLine      called for every stdout line, or null to only keep the last ones
     * @param timeout     null for no limit
     * @throws BackupException when the program is missing, the wait is interrupted or the time is up
     */
    public Result run(final List<String> command, final Map<String, String> environment, final Consumer<String> onLine,
                      final Duration timeout, final Handle handle) {
        if (handle != null && handle.stopped()) {
            throw new BackupException("Cancelled");
        }
        final ProcessBuilder builder = new ProcessBuilder(command);
        prepare(builder.environment(), environment);
        builder.redirectInput(ProcessBuilder.Redirect.from(new java.io.File("/dev/null")));
        final Process process;
        try {
            process = builder.start();
        } catch (final IOException e) {
            throw new BackupException("Cannot run " + command.getFirst() + ": is it installed on the server? (" + e.getMessage() + ")", e);
        }
        if (handle != null) {
            handle.process.set(process);
            if (handle.stopped()) {
                process.destroy();
            }
        }
        final Deque<String> errors = new ArrayDeque<>();
        final Thread errorReader = Thread.ofVirtual().start(() -> drain(process.errorReader(StandardCharsets.UTF_8), line -> keep(errors, line)));
        final Deque<String> output = new ArrayDeque<>();
        final Thread outputReader = Thread.ofVirtual().start(() -> drain(process.inputReader(StandardCharsets.UTF_8), line -> {
            keep(output, line);
            if (onLine != null) {
                onLine.accept(line);
            }
        }));
        try {
            if (timeout == null) {
                process.waitFor();
            } else if (!process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
                process.destroyForcibly();
                throw new BackupException(command.getFirst() + " did not finish within " + timeout.toSeconds() + " s");
            }
            outputReader.join();
            errorReader.join();
        } catch (final InterruptedException e) {
            Thread.currentThread().interrupt();
            process.destroy();
            throw new BackupException("Interrupted while running " + command.getFirst(), e);
        } finally {
            if (handle != null) {
                handle.process.set(null);
            }
        }
        synchronized (output) {
            synchronized (errors) {
                return new Result(process.exitValue(), new ArrayList<>(output), new ArrayList<>(errors));
            }
        }
    }

    /** The server's own settings, such as the database password, are none of the tool's business. */
    static void prepare(final Map<String, String> inherited, final Map<String, String> added) {
        inherited.keySet().removeIf(name -> name.startsWith("SMEGSHOTS_") || name.startsWith("SPRING_"));
        inherited.putAll(added);
    }

    private static void keep(final Deque<String> lines, final String line) {
        synchronized (lines) {
            if (lines.size() == KEPT_LINES) {
                lines.removeFirst();
            }
            lines.addLast(line);
        }
    }

    private static void drain(final BufferedReader reader, final Consumer<String> sink) {
        try (reader) {
            String line;
            while ((line = reader.readLine()) != null) {
                sink.accept(line);
            }
        } catch (final IOException e) {
            // The process went away; what was read so far is all there is.
        }
    }
}
