/*
 * Copyright 2026 Rawvoid(https://github.com/rawvoid)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package io.github.rawvoid.protovia.wire;

import io.github.rawvoid.protovia.ProtoCodec;
import io.github.rawvoid.protovia.ProtoException;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.Objects;

import static io.github.rawvoid.protovia.wire.WireVarHandles.INT_LE;
import static io.github.rawvoid.protovia.wire.WireVarHandles.LONG_LE;
import static io.github.rawvoid.protovia.wire.WireVarHandles.SHORT_LE;

/**
 * Exact-size preallocated proto3 encoder. Not thread-safe.
 *
 * @author Rawvoid
 */
public final class ProtoWriter {

    private static final byte[] EMPTY = new byte[0];

    final byte[] buffer;
    private SizeCache sizes;
    int pos;

    /**
     * Creates an exact-size writer. {@link #finish()} requires that every allocated byte is written.
     *
     * @param size result of {@link ProtoCodec#computeSize}
     * @return exact-size writer
     */
    public static ProtoWriter of(int size) {
        return new ProtoWriter(size, SizeCache.NOOP);
    }

    static ProtoWriter of(int size, SizeCache sizes) {
        return new ProtoWriter(size, sizes);
    }

    private ProtoWriter(int size, SizeCache sizes) {
        if (size < 0) {
            throw new IllegalArgumentException("negative size: " + size);
        }
        this.buffer = size == 0 ? EMPTY : new byte[size];
        this.sizes = sizes != null ? sizes : SizeCache.NOOP;
    }

    int takeSizeOrNegative() {
        return sizes.takeOrNegative();
    }

    @SuppressWarnings("unchecked")
    <T> T takeObjectOrNull() {
        return (T) sizes.takeObjectOrNull();
    }

    public int position() {
        return pos;
    }

    public int capacity() {
        return buffer.length;
    }

    /**
     * Returns the exact serialized bytes. Throws if {@code computeSize} and {@code writeTo} disagree.
     *
     * @return exact serialized byte array
     */
    public byte[] finish() {
        if (pos != buffer.length) {
            throw ProtoException.encodeError("size mismatch: computed " + buffer.length + " wrote " + pos);
        }
        return buffer;
    }

    /**
     * Returns a copy of the written prefix {@code [0, position())}, or a shared empty array
     * when {@link #position()} is {@code 0}.
     *
     * @return copied wire bytes
     */
    public byte[] toByteArray() {
        return pos == 0 ? EMPTY : Arrays.copyOf(buffer, pos);
    }

    public void writeTag(int fieldNumber, int wireType) {
        writeUInt32NoTag(WireType.tag(fieldNumber, wireType));
    }

    public void writeInt32(int fieldNumber, int value) {
        writeTag(fieldNumber, WireType.VARINT);
        writeInt32NoTag(value);
    }

    public void writeUInt32(int fieldNumber, int value) {
        writeTag(fieldNumber, WireType.VARINT);
        writeUInt32NoTag(value);
    }

    public void writeSInt32(int fieldNumber, int value) {
        writeTag(fieldNumber, WireType.VARINT);
        writeUInt32NoTag(ZigZag.encode32(value));
    }

    public void writeInt64(int fieldNumber, long value) {
        writeTag(fieldNumber, WireType.VARINT);
        writeUInt64NoTag(value);
    }

    public void writeUInt64(int fieldNumber, long value) {
        writeTag(fieldNumber, WireType.VARINT);
        writeUInt64NoTag(value);
    }

    public void writeSInt64(int fieldNumber, long value) {
        writeTag(fieldNumber, WireType.VARINT);
        writeUInt64NoTag(ZigZag.encode64(value));
    }

    public void writeBool(int fieldNumber, boolean value) {
        writeTag(fieldNumber, WireType.VARINT);
        writeRawByte(value ? 1 : 0);
    }

    public void writeEnum(int fieldNumber, int number) {
        writeInt32(fieldNumber, number);
    }

    public void writeFixed32(int fieldNumber, int value) {
        writeTag(fieldNumber, WireType.I32);
        writeFixed32NoTag(value);
    }

    public void writeSFixed32(int fieldNumber, int value) {
        writeFixed32(fieldNumber, value);
    }

    public void writeFloat(int fieldNumber, float value) {
        writeFixed32(fieldNumber, Float.floatToRawIntBits(value));
    }

    public void writeFixed64(int fieldNumber, long value) {
        writeTag(fieldNumber, WireType.I64);
        writeFixed64NoTag(value);
    }

    public void writeSFixed64(int fieldNumber, long value) {
        writeFixed64(fieldNumber, value);
    }

    public void writeDouble(int fieldNumber, double value) {
        writeFixed64(fieldNumber, Double.doubleToRawLongBits(value));
    }

    public void writeString(int fieldNumber, String value) {
        Objects.requireNonNull(value, "value");
        writeTag(fieldNumber, WireType.LEN);
        writeStringNoTag(value);
    }

    /**
     * Writes a length-delimited UTF-8 string with no field tag. Encodes directly into the
     * preallocated buffer with a single-pass ASCII fast path and zero-extra-pass backfill for
     * fixed-varint-width strings.
     *
     * @param value non-null string to encode
     */
    public void writeStringNoTag(String value) {
        int utf16Len = value.length();
        if (utf16Len == 0) {
            writeRawByte(0);
            return;
        }
        int oldPos = pos;
        byte[] buf = buffer;
        if (utf16Len <= 127) {
            if (buf.length - oldPos <= utf16Len) {
                throw overflow(1 + utf16Len);
            }
            int copied = Utf8.encodeAsciiPrefix(value, utf16Len, buf, oldPos + 1);
            if (copied == utf16Len) {
                buf[oldPos] = (byte) utf16Len;
                pos = oldPos + 1 + utf16Len;
                return;
            }
            writeShortNonAsciiString(value, oldPos, copied);
            return;
        }
        writeLongStringNoTag(value, oldPos);
    }

    private void writeShortNonAsciiString(String value, int oldPos, int asciiPrefixLen) {
        byte[] buf = buffer;
        int startPos = oldPos + 1;
        int newPos = Utf8.encodeNonAscii(
            value, asciiPrefixLen, buf, startPos + asciiPrefixLen, buf.length);
        int actualLen = newPos - startPos;
        if (actualLen <= 127) {
            buf[oldPos] = (byte) actualLen;
            pos = newPos;
            return;
        }
        // 128..381 UTF-8 bytes need a 2-byte length varint: shift payload right by 1 byte.
        if (actualLen > buf.length - oldPos - 2) {
            throw overflow(2 + actualLen);
        }
        System.arraycopy(buf, startPos, buf, oldPos + 2, actualLen);
        SHORT_LE.set(buf, oldPos,
            (short) (((actualLen & 0x7F) | 0x80) | ((actualLen >>> 7) << 8)));
        pos = oldPos + 2 + actualLen;
    }

    private void writeLongStringNoTag(String value, int oldPos) {
        int utf16Len = value.length();
        byte[] buf = buffer;
        if (utf16Len <= Integer.MAX_VALUE / Utf8.MAX_BYTES_PER_CHAR) {
            int minVarInt = CodedSize.uint32NoTag(utf16Len);
            if (minVarInt == CodedSize.uint32NoTag(utf16Len * Utf8.MAX_BYTES_PER_CHAR)) {
                if (buf.length - oldPos < minVarInt + utf16Len) {
                    throw overflow(minVarInt + utf16Len);
                }
                int startPos = oldPos + minVarInt;
                int newPos = Utf8.encodeUnchecked(value, buf, startPos, buf.length - startPos);
                int length = newPos - startPos;
                if (minVarInt == 2) {
                    SHORT_LE.set(buf, oldPos,
                        (short) (((length & 0x7F) | 0x80) | ((length >>> 7) << 8)));
                } else {
                    int p = oldPos;
                    while ((length & ~0x7F) != 0) {
                        buf[p++] = (byte) (length | 0x80);
                        length >>>= 7;
                    }
                    buf[p] = (byte) length;
                }
                pos = newPos;
                return;
            }
        }
        // Boundary UTF-16 length where varint prefix width depends on exact UTF-8 byte count.
        int length = Utf8.encodedLength(value);
        int varIntSize = CodedSize.uint32NoTag(length);
        if (length > Integer.MAX_VALUE - varIntSize) {
            throw ProtoException.encodeError("string too large to encode: " + length);
        }
        require(varIntSize + length);
        writeUInt32NoTag(length);
        pos = Utf8.encodeUnchecked(value, buf, pos, length);
    }

    public void writeBytes(int fieldNumber, byte[] value) {
        Objects.requireNonNull(value, "value");
        writeTag(fieldNumber, WireType.LEN);
        writeBytesNoTagUnchecked(value, 0, value.length);
    }

    public void writeBytes(int fieldNumber, byte[] value, int offset, int length) {
        Objects.requireNonNull(value, "value");
        Objects.checkFromIndexSize(offset, length, value.length);
        writeTag(fieldNumber, WireType.LEN);
        writeBytesNoTagUnchecked(value, offset, length);
    }

    public void writeBytes(int fieldNumber, ByteBuffer value) {
        Objects.requireNonNull(value, "value");
        writeTag(fieldNumber, WireType.LEN);
        writeBytesNoTagUnchecked(value);
    }

    public void writeBytesNoTag(byte[] value) {
        Objects.requireNonNull(value, "value");
        writeBytesNoTagUnchecked(value, 0, value.length);
    }

    public void writeBytesNoTag(byte[] value, int offset, int length) {
        Objects.requireNonNull(value, "value");
        Objects.checkFromIndexSize(offset, length, value.length);
        writeBytesNoTagUnchecked(value, offset, length);
    }

    public void writeBytesNoTag(ByteBuffer value) {
        Objects.requireNonNull(value, "value");
        writeBytesNoTagUnchecked(value);
    }

    private void writeBytesNoTagUnchecked(byte[] value, int offset, int length) {
        writeUInt32NoTag(length);
        writeRawBytesUnchecked(value, offset, length);
    }

    private void writeBytesNoTagUnchecked(ByteBuffer value) {
        int length = value.remaining();
        writeUInt32NoTag(length);
        if (length == 0) {
            return;
        }
        if (value.hasArray()) {
            writeRawBytesUnchecked(value.array(), value.arrayOffset() + value.position(), length);
        } else {
            if (length > buffer.length - pos) {
                throw overflow(length);
            }
            value.get(value.position(), buffer, pos, length);
            pos += length;
        }
    }

    public <T> void writeMessage(int fieldNumber, ProtoCodec<T> codec, T value) {
        Objects.requireNonNull(codec, "codec");
        Objects.requireNonNull(value, "value");
        writeTag(fieldNumber, WireType.LEN);
        writeMessageNoTagUnchecked(codec, value);
    }

    public <T> void writeMessageNoTag(ProtoCodec<T> codec, T value) {
        Objects.requireNonNull(codec, "codec");
        Objects.requireNonNull(value, "value");
        writeMessageNoTagUnchecked(codec, value);
    }

    private <T> void writeMessageNoTagUnchecked(ProtoCodec<T> codec, T value) {
        int size = codec.computeSize(value);
        if (size < 0) {
            throw ProtoException.encodeError("negative computed size (possible overflow): " + size);
        }
        writeUInt32NoTag(size);
        SizeCache saved = this.sizes;
        if (saved == SizeCache.NOOP) {
            codec.writeTo(this, value);
            return;
        }
        this.sizes = SizeCache.NOOP;
        try {
            codec.writeTo(this, value);
        } finally {
            this.sizes = saved;
        }
    }

    public void writeInt32NoTag(int value) {
        if (value >= 0) {
            writeUInt32NoTag(value);
        } else {
            writeUInt64NoTag(value);
        }
    }

    static void writeNegativeInt32Fast(byte[] buf, int p, int v) {
        long lo8 = ((v & 0x7FL) | 0x80L)
            | (((((long) (v >>> 7)) & 0x7FL) | 0x80L) << 8)
            | (((((long) (v >>> 14)) & 0x7FL) | 0x80L) << 16)
            | (((((long) (v >>> 21)) & 0x7FL) | 0x80L) << 24)
            | (((((long) (v >>> 28)) & 0x0FL) | 0xF0L) << 32)
            | 0xFF_FF_FF_00_00_00_00_00L;
        LONG_LE.set(buf, p, lo8);
        SHORT_LE.set(buf, p + 8, (short) 0x01FF);
    }

    public void writeUInt32NoTag(int value) {
        if ((value & ~0x7F) == 0) {
            writeRawByte(value);
            return;
        }
        writeUInt32NoTagSlow(value);
    }

    void writeUInt32NoTagSlow(int value) {
        byte[] buf = buffer;
        int p = pos;
        if ((value & ~0x3FFF) == 0 && buf.length - p >= 2) {
            SHORT_LE.set(buf, p, (short) (((value & 0x7F) | 0x80) | ((value >>> 7) << 8)));
            pos = p + 2;
            return;
        }
        if (buf.length - p >= 5) {
            if ((value & ~0x1F_FFFF) == 0) {
                SHORT_LE.set(buf, p,
                    (short) (((value & 0x7F) | 0x80) | ((((value >>> 7) & 0x7F) | 0x80) << 8)));
                buf[p + 2] = (byte) (value >>> 14);
                pos = p + 3;
            } else if ((value & ~0x0FFF_FFFF) == 0) {
                INT_LE.set(buf, p,
                    ((value & 0x7F) | 0x80)
                        | ((((value >>> 7) & 0x7F) | 0x80) << 8)
                        | ((((value >>> 14) & 0x7F) | 0x80) << 16)
                        | ((value >>> 21) << 24));
                pos = p + 4;
            } else {
                INT_LE.set(buf, p,
                    ((value & 0x7F) | 0x80)
                        | ((((value >>> 7) & 0x7F) | 0x80) << 8)
                        | ((((value >>> 14) & 0x7F) | 0x80) << 16)
                        | ((((value >>> 21) & 0x7F) | 0x80) << 24));
                buf[p + 4] = (byte) (value >>> 28);
                pos = p + 5;
            }
            return;
        }
        writeUInt32NoTagExact(value);
    }

    private void writeUInt32NoTagExact(int value) {
        require(CodedSize.uint32NoTag(value));
        byte[] buf = buffer;
        int p = pos;
        while ((value & ~0x7F) != 0) {
            buf[p++] = (byte) (value | 0x80);
            value >>>= 7;
        }
        buf[p++] = (byte) value;
        pos = p;
    }

    public void writeUInt64NoTag(long value) {
        if ((value & ~0x7FL) == 0L) {
            writeRawByte((int) value);
            return;
        }
        writeUInt64NoTagSlow(value);
    }

    void writeUInt64NoTagSlow(long value) {
        if ((value & ~0x0FFF_FFFFL) == 0L) {
            writeUInt32NoTagSlow((int) value);
            return;
        }
        byte[] buf = buffer;
        int p = pos;
        if (buf.length - p >= 10) {
            writeUInt64NoTagWide(buf, p, value);
            return;
        }
        writeUInt64NoTagExact(value);
    }

    private void writeUInt64NoTagWide(byte[] buf, int p, long value) {
        if ((value >> 31) == -1L) {
            writeNegativeInt32Fast(buf, p, (int) value);
            pos = p + 10;
            return;
        }
        int v = (int) value;
        INT_LE.set(buf, p,
            ((v & 0x7F) | 0x80)
                | ((((v >>> 7) & 0x7F) | 0x80) << 8)
                | ((((v >>> 14) & 0x7F) | 0x80) << 16)
                | ((((v >>> 21) & 0x7F) | 0x80) << 24));
        p += 4;
        value >>>= 28;
        if ((value & ~0x7FL) == 0L) {
            buf[p++] = (byte) value;
        } else if ((value & ~0x3FFFL) == 0L) {
            int hi = (int) value;
            SHORT_LE.set(buf, p, (short) (((hi & 0x7F) | 0x80) | ((hi >>> 7) << 8)));
            p += 2;
        } else {
            while ((value & ~0x7FL) != 0L) {
                buf[p++] = (byte) ((int) value | 0x80);
                value >>>= 7;
            }
            buf[p++] = (byte) value;
        }
        pos = p;
    }

    private void writeUInt64NoTagExact(long value) {
        require(CodedSize.uint64NoTag(value));
        byte[] buf = buffer;
        int p = pos;
        while ((value & ~0x7FL) != 0L) {
            buf[p++] = (byte) ((int) value | 0x80);
            value >>>= 7;
        }
        buf[p++] = (byte) value;
        pos = p;
    }

    public void writeSInt32NoTag(int value) {
        writeUInt32NoTag(ZigZag.encode32(value));
    }

    public void writeSInt64NoTag(long value) {
        writeUInt64NoTag(ZigZag.encode64(value));
    }

    public void writeBoolNoTag(boolean value) {
        writeRawByte(value ? 1 : 0);
    }

    public void writeFixed32NoTag(int value) {
        int p = pos;
        if (4 > buffer.length - p) {
            throw overflow(4);
        }
        INT_LE.set(buffer, p, value);
        pos = p + 4;
    }

    public void writeFixed64NoTag(long value) {
        int p = pos;
        if (8 > buffer.length - p) {
            throw overflow(8);
        }
        LONG_LE.set(buffer, p, value);
        pos = p + 8;
    }

    public void writeFloatNoTag(float value) {
        writeFixed32NoTag(Float.floatToRawIntBits(value));
    }

    public void writeDoubleNoTag(double value) {
        writeFixed64NoTag(Double.doubleToRawLongBits(value));
    }

    public void writeRawByte(int value) {
        int p = pos;
        byte[] buf = buffer;
        if (p < buf.length) {
            buf[p] = (byte) value;
            pos = p + 1;
            return;
        }
        throw overflow(1);
    }

    public void writeRawBytes(byte[] value, int offset, int length) {
        Objects.requireNonNull(value, "value");
        Objects.checkFromIndexSize(offset, length, value.length);
        writeRawBytesUnchecked(value, offset, length);
    }

    private void writeRawBytesUnchecked(byte[] value, int offset, int length) {
        if (length == 0) {
            return;
        }
        if (length > buffer.length - pos) {
            throw overflow(length);
        }
        System.arraycopy(value, offset, buffer, pos, length);
        pos += length;
    }

    void require(int needed) {
        if (needed < 0) {
            throw ProtoException.encodeError("negative write size: " + needed);
        }
        if (needed > buffer.length - pos) {
            throw overflow(needed);
        }
    }

    ProtoException overflow(int needed) {
        return ProtoException.encodeError(
            "write overflow: need " + needed + " bytes at " + pos + " of " + buffer.length);
    }
}
