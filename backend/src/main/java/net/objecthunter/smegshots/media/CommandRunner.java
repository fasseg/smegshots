package net.objecthunter.smegshots.media;

import java.io.IOException;
import java.time.Duration;
import java.util.List;

public interface CommandRunner {

    CommandResult run(List<String> command, Duration timeout) throws IOException;

    /** Runs a command and returns its raw stdout; stderr is discarded. Fails on a non-zero exit code. */
    byte[] runForBytes(List<String> command, Duration timeout) throws IOException;
}
