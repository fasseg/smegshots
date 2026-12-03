package net.objecthunter.smegshots.backup;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Reads what restic prints: JSON lines with {@code --json}, plain text otherwise. */
final class ResticOutput {

    private static final Pattern VERSION = Pattern.compile("restic (\\S+)");
    private static final String[] UNITS = {"B", "KiB", "MiB", "GiB", "TiB", "PiB"};

    private ResticOutput() {
    }

    /** One {@code status} line of {@code backup --json}. */
    record Progress(double percent, long filesDone, long totalFiles, long bytesDone, long totalBytes, Long secondsRemaining, long errors) {
    }

    /** The {@code summary} line that ends a successful {@code backup --json}. */
    record Summary(String snapshotId, long filesNew, long filesChanged, long totalFiles, long totalBytes, long bytesAdded) {
    }

    static Optional<JsonNode> json(final JsonMapper mapper, final String line) {
        if (line == null || !(line.startsWith("{") || line.startsWith("["))) {
            return Optional.empty();
        }
        try {
            return Optional.ofNullable(mapper.readTree(line));
        } catch (final JacksonException e) {
            return Optional.empty();
        }
    }

    static Optional<Progress> progress(final JsonNode node) {
        if (!"status".equals(type(node))) {
            return Optional.empty();
        }
        final JsonNode remaining = node.get("seconds_remaining");
        return Optional.of(new Progress(
                node.path("percent_done").asDouble(0),
                node.path("files_done").asLong(0),
                node.path("total_files").asLong(0),
                node.path("bytes_done").asLong(0),
                node.path("total_bytes").asLong(0),
                remaining == null || !remaining.isNumber() ? null : remaining.asLong(),
                node.path("error_count").asLong(0)));
    }

    static Optional<Summary> summary(final JsonNode node) {
        if (!"summary".equals(type(node))) {
            return Optional.empty();
        }
        final JsonNode id = node.get("snapshot_id");
        final JsonNode packed = node.get("data_added_packed");
        return Optional.of(new Summary(
                id == null || !id.isString() ? null : id.asString(),
                node.path("files_new").asLong(0),
                node.path("files_changed").asLong(0),
                node.path("total_files_processed").asLong(0),
                node.path("total_bytes_processed").asLong(0),
                packed != null && packed.isNumber() ? packed.asLong() : node.path("data_added").asLong(0)));
    }

    /** Why a command failed, for the admin: restic's own final error where it gives one, else the end of stderr. */
    static String failure(final JsonMapper mapper, final ToolRunner.Result result) {
        for (final String line : result.errors().reversed()) {
            final Optional<JsonNode> node = json(mapper, line);
            if (node.isPresent() && "exit_error".equals(type(node.get()))) {
                return node.get().path("message").asString("").strip();
            }
        }
        final List<String> plain = new ArrayList<>();
        for (final String line : result.errors()) {
            plain.add(json(mapper, line).map(ResticOutput::errorText).orElse(line));
        }
        final String text = lastLines(plain, 3);
        return text.isEmpty() ? "exit code " + result.exitCode() : text;
    }

    /** The first file-level problem of a backup that still made a snapshot, or null. */
    static String firstItemError(final JsonMapper mapper, final ToolRunner.Result result) {
        for (final String line : result.errors()) {
            final Optional<JsonNode> node = json(mapper, line);
            if (node.isPresent() && "error".equals(type(node.get()))) {
                return errorText(node.get());
            }
        }
        return null;
    }

    private static String errorText(final JsonNode node) {
        final String message = node.path("error").path("message").asString(node.path("message").asString(""));
        final String item = node.path("item").asString("");
        return item.isEmpty() || message.contains(item) ? message : item + ": " + message;
    }

    static boolean repositoryMissing(final ToolRunner.Result result) {
        // 10 since restic 0.17; older versions only say so.
        return result.exitCode() == 10 || mentions(result, "Is there a repository at the following location?");
    }

    static boolean wrongPassword(final ToolRunner.Result result) {
        return result.exitCode() == 12 || mentions(result, "wrong password");
    }

    private static boolean mentions(final ToolRunner.Result result, final String text) {
        return result.exitCode() != 0 && result.errors().stream().anyMatch(line -> line.contains(text));
    }

    /** Snapshots of {@code snapshots --json}, newest first. */
    static List<SnapshotDto> snapshots(final JsonMapper mapper, final List<String> output) {
        final List<SnapshotDto> result = new ArrayList<>();
        for (final String line : output) {
            final Optional<JsonNode> node = json(mapper, line);
            if (node.isEmpty() || !node.get().isArray()) {
                continue;
            }
            for (final JsonNode snapshot : node.get()) {
                final Instant time = instant(snapshot.path("time").asString(""));
                if (time == null) {
                    continue;
                }
                final List<String> paths = new ArrayList<>();
                snapshot.path("paths").forEach(path -> paths.add(path.asString("")));
                final JsonNode summary = snapshot.get("summary");
                result.add(new SnapshotDto(
                        snapshot.path("id").asString(""),
                        time,
                        paths,
                        number(summary, "total_files_processed"),
                        number(summary, "total_bytes_processed"),
                        summary != null && summary.path("data_added_packed").isNumber()
                                ? number(summary, "data_added_packed") : number(summary, "data_added")));
            }
        }
        result.sort(Comparator.comparing(SnapshotDto::time).reversed());
        return result;
    }

    /** How many snapshots {@code forget --json} removed. */
    static int forgotten(final JsonMapper mapper, final List<String> output) {
        int removed = 0;
        for (final String line : output) {
            final Optional<JsonNode> node = json(mapper, line);
            if (node.isPresent() && node.get().isArray()) {
                for (final JsonNode group : node.get()) {
                    removed += group.path("remove").size();
                }
            }
        }
        return removed;
    }

    /** {@code total_size} of {@code stats --json}. */
    static Optional<Long> totalSize(final JsonMapper mapper, final List<String> output) {
        for (final String line : output) {
            final Optional<JsonNode> node = json(mapper, line);
            if (node.isPresent() && node.get().path("total_size").isNumber()) {
                return Optional.of(node.get().path("total_size").asLong());
            }
        }
        return Optional.empty();
    }

    /** {@code 0.18.1} from "restic 0.18.1 compiled with go1.24 on linux/amd64". */
    static Optional<String> version(final List<String> output) {
        for (final String line : output) {
            final Matcher matcher = VERSION.matcher(line);
            if (matcher.find()) {
                return Optional.of(matcher.group(1));
            }
        }
        return Optional.empty();
    }

    /** The last {@code count} non-blank lines, joined. */
    static String lastLines(final List<String> lines, final int count) {
        final List<String> kept = lines.stream().map(String::strip).filter(line -> !line.isEmpty()).toList();
        return String.join(" / ", kept.subList(Math.max(0, kept.size() - count), kept.size()));
    }

    static String bytes(final long value) {
        double amount = value;
        int unit = 0;
        while (amount >= 1024 && unit < UNITS.length - 1) {
            amount /= 1024;
            unit++;
        }
        return unit == 0 ? value + " B" : String.format(Locale.ROOT, "%.1f %s", amount, UNITS[unit]);
    }

    private static String type(final JsonNode node) {
        return node.path("message_type").asString("");
    }

    private static Long number(final JsonNode node, final String field) {
        return node != null && node.path(field).isNumber() ? node.path(field).asLong() : null;
    }

    private static Instant instant(final String text) {
        try {
            return OffsetDateTime.parse(text).toInstant();
        } catch (final DateTimeParseException e) {
            return null;
        }
    }
}
