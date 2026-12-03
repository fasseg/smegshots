package net.objecthunter.smegshots.backup;

import java.util.List;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The admin's restic backup: settings, status, runs and the snapshots in the repository. */
@RestController
@RequestMapping("/api/v1/admin/backup")
public class AdminBackupController {

    private final BackupService backups;

    public AdminBackupController(final BackupService backups) {
        this.backups = backups;
    }

    @GetMapping
    public BackupDto get() {
        return backups.get();
    }

    /** Secrets left out or empty keep their stored value. */
    @PutMapping
    public BackupDto save(@RequestBody final BackupSettings settings) {
        return backups.save(settings);
    }

    /** Tries the saved destination and password; answers within about two minutes. */
    @PostMapping("/test")
    public BackupDto.ConnectionTest test() {
        return backups.test();
    }

    @PostMapping("/run")
    public ResponseEntity<Void> run() {
        backups.requestBackup();
        return ResponseEntity.accepted().build();
    }

    @PostMapping("/check")
    public ResponseEntity<Void> check() {
        backups.requestCheck();
        return ResponseEntity.accepted().build();
    }

    @PostMapping("/cancel")
    public ResponseEntity<Void> cancel() {
        backups.cancel();
        return ResponseEntity.noContent().build();
    }

    /** Newest first; {@code refresh=true} reads the repository again instead of answering from memory. */
    @GetMapping("/snapshots")
    public List<SnapshotDto> snapshots(@RequestParam(defaultValue = "false") final boolean refresh) {
        return backups.snapshots(refresh);
    }

    /** The public SSH key to install at an SFTP destination; created on first request. */
    @GetMapping("/ssh-key")
    public BackupDto.SshKey sshKey() {
        return new BackupDto.SshKey(backups.sshPublicKey());
    }
}
