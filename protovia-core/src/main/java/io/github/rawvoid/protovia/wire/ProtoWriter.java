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

import io.github.rawvoid.protovia.ProtoException;
import io.github.rawvoid.protovia.codec.ProtoCodec;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.Objects;

/**
 * Size-preallocated proto3 encoder. Not thread-safe.
 * Prefer the exact-size factories; {@link #growing()} is for tests and unknown-field capture.
 *
 * @author Rawvoid
 */
public final class ProtoWriter {

    private static final byte[] EMPTY = new byte[0];
    private static final int MAX_ARRAY_SIZE = Integer.MAX_VALUE - 8;
    static final VarHandle SHORT_LE =
        MethodHandles.byteArrayViewVarHandle(short[].class, ByteOrder.LITTLE_ENDIAN);
    static final VarHandle INT_LE =
        MethodHandles.byteArrayViewVarHandle(int[].class, ByteOrder.LITTLE_ENDIAN);
    static final VarHandle LONG_LE =
        MethodHandles.byteArrayViewVarHandle(long[].class, ByteOrder.LITTLE_ENDIAN);

    private final boolean exact;
    private SizeCache sizes;
    byte[] buffer;
    int pos;

    /**
     * Creates an exact-size writer. {@link #finish()} requires that every allocated byte is written.
     *
     * @param size result of {@link io.github.rawvoid.protovia.codec.ProtoCodec#computeSize}
     * @return exact-size writer
     */
    public static ProtoWriter of(int size) {
        return new ProtoWriter(size, true, SizeCache.NOOP);
    }

    /**
     * Creates an exact-size writer that consumes nested lengths from {@code sizes} in pre-order.
     *
     * @param size  computed encoded size
     * @param sizes cache filled by {@code computeSize(value, cache)}
     * @return exact-size writer
     */
    public static ProtoWriter of(int size, SizeCache sizes) {
        return new ProtoWriter(size, true, sizes);
    }

    private ProtoWriter(int size, boolean exact, SizeCache sizes) {
        if (size < 0) {
            throw new IllegalArgumentException("negative size: " + size);
        }
        this.buffer = size == 0 ? EMPTY : new byte[size];
        this.exact = exact;
        this.sizes = sizes != null ? sizes : SizeCache.NOOP;
    }

    /**
     * @return {@code true} if another precomputed size is queued
     * @implNote Generated-code SPI backed by {@link SizeCache}; requires matching
     *     {@code protovia-core} and {@code protovia-processor} versions.
     */
    public boolean hasCachedSize() {
        return sizes.hasNext();
    }

    /**
     * @return next precomputed size
     * @implNote Generated-code SPI backed by {@link SizeCache}; requires matching
     *     {@code protovia-core} and {@code protovia-processor} versions.
     */
    public int takeSize() {
        return sizes.take();
    }

    /**
     * Returns the next precomputed size, or {@code -1} if no cached size is queued.
     *
     * @return next precomputed size, or {@code -1} when exhausted
     * @implNote Generated-code SPI backed by {@link SizeCache}; requires matching
     *     {@code protovia-core} and {@code protovia-processor} versions.
     */
    public int takeSizeOrNegative() {
        return sizes.takeOrNegative();
    }

    /**
     * @return {@code true} if another cached auxiliary object is queued
     * @implNote Generated-code SPI backed by {@link SizeCache}; requires matching
     *     {@code protovia-core} and {@code protovia-processor} versions.
     */
    public boolean hasCachedObject() {
        return sizes.hasNextObject();
    }

    /**
     * @param <T> expected cached object type
     * @return next cached auxiliary object
     * @implNote Generated-code SPI backed by {@link SizeCache}; requires matching
     *     {@code protovia-core} and {@code protovia-processor} versions.
     */
    @SuppressWarnings("unchecked")
    public <T> T takeObject() {
        return (T) sizes.takeObject();
    }

    /**
     * Returns the next cached auxiliary object, or {@code null} if none is queued.
     *
     * @param <T> expected cached object type
     * @return next cached auxiliary object, or {@code null} when exhausted
     * @implNote Generated-code SPI backed by {@link SizeCache}; requires matching
     *     {@code protovia-core} and {@code protovia-processor} versions.
     */
    @SuppressWarnings("unchecked")
    public <T> T takeObjectOrNull() {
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
        if (!exact || pos != buffer.length) {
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
     * destination buffer with a single-pass ASCII fast path and zero-3rd-pass handling for
     * medium strings.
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
        if (utf16Len <= 127 && buf.length - oldPos > utf16Len) {
            int copied = Utf8.encodeAsciiPrefix(value, utf16Len, buf, oldPos + 1);
            if (copied == utf16Len) {
                buf[oldPos] = (byte) utf16Len;
                pos = oldPos + 1 + utf16Len;
                return;
            }
            writeShortNonAsciiStringNoTag(value, oldPos, copied);
            return;
        }
        if (utf16Len <= 127) {
            writeShortNonAsciiStringNoTag(value, oldPos, -1);
        } else {
            writeLongStringNoTag(value, oldPos);
        }
    }

    private void writeShortNonAsciiStringNoTag(String value, int oldPos, int asciiPrefixLen) {
        int utf16Len = value.length();
        byte[] oldBuf = buffer;
        if (!exact) {
            int maxVarInt = utf16Len <= 42 ? 1 : 2;
            require(maxVarInt + utf16Len * Utf8.MAX_BYTES_PER_CHAR);
        } else if (oldBuf.length - oldPos < 1 + utf16Len) {
            throw ProtoException.encodeError(
                "write overflow encoding string at " + oldPos + " of " + oldBuf.length);
        }
        byte[] buf = buffer;
        int startPos = oldPos + 1;
        int newPos;
        if (asciiPrefixLen >= 0) {
            if (buf != oldBuf && asciiPrefixLen > 0) {
                System.arraycopy(oldBuf, startPos, buf, startPos, asciiPrefixLen);
            }
            newPos = Utf8.encodeNonAscii(
                value, asciiPrefixLen, buf, startPos + asciiPrefixLen, buf.length);
        } else {
            newPos = Utf8.encodeUnchecked(value, buf, startPos, buf.length - startPos);
        }
        int actualLen = newPos - startPos;
        if (actualLen <= 127) {
            buf[oldPos] = (byte) actualLen;
            pos = newPos;
        } else {
            shiftMediumString(buf, oldPos, actualLen);
        }
    }

    private void shiftMediumString(byte[] buf, int oldPos, int actualLen) {
        if (actualLen > buf.length - oldPos - 2) {
            throw ProtoException.encodeError(
                "write overflow encoding string at " + oldPos + " of " + buf.length);
        }
        System.arraycopy(buf, oldPos + 1, buf, oldPos + 2, actualLen);
        SHORT_LE.set(buf, oldPos,
            (short) (((actualLen & 0x7F) | 0x80) | ((actualLen >>> 7) << 8)));
        pos = oldPos + 2 + actualLen;
    }

    private void writeLongStringNoTag(String value, int oldPos) {
        int utf16Len = value.length();
        if (utf16Len <= Integer.MAX_VALUE / Utf8.MAX_BYTES_PER_CHAR) {
            int maxUtf8 = utf16Len * Utf8.MAX_BYTES_PER_CHAR;
            int maxVarInt = CodedSize.uint32(maxUtf8);
            int minVarInt = CodedSize.uint32(utf16Len);
            if (minVarInt == maxVarInt) {
                if (!exact) {
                    int needed = maxUtf8 <= Integer.MAX_VALUE - maxVarInt
                        ? maxVarInt + maxUtf8
                        : checkedLengthPlusPrefix(value, maxVarInt);
                    require(needed);
                } else if (buffer.length - oldPos < minVarInt + utf16Len) {
                    throw ProtoException.encodeError(
                        "write overflow encoding string at " + oldPos + " of " + buffer.length);
                }
                byte[] buf = buffer;
                int startPos = oldPos + minVarInt;
                int newPos = Utf8.encodeUnchecked(value, buf, startPos, buf.length - startPos);
                int length = newPos - startPos;
                if (minVarInt == 2) {
                    SHORT_LE.set(buf, oldPos,
                        (short) (((length & 0x7F) | 0x80) | ((length >>> 7) << 8)));
                } else {
                    writeBackfillVarint(buf, oldPos, length);
                }
                pos = newPos;
                return;
            }
        }
        writeStringTwoPass(value, oldPos);
    }

    private static int checkedLengthPlusPrefix(String value, int prefixSize) {
        int actual = Utf8.encodedLength(value);
        if (actual > Integer.MAX_VALUE - prefixSize) {
            throw ProtoException.encodeError("string too large to encode: " + actual);
        }
        return prefixSize + actual;
    }

    private static void writeBackfillVarint(byte[] buf, int p, int length) {
        while ((length & ~0x7F) != 0) {
            buf[p++] = (byte) (length | 0x80);
            length >>>= 7;
        }
        buf[p] = (byte) length;
    }

    private void writeStringTwoPass(String value, int oldPos) {
        int length = Utf8.encodedLength(value);
        int varIntSize = CodedSize.uint32(length);
        if (length > Integer.MAX_VALUE - varIntSize) {
            throw ProtoException.encodeError("string too large to encode: " + length);
        }
        int needed = varIntSize + length;
        if (!exact) {
            require(needed);
        } else if (buffer.length - oldPos < needed) {
            throw ProtoException.encodeError(
                "write overflow encoding string at " + oldPos + " of " + buffer.length);
        }
        writeUInt32NoTag(length);
        pos = Utf8.encodeUnchecked(value, buffer, pos, length);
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
                require(length);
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
        writeUInt32NoTagOverflow(value);
    }

    private void writeUInt32NoTagOverflow(int value) {
        int needed = CodedSize.uint32(value);
        require(needed);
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
        writeUInt64NoTagOverflow(value);
    }

    private void writeUInt64NoTagWide(byte[] buf, int p, long value) {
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

    private void writeUInt64NoTagOverflow(long value) {
        int needed = CodedSize.uint64(value);
        require(needed);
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
        int position = pos;
        if (4 > buffer.length - position) {
            require(4);
            position = pos;
        }
        INT_LE.set(buffer, position, value);
        pos = position + 4;
    }

    public void writeFixed64NoTag(long value) {
        int position = pos;
        if (8 > buffer.length - position) {
            require(8);
            position = pos;
        }
        LONG_LE.set(buffer, position, value);
        pos = position + 8;
    }

    public void writeFloatNoTag(float value) {
        writeFixed32NoTag(Float.floatToRawIntBits(value));
    }

    public void writeDoubleNoTag(double value) {
        writeFixed64NoTag(Double.doubleToRawLongBits(value));
    }

    public void writeRawByte(int value) {
        byte[] buf = buffer;
        int p = pos;
        if (p < buf.length) {
            buf[p] = (byte) value;
            pos = p + 1;
            return;
        }
        writeRawByteSlow(value);
    }

    private void writeRawByteSlow(int value) {
        require(1);
        buffer[pos++] = (byte) value;
    }

    /**
     * Writes two pre-encoded little-endian bytes (such as a 2-byte varint field tag).
     *
     * @param le2Bytes two bytes packed in little-endian order: low byte in bits {@code 0..7},
     *                 high byte in bits {@code 8..15}
     * @implNote Generated-code SPI; not a stable user API. Generated codecs and
     *     {@code protovia-core} must come from matching versions.
     */
    public void writeRawShort(int le2Bytes) {
        byte[] buf = buffer;
        int p = pos;
        if (buf.length - p >= 2) {
            SHORT_LE.set(buf, p, (short) le2Bytes);
            pos = p + 2;
            return;
        }
        writeRawShortSlow(le2Bytes);
    }

    private void writeRawShortSlow(int le2Bytes) {
        require(2);
        int p = pos;
        SHORT_LE.set(buffer, p, (short) le2Bytes);
        pos = p + 2;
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
            require(length);
        }
        System.arraycopy(value, offset, buffer, pos, length);
        pos += length;
    }

    void require(int n) {
        if (n < 0) {
            throw ProtoException.encodeError("negative write size: " + n);
        }
        if (n <= buffer.length - pos) {
            return;
        }
        if (exact) {
            throw ProtoException.encodeError(
                "write overflow: need " + n + " bytes at " + pos + " of " + buffer.length);
        }
        if (n > Integer.MAX_VALUE - pos) {
            throw ProtoException.encodeError(
                "write buffer overflow: need " + n + " bytes at " + pos);
        }
        int minCapacity = pos + n;
        int doubled = buffer.length > (MAX_ARRAY_SIZE >>> 1) ? MAX_ARRAY_SIZE : buffer.length << 1;
        int next = Math.max(doubled, minCapacity);
        byte[] grown = new byte[next];
        System.arraycopy(buffer, 0, grown, 0, pos);
        buffer = grown;
    }

    /**
     * Scratch writer that may grow. {@link #toByteArray()} returns the written prefix.
     *
     * @return growable scratch writer
     */
    public static ProtoWriter growing() {
        return new ProtoWriter(64, false, SizeCache.NOOP);
    }
}
