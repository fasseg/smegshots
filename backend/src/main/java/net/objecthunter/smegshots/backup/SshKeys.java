package net.objecthunter.smegshots.backup;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import net.objecthunter.smegshots.config.SmegshotsProperties;
import org.springframework.stereotype.Component;

/** The server's own SSH key for SFTP repositories; the admin installs the public half at the storage provider. */
@Component
public class SshKeys {

    private final ToolRunner tools;
    private final String sshKeygen;

    public SshKeys(final ToolRunner tools, final SmegshotsProperties properties) {
        this.tools = tools;
        this.sshKeygen = properties.backup().sshKeygenPath();
    }

    /** The public key in OpenSSH's one-line form; the pair is created on first use. */
    public synchronized String publicKey(final BackupPaths paths) {
        try {
            if (!Files.exists(paths.sshKey()) || !Files.exists(paths.sshPublicKey())) {
                Files.createDirectories(paths.sshDir(), PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
                Files.deleteIfExists(paths.sshKey());
                Files.deleteIfExists(paths.sshPublicKey());
                final ToolRunner.Result result = tools.run(
                        List.of(sshKeygen, "-q", "-t", "ed25519", "-N", "", "-C", "smegshots-backup", "-f", paths.sshKey().toString()),
                        Map.of(), null, Duration.ofSeconds(30), null);
                if (!result.success()) {
                    throw new BackupException("Cannot create the SSH key: " + ResticOutput.lastLines(result.errors(), 3));
                }
            }
            return Files.readString(paths.sshPublicKey()).strip();
        } catch (final IOException e) {
            throw new BackupException("Cannot create the SSH key: " + e.getMessage(), e);
        }
    }
}
