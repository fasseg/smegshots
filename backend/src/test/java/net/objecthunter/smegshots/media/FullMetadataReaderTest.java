package net.objecthunter.smegshots.media;

import java.awt.Color;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import net.objecthunter.smegshots.TestExif;
import net.objecthunter.smegshots.TestImages;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

class FullMetadataReaderTest {

    private final FullMetadataReader reader = new FullMetadataReader();

    @TempDir
    private Path dir;

    @Test
    void readsEveryDirectoryInFileOrderWithoutFileSystemDetails() throws IOException {
        final TestExif.Ifd ifd0 = new TestExif.Ifd()
                .ascii(TestExif.MAKE, "NIKON CORPORATION")
                .undefined(0xC000, new byte[40])
                .children(TestExif.SUB_IFDS,
                        new TestExif.Ifd().longValue(TestExif.NEW_SUBFILE_TYPE, 1),
                        new TestExif.Ifd().longValue(TestExif.NEW_SUBFILE_TYPE, 0))
                .children(TestExif.EXIF_IFD, new TestExif.Ifd().ascii(TestExif.DATE_TIME_ORIGINAL, "2026:09:26 11:28:26"));
        final Path file = dir.resolve("FRK_5900.NEF");
        Files.write(file, TestExif.tiff(ifd0));

        final FullMetadata metadata = reader.read(file);

        final List<String> names = metadata.groups().stream().map(MetadataGroup::name).toList();
        assertThat(names.getFirst()).isEqualTo("Exif IFD0");
        assertThat(names).doesNotContain("File").contains("File Type");
        assertThat(names.stream().filter("Exif SubIFD"::equals).count()).isGreaterThanOrEqualTo(2);
        final MetadataGroup ifd = metadata.groups().getFirst();
        assertThat(ifd.tags()).contains(new MetadataTag(TestExif.MAKE, "Make", "NIKON CORPORATION"));
        assertThat(ifd.tags()).anySatisfy(tag -> {
            assertThat(tag.id()).isEqualTo(0xC000);
            assertThat(tag.value()).isEqualTo("[40 bytes]");
        });
        assertThat(metadata.groups()).allSatisfy(group -> assertThat(group.tags()).isNotEmpty());
        assertThat(metadata.toString()).doesNotContain(dir.toString());
    }

    @Test
    void addsXmpPropertiesAsTags() throws IOException {
        final Path file = dir.resolve("x.jpg");
        Files.write(file, TestExif.jpegWithXmp(TestImages.jpeg(16, 12, Color.RED), "xmp:CreatorTool=\"SmegEdit\""));

        final MetadataGroup xmp = reader.read(file).groups().stream().filter(g -> g.name().equals("XMP")).findFirst().orElseThrow();

        assertThat(xmp.tags()).contains(new MetadataTag(0, "xmp:CreatorTool", "SmegEdit"));
    }

    @Test
    void unsupportedOrMissingFilesYieldAnErrorInsteadOfGroups() throws IOException {
        final Path text = dir.resolve("notes.txt");
        Files.writeString(text, "just some text", StandardCharsets.UTF_8);

        final FullMetadata unsupported = reader.read(text);
        final FullMetadata missing = reader.read(dir.resolve("gone.jpg"));

        assertThat(unsupported.groups()).isEmpty();
        assertThat(unsupported.errors()).hasSize(1);
        assertThat(missing.groups()).isEmpty();
        assertThat(missing.errors()).singleElement().asString().doesNotContain(dir.toString());
    }

    @Test
    void capsLongValuesAndCollapsesBinaryText() {
        assertThat(FullMetadataReader.text("a".repeat(5000), 5000)).hasSize(FullMetadataReader.MAX_VALUE_LENGTH).endsWith("…");
        assertThat(FullMetadataReader.text("\u0001\u0002".repeat(50), 100)).isEqualTo("[100 bytes]");
        assertThat(FullMetadataReader.text("Pixel 9\u0000\u0000", 9)).isEqualTo("Pixel 9");
    }
}
