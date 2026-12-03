package net.objecthunter.smegshots.media;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import net.objecthunter.smegshots.config.SmegshotsProperties;
import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.image.BufferedImage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Finds the JPEG preview a camera embeds in its RAW file. TIFF-based formats and Fuji RAF are parsed
 * in Java; anything else (for example CR3) falls back to exiftool when it is installed.
 */
@Component
public class RawPreviewExtractor {

    private static final Logger log = LoggerFactory.getLogger(RawPreviewExtractor.class);
    private static final int MAX_IFDS = 64;
    private static final int MAX_ENTRIES = 1024;
    private static final long MAX_PREVIEW_BYTES = 64L * 1024 * 1024;
    private static final int SMALL_PREVIEW = 640;
    private static final Duration EXIFTOOL_TIMEOUT = Duration.ofSeconds(30);
    private static final List<String> EXIFTOOL_TAGS = List.of("JpgFromRaw", "PreviewImage", "OtherImage", "ThumbnailImage");

    private static final int TAG_SUBFILE_TYPE = 0x00FE;
    private static final int TAG_COMPRESSION = 0x0103;
    private static final int TAG_STRIP_OFFSETS = 0x0111;
    private static final int TAG_STRIP_BYTE_COUNTS = 0x0117;
    private static final int TAG_SUB_IFDS = 0x014A;
    private static final int TAG_JPEG_OFFSET = 0x0201;
    private static final int TAG_JPEG_LENGTH = 0x0202;
    private static final int TAG_RW2_JPG_FROM_RAW = 0x002E;
    private static final int TAG_EXIF_IFD = 0x8769;

    private final CommandRunner commandRunner;
    private final String exiftoolPath;

    public RawPreviewExtractor(final CommandRunner commandRunner, final SmegshotsProperties properties) {
        this.commandRunner = commandRunner;
        this.exiftoolPath = properties.media().exiftoolPath();
    }

    /** A decoded preview, possibly subsampled; {@code fullWidth}/{@code fullHeight} are the JPEG's own size. */
    public record Preview(BufferedImage image, int fullWidth, int fullHeight) {
    }

    /** Decodes the largest usable embedded preview, subsampled so its long side is about {@code targetLongSide}. */
    public Optional<Preview> extract(final Path file, final int targetLongSide) {
        Optional<Preview> best = Optional.empty();
        for (final byte[] jpeg : javaCandidates(file)) {
            best = decode(jpeg, targetLongSide);
            if (best.isPresent()) {
                break;
            }
        }
        if (best.isEmpty() || Math.max(best.get().fullWidth(), best.get().fullHeight()) < SMALL_PREVIEW) {
            final Optional<Preview> viaExiftool = exiftool(file, targetLongSide);
            if (viaExiftool.isPresent()
                    && (best.isEmpty() || viaExiftool.get().fullWidth() > best.get().fullWidth())) {
                best = viaExiftool;
            }
        }
        return best;
    }

    /** The largest embedded JPEG exactly as the camera wrote it (Java parser first, then exiftool). */
    public Optional<byte[]> largestJpeg(final Path file) {
        final List<byte[]> candidates = javaCandidates(file);
        if (!candidates.isEmpty()) {
            return Optional.of(candidates.getFirst());
        }
        for (final String tag : EXIFTOOL_TAGS) {
            try {
                final byte[] bytes = commandRunner.runForBytes(
                        List.of(exiftoolPath, "-b", "-" + tag, file.toAbsolutePath().toString()), EXIFTOOL_TIMEOUT);
                if (bytes.length > 0 && isDecodableJpeg(bytes)) {
                    return Optional.of(bytes);
                }
            } catch (final IOException e) {
                log.debug("exiftool unavailable or failed for {}: {}", file.getFileName(), e.getMessage());
                return Optional.empty();
            }
        }
        return Optional.empty();
    }

    // ---------------------------------------------------------------- Java parsing

    private record Span(long offset, long length) {
    }

    List<byte[]> javaCandidates(final Path file) {
        try (FileChannel channel = FileChannel.open(file, StandardOpenOption.READ)) {
            final List<Span> spans = new ArrayList<>();
            final ByteBuffer head = read(channel, 0, 96);
            if (head.remaining() >= 92 && ascii(head, 0, 15).equals("FUJIFILMCCD-RAW")) {
                head.order(ByteOrder.BIG_ENDIAN);
                spans.add(new Span(Integer.toUnsignedLong(head.getInt(84)), Integer.toUnsignedLong(head.getInt(88))));
            } else if (head.remaining() >= 8) {
                tiffSpans(channel, head, spans);
            }
            final List<byte[]> result = new ArrayList<>();
            spans.stream()
                    .filter(span -> span.length() > 0 && span.length() <= MAX_PREVIEW_BYTES)
                    .filter(span -> span.offset() > 0 && span.offset() + span.length() <= size(channel))
                    .distinct()
                    .sorted(Comparator.comparingLong(Span::length).reversed())
                    .forEach(span -> {
                        final byte[] bytes = bytes(channel, span);
                        if (bytes != null && isDecodableJpeg(bytes)) {
                            result.add(bytes);
                        }
                    });
            return result;
        } catch (final IOException | RuntimeException e) {
            log.debug("No embedded preview found in {}: {}", file.getFileName(), e.getMessage());
            return List.of();
        }
    }

    private static void tiffSpans(final FileChannel channel, final ByteBuffer head, final List<Span> spans) throws IOException {
        final String order = ascii(head, 0, 2);
        if (order.equals("II")) {
            head.order(ByteOrder.LITTLE_ENDIAN);
        } else if (order.equals("MM")) {
            head.order(ByteOrder.BIG_ENDIAN);
        } else {
            return;
        }
        final int magic = Short.toUnsignedInt(head.getShort(2));
        // TIFF 42, Olympus ORF 0x4F52/0x5352, Panasonic RW2 0x55.
        if (magic != 42 && magic != 0x4F52 && magic != 0x5352 && magic != 0x55) {
            return;
        }
        final ByteOrder byteOrder = head.order();
        final Deque<Long> pending = new ArrayDeque<>();
        final Set<Long> visited = new HashSet<>();
        pending.add(Integer.toUnsignedLong(head.getInt(4)));
        while (!pending.isEmpty() && visited.size() < MAX_IFDS) {
            final long ifdOffset = pending.poll();
            if (ifdOffset <= 0 || !visited.add(ifdOffset)) {
                continue;
            }
            readIfd(channel, byteOrder, ifdOffset, pending, spans);
        }
    }

    private static void readIfd(
            final FileChannel channel,
            final ByteOrder order,
            final long offset,
            final Deque<Long> pending,
            final List<Span> spans) throws IOException {
        final ByteBuffer countBuffer = read(channel, offset, 2).order(order);
        if (countBuffer.remaining() < 2) {
            return;
        }
        final int count = Short.toUnsignedInt(countBuffer.getShort(0));
        if (count == 0 || count > MAX_ENTRIES) {
            return;
        }
        final ByteBuffer entries = read(channel, offset + 2, count * 12L + 4).order(order);
        if (entries.remaining() < count * 12) {
            return;
        }
        long jpegOffset = -1;
        long jpegLength = -1;
        long subfileType = 0;
        long compression = 0;
        long[] stripOffsets = new long[0];
        long[] stripCounts = new long[0];
        for (int i = 0; i < count; i++) {
            final int base = i * 12;
            final int tag = Short.toUnsignedInt(entries.getShort(base));
            final int type = Short.toUnsignedInt(entries.getShort(base + 2));
            final long n = Integer.toUnsignedLong(entries.getInt(base + 4));
            switch (tag) {
                case TAG_JPEG_OFFSET -> jpegOffset = first(channel, order, entries, base, type, n);
                case TAG_JPEG_LENGTH -> jpegLength = first(channel, order, entries, base, type, n);
                case TAG_SUBFILE_TYPE -> subfileType = first(channel, order, entries, base, type, n);
                case TAG_COMPRESSION -> compression = first(channel, order, entries, base, type, n);
                case TAG_STRIP_OFFSETS -> stripOffsets = values(channel, order, entries, base, type, n);
                case TAG_STRIP_BYTE_COUNTS -> stripCounts = values(channel, order, entries, base, type, n);
                case TAG_SUB_IFDS, TAG_EXIF_IFD -> {
                    for (final long sub : values(channel, order, entries, base, type, n)) {
                        pending.add(sub);
                    }
                }
                case TAG_RW2_JPG_FROM_RAW -> {
                    if (type == 7 && n > 4) {
                        spans.add(new Span(Integer.toUnsignedLong(entries.getInt(base + 8)), n));
                    }
                }
                default -> {
                }
            }
        }
        if (jpegOffset > 0 && jpegLength > 0) {
            spans.add(new Span(jpegOffset, jpegLength));
        }
        // Single-strip JPEG images: CR2's IFD0 preview, DNG reduced-resolution previews.
        final boolean jpegCompressed = compression == 6 || compression == 7;
        if (jpegCompressed && stripOffsets.length == 1 && stripCounts.length == 1 && (subfileType == 0 || subfileType == 1)) {
            spans.add(new Span(stripOffsets[0], stripCounts[0]));
        }
        final long next = Integer.toUnsignedLong(entries.getInt(count * 12));
        if (next > 0) {
            pending.add(next);
        }
    }

    private static long first(final FileChannel channel, final ByteOrder order, final ByteBuffer entries, final int base,
                              final int type, final long n) throws IOException {
        final long[] all = values(channel, order, entries, base, type, Math.min(n, 1));
        return all.length == 0 ? -1 : all[0];
    }

    private static long[] values(final FileChannel channel, final ByteOrder order, final ByteBuffer entries, final int base,
                                 final int type, final long n) throws IOException {
        final int width = switch (type) {
            case 3 -> 2;
            case 4, 13 -> 4;
            default -> 0;
        };
        if (width == 0 || n <= 0 || n > 4096) {
            return new long[0];
        }
        final ByteBuffer data;
        if (width * n <= 4) {
            data = entries.duplicate().order(order);
            data.position(base + 8);
        } else {
            data = read(channel, Integer.toUnsignedLong(entries.getInt(base + 8)), width * n).order(order);
            if (data.remaining() < width * n) {
                return new long[0];
            }
        }
        final long[] result = new long[(int) n];
        for (int i = 0; i < n; i++) {
            result[i] = width == 2 ? Short.toUnsignedInt(data.getShort()) : Integer.toUnsignedLong(data.getInt());
        }
        return result;
    }

    /** Baseline, extended or progressive JPEG; lossless JPEG (SOF3) is raw sensor data, not a preview. */
    static boolean isDecodableJpeg(final byte[] bytes) {
        if (bytes.length < 4 || (bytes[0] & 0xFF) != 0xFF || (bytes[1] & 0xFF) != 0xD8) {
            return false;
        }
        int i = 2;
        while (i + 4 <= bytes.length) {
            if ((bytes[i] & 0xFF) != 0xFF) {
                return false;
            }
            final int marker = bytes[i + 1] & 0xFF;
            if (marker == 0xFF) {
                i++;
                continue;
            }
            if (marker == 0xC0 || marker == 0xC1 || marker == 0xC2) {
                return true;
            }
            if (marker >= 0xC3 && marker <= 0xCF && marker != 0xC4 && marker != 0xC8 && marker != 0xCC) {
                return false;
            }
            if (marker == 0xD9 || marker == 0xDA) {
                return false;
            }
            final int length = ((bytes[i + 2] & 0xFF) << 8) | (bytes[i + 3] & 0xFF);
            i += 2 + length;
        }
        return false;
    }

    // ---------------------------------------------------------------- exiftool fallback

    private Optional<Preview> exiftool(final Path file, final int targetLongSide) {
        for (final String tag : EXIFTOOL_TAGS) {
            try {
                final byte[] bytes = commandRunner.runForBytes(
                        List.of(exiftoolPath, "-b", "-" + tag, file.toAbsolutePath().toString()), EXIFTOOL_TIMEOUT);
                if (bytes.length > 0 && isDecodableJpeg(bytes)) {
                    final Optional<Preview> preview = decode(bytes, targetLongSide);
                    if (preview.isPresent()) {
                        return preview;
                    }
                }
            } catch (final IOException e) {
                log.debug("exiftool unavailable or failed for {}: {}", file.getFileName(), e.getMessage());
                return Optional.empty();
            }
        }
        return Optional.empty();
    }

    // ---------------------------------------------------------------- decoding

    private static Optional<Preview> decode(final byte[] jpeg, final int targetLongSide) {
        try (ImageInputStream input = ImageIO.createImageInputStream(new ByteArrayInputStream(jpeg))) {
            final Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) {
                return Optional.empty();
            }
            final ImageReader reader = readers.next();
            try {
                reader.setInput(input);
                final int width = reader.getWidth(0);
                final int height = reader.getHeight(0);
                final ImageReadParam param = reader.getDefaultReadParam();
                final int step = Math.max(1, Math.max(width, height) / Math.max(1, targetLongSide * 2));
                param.setSourceSubsampling(step, step, 0, 0);
                return Optional.of(new Preview(reader.read(0, param), width, height));
            } finally {
                reader.dispose();
            }
        } catch (final IOException | RuntimeException e) {
            return Optional.empty();
        }
    }

    // ---------------------------------------------------------------- IO helpers

    private static ByteBuffer read(final FileChannel channel, final long position, final long length) throws IOException {
        final long available = Math.max(0, Math.min(length, size(channel) - position));
        final ByteBuffer buffer = ByteBuffer.allocate((int) available);
        while (buffer.hasRemaining()) {
            if (channel.read(buffer, position + buffer.position()) < 0) {
                break;
            }
        }
        buffer.flip();
        return buffer;
    }

    private static byte[] bytes(final FileChannel channel, final Span span) {
        try {
            final ByteBuffer buffer = read(channel, span.offset(), span.length());
            final byte[] result = new byte[buffer.remaining()];
            buffer.get(result);
            return result;
        } catch (final IOException e) {
            return null;
        }
    }

    private static long size(final FileChannel channel) {
        try {
            return channel.size();
        } catch (final IOException e) {
            return 0;
        }
    }

    private static String ascii(final ByteBuffer buffer, final int offset, final int length) {
        if (buffer.limit() < offset + length) {
            return "";
        }
        final byte[] bytes = new byte[length];
        buffer.duplicate().position(offset).get(bytes);
        return new String(bytes, StandardCharsets.US_ASCII);
    }
}
