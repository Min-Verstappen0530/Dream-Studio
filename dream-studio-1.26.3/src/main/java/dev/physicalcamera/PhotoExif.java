package dev.physicalcamera;

import static dev.physicalcamera.TiffDirectory.*;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

record PhotoExif(OffsetDateTime time, String artist, double seconds, int iso,
                 double aperture, double focalLength, double focusMeters) {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss",Locale.ROOT);
    private static final DateTimeFormatter MILLIS = DateTimeFormatter.ofPattern("SSS",Locale.ROOT);
    private static final DateTimeFormatter OFFSET = DateTimeFormatter.ofPattern("xxx",Locale.ROOT);
    private static final long UINT_MAX = 0xffffffffL;

    Tag artistTag() {
        if (StandardCharsets.US_ASCII.newEncoder().canEncode(artist)) return ascii(315,artist);
        // Offline profiles may use Unicode. XPAuthor preserves the original name.
        byte[] name = (artist+"\0").getBytes(StandardCharsets.UTF_16LE);
        return new Tag(40093,1,name.length,name);
    }

    List<Tag> captureTags() {
        var tags = new ArrayList<Tag>();
        tags.add(fraction(33434,seconds));
        if (aperture > 0) tags.add(fraction(33437,aperture));
        tags.add(shorts(34855,Math.min(iso,65535)));
        if (iso >= 65535) {
            tags.add(shorts(34864,3));
            tags.add(longs(34867,iso));
        }
        tags.add(undefined(36864,"0232".getBytes(StandardCharsets.US_ASCII)));
        tags.add(ascii(36867,DATE.format(time)));
        tags.add(ascii(36881,OFFSET.format(time)));
        tags.add(ascii(37521,MILLIS.format(time)));
        if (Double.isInfinite(focusMeters) && focusMeters > 0) tags.add(rational(37382,UINT_MAX,1));
        else if (focusMeters > 0) tags.add(fraction(37382,focusMeters));
        if (focalLength > 0) tags.add(fraction(37386,focalLength));
        return tags;
    }

    byte[] pngProfile() {
        var properties = captureTags();
        var main = List.of(artistTag(),longs(EXIF_IFD_POINTER,0));
        int exifOffset = end(FIRST_IFD,main);
        var tiff = header(end(exifOffset,properties));
        write(tiff,FIRST_IFD,List.of(artistTag(),longs(EXIF_IFD_POINTER,exifOffset)));
        write(tiff,exifOffset,properties);
        return tiff.array();
    }

    private static Tag fraction(int id,double value) {
        // Preserve common reciprocal shutter speeds exactly, including 1/3200 s.
        if (value < 1) {
            long divisor = Math.round(1/value);
            if (divisor <= UINT_MAX && Math.abs(value-1.0/divisor)<1e-12) return rational(id,1,divisor);
        }
        var decimal = BigDecimal.valueOf(value).setScale(6,RoundingMode.HALF_UP).stripTrailingZeros();
        int scale = Math.max(0,decimal.scale());
        long denominator = (long)Math.pow(10,scale);
        long numerator = decimal.movePointRight(scale).longValue();
        if (numerator > UINT_MAX) return rational(id,Math.min(Math.round(value),UINT_MAX),1);
        return rational(id,numerator,denominator);
    }
}
