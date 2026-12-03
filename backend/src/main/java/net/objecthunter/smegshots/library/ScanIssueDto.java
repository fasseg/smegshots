package net.objecthunter.smegshots.library;

import java.time.Instant;

public record ScanIssueDto(ScanIssue.Kind kind, String path, String message, Instant occurredAt) {

    public static ScanIssueDto from(final ScanIssue issue) {
        return new ScanIssueDto(issue.getKind(), issue.getPath(), issue.getMessage(), issue.getOccurredAt());
    }
}
