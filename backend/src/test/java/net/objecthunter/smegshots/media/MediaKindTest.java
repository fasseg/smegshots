package net.objecthunter.smegshots.media;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class MediaKindTest {

    @Test
    void plainMediaExcludesDocumentsAndParameters() {
        assertThat(MediaKind.isPlainMedia("image/jpeg")).isTrue();
        assertThat(MediaKind.isPlainMedia("IMAGE/HEIC")).isTrue();
        assertThat(MediaKind.isPlainMedia("image/x-adobe-dng")).isTrue();
        assertThat(MediaKind.isPlainMedia("video/x-matroska")).isTrue();
        assertThat(MediaKind.isPlainMedia("image/svg+xml")).isFalse();
        assertThat(MediaKind.isPlainMedia("Image/SVG+XML")).isFalse();
        assertThat(MediaKind.isPlainMedia("image/jpeg; charset=utf-8")).isFalse();
        assertThat(MediaKind.isPlainMedia("image/")).isFalse();
        assertThat(MediaKind.isPlainMedia("text/html")).isFalse();
        assertThat(MediaKind.isPlainMedia(null)).isFalse();
    }

    @Test
    void onlyKnownFormatsAreBrowserSafe() {
        assertThat(MediaKind.isBrowserSafe("image/jpeg")).isTrue();
        assertThat(MediaKind.isBrowserSafe("Video/MP4")).isTrue();
        assertThat(MediaKind.isBrowserSafe("video/x-msvideo")).isTrue();
        assertThat(MediaKind.isBrowserSafe("image/svg+xml")).isFalse();
        assertThat(MediaKind.isBrowserSafe("image/x-nikon-nef")).isFalse();
        assertThat(MediaKind.isBrowserSafe(null)).isFalse();
    }
}
