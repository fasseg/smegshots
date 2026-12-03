package net.objecthunter.smegshots;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Hand-built little-endian TIFF/EXIF structures for metadata tests. */
public final class TestExif {

    public static final int MAKE = 0x010F;
    public static final int DATE_TIME = 0x0132;
    public static final int SUB_IFDS = 0x014A;
    public static final int NEW_SUBFILE_TYPE = 0x00FE;
    public static final int RATING = 0x4746;
    public static final int EXIF_IFD = 0x8769;
    public static final int GPS_IFD = 0x8825;
    public static final int GPS_LATITUDE_REF = 0x0001;
    public static final int GPS_LATITUDE = 0x0002;
    public static final int GPS_LONGITUDE_REF = 0x0003;
    public static final int GPS_LONGITUDE = 0x0004;
    public static final int GPS_TIME_STAMP = 0x0007;
    public static final int GPS_DATE_STAMP = 0x001D;
    public static final int IPTC_DATE_CREATED = 55;
    public static final int IPTC_TIME_CREATED = 60;
    public static final int IPTC_DIGITAL_DATE_CREATED = 62;
    public static final int IPTC_DIGITAL_TIME_CREATED = 63;
    public static final int DATE_TIME_ORIGINAL = 0x9003;
    public static final int DATE_TIME_DIGITIZED = 0x9004;
    public static final int OFFSET_TIME_ORIGINAL = 0x9011;
    public static final int SUB_SEC_TIME_ORIGINAL = 0x9291;
    public static final int MAKER_NOTE = 0x927C;

    private TestExif() {
    }

    /** One IFD; entries are written sorted by the order they were added. */
    public static final class Ifd {
        private final List<Entry> entries = new ArrayList<>();

        public Ifd ascii(final int tag, final String value) {
            final byte[] text = value.getBytes(StandardCharsets.US_ASCII);
            final byte[] data = new byte[text.length + 1];
            System.arraycopy(text, 0, data, 0, text.length);
            entries.add(new Entry(tag, 2, data.length, data, List.of()));
            return this;
        }

        public Ifd longValue(final int tag, final int value) {
            entries.add(new Entry(tag, 4, 1, ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(value).array(), List.of()));
            return this;
        }

        public Ifd shortValue(final int tag, final int value) {
            entries.add(new Entry(tag, 3, 1, ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN).putShort((short) value).array(), List.of()));
            return this;
        }

        /** Unsigned rationals, each with denominator 1. */
        public Ifd rationals(final int tag, final int... values) {
            final ByteBuffer data = ByteBuffer.allocate(8 * values.length).order(ByteOrder.LITTLE_ENDIAN);
            for (final int value : values) {
                data.putInt(value).putInt(1);
            }
            entries.add(new Entry(tag, 5, values.length, data.array(), List.of()));
            return this;
        }

        /** Unsigned rationals sharing one denominator. */
        public Ifd fractions(final int tag, final int denominator, final int... numerators) {
            final ByteBuffer data = ByteBuffer.allocate(8 * numerators.length).order(ByteOrder.LITTLE_ENDIAN);
            for (final int numerator : numerators) {
                data.putInt(numerator).putInt(denominator);
            }
            entries.add(new Entry(tag, 5, numerators.length, data.array(), List.of()));
            return this;
        }

        public Ifd undefined(final int tag, final byte[] value) {
            entries.add(new Entry(tag, 7, value.length, value, List.of()));
            return this;
        }

        /** A pointer tag (SubIFDs, ExifIFD, GPS IFD) to child IFDs written after this one. */
        public Ifd children(final int tag, final Ifd... children) {
            entries.add(new Entry(tag, 4, children.length, new byte[4 * children.length], List.of(children)));
            return this;
        }
    }

    private record Entry(int tag, int type, int count, byte[] data, List<Ifd> children) {
    }

    /** A GPS IFD holding a position, in degrees with six decimals. */
    public static Ifd gpsPosition(final double latitude, final double longitude) {
        return new Ifd()
                .ascii(GPS_LATITUDE_REF, latitude < 0 ? "S" : "N")
                .fractions(GPS_LATITUDE, 1_000_000, (int) Math.round(Math.abs(latitude) * 1_000_000), 0, 0)
                .ascii(GPS_LONGITUDE_REF, longitude < 0 ? "W" : "E")
                .fractions(GPS_LONGITUDE, 1_000_000, (int) Math.round(Math.abs(longitude) * 1_000_000), 0, 0);
    }

    /** A complete TIFF file with {@code ifd0} as its first IFD. */
    public static byte[] tiff(final Ifd ifd0) {
        final ByteBuffer b = ByteBuffer.allocate(1 << 16).order(ByteOrder.LITTLE_ENDIAN);
        b.put("II".getBytes(StandardCharsets.US_ASCII)).putShort((short) 42).putInt(8);
        write(b, ifd0);
        final byte[] out = new byte[b.position()];
        b.flip();
        b.get(out);
        return out;
    }

    /** A JPEG with {@code tiff} inserted as its EXIF APP1 segment. */
    public static byte[] jpegWithExif(final byte[] jpeg, final byte[] tiff) {
        final ByteArrayOutputStream payload = new ByteArrayOutputStream();
        payload.writeBytes("Exif\0\0".getBytes(StandardCharsets.US_ASCII));
        payload.writeBytes(tiff);
        return withApp1(jpeg, payload.toByteArray());
    }

    /** A JPEG with an XMP packet holding the given {@code rdf:Description} attributes. */
    public static byte[] jpegWithXmp(final byte[] jpeg, final String attributes) {
        final ByteArrayOutputStream payload = new ByteArrayOutputStream();
        payload.writeBytes("http://ns.adobe.com/xap/1.0/\0".getBytes(StandardCharsets.US_ASCII));
        payload.writeBytes(xmpPacket(attributes).getBytes(StandardCharsets.UTF_8));
        return withApp1(jpeg, payload.toByteArray());
    }

    /** An XMP packet holding the given {@code rdf:Description} attributes (xmp, exif, tiff and photoshop namespaces). */
    public static String xmpPacket(final String attributes) {
        return """
                <x:xmpmeta xmlns:x="adobe:ns:meta/"><rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">\
                <rdf:Description rdf:about="" xmlns:xmp="http://ns.adobe.com/xap/1.0/" \
                xmlns:exif="http://ns.adobe.com/exif/1.0/" xmlns:tiff="http://ns.adobe.com/tiff/1.0/" \
                xmlns:photoshop="http://ns.adobe.com/photoshop/1.0/" %s/>\
                </rdf:RDF></x:xmpmeta>""".formatted(attributes);
    }

    /** One IPTC application record dataset (record 2), e.g. {@link #IPTC_DATE_CREATED}. */
    public record IptcField(int dataSet, String value) {
    }

    /** A JPEG with the given IPTC datasets in a Photoshop APP13 segment. */
    public static byte[] jpegWithIptc(final byte[] jpeg, final IptcField... fields) {
        final ByteArrayOutputStream iptc = new ByteArrayOutputStream();
        for (final IptcField field : fields) {
            final byte[] value = field.value().getBytes(StandardCharsets.US_ASCII);
            iptc.write(0x1C);
            iptc.write(2);
            iptc.write(field.dataSet());
            iptc.write(value.length >> 8);
            iptc.write(value.length & 0xFF);
            iptc.writeBytes(value);
        }
        final byte[] data = iptc.toByteArray();
        final ByteArrayOutputStream payload = new ByteArrayOutputStream();
        payload.writeBytes("Photoshop 3.0\0".getBytes(StandardCharsets.US_ASCII));
        payload.writeBytes("8BIM".getBytes(StandardCharsets.US_ASCII));
        // Resource 0x0404 (IPTC-NAA) with an empty name.
        payload.writeBytes(new byte[] {0x04, 0x04, 0, 0});
        payload.writeBytes(ByteBuffer.allocate(4).putInt(data.length).array());
        payload.writeBytes(data);
        if (data.length % 2 != 0) {
            payload.write(0);
        }
        return withSegment(jpeg, 0xED, payload.toByteArray());
    }

    /** Nikon type 2 makernote holding only World Time: zone minutes (int16), DST flag, date format. */
    public static byte[] nikonWorldTime(final int zoneMinutes, final boolean dst) {
        final ByteBuffer b = ByteBuffer.allocate(10 + 8 + 2 + 12 + 4).order(ByteOrder.LITTLE_ENDIAN);
        b.put("Nikon\0".getBytes(StandardCharsets.US_ASCII)).put(new byte[] {2, 0x11, 0, 0});
        b.put("II".getBytes(StandardCharsets.US_ASCII)).putShort((short) 42).putInt(8);
        b.putShort((short) 1);
        b.putShort((short) 0x0024).putShort((short) 7).putInt(4)
                .putShort((short) zoneMinutes).put((byte) (dst ? 1 : 0)).put((byte) 2);
        b.putInt(0);
        return b.array();
    }

    private static int write(final ByteBuffer b, final Ifd ifd) {
        final int start = align(b);
        final int count = ifd.entries.size();
        b.putShort((short) count);
        final int slots = b.position();
        b.position(slots + 12 * count);
        b.putInt(0);
        for (int i = 0; i < count; i++) {
            final Entry entry = ifd.entries.get(i);
            final int slot = slots + 12 * i;
            b.putShort(slot, (short) entry.tag()).putShort(slot + 2, (short) entry.type()).putInt(slot + 4, entry.count());
            final byte[] data = entry.data();
            if (!entry.children().isEmpty()) {
                final List<Integer> offsets = new ArrayList<>();
                for (final Ifd child : entry.children()) {
                    offsets.add(write(b, child));
                }
                if (offsets.size() == 1) {
                    b.putInt(slot + 8, offsets.getFirst());
                } else {
                    final int at = align(b);
                    offsets.forEach(b::putInt);
                    b.putInt(slot + 8, at);
                }
            } else if (data.length <= 4) {
                for (int j = 0; j < data.length; j++) {
                    b.put(slot + 8 + j, data[j]);
                }
            } else {
                final int at = align(b);
                b.put(data);
                b.putInt(slot + 8, at);
            }
        }
        return start;
    }

    private static int align(final ByteBuffer b) {
        if (b.position() % 2 != 0) {
            b.put((byte) 0);
        }
        return b.position();
    }

    private static byte[] withApp1(final byte[] jpeg, final byte[] payload) {
        return withSegment(jpeg, 0xE1, payload);
    }

    private static byte[] withSegment(final byte[] jpeg, final int marker, final byte[] payload) {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(0xFF);
        out.write(0xD8);
        out.write(0xFF);
        out.write(marker);
        final int length = payload.length + 2;
        out.write(length >> 8);
        out.write(length & 0xFF);
        out.writeBytes(payload);
        out.write(jpeg, 2, jpeg.length - 2);
        return out.toByteArray();
    }
}
