package net.objecthunter.smegshots.media;

import java.time.Instant;

/** Facts about a video file as reported by ffprobe; any field may be null. */
public record VideoInfo(Integer width, Integer height, Long durationMs, Instant creationTime, Double latitude, Double longitude) {

    /** Nothing could be read. */
    public static final VideoInfo UNKNOWN = new VideoInfo(null, null, null, null, null, null);
}
