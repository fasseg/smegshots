package net.objecthunter.smegshots.media;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.springframework.stereotype.Component;

@Component
public class ProcessCommandRunner implements CommandRunner {

    @Override
    public CommandResult run(final List<String> command, final Duration timeout) throws IOException {
        final Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        try (java.util.concurrent.ExecutorService executor = java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor()) {
            final Future<byte[]> output = executor.submit(() -> process.getInputStream().readAllBytes());
            if (!process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
                process.destroyForcibly();
                throw new IOException("Command timed out: " + command.getFirst());
            }
            return new CommandResult(process.exitValue(), new String(output.get(), StandardCharsets.UTF_8));
        } catch (final InterruptedException e) {
            Thread.currentThread().interrupt();
            process.destroyForcibly();
            throw new IOException("Interrupted while running " + command.getFirst(), e);
        } catch (final ExecutionException e) {
            throw new IOException("Failed to read output of " + command.getFirst(), e.getCause());
        }
    }

    @Override
    public byte[] runForBytes(final List<String> command, final Duration timeout) throws IOException {
        final Process process = new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD).start();
        try (java.util.concurrent.ExecutorService executor = java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor()) {
            final Future<byte[]> output = executor.submit(() -> process.getInputStream().readAllBytes());
            if (!process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
                process.destroyForcibly();
                throw new IOException("Command timed out: " + command.getFirst());
            }
            if (process.exitValue() != 0) {
                throw new IOException(command.getFirst() + " exited with " + process.exitValue());
            }
            return output.get();
        } catch (final InterruptedException e) {
            Thread.currentThread().interrupt();
            process.destroyForcibly();
            throw new IOException("Interrupted while running " + command.getFirst(), e);
        } catch (final ExecutionException e) {
            throw new IOException("Failed to read output of " + command.getFirst(), e.getCause());
        }
    }
}
