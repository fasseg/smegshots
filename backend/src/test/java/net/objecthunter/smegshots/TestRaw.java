package net.objecthunter.smegshots;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

/** Builds minimal RAW containers around a JPEG, laid out like real camera files. */
public final class TestRaw {

    private TestRaw() {
    }

    /**
     * NEF-like little-endian TIFF: IFD0 carries the orientation and points via SubIFDs to an IFD whose
     * JPEGInterchangeFormat tags hold the preview, as Nikon cameras write it.
     */
    public static byte[] nef(final byte[] jpeg, final int orientation) {
        final int ifd0 = 8;
        final int ifd0Size = 2 + 2 * 12 + 4;
        final int subIfd = ifd0 + ifd0Size;
        final int subIfdSize = 2 + 2 * 12 + 4;
        final int data = subIfd + subIfdSize;
        final ByteBuffer b = ByteBuffer.allocate(data + jpeg.length).order(ByteOrder.LITTLE_ENDIAN);
        b.put("II".getBytes(StandardCharsets.US_ASCII)).putShort((short) 42).putInt(ifd0);
        b.putShort((short) 2);
        entry(b, 0x0112, 3, 1, orientation);
        entry(b, 0x014A, 4, 1, subIfd);
        b.putInt(0);
        b.putShort((short) 2);
        entry(b, 0x0201, 4, 1, data);
        entry(b, 0x0202, 4, 1, jpeg.length);
        b.putInt(0);
        b.put(jpeg);
        return b.array();
    }

    /** Fuji RAF: fixed header with the big-endian JPEG offset at byte 84 and its length at byte 88. */
    public static byte[] raf(final byte[] jpeg) {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        final ByteBuffer header = ByteBuffer.allocate(160).order(ByteOrder.BIG_ENDIAN);
        header.put("FUJIFILMCCD-RAW 0201FF383501".getBytes(StandardCharsets.US_ASCII));
        header.putInt(84, 160);
        header.putInt(88, jpeg.length);
        out.writeBytes(header.array());
        out.writeBytes(jpeg);
        return out.toByteArray();
    }

    private static void entry(final ByteBuffer b, final int tag, final int type, final int count, final int value) {
        b.putShort((short) tag).putShort((short) type).putInt(count);
        if (type == 3) {
            b.putShort((short) value).putShort((short) 0);
        } else {
            b.putInt(value);
        }
    }
}
