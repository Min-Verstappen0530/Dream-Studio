package dev.physicalcamera;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Camera metadata for the files Dream Studio exports.
 *
 * <p>The same values feed two containers: the DNG's Exif IFD and the PNG's eXIf chunk. Both are
 * plain TIFF structures, so the tags are described once here and laid out by {@link #buildIfd}
 * using absolute file offsets. Nothing in this class touches Minecraft, which keeps it testable
 * outside the game.
 */
final class PhotoExif {
    static final int BYTE = 1, ASCII = 2, SHORT = 3, LONG = 4, RATIONAL = 5, SRATIONAL = 10;

    /** Tag holding the offset of the Exif sub-IFD inside IFD0. */
    static final int EXIF_IFD_POINTER = 34665;

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss");
    private static final String SOFTWARE = "Dream Studio";

    /** One TIFF directory entry. {@code data} already holds the value in little-endian order. */
    record Tag(int id, int type, int count, byte[] data) {}

    private final String make, model;
    private String lens = "", lensMake = "";
    private double maxAperture, lensMinFocal, lensMaxFocal, lensMinNumber, lensMaxNumber;
    private LocalDateTime captured = LocalDateTime.now();
    private double seconds = 1/60.0, fNumber, biasEv, focal, distance = Double.NaN;
    private int iso = 100, focal35, width, height;
    private int program = 1, metering = 5, exposureMode = 1;

    PhotoExif(String make, String model) {
        this.make = make;
        this.model = model;
    }

    PhotoExif lens(String model) { return lens(model,""); }

    PhotoExif lens(String model, String maker) {
        lens = model == null ? "" : model;
        lensMake = maker == null ? "" : maker;
        return this;
    }

    /** Wide-open aperture at the current focal length, for the EXIF {@code MaxApertureValue} tag. */
    PhotoExif maxAperture(double fNumber) {
        if (fNumber > 0) maxAperture = fNumber;
        return this;
    }

    /** Zoom range and the widest stops at each end, for the EXIF {@code LensSpecification} tag. */
    PhotoExif lensSpecification(double minFocal, double maxFocal, double minNumber, double maxNumber) {
        if (minFocal > 0 && maxFocal > 0 && minNumber > 0 && maxNumber > 0) {
            lensMinFocal = minFocal;
            lensMaxFocal = maxFocal;
            lensMinNumber = minNumber;
            lensMaxNumber = maxNumber;
        }
        return this;
    }
    PhotoExif captured(LocalDateTime time) { if (time != null) captured = time; return this; }
    PhotoExif pixels(int width, int height) { this.width = width; this.height = height; return this; }
    PhotoExif program(int exifProgram) { program = exifProgram; return this; }
    PhotoExif metering(int exifMetering) { metering = exifMetering; return this; }
    PhotoExif exposureMode(int exifExposureMode) { exposureMode = exifExposureMode; return this; }
    PhotoExif bias(double ev) { biasEv = ev; return this; }

    PhotoExif exposure(double seconds, double fNumber, int iso) {
        if (seconds > 0) this.seconds = seconds;
        if (fNumber > 0) this.fNumber = fNumber;
        if (iso > 0) this.iso = iso;
        return this;
    }

    PhotoExif focal(double millimetres, int millimetres35) {
        if (millimetres > 0) focal = millimetres;
        if (millimetres35 > 0) focal35 = millimetres35;
        return this;
    }

    PhotoExif subjectDistance(double metres) { distance = metres; return this; }

    // ------------------------------------------------------------------ directories

    /**
     * Tags the DNG's IFD0 is missing. Its existing make, model and orientation entries are left
     * untouched so the raw keeps whatever the reader already accepted.
     */
    List<Tag> ifd0Extras() {
        List<Tag> tags = new ArrayList<>(7);
        tags.add(rational(282, fraction(72, 1)));
        tags.add(rational(283, fraction(72, 1)));
        tags.add(shorts(296, 2));
        tags.add(ascii(305, SOFTWARE));
        tags.add(ascii(306, captured.format(TIME)));
        tags.add(blob(700, xmp().getBytes(StandardCharsets.UTF_8)));
        return tags;
    }

    /**
     * Adobe stores and reads the lens identity through XMP rather than through the EXIF tags, so
     * the packet below is what makes Camera Raw name the lens and match a profile.
     */
    String xmp() {
        StringBuilder xml = new StringBuilder(1024);
        xml.append("<?xpacket begin=\"\uFEFF\" id=\"W5M0MpCehiHzreSzNTczkc9d\"?>\n");
        xml.append("<x:xmpmeta xmlns:x=\"adobe:ns:meta/\" x:xmptk=\"").append(SOFTWARE).append("\">\n");
        xml.append(" <rdf:RDF xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\">\n");
        xml.append("  <rdf:Description rdf:about=\"\"");
        xml.append("\n    xmlns:tiff=\"http://ns.adobe.com/tiff/1.0/\"");
        xml.append("\n    xmlns:exif=\"http://ns.adobe.com/exif/1.0/\"");
        xml.append("\n    xmlns:aux=\"http://ns.adobe.com/exif/1.0/aux/\"");
        xml.append("\n    xmlns:exifEX=\"http://cipa.jp/exif/1.0/\"");
        xml.append("\n    xmlns:xmp=\"http://ns.adobe.com/xap/1.0/\"");
        xml.append("\n   tiff:Make=\"").append(escape(make)).append("\"");
        xml.append("\n   tiff:Model=\"").append(escape(model)).append("\"");
        xml.append("\n   tiff:Orientation=\"1\"");
        xml.append("\n   xmp:CreatorTool=\"").append(SOFTWARE).append("\"");
        xml.append("\n   xmp:CreateDate=\"").append(xmpTime()).append("\"");
        xml.append("\n   exif:DateTimeOriginal=\"").append(xmpTime()).append("\"");
        xml.append("\n   exif:ExposureTime=\"").append(xmpRational(exposureFraction())).append("\"");
        xml.append("\n   exif:ISOSpeedRatings=\"").append(iso).append("\"");
        xml.append("\n   exif:ExposureBiasValue=\"").append(xmpSigned(biasEv, 1000)).append("\"");
        if (fNumber > 0) {
            xml.append("\n   exif:FNumber=\"").append(xmpRational(apertureFraction())).append("\"");
        }
        if (focal > 0) {
            xml.append("\n   exif:FocalLength=\"").append(xmpRational(fraction(focal, 10))).append("\"");
            xml.append("\n   exif:FocalLengthIn35mmFilm=\"").append(focal35).append("\"");
        }
        if (!lens.isEmpty()) {
            xml.append("\n   aux:Lens=\"").append(escape(lens)).append("\"");
        }
        if (!lensMake.isEmpty()) {
            xml.append("\n   aux:LensMake=\"").append(escape(lensMake)).append("\"");
            xml.append("\n   exifEX:LensMake=\"").append(escape(lensMake)).append("\"");
        }
        if (!lens.isEmpty()) {
            xml.append("\n   exifEX:LensModel=\"").append(escape(lens)).append("\"");
        }
        if (lensMinNumber > 0) {
            xml.append("\n   aux:LensInfo=\"").append(lensInfoText()).append("\"");
            xml.append("\n   exifEX:LensSpecification=\"").append(lensSpecText()).append("\"");
        }
        xml.append("/>\n");
        xml.append(" </rdf:RDF>\n");
        xml.append("</x:xmpmeta>\n");
        xml.append("<?xpacket end=\"w\"?>");
        return xml.toString();
    }

    private String lensInfoText() {
        // Adobe's aux:LensInfo reads like "24-120mm f/4" or "35-100mm f/2.8-4".
        StringBuilder text = new StringBuilder();
        text.append(number(lensMinFocal));
        if (lensMaxFocal != lensMinFocal) text.append('-').append(number(lensMaxFocal));
        text.append("mm f/").append(number(lensMinNumber));
        if (lensMaxNumber != lensMinNumber) text.append('-').append(number(lensMaxNumber));
        return text.toString();
    }

    private String lensSpecText() {
        StringBuilder text = new StringBuilder();
        text.append(xmpRational(fraction(lensMinFocal, 100))).append(' ')
            .append(xmpRational(fraction(lensMaxFocal, 100))).append(' ')
            .append(xmpRational(fraction(lensMinNumber, 100))).append(' ')
            .append(xmpRational(fraction(lensMaxNumber, 100)));
        return text.toString();
    }

    private String xmpTime() { return captured.format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss")); }

    private static String number(double value) {
        return value == Math.rint(value) ? String.valueOf((long)value) : String.valueOf(value);
    }

    private static String xmpRational(int[] value) { return value[0] + "/" + value[1]; }

    private static String xmpSigned(double value, int denominator) {
        return Math.round(value*denominator) + "/" + denominator;
    }

    private static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    List<Tag> exifIfd() {
        List<Tag> tags = new ArrayList<>(18);
        tags.add(ascii(36864, "0232"));
        tags.add(rational(33434, exposureFraction()));
        tags.add(shorts(34850, program));
        tags.add(shorts(34855, iso));
        tags.add(ascii(36867, captured.format(TIME)));
        tags.add(ascii(36868, captured.format(TIME)));
        tags.add(srational(37377, fraction(-Math.log(seconds)/Math.log(2), 1000)));
        tags.add(srational(37380, fraction(biasEv, 1000)));
        tags.add(shorts(37383, metering));
        tags.add(longs(40962, width));
        tags.add(longs(40963, height));
        tags.add(shorts(41986, exposureMode));
        tags.add(shorts(41987, 0));
        // An open mount has no aperture or focal length, so those tags are left out entirely.
        if (fNumber > 0) {
            tags.add(rational(33437, apertureFraction()));
            tags.add(rational(37378, fraction(2*Math.log(fNumber)/Math.log(2), 1000)));
        }
        if (focal > 0) {
            tags.add(rational(37386, fraction(focal, 10)));
            tags.add(shorts(41989, focal35));
        }
        if (Double.isFinite(distance) && distance > 0) {
            tags.add(rational(37382, fraction(distance, 100)));
        }
        // Lens identity: Windows and Photoshop surface these as the "lens" fields.
        if (!lens.isEmpty()) {
            tags.add(ascii(42036, lens));
        }
        if (!lensMake.isEmpty()) {
            tags.add(ascii(42035, lensMake));
        }
        if (maxAperture > 0) {
            tags.add(rational(37381, fraction(2*Math.log(maxAperture)/Math.log(2), 1000)));
        }
        if (lensMinNumber > 0) {
            // Four RATIONALs: min focal, max focal, widest stop at each end.
            ByteBuffer spec = buffer(32);
            for (int[] value : new int[][]{fraction(lensMinFocal, 100), fraction(lensMaxFocal, 100),
                    fraction(lensMinNumber, 100), fraction(lensMaxNumber, 100)}) {
                spec.putInt(value[0]).putInt(value[1]);
            }
            tags.add(new Tag(42034, RATIONAL, 4, spec.array()));
        }
        // Plain defaults that are true of every capture here, and that viewers expect to exist.
        tags.add(shorts(37384, 0));
        tags.add(shorts(37385, 0));
        tags.add(rational(41988, new int[]{1, 1}));
        tags.add(shorts(41992, 0));
        tags.add(shorts(41993, 0));
        tags.add(shorts(41994, 0));
        tags.sort(Comparator.comparingInt(Tag::id));
        return tags;
    }

    /** Complete EXIF payload for a PNG {@code eXIf} chunk: TIFF header, IFD0 and the Exif sub-IFD. */
    byte[] standalone() {
        List<Tag> ifd0 = new ArrayList<>(10);
        ifd0.add(ascii(271, make));
        ifd0.add(ascii(272, model));
        ifd0.add(shorts(274, 1));
        ifd0.addAll(ifd0Extras());
        ifd0.add(longs(EXIF_IFD_POINTER, 0));
        ifd0.sort(Comparator.comparingInt(Tag::id));
        int exifOffset = 8 + ifdSize(ifd0);
        byte[] directory = buildIfd(pointingAt(ifd0, exifOffset), 8);
        byte[] exif = buildIfd(exifIfd(), exifOffset);
        ByteBuffer out = ByteBuffer.allocate(8 + directory.length + exif.length).order(ByteOrder.LITTLE_ENDIAN);
        out.put((byte)'I').put((byte)'I').putShort((short)42).putInt(8);
        out.put(directory).put(exif);
        return out.array();
    }

    static List<Tag> pointingAt(List<Tag> tags, int offset) {
        List<Tag> copy = new ArrayList<>(tags.size());
        for (Tag tag : tags) {
            copy.add(tag.id() == EXIF_IFD_POINTER ? longs(EXIF_IFD_POINTER, offset) : tag);
        }
        return copy;
    }

    // ------------------------------------------------------------------ layout

    static int ifdSize(List<Tag> tags) {
        int size = 2 + 12*tags.size() + 4;
        for (Tag tag : tags) {
            if (tag.data().length > 4) size += (tag.data().length+1) & ~1;
        }
        return size;
    }

    /**
     * Serialises one IFD whose entries start at the absolute file offset {@code baseOffset}. Values
     * wider than four bytes follow the directory, so the caller must place the returned block there.
     */
    static byte[] buildIfd(List<Tag> tags, int baseOffset) {
        ByteBuffer out = ByteBuffer.allocate(ifdSize(tags)).order(ByteOrder.LITTLE_ENDIAN);
        int extras = baseOffset + 2 + 12*tags.size() + 4;
        out.putShort((short)tags.size());
        int cursor = extras;
        for (Tag tag : tags) {
            out.putShort((short)tag.id()).putShort((short)tag.type()).putInt(tag.count());
            if (tag.data().length <= 4) {
                out.put(tag.data());
                out.position(out.position()+4-tag.data().length);
            } else {
                out.putInt(cursor);
                cursor += (tag.data().length+1) & ~1;
            }
        }
        out.putInt(0);
        cursor = extras;
        for (Tag tag : tags) {
            if (tag.data().length > 4) {
                out.position(cursor-baseOffset);
                out.put(tag.data());
                cursor += (tag.data().length+1) & ~1;
            }
        }
        return out.array();
    }

    // ------------------------------------------------------------------ values

    private int[] exposureFraction() {
        if (seconds < 1) {
            double inverse = 1/seconds;
            long rounded = Math.round(inverse);
            if (rounded > 1 && Math.abs(inverse-rounded) < .01*inverse) {
                return new int[]{1, (int)rounded};
            }
        }
        return fraction(seconds, 10000);
    }

    private int[] apertureFraction() {
        return fNumber < 1 ? fraction(fNumber, 100) : fraction(fNumber, 10);
    }

    static int[] fraction(double value, int denominator) {
        return new int[]{(int)Math.round(value*denominator), denominator};
    }

    // ------------------------------------------------------------------ tag builders

    static Tag ascii(int id, String value) {
        byte[] data = (value+"\0").getBytes(StandardCharsets.US_ASCII);
        return new Tag(id, ASCII, data.length, data);
    }

    /** Undefined blob, used for the XMP packet in tag 700. */
    static Tag blob(int id, byte[] data) {
        return new Tag(id, BYTE, data.length, data);
    }

    static Tag bytes(int id, int... values) {
        byte[] data = new byte[values.length];
        for (int i = 0; i < values.length; i++) data[i] = (byte)values[i];
        return new Tag(id, BYTE, values.length, data);
    }

    static Tag shorts(int id, int... values) {
        ByteBuffer data = buffer(2*values.length);
        for (int value : values) data.putShort((short)value);
        return new Tag(id, SHORT, values.length, data.array());
    }

    static Tag longs(int id, int... values) {
        ByteBuffer data = buffer(4*values.length);
        for (int value : values) data.putInt(value);
        return new Tag(id, LONG, values.length, data.array());
    }

    static Tag rational(int id, int[] value) {
        ByteBuffer data = buffer(8);
        data.putInt(value[0]).putInt(value[1]);
        return new Tag(id, RATIONAL, 1, data.array());
    }

    static Tag srational(int id, int[] value) {
        ByteBuffer data = buffer(8);
        data.putInt(value[0]).putInt(value[1]);
        return new Tag(id, SRATIONAL, 1, data.array());
    }

    /** Fixed-point rationals over a denominator of 100000, as the DNG tags expect. */
    static Tag rationals(int id, boolean signed, int... numerators) {
        ByteBuffer data = buffer(8*numerators.length);
        for (int value : numerators) data.putInt(value).putInt(100000);
        return new Tag(id,signed ? SRATIONAL : RATIONAL,numerators.length,data.array());
    }

    private static ByteBuffer buffer(int capacity) {
        return ByteBuffer.allocate(capacity).order(ByteOrder.LITTLE_ENDIAN);
    }
}
