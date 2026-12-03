package net.objecthunter.smegshots.backup;

import java.nio.file.Path;

/** The server's own backup files below the storage root: restic's cache, the SFTP key and the database dump. */
public record BackupPaths(Path storageRoot) {

    public Path home() {
        return storageRoot.resolve("backup");
    }

    /** restic's local cache of repository metadata; saves most downloads on later runs. */
    public Path cache() {
        return home().resolve("cache");
    }

    public Path sshDir() {
        return home().resolve("ssh");
    }

    public Path sshKey() {
        return sshDir().resolve("id_ed25519");
    }

    public Path sshPublicKey() {
        return sshDir().resolve("id_ed25519.pub");
    }

    public Path knownHosts() {
        return sshDir().resolve("known_hosts");
    }

    /** The database dump that travels inside each snapshot. */
    public Path databaseDump() {
        return home().resolve("database").resolve("smegshots.dump");
    }
}
