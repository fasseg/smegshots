package net.objecthunter.smegshots.media;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import net.objecthunter.smegshots.config.SmegshotsProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class VideoProbe {

    private static final Logger log = LoggerFactory.getLogger(VideoProbe.class);
    private static final Duration TIMEOUT = Duration.ofSeconds(30);
    /** Android writes the position as "location", Apple under its own QuickTime key; both hold ISO 6709. */
    private static final String FORMAT_TAGS = "creation_time,location,location-eng,com.apple.quicktime.location.ISO6709";

    private final CommandRunner commandRunner;
    private final String ffprobePath;

    public VideoProbe(final CommandRunner commandRunner, final SmegshotsProperties properties) {
        this.commandRunner = commandRunner;
        this.ffprobePath = properties.media().ffprobePath();
    }

    public Optional<VideoInfo> probe(final Path file) {
        final List<String> command = List.of(
                ffprobePath, "-v", "error", "-select_streams", "v:0",
                "-show_entries",
                "stream=width,height,duration:stream_tags=rotate:stream_side_data=rotation:format=duration:format_tags=" + FORMAT_TAGS,
                "-of", "default=noprint_wrappers=1",
                file.toAbsolutePath().toString());
        try {
            final CommandResult result = commandRunner.run(command, TIMEOUT);
            if (!result.success()) {
                log.warn("ffprobe failed for {}: {}", file.getFileName(), result.output().strip());
                return Optional.empty();
            }
            return Optional.of(parse(result.output()));
        } catch (final IOException e) {
            log.warn("ffprobe unavailable or failed for {}: {}", file.getFileName(), e.getMessage());
            return Optional.empty();
        }
    }

    static VideoInfo parse(final String output) {
        Integer width = null;
        Integer height = null;
        Double durationSeconds = null;
        int rotation = 0;
        Instant creationTime = null;
        Iso6709.GeoPoint location = null;
        for (final String line : output.split("\\R")) {
            final int separator = line.indexOf('=');
            if (separator < 0) {
                continue;
            }
            final String key = line.substring(0, separator).strip().toLowerCase(Locale.ROOT);
            final String value = line.substring(separator + 1).strip();
            if (value.isEmpty() || value.equals("N/A")) {
                continue;
            }
            switch (key) {
                case "width" -> width = parseInt(value);
                case "height" -> height = parseInt(value);
                case "duration" -> durationSeconds = durationSeconds == null ? parseDouble(value) : durationSeconds;
                case "rotation", "tag:rotate" -> rotation = Optional.ofNullable(parseDouble(value)).map(Double::intValue).orElse(0);
                case "tag:creation_time" -> creationTime = parseInstant(value);
                case "tag:location", "tag:location-eng", "tag:com.apple.quicktime.location.iso6709" ->
                        location = location == null ? Iso6709.parse(value).orElse(null) : location;
                default -> {
                }
            }
        }
        final boolean swapped = Math.floorMod(rotation, 180) == 90;
        final Long durationMs = durationSeconds == null ? null : Math.round(durationSeconds * 1000.0);
        return new VideoInfo(swapped ? height : width, swapped ? width : height, durationMs, creationTime,
                location == null ? null : location.latitude(), location == null ? null : location.longitude());
    }

    private static Integer parseInt(final String value) {
        try {
            return Integer.valueOf(value);
        } catch (final NumberFormatException e) {
            return null;
        }
    }

    private static Double parseDouble(final String value) {
        try {
            return Double.valueOf(value);
        } catch (final NumberFormatException e) {
            return null;
        }
    }

    /** Containers without a real date carry the QuickTime (1904) or Unix (1970) epoch; both mean "unknown". */
    private static final Instant NO_EARLIER_THAN = Instant.parse("1970-01-02T00:00:00Z");

    private static Instant parseInstant(final String value) {
        try {
            final Instant instant = Instant.parse(value);
            return instant.isBefore(NO_EARLIER_THAN) ? null : instant;
        } catch (final DateTimeParseException e) {
            return null;
        }
    }
}
