package net.objecthunter.smegshots.library;

import java.nio.file.Path;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class LibraryScannerTest {

    @Test
    void skipsHiddenEntriesBelowTheRootOnly() {
        final Path root = Path.of("/home/me/.photos");
        assertThat(LibraryScanner.notHidden(root.relativize(Path.of("/home/me/.photos/2024/DSC_0001.NEF")))).isTrue();
        assertThat(LibraryScanner.notHidden(root.relativize(Path.of("/home/me/.photos/.thumbs/a.jpg")))).isFalse();
        assertThat(LibraryScanner.notHidden(root.relativize(Path.of("/home/me/.photos/@eaDir/a.jpg")))).isFalse();
        assertThat(LibraryScanner.notHidden(root.relativize(Path.of("/home/me/.photos/#recycle/a.jpg")))).isFalse();
    }
}
