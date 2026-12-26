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
import io.github.rawvoid.protovia.ProtoLimits;
import io.github.rawvoid.protovia.codec.ProtoCodec;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Objects;

/**
 * proto3 decoder over a byte slice. Not thread-safe.
 *
 * @author Rawvoid
 */
public final class ProtoReader {

    private static final byte[] EMPTY_BYTES = new byte[0];
    private static final VarHandle INT_LE =
        MethodHandles.byteArrayViewVarHandle(int[].class, ByteOrder.LITTLE_ENDIAN);
    private static final VarHandle LONG_LE =
        MethodHandles.byteArrayViewVarHandle(long[].class, ByteOrder.LITTLE_ENDIAN);

    private final byte[] buffer;
    private final ProtoLimits limits;
    private final int maxMessageSize;
    private final int maxDepth;
    private int pos;
    private int currentLimit;
    private int lastTag;
    private int depth;

    private ProtoReader(byte[] data, int offset, int length, ProtoLimits limits, int depth) {
        Objects.requireNonNull(data, "data");
        Objects.requireNonNull(limits, "limits");
        Objects.checkFromIndexSize(offset, length, data.length);
        int maxMessageSize = limits.maxMessageSize();
        if (length > maxMessageSize) {
            throw ProtoException.limitExceeded("message exceeds max size " + maxMessageSize);
        }
        this.buffer = data;
        this.pos = offset;
        this.currentLimit = offset + length;
        this.limits = limits;
        this.maxMessageSize = maxMessageSize;
        this.maxDepth = limits.maxDepth();
        this.depth = depth;
    }

    public static ProtoReader of(byte[] data) {
        Objects.requireNonNull(data, "data");
        return new ProtoReader(data, 0, data.length, ProtoLimits.DEFAULT, 0);
    }

    /**
     * Creates a reader over {@code data} with explicit safety limits.
     *
     * @param data   backing buffer
     * @param limits safety limits for this reader and nested fields
     * @return reader over {@code data}
     */
    public static ProtoReader of(byte[] data, ProtoLimits limits) {
        Objects.requireNonNull(data, "data");
        return new ProtoReader(data, 0, data.length, limits, 0);
    }

    public static ProtoReader of(byte[] data, int offset, int length) {
        return new ProtoReader(data, offset, length, ProtoLimits.DEFAULT, 0);
    }

    /**
     * Creates a reader over {@code data[offset..offset+length)} with explicit safety limits.
     *
     * @param data   backing buffer
     * @param offset start index
     * @param length number of bytes that belong to this message
     * @param limits cap on this slice, nested length-delimited fields, and nesting depth
     * @return reader over the slice
     * @throws IndexOutOfBoundsException if {@code offset} or {@code length} is out of bounds
     */
    public static ProtoReader of(byte[] data, int offset, int length, ProtoLimits limits) {
        return new ProtoReader(data, offset, length, limits, 0);
    }

    /**
     * Creates a reader over {@code data} inheriting this reader's {@link #limits()}
     * and current nesting depth.
     *
     * @param data bytes to decode
     * @return sub-reader over {@code data}
     */
    public ProtoReader subReader(byte[] data) {
        Objects.requireNonNull(data, "data");
        return new ProtoReader(data, 0, data.length, limits, depth);
    }

    /**
     * @return safety limits enforced by this reader
     */
    public ProtoLimits limits() {
        return limits;
    }

    public int maxMessageSize() {
        return maxMessageSize;
    }

    public int maxDepth() {
        return maxDepth;
    }

    /**
     * Reads the next tag. Returns {@code 0} at the current limit / end of input.
     * Field number 0 is never valid (protobuf {@code ArrayDecoder.readTag}).
     *
     * @return tag, or {@code 0} at end
     */
    public int readTag() {
        if (pos >= currentLimit) {
            lastTag = 0;
            return 0;
        }
        int tag = readRawVarint32();
        if (WireType.fieldNumber(tag) == 0) {
            throw ProtoException.invalidTag(tag);
        }
        lastTag = tag;
        return tag;
    }

    public int lastTag() {
        return lastTag;
    }

    public int fieldNumber() {
        return WireType.fieldNumber(lastTag);
    }

    public int wireType() {
        return WireType.getWireType(lastTag);
    }

    public void skipField() {
        skipField(lastTag);
    }

    public void skipField(int tag) {
        switch (WireType.getWireType(tag)) {
            case WireType.VARINT -> skipRawVarint();
            case WireType.I64 -> skipRaw(8);
            case WireType.LEN -> {
                int length = readRawVarint32();
                checkLength(length);
                skipRaw(length);
            }
            case WireType.START_GROUP -> skipGroup(WireType.fieldNumber(tag));
            case WireType.END_GROUP -> throw ProtoException.wireFormat("unexpected end group");
            case WireType.I32 -> skipRaw(4);
            default -> throw ProtoException.wireFormat("invalid wire type " + WireType.getWireType(tag));
        }
    }

    /**
     * Writes the field at {@link #lastTag()} (tag varint + payload) into {@code out} and advances past it.
     *
     * @param out destination writer
     */
    public void captureFieldTo(ProtoWriter out) {
        Objects.requireNonNull(out, "out");
        int tag = lastTag;
        int wireType = WireType.getWireType(tag);
        if (WireType.fieldNumber(tag) == 0
            || wireType == WireType.END_GROUP
            || wireType > WireType.I32) {
            throw ProtoException.invalidTag(tag);
        }
        int payloadStart = pos;
        skipField(tag);
        out.writeUInt32NoTag(tag);
        int payloadLen = pos - payloadStart;
        if (payloadLen > 0) {
            out.writeRawBytes(buffer, payloadStart, payloadLen);
        }
    }

    public int readInt32() {
        return readRawVarint32();
    }

    public int readUInt32() {
        return readRawVarint32();
    }

    public int readSInt32() {
        return ZigZag.decode32(readRawVarint32());
    }

    public long readInt64() {
        return readRawVarint64();
    }

    public long readUInt64() {
        return readRawVarint64();
    }

    public long readSInt64() {
        return ZigZag.decode64(readRawVarint64());
    }

    public boolean readBool() {
        return readRawVarint64() != 0L;
    }

    public int readEnum() {
        return readRawVarint32();
    }

    public int readFixed32() {
        return readRawLittleEndian32();
    }

    public int readSFixed32() {
        return readRawLittleEndian32();
    }

    public long readFixed64() {
        return readRawLittleEndian64();
    }

    public long readSFixed64() {
        return readRawLittleEndian64();
    }

    public float readFloat() {
        return Float.intBitsToFloat(readRawLittleEndian32());
    }

    public double readDouble() {
        return Double.longBitsToDouble(readRawLittleEndian64());
    }

    public String readString() {
        int length = readRawVarint32();
        if (length > 0 && length <= currentLimit - pos) {
            String value = Utf8.decode(buffer, pos, length);
            pos += length;
            return value;
        }
        if (length == 0) {
            return "";
        }
        checkLength(length);
        throw ProtoException.truncated(length);
    }

    public byte[] readBytes() {
        int length = readRawVarint32();
        if (length > 0 && length <= currentLimit - pos) {
            byte[] copy = new byte[length];
            System.arraycopy(buffer, pos, copy, 0, length);
            pos += length;
            return copy;
        }
        if (length == 0) {
            return EMPTY_BYTES;
        }
        checkLength(length);
        throw ProtoException.truncated(length);
    }

    public ByteBuffer readByteBuffer() {
        return ByteBuffer.wrap(readBytes());
    }

    /**
     * Restricts subsequent reads to the next {@code byteLength} bytes.
     *
     * @param byteLength nested length
     * @return previous limit, to pass to {@link #popLimit(int)}
     */
    public int pushLimit(int byteLength) {
        checkLength(byteLength);
        int next = pos + byteLength;
        if (next < pos || next > currentLimit) {
            throw ProtoException.truncated("nested length " + byteLength);
        }
        int old = currentLimit;
        currentLimit = next;
        return old;
    }

    /**
     * Restores {@code oldLimit} after a nested read. Requires the nested range to be fully consumed.
     *
     * @param oldLimit value returned by {@link #pushLimit(int)}
     */
    public void popLimit(int oldLimit) {
        if (pos != currentLimit) {
            throw ProtoException.wireFormat("nested message was not fully consumed");
        }
        currentLimit = oldLimit;
    }

    public int position() {
        return pos;
    }

    public int remaining() {
        return currentLimit - pos;
    }

    /**
     * Reads a length-delimited nested message.
     *
     * @param codec codec for the nested type
     * @return decoded instance
     */
    public <T> T readMessage(ProtoCodec<T> codec) {
        return readMessage(codec, null);
    }

    /**
     * Reads a length-delimited nested message, merging into {@code existing} when non-null.
     *
     * @param codec    nested codec
     * @param existing value to merge into; {@code null} means {@link ProtoCodec#readFrom}
     * @return decoded or merged instance
     */
    public <T> T readMessage(ProtoCodec<T> codec, T existing) {
        Objects.requireNonNull(codec, "codec");
        int length = readRawVarint32();
        if (depth >= maxDepth) {
            throw ProtoException.limitExceeded("message nesting exceeds max depth " + maxDepth);
        }
        int old = pushLimit(length);
        depth++;
        try {
            T value = existing == null ? codec.readFrom(this) : codec.mergeFrom(this, existing);
            popLimit(old);
            return value;
        } finally {
            depth--;
            currentLimit = old;
        }
    }

    /**
     * Consumes a length prefix and restricts subsequent reads to that span.
     * Used for packed repeated scalars, map entries, and empty length-delimited
     * messages. Caller must {@link #popLimit(int)} after draining {@link #remaining()}.
     */
    public int pushLengthDelimited() {
        int length = readRawVarint32();
        return pushLimit(length);
    }

    public int readRawVarint32() {
        int tempPos = pos;
        int limit = currentLimit;
        if (tempPos == limit) {
            throw ProtoException.truncatedVarint();
        }
        byte[] buf = buffer;
        int x;
        if ((x = buf[tempPos++]) >= 0) {
            pos = tempPos;
            return x;
        }
        if (limit - tempPos < 9) {
            return (int) readRawVarint64SlowPath();
        }
        if ((x ^= buf[tempPos++] << 7) < 0) {
            x ^= ~0 << 7;
        } else if ((x ^= buf[tempPos++] << 14) >= 0) {
            x ^= (~0 << 7) ^ (~0 << 14);
        } else if ((x ^= buf[tempPos++] << 21) < 0) {
            x ^= (~0 << 7) ^ (~0 << 14) ^ (~0 << 21);
        } else {
            int y = buf[tempPos++];
            x ^= y << 28;
            x ^= (~0 << 7) ^ (~0 << 14) ^ (~0 << 21) ^ (~0 << 28);
            if (y < 0
                && buf[tempPos++] < 0
                && buf[tempPos++] < 0
                && buf[tempPos++] < 0
                && buf[tempPos++] < 0
                && buf[tempPos++] < 0) {
                throw ProtoException.malformedVarint();
            }
        }
        pos = tempPos;
        return x;
    }

    public long readRawVarint64() {
        int tempPos = pos;
        int limit = currentLimit;
        if (tempPos == limit) {
            throw ProtoException.truncatedVarint();
        }
        byte[] buf = buffer;
        long x;
        int y;
        if ((y = buf[tempPos++]) >= 0) {
            pos = tempPos;
            return y;
        }
        if (limit - tempPos < 9) {
            return readRawVarint64SlowPath();
        }
        if ((y ^= buf[tempPos++] << 7) < 0) {
            x = y ^ (~0 << 7);
        } else if ((y ^= buf[tempPos++] << 14) >= 0) {
            x = y ^ ((~0 << 7) ^ (~0 << 14));
        } else if ((y ^= buf[tempPos++] << 21) < 0) {
            x = y ^ ((~0 << 7) ^ (~0 << 14) ^ (~0 << 21));
        } else if ((x = y ^ ((long) buf[tempPos++] << 28)) >= 0L) {
            x ^= (~0L << 7) ^ (~0L << 14) ^ (~0L << 21) ^ (~0L << 28);
        } else if ((x ^= (long) buf[tempPos++] << 35) < 0L) {
            x ^= (~0L << 7) ^ (~0L << 14) ^ (~0L << 21) ^ (~0L << 28) ^ (~0L << 35);
        } else if ((x ^= (long) buf[tempPos++] << 42) >= 0L) {
            x ^= (~0L << 7) ^ (~0L << 14) ^ (~0L << 21) ^ (~0L << 28) ^ (~0L << 35) ^ (~0L << 42);
        } else if ((x ^= (long) buf[tempPos++] << 49) < 0L) {
            x ^= (~0L << 7)
                ^ (~0L << 14)
                ^ (~0L << 21)
                ^ (~0L << 28)
                ^ (~0L << 35)
                ^ (~0L << 42)
                ^ (~0L << 49);
        } else if ((x ^= (long) buf[tempPos++] << 56) >= 0L) {
            x ^= (~0L << 7)
                ^ (~0L << 14)
                ^ (~0L << 21)
                ^ (~0L << 28)
                ^ (~0L << 35)
                ^ (~0L << 42)
                ^ (~0L << 49)
                ^ (~0L << 56);
        } else {
            byte b9 = buf[tempPos++];
            if (b9 < 0) {
                throw ProtoException.malformedVarint();
            }
            x ^= ((long) b9 << 63)
                ^ ((~0L << 7)
                ^ (~0L << 14)
                ^ (~0L << 21)
                ^ (~0L << 28)
                ^ (~0L << 35)
                ^ (~0L << 42)
                ^ (~0L << 49)
                ^ (~0L << 56)
                ^ (~0L << 63));
        }
        pos = tempPos;
        return x;
    }

    public int readRawLittleEndian32() {
        int tempPos = pos;
        if (currentLimit - tempPos < 4) {
            throw ProtoException.truncated(4);
        }
        pos = tempPos + 4;
        return (int) INT_LE.get(buffer, tempPos);
    }

    public long readRawLittleEndian64() {
        int tempPos = pos;
        if (currentLimit - tempPos < 8) {
            throw ProtoException.truncated(8);
        }
        pos = tempPos + 8;
        return (long) LONG_LE.get(buffer, tempPos);
    }

    private void skipRawVarint() {
        if (currentLimit - pos >= 10) {
            byte[] buf = buffer;
            for (int i = 0; i < 10; i++) {
                if (buf[pos++] >= 0) {
                    return;
                }
            }
            throw ProtoException.malformedVarint();
        }
        readRawVarint64SlowPath();
    }

    private long readRawVarint64SlowPath() {
        long result = 0L;
        for (int shift = 0; shift < 64; shift += 7) {
            if (pos >= currentLimit) {
                throw ProtoException.truncatedVarint();
            }
            byte b = buffer[pos++];
            result |= (long) (b & 0x7F) << shift;
            if ((b & 0x80) == 0) {
                return result;
            }
        }
        throw ProtoException.malformedVarint();
    }

    private void skipGroup(int fieldNumber) {
        if (depth >= maxDepth) {
            throw ProtoException.limitExceeded("message nesting exceeds max depth " + maxDepth);
        }
        depth++;
        try {
            while (true) {
                int tag = readTag();
                if (tag == 0) {
                    throw ProtoException.wireFormat("truncated group");
                }
                if (WireType.getWireType(tag) == WireType.END_GROUP) {
                    if (WireType.fieldNumber(tag) != fieldNumber) {
                        throw ProtoException.wireFormat("end group field mismatch");
                    }
                    return;
                }
                skipField(tag);
            }
        } finally {
            depth--;
        }
    }

    private void skipRaw(int n) {
        require(n);
        pos += n;
    }

    private void require(int n) {
        if (n < 0 || n > currentLimit - pos) {
            throw ProtoException.truncated(n);
        }
    }

    private void checkLength(int length) {
        if (length < 0) {
            throw ProtoException.negativeSize();
        }
        if (length > maxMessageSize) {
            throw ProtoException.limitExceeded("length-delimited field exceeds max size " + maxMessageSize);
        }
    }
}
