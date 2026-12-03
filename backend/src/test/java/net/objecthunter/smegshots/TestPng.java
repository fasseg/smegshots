package net.objecthunter.smegshots;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.zip.CRC32;

import javax.imageio.ImageIO;

/** PNG files with hand-written ancillary chunks for metadata tests. */
public final class TestPng {

    /** Signature plus the IHDR chunk; further chunks go right behind it. */
    private static final int AFTER_HEADER = 8 + 4 + 4 + 13 + 4;

    private TestPng() {
    }

    /** One chunk: its four-letter type and its data. */
    public record Chunk(String type, byte[] data) {
    }

    /** A plain PNG with {@code chunks} inserted before the image data. */
    public static byte[] png(final int width, final int height, final Color color, final Chunk... chunks) {
        final BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        final Graphics2D graphics = image.createGraphics();
        graphics.setColor(color);
        graphics.fillRect(0, 0, width, height);
        graphics.dispose();
        final byte[] plain;
        try {
            final ByteArrayOutputStream out = new ByteArrayOutputStream();
            ImageIO.write(image, "png", out);
            plain = out.toByteArray();
        } catch (final IOException e) {
            throw new UncheckedIOException(e);
        }
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(plain, 0, AFTER_HEADER);
        for (final Chunk chunk : chunks) {
            final byte[] type = chunk.type().getBytes(StandardCharsets.US_ASCII);
            final CRC32 crc = new CRC32();
            crc.update(type);
            crc.update(chunk.data());
            out.writeBytes(ByteBuffer.allocate(4).putInt(chunk.data().length).array());
            out.writeBytes(type);
            out.writeBytes(chunk.data());
            out.writeBytes(ByteBuffer.allocate(4).putInt((int) crc.getValue()).array());
        }
        out.write(plain, AFTER_HEADER, plain.length - AFTER_HEADER);
        return out.toByteArray();
    }

    /** tIME: the last modification of the image in UTC. */
    public static Chunk time(final LocalDateTime utc) {
        return new Chunk("tIME", ByteBuffer.allocate(7).putShort((short) utc.getYear())
                .put((byte) utc.getMonthValue()).put((byte) utc.getDayOfMonth())
                .put((byte) utc.getHour()).put((byte) utc.getMinute()).put((byte) utc.getSecond()).array());
    }

    /** tEXt: a Latin-1 keyword and value, e.g. "Creation Time". */
    public static Chunk text(final String keyword, final String value) {
        final ByteArrayOutputStream data = new ByteArrayOutputStream();
        data.writeBytes(keyword.getBytes(StandardCharsets.ISO_8859_1));
        data.write(0);
        data.writeBytes(value.getBytes(StandardCharsets.ISO_8859_1));
        return new Chunk("tEXt", data.toByteArray());
    }

    /** iTXt holding an uncompressed XMP packet with the given {@code rdf:Description} attributes. */
    public static Chunk xmp(final String attributes) {
        final ByteArrayOutputStream data = new ByteArrayOutputStream();
        data.writeBytes("XML:com.adobe.xmp".getBytes(StandardCharsets.ISO_8859_1));
        // Keyword end, compression flag and method, empty language tag and translated keyword.
        data.writeBytes(new byte[5]);
        data.writeBytes(TestExif.xmpPacket(attributes).getBytes(StandardCharsets.UTF_8));
        return new Chunk("iTXt", data.toByteArray());
    }
}
