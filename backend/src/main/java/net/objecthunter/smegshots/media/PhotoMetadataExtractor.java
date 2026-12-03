package net.objecthunter.smegshots.media;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Date;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.drew.imaging.ImageMetadataReader;
import com.drew.imaging.ImageProcessingException;
import com.drew.lang.GeoLocation;
import com.drew.lang.KeyValuePair;
import com.drew.metadata.Directory;
import com.drew.metadata.Metadata;
import com.drew.metadata.MetadataException;
import com.drew.metadata.exif.ExifDirectoryBase;
import com.drew.metadata.exif.ExifIFD0Directory;
import com.drew.metadata.exif.ExifSubIFDDirectory;
import com.drew.metadata.exif.GpsDirectory;
import com.drew.metadata.exif.makernotes.NikonType2MakernoteDirectory;
import com.drew.metadata.iptc.IptcDirectory;
import com.drew.metadata.jpeg.JpegDirectory;
import com.drew.metadata.png.PngDirectory;
import com.drew.metadata.xmp.XmpDirectory;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class PhotoMetadataExtractor {

    private final RawPreviewExtractor rawPreviews;
    private final Clock clock;

    public PhotoMetadataExtractor(final RawPreviewExtractor rawPreviews, final Clock clock) {
        this.rawPreviews = rawPreviews;
        this.clock = clock;
    }

    /** EXIF orientation 1 to 8; 1 when absent or unreadable. */
    public int orientation(final Path file) {
        try {
            final ExifIFD0Directory ifd0 = ImageMetadataReader.readMetadata(file.toFile()).getFirstDirectoryOfType(ExifIFD0Directory.class);
            if (ifd0 != null && ifd0.containsTag(ExifDirectoryBase.TAG_ORIENTATION)) {
                return ifd0.getInt(ExifDirectoryBase.TAG_ORIENTATION);
            }
        } catch (final ImageProcessingException | IOException | MetadataException e) {
            log.debug("No orientation in {}: {}", file.getFileName(), e.getMessage());
        }
        return 1;
    }

    private static final Logger log = LoggerFactory.getLogger(PhotoMetadataExtractor.class);
    private static final List<String> XMP_DATE_PROPERTIES = List.of("exif:DateTimeOriginal", "xmp:CreateDate", "photoshop:DateCreated");
    // The XMP library reports exif:DateTimeDigitized as xmp:CreateDate and tiff:DateTime as xmp:ModifyDate.
    private static final List<String> XMP_MODIFIED = List.of("xmp:ModifyDate");
    private static final List<String> XMP_METADATA_DATE = List.of("xmp:MetadataDate");
    private static final String PNG_CREATION_TIME = "Creation Time";
    private static final int MAX_TEXT_LENGTH = 64;
    private static final String XMP_RATING = "xmp:Rating";
    /** Rating in IFD0 as Windows writes it; XMP is what most photo tools write. */
    private static final int TAG_EXIF_RATING = 0x4746;
    static final int MAX_RATING = 5;

    /** Only the embedded capture date; empty when the file has none or cannot be read. */
    public Optional<CaptureDates.Parsed> captureDate(final Path file) {
        return Optional.ofNullable(embeddedDates(file).capture());
    }

    /** The embedded capture date and the weaker fallback date; both null when the file has none or cannot be read. */
    public CaptureDates.Embedded embeddedDates(final Path file) {
        try {
            final Metadata metadata = ImageMetadataReader.readMetadata(file.toFile());
            final LocalDateTime now = LocalDateTime.now(clock);
            return new CaptureDates.Embedded(embeddedDate(metadata, now).orElse(null), fallbackDate(metadata, now).orElse(null));
        } catch (final ImageProcessingException | IOException e) {
            log.debug("No usable metadata in {}: {}", file.getFileName(), e.getMessage());
            return CaptureDates.Embedded.NONE;
        }
    }

    public ExtractedPhotoMetadata extract(final Path file) {
        return extract(file, RawFormats.isRaw(file));
    }

    /** {@code raw} tells whether the content is a camera RAW file when the path's extension cannot (upload temp files). */
    public ExtractedPhotoMetadata extract(final Path file, final boolean raw) {
        Integer width = null;
        Integer height = null;
        int orientation = 1;
        String make = null;
        String model = null;
        Double latitude = null;
        Double longitude = null;
        LocalDateTime takenAtLocal = null;
        ZoneOffset offset = null;
        CaptureDates.Fallback fallbackDate = null;
        int rating = 0;
        try {
            final Metadata metadata = ImageMetadataReader.readMetadata(file.toFile());
            rating = embeddedRating(metadata);
            final ExifIFD0Directory ifd0 = metadata.getFirstDirectoryOfType(ExifIFD0Directory.class);
            if (ifd0 != null) {
                make = text(ifd0.getString(ExifDirectoryBase.TAG_MAKE));
                model = text(ifd0.getString(ExifDirectoryBase.TAG_MODEL));
                if (ifd0.containsTag(ExifDirectoryBase.TAG_ORIENTATION)) {
                    orientation = ifd0.getInt(ExifDirectoryBase.TAG_ORIENTATION);
                }
            }
            final LocalDateTime now = LocalDateTime.now(clock);
            final Optional<CaptureDates.Parsed> date = embeddedDate(metadata, now);
            if (date.isPresent()) {
                takenAtLocal = date.get().local();
                offset = date.get().offset();
            }
            fallbackDate = fallbackDate(metadata, now).orElse(null);
            final ExifSubIFDDirectory sub = metadata.getFirstDirectoryOfType(ExifSubIFDDirectory.class);
            if (sub != null) {
                if (raw && sub.containsTag(ExifDirectoryBase.TAG_EXIF_IMAGE_WIDTH)
                        && sub.containsTag(ExifDirectoryBase.TAG_EXIF_IMAGE_HEIGHT)) {
                    width = sub.getInt(ExifDirectoryBase.TAG_EXIF_IMAGE_WIDTH);
                    height = sub.getInt(ExifDirectoryBase.TAG_EXIF_IMAGE_HEIGHT);
                }
            }
            final JpegDirectory jpeg = metadata.getFirstDirectoryOfType(JpegDirectory.class);
            if (jpeg != null) {
                width = jpeg.getImageWidth();
                height = jpeg.getImageHeight();
            }
            final GpsDirectory gps = metadata.getFirstDirectoryOfType(GpsDirectory.class);
            if (gps != null) {
                final GeoLocation location = gps.getGeoLocation();
                if (location != null && !location.isZero()) {
                    latitude = location.getLatitude();
                    longitude = location.getLongitude();
                }
            }
        } catch (final ImageProcessingException | IOException | MetadataException e) {
            log.debug("No usable metadata in {}: {}", file.getFileName(), e.getMessage());
        }
        if ((width == null || height == null) && raw) {
            // IFD0 of a RAW file usually describes a tiny thumbnail; the embedded preview is the better guess.
            final Optional<RawPreviewExtractor.Preview> preview = rawPreviews.extract(file, 64);
            if (preview.isPresent()) {
                width = preview.get().fullWidth();
                height = preview.get().fullHeight();
            }
        } else if (width == null || height == null) {
            final int[] dimensions = readDimensions(file);
            if (dimensions != null) {
                width = dimensions[0];
                height = dimensions[1];
            }
        }
        if (orientation >= 5 && orientation <= 8 && width != null) {
            final Integer swap = width;
            width = height;
            height = swap;
        }
        return ExtractedPhotoMetadata.builder()
                .width(width)
                .height(height)
                .cameraMake(make)
                .cameraModel(model)
                .latitude(latitude)
                .longitude(longitude)
                .takenAtLocal(takenAtLocal)
                .takenAtOffset(offset)
                .fallbackDate(fallbackDate)
                .rating(rating)
                .build();
    }

    /**
     * The rating stored in the file, 0 to {@value #MAX_RATING} stars: XMP {@code xmp:Rating} first, then the EXIF
     * Rating tag. 0 when there is none, it is unreadable or it marks the photo as rejected (-1).
     */
    static int embeddedRating(final Metadata metadata) {
        for (final XmpDirectory xmp : metadata.getDirectoriesOfType(XmpDirectory.class)) {
            final Optional<Integer> rating = rating(xmp.getXmpProperties().get(XMP_RATING));
            if (rating.isPresent()) {
                return rating.get();
            }
        }
        for (final ExifIFD0Directory ifd0 : metadata.getDirectoriesOfType(ExifIFD0Directory.class)) {
            final Optional<Integer> rating = rating(ifd0.getString(TAG_EXIF_RATING));
            if (rating.isPresent()) {
                return rating.get();
            }
        }
        return 0;
    }

    /** Stars from a rating value such as "4" or "4.0"; empty when it is not a number. */
    private static Optional<Integer> rating(final String value) {
        if (value == null || value.isBlank()) {
            return Optional.empty();
        }
        try {
            final double stars = Double.parseDouble(value.strip());
            if (Double.isNaN(stars)) {
                return Optional.empty();
            }
            return Optional.of((int) Math.max(0, Math.min(MAX_RATING, Math.round(stars))));
        } catch (final NumberFormatException e) {
            return Optional.empty();
        }
    }

    private static int[] readDimensions(final Path file) {
        try (ImageInputStream input = ImageIO.createImageInputStream(file.toFile())) {
            if (input == null) {
                return null;
            }
            final Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) {
                return null;
            }
            final ImageReader reader = readers.next();
            try {
                reader.setInput(input);
                return new int[] {reader.getWidth(0), reader.getHeight(0)};
            } finally {
                reader.dispose();
            }
        } catch (final IOException | RuntimeException e) {
            log.debug("Cannot read dimensions of {}: {}", file.getFileName(), e.getMessage());
            return null;
        }
    }

    /**
     * Capture time in this order: DateTimeOriginal (every EXIF sub IFD, then IFD0), DateTimeDigitized, IFD0 DateTime,
     * then XMP. EXIF values take the matching SubSecTime and OffsetTime tags, else the Nikon World Time offset.
     */
    static Optional<CaptureDates.Parsed> embeddedDate(final Metadata metadata, final LocalDateTime now) {
        final List<ExifDirectoryBase> subFirst = new ArrayList<>();
        final List<ExifDirectoryBase> ifd0First = new ArrayList<>();
        final List<ExifDirectoryBase> others = new ArrayList<>();
        subFirst.addAll(metadata.getDirectoriesOfType(ExifSubIFDDirectory.class));
        ifd0First.addAll(metadata.getDirectoriesOfType(ExifIFD0Directory.class));
        for (final Directory directory : metadata.getDirectories()) {
            if (directory instanceof final ExifDirectoryBase exif
                    && !(directory instanceof ExifSubIFDDirectory) && !(directory instanceof ExifIFD0Directory)) {
                others.add(exif);
            }
        }
        final List<ExifDirectoryBase> subs = new ArrayList<>(subFirst);
        subFirst.addAll(ifd0First);
        subFirst.addAll(others);
        ifd0First.addAll(others);
        ifd0First.addAll(subs);
        final Optional<CaptureDates.Parsed> exif = exifDate(subFirst, ExifDirectoryBase.TAG_DATETIME_ORIGINAL,
                ExifDirectoryBase.TAG_SUBSECOND_TIME_ORIGINAL, ExifDirectoryBase.TAG_TIME_ZONE_ORIGINAL, now)
                .or(() -> exifDate(subFirst, ExifDirectoryBase.TAG_DATETIME_DIGITIZED,
                        ExifDirectoryBase.TAG_SUBSECOND_TIME_DIGITIZED, ExifDirectoryBase.TAG_TIME_ZONE_DIGITIZED, now))
                .or(() -> exifDate(ifd0First, ExifDirectoryBase.TAG_DATETIME,
                        ExifDirectoryBase.TAG_SUBSECOND_TIME, ExifDirectoryBase.TAG_TIME_ZONE, now));
        if (exif.isPresent()) {
            final CaptureDates.Parsed found = exif.get();
            return Optional.of(found.offset() != null
                    ? found
                    : new CaptureDates.Parsed(found.local(), nikonWorldTimeOffset(metadata).orElse(null)));
        }
        return xmpDate(metadata, XMP_DATE_PROPERTIES, now);
    }

    /**
     * A date for files that do not say when they were taken, creation dates before modification dates: GPS time, IPTC
     * creation dates, PNG "Creation Time", XMP ModifyDate (also tiff:DateTime), PNG tIME, and last XMP MetadataDate,
     * which every tag or rating edit moves.
     */
    static Optional<CaptureDates.Fallback> fallbackDate(final Metadata metadata, final LocalDateTime now) {
        return gpsDate(metadata, now)
                .or(() -> iptcDate(metadata, now).map(CaptureDates.Fallback::of))
                .or(() -> pngCreationTime(metadata, now).map(CaptureDates.Fallback::of))
                .or(() -> xmpDate(metadata, XMP_MODIFIED, now).map(CaptureDates.Fallback::of))
                .or(() -> pngModificationTime(metadata, now))
                .or(() -> xmpDate(metadata, XMP_METADATA_DATE, now).map(CaptureDates.Fallback::of));
    }

    /** GPSDateStamp with GPSTimeStamp, which are UTC. */
    private static Optional<CaptureDates.Fallback> gpsDate(final Metadata metadata, final LocalDateTime now) {
        for (final GpsDirectory gps : metadata.getDirectoriesOfType(GpsDirectory.class)) {
            final Date date = gps.getGpsDate();
            if (date != null && plausible(date.toInstant(), now)) {
                return Optional.of(CaptureDates.Fallback.at(date.toInstant()));
            }
        }
        return Optional.empty();
    }

    /** IPTC Date Created with Time Created, then the digital creation pair. */
    private static Optional<CaptureDates.Parsed> iptcDate(final Metadata metadata, final LocalDateTime now) {
        final int[][] pairs = {
            {IptcDirectory.TAG_DATE_CREATED, IptcDirectory.TAG_TIME_CREATED},
            {IptcDirectory.TAG_DIGITAL_DATE_CREATED, IptcDirectory.TAG_DIGITAL_TIME_CREATED},
        };
        for (final int[] pair : pairs) {
            for (final IptcDirectory iptc : metadata.getDirectoriesOfType(IptcDirectory.class)) {
                final Optional<CaptureDates.Parsed> parsed = CaptureDates.parseIptc(iptc.getString(pair[0]), iptc.getString(pair[1]))
                        .filter(candidate -> CaptureDates.plausible(candidate.local(), now));
                if (parsed.isPresent()) {
                    return parsed;
                }
            }
        }
        return Optional.empty();
    }

    /** The "Creation Time" keyword of a PNG text chunk (tEXt, zTXt or iTXt). */
    private static Optional<CaptureDates.Parsed> pngCreationTime(final Metadata metadata, final LocalDateTime now) {
        for (final PngDirectory png : metadata.getDirectoriesOfType(PngDirectory.class)) {
            if (!(png.getObject(PngDirectory.TAG_TEXTUAL_DATA) instanceof final List<?> pairs)) {
                continue;
            }
            for (final Object entry : pairs) {
                if (entry instanceof final KeyValuePair pair && PNG_CREATION_TIME.equalsIgnoreCase(pair.getKey())
                        && pair.getValue() != null) {
                    final Optional<CaptureDates.Parsed> parsed = CaptureDates.parseText(pair.getValue().toString())
                            .filter(candidate -> CaptureDates.plausible(candidate.local(), now));
                    if (parsed.isPresent()) {
                        return parsed;
                    }
                }
            }
        }
        return Optional.empty();
    }

    /** PNG tIME, the last modification of the image, which the format defines as UTC. */
    private static Optional<CaptureDates.Fallback> pngModificationTime(final Metadata metadata, final LocalDateTime now) {
        for (final PngDirectory png : metadata.getDirectoriesOfType(PngDirectory.class)) {
            final Optional<Instant> instant = CaptureDates.parse(png.getString(PngDirectory.TAG_LAST_MODIFICATION_TIME))
                    .map(parsed -> parsed.local().toInstant(ZoneOffset.UTC))
                    .filter(candidate -> plausible(candidate, now));
            if (instant.isPresent()) {
                return instant.map(CaptureDates.Fallback::at);
            }
        }
        return Optional.empty();
    }

    private static boolean plausible(final Instant instant, final LocalDateTime now) {
        return CaptureDates.plausible(LocalDateTime.ofInstant(instant, ZoneOffset.UTC), now);
    }

    /** First plausible {@code dateTag} in {@code directories}; sub-seconds and offset from the same directory or any other. */
    private static Optional<CaptureDates.Parsed> exifDate(
            final List<ExifDirectoryBase> directories, final int dateTag, final int subSecTag, final int offsetTag,
            final LocalDateTime now) {
        for (final ExifDirectoryBase directory : directories) {
            final Optional<CaptureDates.Parsed> parsed = CaptureDates.parse(directory.getString(dateTag))
                    .filter(candidate -> CaptureDates.plausible(candidate.local(), now));
            if (parsed.isEmpty()) {
                continue;
            }
            LocalDateTime local = parsed.get().local();
            if (local.getNano() == 0) {
                local = local.withNano(CaptureDates.subSecondNanos(firstString(directory, directories, subSecTag)));
            }
            final ZoneOffset offset = parsed.get().offset() != null
                    ? parsed.get().offset()
                    : CaptureDates.offset(firstString(directory, directories, offsetTag)).orElse(null);
            return Optional.of(new CaptureDates.Parsed(local, offset));
        }
        return Optional.empty();
    }

    private static String firstString(final ExifDirectoryBase preferred, final List<ExifDirectoryBase> all, final int tag) {
        if (preferred.containsTag(tag)) {
            return preferred.getString(tag);
        }
        for (final ExifDirectoryBase directory : all) {
            if (directory.containsTag(tag)) {
                return directory.getString(tag);
            }
        }
        return null;
    }

    /**
     * Nikon makernote World Time: int16 zone minutes, then a daylight saving byte (1 adds an hour). The makernote's
     * byte order is not exposed, so the reading that yields a real offset (|minutes| <= 14 h, multiple of 15) wins.
     */
    static Optional<ZoneOffset> nikonWorldTimeOffset(final Metadata metadata) {
        for (final NikonType2MakernoteDirectory nikon : metadata.getDirectoriesOfType(NikonType2MakernoteDirectory.class)) {
            final byte[] bytes = nikon.getByteArray(NikonType2MakernoteDirectory.TAG_WORLD_TIME);
            if (bytes == null || bytes.length < 3) {
                continue;
            }
            final int dst = bytes[2] == 1 ? 60 : 0;
            final short little = (short) ((bytes[0] & 0xFF) | (bytes[1] << 8));
            final short big = (short) ((bytes[0] << 8) | (bytes[1] & 0xFF));
            for (final int minutes : new int[] {little, big}) {
                if (Math.abs(minutes) <= 14 * 60 && minutes % 15 == 0) {
                    return Optional.of(ZoneOffset.ofTotalSeconds((minutes + dst) * 60));
                }
            }
        }
        return Optional.empty();
    }

    /** First plausible one of {@code names}, in that order, across all XMP packets. */
    private static Optional<CaptureDates.Parsed> xmpDate(final Metadata metadata, final List<String> names, final LocalDateTime now) {
        for (final String property : names) {
            for (final XmpDirectory xmp : metadata.getDirectoriesOfType(XmpDirectory.class)) {
                final Map<String, String> properties = xmp.getXmpProperties();
                final Optional<CaptureDates.Parsed> parsed = CaptureDates.parse(properties.get(property))
                        .filter(candidate -> CaptureDates.plausible(candidate.local(), now));
                if (parsed.isPresent()) {
                    return parsed;
                }
            }
        }
        return Optional.empty();
    }

    private static String text(final String value) {
        if (value == null) {
            return null;
        }
        final String stripped = value.strip();
        if (stripped.isEmpty()) {
            return null;
        }
        return stripped.length() > MAX_TEXT_LENGTH ? stripped.substring(0, MAX_TEXT_LENGTH) : stripped;
    }
}
