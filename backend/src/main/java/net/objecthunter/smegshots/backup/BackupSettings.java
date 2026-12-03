package net.objecthunter.smegshots.backup;

import java.time.DayOfWeek;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import net.objecthunter.smegshots.error.BadRequestException;

/**
 * Everything the admin configures about the restic backup. Stored as JSON, secrets included; over the API the secrets
 * ({@link #password}, {@link Destination#secretKey} and the values of {@link Destination#environment}) are write-only:
 * never sent out, and left out of a request they keep their stored value.
 */
public record BackupSettings(
        Destination destination,
        String password,
        Contents contents,
        Schedule schedule,
        Retention retention,
        Check check,
        Tuning tuning) {

    private static final Pattern TIME = Pattern.compile("([01]\\d|2[0-3]):[0-5]\\d");
    private static final Pattern ENV_NAME = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");
    private static final Pattern OPTION = Pattern.compile("[a-z0-9]+\\.[a-z0-9.\\-]+=.*");
    /** Set by the server for every run; an admin value would break it. */
    private static final Set<String> RESERVED_ENV = Set.of(
            "RESTIC_REPOSITORY", "RESTIC_REPOSITORY_FILE", "RESTIC_PASSWORD", "RESTIC_PASSWORD_FILE",
            "RESTIC_PASSWORD_COMMAND", "RESTIC_CACHE_DIR", "RESTIC_PROGRESS_FPS");
    private static final int MAX_TEXT = 1024;
    private static final int MAX_ENTRIES = 50;

    public enum DestinationType { SFTP, S3, B2, REST, LOCAL, CUSTOM }

    public enum Compression { AUTO, MAX, OFF }

    /**
     * Where the repository lives. Which fields count depends on {@link #type}:
     * <ul>
     * <li>SFTP: host, port, user, path (relative to the login directory unless it starts with a slash)</li>
     * <li>S3: endpoint, bucket, path (optional prefix), region (optional), accessKey, secretKey</li>
     * <li>B2: bucket, path (optional), accessKey (key id), secretKey (application key)</li>
     * <li>REST: url, accessKey (user, optional), secretKey (password, optional)</li>
     * <li>LOCAL: path</li>
     * <li>CUSTOM: repository, exactly as restic takes it</li>
     * </ul>
     * {@code environment} (extra variables for restic, e.g. credentials of other backends) and {@code options}
     * ({@code key=value} for restic's {@code -o}) apply to every type.
     */
    public record Destination(
            DestinationType type,
            String host,
            Integer port,
            String user,
            String path,
            String endpoint,
            String bucket,
            String region,
            String url,
            String repository,
            String accessKey,
            String secretKey,
            Map<String, String> environment,
            List<String> options) {

        /** For the job list and logs; never contains a secret. */
        public String label() {
            return switch (type) {
                case SFTP -> "sftp " + user + "@" + host;
                case S3 -> "s3 " + bucket;
                case B2 -> "b2 " + bucket;
                case REST -> "rest server";
                case LOCAL -> path;
                case CUSTOM -> "custom repository";
            };
        }

        /** Collects only the fields the type uses, so leftovers of another type are not stored. */
        static final class Builder {
            private final DestinationType type;
            private final Map<String, String> environment;
            private final List<String> options;
            String host;
            Integer port;
            String user;
            String path;
            String endpoint;
            String bucket;
            String region;
            String url;
            String repository;
            String accessKey;
            String secretKey;

            Builder(final DestinationType type, final Map<String, String> environment, final List<String> options) {
                this.type = type;
                this.environment = environment;
                this.options = options;
            }

            Destination build() {
                return new Destination(type, host, port, user, path, endpoint, bucket, region, url, repository, accessKey,
                        secretKey, environment, options);
            }
        }
    }

    /**
     * What goes into a snapshot besides originals and edits, which always do. Without {@code derivatives} a restore
     * has no thumbnails and previews until they are generated again.
     */
    public record Contents(boolean database, boolean derivatives, List<UUID> libraryIds, List<String> excludes) {
    }

    /** Automatic runs at {@code time} (HH:mm, server time) on {@code days}; no days means every day. */
    public record Schedule(boolean enabled, String time, Set<DayOfWeek> days) {

        /** The first run after {@code now}, or null while switched off. */
        public ZonedDateTime next(final ZonedDateTime now) {
            if (!enabled) {
                return null;
            }
            ZonedDateTime candidate = now.with(LocalTime.parse(time));
            while (!candidate.isAfter(now) || !runsOn(candidate.getDayOfWeek())) {
                candidate = candidate.plusDays(1).with(LocalTime.parse(time));
            }
            return candidate;
        }

        /** The latest run time at or before {@code now}, or null while switched off. */
        public ZonedDateTime previous(final ZonedDateTime now) {
            if (!enabled) {
                return null;
            }
            ZonedDateTime candidate = now.with(LocalTime.parse(time));
            while (candidate.isAfter(now) || !runsOn(candidate.getDayOfWeek())) {
                candidate = candidate.minusDays(1).with(LocalTime.parse(time));
            }
            return candidate;
        }

        private boolean runsOn(final DayOfWeek day) {
            return days.isEmpty() || days.contains(day);
        }
    }

    /** restic's keep rules, null for a rule that is not used; with none set every snapshot stays. */
    public record Retention(Integer keepLast, Integer keepDaily, Integer keepWeekly, Integer keepMonthly, Integer keepYearly, boolean prune) {

        public boolean any() {
            return keepLast != null || keepDaily != null || keepWeekly != null || keepMonthly != null || keepYearly != null;
        }
    }

    /** Integrity check after the scheduled backup of {@code day}, reading {@code readDataPercent} % of the stored data back. */
    public record Check(boolean enabled, DayOfWeek day, int readDataPercent) {
    }

    public record Tuning(Integer uploadLimitKib, Compression compression) {
    }

    /** Settings as a client may see them: the same without secret values. */
    public BackupSettings withoutSecrets() {
        final Map<String, String> names = new LinkedHashMap<>();
        destination.environment().keySet().forEach(name -> names.put(name, ""));
        return new BackupSettings(withSecrets(destination, null, names), null, contents, schedule, retention, check, tuning);
    }

    /**
     * Checks and tidies settings a client sent; {@code stored} supplies the secrets the request left out.
     *
     * @throws BadRequestException naming the first problem
     */
    public static BackupSettings validated(final BackupSettings incoming, final BackupSettings stored) {
        if (incoming == null || incoming.destination() == null || incoming.destination().type() == null) {
            throw new BadRequestException("Choose where the backup goes");
        }
        final Destination destination = validated(incoming.destination(), stored == null ? null : stored.destination());
        final String password = blank(incoming.password()) ? (stored == null ? null : stored.password()) : incoming.password();
        if (blank(password)) {
            throw new BadRequestException("Set an encryption password");
        }
        if (password.length() > MAX_TEXT || password.indexOf('\n') >= 0 || password.indexOf('\0') >= 0) {
            throw new BadRequestException("The encryption password must be one line of at most " + MAX_TEXT + " characters");
        }
        return new BackupSettings(destination, password, validated(incoming.contents()), validated(incoming.schedule()),
                validated(incoming.retention()), validated(incoming.check()), validated(incoming.tuning()));
    }

    private static Destination validated(final Destination in, final Destination stored) {
        // Stored secrets only carry over within the same kind of destination.
        final Destination before = stored != null && stored.type() == in.type() ? stored : null;
        final String secret = blank(in.secretKey()) ? (before == null ? null : before.secretKey()) : in.secretKey();
        final Map<String, String> environment = environment(in.environment(), before == null ? Map.of() : before.environment());
        final List<String> options = lines(in.options(), "Option");
        for (final String option : options) {
            if (!OPTION.matcher(option).matches()) {
                throw new BadRequestException("Options look like s3.bucket-lookup=path, not: " + option);
            }
        }
        final String path = text(in.path());
        final Destination.Builder out = new Destination.Builder(in.type(), environment, options);
        switch (in.type()) {
            case SFTP -> {
                final int port = in.port() == null ? 22 : in.port();
                if (port < 1 || port > 65535) {
                    throw new BadRequestException("The port must be between 1 and 65535");
                }
                out.host = hostName(required(in.host(), "host"));
                out.port = port;
                out.user = plain(required(in.user(), "user name"), "user name");
                if (out.user.startsWith("-")) {
                    throw new BadRequestException("The user name cannot start with a dash");
                }
                out.path = required(path, "path");
            }
            case S3 -> {
                out.endpoint = plain(required(in.endpoint(), "endpoint"), "endpoint");
                out.bucket = plain(required(in.bucket(), "bucket"), "bucket");
                out.path = path == null ? null : path.replaceAll("^/+|/+$", "");
                out.region = text(in.region());
                out.accessKey = required(in.accessKey(), "access key");
                out.secretKey = required(secret, "secret key");
            }
            case B2 -> {
                out.bucket = plain(required(in.bucket(), "bucket"), "bucket");
                out.path = path == null ? null : path.replaceAll("^/+|/+$", "");
                out.accessKey = required(in.accessKey(), "key id");
                out.secretKey = required(secret, "application key");
            }
            case REST -> {
                final String url = plain(required(in.url(), "URL"), "URL");
                if (!url.startsWith("http://") && !url.startsWith("https://")) {
                    throw new BadRequestException("The URL must start with http:// or https://");
                }
                out.url = url;
                out.accessKey = text(in.accessKey());
                out.secretKey = out.accessKey == null ? null : secret;
            }
            case LOCAL -> {
                out.path = required(path, "path");
                if (!out.path.startsWith("/")) {
                    throw new BadRequestException("The path must be absolute");
                }
            }
            case CUSTOM -> out.repository = required(in.repository(), "repository");
        }
        return out.build();
    }

    private static Map<String, String> environment(final Map<String, String> incoming, final Map<String, String> stored) {
        final Map<String, String> result = new LinkedHashMap<>();
        if (incoming == null) {
            return result;
        }
        if (incoming.size() > MAX_ENTRIES) {
            throw new BadRequestException("At most " + MAX_ENTRIES + " environment variables");
        }
        for (final Map.Entry<String, String> entry : incoming.entrySet()) {
            final String name = entry.getKey() == null ? "" : entry.getKey().strip();
            if (!ENV_NAME.matcher(name).matches()) {
                throw new BadRequestException("Not a variable name: " + name);
            }
            if (RESERVED_ENV.contains(name)) {
                throw new BadRequestException(name + " is set by the server");
            }
            final String value = blank(entry.getValue()) ? stored.get(name) : entry.getValue();
            if (blank(value)) {
                throw new BadRequestException("Give " + name + " a value");
            }
            if (value.length() > 8 * MAX_TEXT || value.indexOf('\0') >= 0) {
                throw new BadRequestException("The value of " + name + " is too long");
            }
            result.put(name, value);
        }
        return result;
    }

    private static Contents validated(final Contents in) {
        if (in == null) {
            return new Contents(true, true, List.of(), List.of());
        }
        final List<UUID> libraries = in.libraryIds() == null ? List.of() : in.libraryIds().stream().distinct().toList();
        return new Contents(in.database(), in.derivatives(), libraries, lines(in.excludes(), "Exclude pattern"));
    }

    private static Schedule validated(final Schedule in) {
        if (in == null) {
            return new Schedule(false, "03:00", Set.of());
        }
        final String time = in.time() == null ? "" : in.time().strip();
        if (!TIME.matcher(time).matches()) {
            throw new BadRequestException("The time of day must look like 03:00");
        }
        final Set<DayOfWeek> days = in.days() == null || in.days().isEmpty() ? Set.of() : EnumSet.copyOf(in.days());
        return new Schedule(in.enabled(), time, days.size() == DayOfWeek.values().length ? Set.of() : days);
    }

    private static Retention validated(final Retention in) {
        if (in == null) {
            return new Retention(null, null, null, null, null, true);
        }
        return new Retention(keep(in.keepLast()), keep(in.keepDaily()), keep(in.keepWeekly()), keep(in.keepMonthly()),
                keep(in.keepYearly()), in.prune());
    }

    private static Integer keep(final Integer value) {
        if (value == null || value == 0) {
            return null;
        }
        if (value < 0 || value > 9999) {
            throw new BadRequestException("Keep counts must be between 1 and 9999, or empty");
        }
        return value;
    }

    private static Check validated(final Check in) {
        if (in == null) {
            return new Check(false, DayOfWeek.SUNDAY, 0);
        }
        if (in.readDataPercent() < 0 || in.readDataPercent() > 100) {
            throw new BadRequestException("The share of data to read back must be between 0 and 100 %");
        }
        return new Check(in.enabled(), in.day() == null ? DayOfWeek.SUNDAY : in.day(), in.readDataPercent());
    }

    private static Tuning validated(final Tuning in) {
        if (in == null) {
            return new Tuning(null, Compression.AUTO);
        }
        final Integer limit = in.uploadLimitKib() == null || in.uploadLimitKib() == 0 ? null : in.uploadLimitKib();
        if (limit != null && limit < 0) {
            throw new BadRequestException("The upload limit cannot be negative");
        }
        return new Tuning(limit, in.compression() == null ? Compression.AUTO : in.compression());
    }

    private static Destination withSecrets(final Destination d, final String secretKey, final Map<String, String> environment) {
        return new Destination(d.type(), d.host(), d.port(), d.user(), d.path(), d.endpoint(), d.bucket(), d.region(), d.url(),
                d.repository(), d.accessKey(), secretKey, environment, d.options());
    }

    private static List<String> lines(final List<String> raw, final String what) {
        final List<String> result = new ArrayList<>();
        for (final String line : raw == null ? List.<String>of() : raw) {
            final String value = text(line);
            if (value == null) {
                continue;
            }
            if (value.indexOf('\n') >= 0 || value.indexOf('\0') >= 0) {
                throw new BadRequestException(what + " must be one line: " + value);
            }
            result.add(value);
        }
        if (result.size() > MAX_ENTRIES) {
            throw new BadRequestException("At most " + MAX_ENTRIES + " entries per list");
        }
        return List.copyOf(result);
    }

    private static boolean blank(final String value) {
        return value == null || value.isBlank();
    }

    /** Trimmed, null when empty. */
    private static String text(final String value) {
        if (blank(value)) {
            return null;
        }
        final String trimmed = value.strip();
        if (trimmed.length() > MAX_TEXT) {
            throw new BadRequestException("Value too long: " + trimmed.substring(0, 40) + "…");
        }
        return trimmed;
    }

    private static String required(final String value, final String what) {
        final String trimmed = text(value);
        if (trimmed == null) {
            throw new BadRequestException("The " + what + " is missing");
        }
        return trimmed;
    }

    /** No blanks or control characters, which have no place in host names, bucket names and URLs. */
    private static String plain(final String value, final String what) {
        if (value.chars().anyMatch(c -> c <= ' ')) {
            throw new BadRequestException("The " + what + " must not contain blanks");
        }
        return value;
    }

    private static String hostName(final String value) {
        // A leading dash would be read as an option by ssh.
        if (plain(value, "host").startsWith("-") || value.contains("/") || value.contains("@")) {
            throw new BadRequestException("The host is a name or address only, e.g. u123456.your-storagebox.de");
        }
        return value;
    }
}
