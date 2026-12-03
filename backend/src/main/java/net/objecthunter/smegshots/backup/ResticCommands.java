package net.objecthunter.smegshots.backup;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.objecthunter.smegshots.backup.BackupSettings.Compression;
import net.objecthunter.smegshots.backup.BackupSettings.Destination;
import net.objecthunter.smegshots.backup.BackupSettings.Retention;

/** Turns the settings into restic command lines. The repository and every secret travel in the environment, not in arguments. */
public final class ResticCommands {

    /** Marks the server's snapshots; retention only ever touches these. */
    public static final String TAG = "smegshots";
    /** A fixed host name keeps snapshots in one series when the machine or container is renamed. */
    public static final String HOST = "smegshots";

    private final String restic;
    private final BackupSettings settings;
    private final BackupPaths paths;

    public ResticCommands(final String restic, final BackupSettings settings, final BackupPaths paths) {
        this.restic = restic;
        this.settings = settings;
        this.paths = paths;
    }

    /** The repository as restic takes it; may contain nothing secret except what the admin put into a custom string. */
    public static String repository(final Destination d) {
        return switch (d.type()) {
            case SFTP -> {
                final String host = d.host().contains(":") ? "[" + d.host() + "]" : d.host();
                // After the port, one slash starts a path relative to the login directory and two an absolute one.
                yield "sftp://" + d.user() + "@" + host + ":" + d.port() + "/" + d.path();
            }
            case S3 -> {
                final String endpoint = d.endpoint().replaceAll("/+$", "");
                final String url = endpoint.startsWith("http://") || endpoint.startsWith("https://") ? endpoint : "https://" + endpoint;
                yield "s3:" + url + "/" + d.bucket() + (d.path() == null || d.path().isEmpty() ? "" : "/" + d.path());
            }
            case B2 -> "b2:" + d.bucket() + (d.path() == null || d.path().isEmpty() ? "" : ":" + d.path());
            case REST -> "rest:" + d.url();
            case LOCAL -> d.path();
            case CUSTOM -> d.repository();
        };
    }

    /** Variables added to restic's environment. */
    public Map<String, String> environment() {
        final Destination d = settings.destination();
        final Map<String, String> env = new LinkedHashMap<>(d.environment());
        switch (d.type()) {
            case S3 -> {
                env.put("AWS_ACCESS_KEY_ID", d.accessKey());
                env.put("AWS_SECRET_ACCESS_KEY", d.secretKey());
                if (d.region() != null) {
                    env.put("AWS_DEFAULT_REGION", d.region());
                }
            }
            case B2 -> {
                env.put("B2_ACCOUNT_ID", d.accessKey());
                env.put("B2_ACCOUNT_KEY", d.secretKey());
            }
            case REST -> {
                if (d.accessKey() != null) {
                    env.put("RESTIC_REST_USERNAME", d.accessKey());
                    env.put("RESTIC_REST_PASSWORD", d.secretKey() == null ? "" : d.secretKey());
                }
            }
            default -> {
            }
        }
        env.put("RESTIC_REPOSITORY", repository(d));
        env.put("RESTIC_PASSWORD", settings.password());
        env.put("RESTIC_CACHE_DIR", paths.cache().toString());
        // One progress line per second is plenty for the admin page.
        env.put("RESTIC_PROGRESS_FPS", "1");
        return env;
    }

    /** Succeeds when the repository exists and the password opens it. */
    public List<String> probe() {
        return command("cat", "config", "--no-lock");
    }

    public List<String> init() {
        return command("init");
    }

    /** Removes locks left by a run that was killed; locks of live processes stay. */
    public List<String> unlock() {
        return command("unlock");
    }

    public List<String> backup(final List<Path> sources, final List<String> excludes) {
        final List<String> args = new ArrayList<>(List.of("backup", "--json", "--host", HOST, "--tag", TAG));
        for (final String exclude : excludes) {
            args.add("--exclude");
            args.add(exclude);
        }
        if (settings.tuning().uploadLimitKib() != null) {
            args.add("--limit-upload");
            args.add(settings.tuning().uploadLimitKib().toString());
        }
        if (settings.tuning().compression() != Compression.AUTO) {
            args.add("--compression");
            args.add(settings.tuning().compression().name().toLowerCase(java.util.Locale.ROOT));
        }
        // Sources follow "--" so no path can be mistaken for an option.
        args.add("--");
        sources.forEach(source -> args.add(source.toString()));
        return command(args.toArray(String[]::new));
    }

    /** Applies the keep rules to all of the server's snapshots as one series. */
    public List<String> forget() {
        final Retention keep = settings.retention();
        final List<String> args = new ArrayList<>(List.of("forget", "--json", "--tag", TAG, "--group-by", ""));
        keep(args, "--keep-last", keep.keepLast());
        keep(args, "--keep-daily", keep.keepDaily());
        keep(args, "--keep-weekly", keep.keepWeekly());
        keep(args, "--keep-monthly", keep.keepMonthly());
        keep(args, "--keep-yearly", keep.keepYearly());
        if (keep.prune()) {
            args.add("--prune");
        }
        return command(args.toArray(String[]::new));
    }

    public List<String> check() {
        final int percent = settings.check().readDataPercent();
        return percent > 0 ? command("check", "--read-data-subset", percent + "%") : command("check");
    }

    public List<String> snapshots() {
        return command("snapshots", "--json", "--no-lock", "--tag", TAG);
    }

    /** Size of the repository's stored data. */
    public List<String> stats() {
        return command("stats", "--json", "--no-lock", "--mode", "raw-data");
    }

    private static void keep(final List<String> args, final String flag, final Integer count) {
        if (count != null) {
            args.add(flag);
            args.add(count.toString());
        }
    }

    private List<String> command(final String... args) {
        final List<String> command = new ArrayList<>();
        command.add(restic);
        final Destination d = settings.destination();
        final boolean ownSsh = d.options().stream().anyMatch(o -> o.startsWith("sftp.args=") || o.startsWith("sftp.command="));
        if (d.type() == BackupSettings.DestinationType.SFTP && !ownSsh) {
            command.add("-o");
            command.add("sftp.args=" + sshArgs());
        }
        for (final String option : d.options()) {
            command.add("-o");
            command.add(option);
        }
        command.addAll(List.of(args));
        return command;
    }

    /**
     * ssh logs in with the server's own key and never asks anything: an unknown host key is accepted once and pinned
     * in the server's own known_hosts, a changed one fails. Keep-alives carry long runs over unchanged data.
     */
    private String sshArgs() {
        return String.join(" ",
                "-i", quoted(paths.sshKey()),
                "-o", "IdentitiesOnly=yes",
                "-o", "BatchMode=yes",
                "-o", "StrictHostKeyChecking=accept-new",
                "-o", quoted("UserKnownHostsFile=" + paths.knownHosts()),
                "-o", "ServerAliveInterval=60",
                "-o", "ServerAliveCountMax=240");
    }

    /** restic splits {@code sftp.args} like a shell does. */
    private static String quoted(final Object value) {
        final String text = value.toString();
        if (text.indexOf('\'') >= 0) {
            throw new BackupException("The storage root must not contain a quote character for SFTP backups: " + text);
        }
        return "'" + text + "'";
    }
}
