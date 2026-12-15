package dev.physicalcamera;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Comparator;
import java.util.List;

/** Little-endian TIFF fields shared by the DNG header and PNG eXIf chunk. */
final class TiffDirectory {
    static final int FIRST_IFD = 8;
    static final int EXIF_IFD_POINTER = 34665;

    record Tag(int id, int type, int count, byte[] data) {}

    private TiffDirectory() {}

    static ByteBuffer header(int length) {
        return buffer(length).put((byte)'I').put((byte)'I').putShort((short)42).putInt(FIRST_IFD);
    }

    static int end(int offset, List<Tag> tags) {
        int result = valuesOffset(offset,tags);
        for (Tag tag : tags) {
            if (tag.data().length > 4) result += alignedLength(tag);
        }
        return result;
    }

    static void write(ByteBuffer header, int offset, List<Tag> tags) {
        int extra = valuesOffset(offset,tags);
        header.position(offset).putShort((short)tags.size());
        for (Tag tag : tags.stream().sorted(Comparator.comparingInt(Tag::id)).toList()) {
            header.putShort((short)tag.id()).putShort((short)tag.type()).putInt(tag.count());
            byte[] value = tag.data();
            if (value.length <= 4) {
                header.put(value).position(header.position()+4-value.length);
            } else {
                header.putInt(extra);
                System.arraycopy(value,0,header.array(),extra,value.length);
                extra += alignedLength(tag);
            }
        }
        header.putInt(0);
    }

    private static int valuesOffset(int offset,List<Tag> tags) { return offset+2+12*tags.size()+4; }
    private static int alignedLength(Tag tag) { return (tag.data().length+1)&~1; }

    static Tag ascii(int id,String value) {
        byte[] data = (value+"\0").getBytes(StandardCharsets.US_ASCII);
        return new Tag(id,2,data.length,data);
    }

    static Tag bytes(int id,int... values) {
        byte[] data = new byte[values.length];
        for (int i=0; i<values.length; i++) data[i]=(byte)values[i];
        return new Tag(id,1,values.length,data);
    }

    static Tag undefined(int id,byte[] data) { return new Tag(id,7,data.length,data); }

    static Tag shorts(int id,int... values) {
        var data = buffer(2*values.length);
        for (int value : values) data.putShort((short)value);
        return new Tag(id,3,values.length,data.array());
    }

    static Tag longs(int id,int... values) {
        var data = buffer(4*values.length);
        for (int value : values) data.putInt(value);
        return new Tag(id,4,values.length,data.array());
    }

    static Tag rational(int id,long numerator,long denominator) {
        return new Tag(id,5,1,buffer(8).putInt((int)numerator).putInt((int)denominator).array());
    }

    static Tag rationals(int id,boolean signed,int... numerators) {
        var data = buffer(8*numerators.length);
        for (int value : numerators) data.putInt(value).putInt(100000);
        return new Tag(id,signed?10:5,numerators.length,data.array());
    }

    private static ByteBuffer buffer(int size) { return ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN); }
}
