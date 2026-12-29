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
import io.github.rawvoid.protovia.ProtoCodec;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;

import static org.junit.jupiter.api.Assertions.*;

/**
 * @author Rawvoid
 */
class WireFormatTest {

    @Test
    void int32_150_field1() {
        assertHex("08 96 01", write(w -> w.writeInt32(1, 150)));
        ProtoReader r = reader(bytes(0x08, 0x96, 0x01));
        assertEquals(8, r.readTag());
        assertEquals(150, r.readInt32());
        assertEquals(0, r.readTag());
    }

    @Test
    void string_testing_field2() {
        // 12 07 74 65 73 74 69 6e 67
        byte[] actual = write(w -> w.writeString(2, "testing"));
        assertHex("12 07 74 65 73 74 69 6e 67", actual);
        ProtoReader r = reader(actual);
        assertEquals(WireType.tag(2, WireType.LEN), r.readTag());
        assertEquals("testing", r.readString());
    }

    @Test
    void sint32_negativeOne() {
        byte[] actual = write(w -> w.writeSInt32(1, -1));
        assertHex("08 01", actual);
        ProtoReader r = reader(actual);
        r.readTag();
        assertEquals(-1, r.readSInt32());
    }

    @Test
    void sint64_negativeTwo() {
        byte[] actual = write(w -> w.writeSInt64(1, -2));
        assertHex("08 03", actual);
        ProtoReader r = reader(actual);
        r.readTag();
        assertEquals(-2, r.readSInt64());
    }

    @Test
    void negativeInt32_isTenByteVarint() {
        byte[] actual = write(w -> w.writeInt32(1, -1));
        assertEquals(1 + 10, actual.length);
        assertEquals((byte) 0x08, actual[0]);
        ProtoReader r = reader(actual);
        r.readTag();
        assertEquals(-1, r.readInt32());
    }

    @Test
    void varintRoundTripAllWidths() {
        int[] ints = {0, 1, 127, 128, 0x3FFF, 0x4000, 0x1FFFFF, 0x200000, 0x0FFFFFFF, 0x10000000, -1, Integer.MIN_VALUE};
        for (int value : ints) {
            byte[] actual = write(w -> w.writeUInt32(1, value));
            ProtoReader r = reader(actual);
            r.readTag();
            assertEquals(value, r.readUInt32(), Integer.toHexString(value));
        }
        long[] longs = {
            0L, 1L, 127L, 128L, 1L << 28, 1L << 35, 1L << 42, 1L << 49, 1L << 56,
            -1L, Integer.MIN_VALUE + 1L, Integer.MIN_VALUE, Integer.MIN_VALUE - 1L, Long.MIN_VALUE
        };
        for (long value : longs) {
            byte[] actual = write(w -> w.writeUInt64(1, value));
            ProtoReader r = reader(actual);
            r.readTag();
            assertEquals(value, r.readUInt64(), Long.toHexString(value));
        }
    }

    @Test
    void varintSlowPathNearLimit() {
        ProtoWriter w = ProtoWriter.of(CodedSize.uint32NoTag(300));
        w.writeUInt32NoTag(300);
        byte[] encoded = w.finish();
        byte[] padded = new byte[encoded.length];
        System.arraycopy(encoded, 0, padded, 0, encoded.length);
        ProtoReader r = ProtoReader.of(padded, 0, encoded.length);
        assertEquals(300, r.readUInt32());
        assertEquals(0, r.remaining());
    }

    @Test
    void bool_true() {
        assertHex("08 01", write(w -> w.writeBool(1, true)));
        ProtoReader r = reader(bytes(0x08, 0x01));
        r.readTag();
        assertTrue(r.readBool());
    }

    @Test
    void fixed32_and_float() {
        byte[] fixed = write(w -> w.writeFixed32(1, 0x01020304));
        ProtoReader r = reader(fixed);
        r.readTag();
        assertEquals(0x01020304, r.readFixed32());

        float f = 1.5f;
        byte[] fl = write(w -> w.writeFloat(1, f));
        ProtoReader rf = reader(fl);
        rf.readTag();
        assertEquals(f, rf.readFloat());
    }

    @Test
    void fixed64_and_double() {
        byte[] fixed = write(w -> w.writeFixed64(1, 0x0102030405060708L));
        ProtoReader r = reader(fixed);
        r.readTag();
        assertEquals(0x0102030405060708L, r.readFixed64());

        double d = Math.PI;
        byte[] dbl = write(w -> w.writeDouble(1, d));
        ProtoReader rd = reader(dbl);
        rd.readTag();
        assertEquals(d, rd.readDouble());
    }

    @Test
    void packedRepeatedInt32() {
        // field 4 packed [3, 270] = 22 03 03 8e 02
        int dataSize = CodedSize.int32NoTag(3) + CodedSize.int32NoTag(270);
        byte[] actual = write(w -> {
            w.writeTag(4, WireType.LEN);
            w.writeUInt32NoTag(dataSize);
            w.writeInt32NoTag(3);
            w.writeInt32NoTag(270);
        });
        assertHex("22 03 03 8e 02", actual);

        ProtoReader r = reader(actual);
        assertEquals(WireType.tag(4, WireType.LEN), r.readTag());
        int old = r.pushLengthDelimited();
        assertEquals(3, r.readInt32());
        assertEquals(270, r.readInt32());
        assertEquals(0, r.remaining());
        r.popLimit(old);
    }

    @Test
    void nestedMessage() {
        NestedCodec nested = new NestedCodec();
        Nested inner = new Nested(150);
        byte[] actual = write(w -> w.writeMessage(3, nested, inner));
        // field 3, len, then field 1 int32 150: 1a 03 08 96 01
        assertHex("1a 03 08 96 01", actual);

        ProtoReader r = reader(actual);
        r.readTag();
        Nested back = r.readMessage(nested);
        assertEquals(150, back.a);
    }

    @Test
    void readMessageNullCodecDoesNotAdvancePosition() {
        // Valid length-delimited buffer: throws NPE without consuming length prefix
        byte[] valid = bytes(0x03, 0x08, 0x96, 0x01);
        ProtoReader validReader = reader(valid);
        assertThrows(NullPointerException.class, () -> validReader.readMessage(null));
        assertEquals(0, validReader.position());
        assertThrows(NullPointerException.class, () -> validReader.readMessage(null, new Nested(1)));
        assertEquals(0, validReader.position());

        // Empty/truncated buffer: throws NPE rather than ProtoException
        ProtoReader emptyReader = reader(new byte[0]);
        assertThrows(NullPointerException.class, () -> emptyReader.readMessage(null));
        assertEquals(0, emptyReader.position());
        assertThrows(NullPointerException.class, () -> emptyReader.readMessage(null, new Nested(1)));
        assertEquals(0, emptyReader.position());

        // At depth == maxDepth: throws NPE rather than LIMIT_EXCEEDED without advancing position
        ProtoLimits depthOne = ProtoLimits.of(ProtoLimits.DEFAULT_MAX_MESSAGE_SIZE, 1);
        ProtoReader depthReader = ProtoReader.of(bytes(0x02, 0x08, 0x01), depthOne);
        ProtoCodec<Object> outer = new ProtoCodec<>() {
            @Override
            public Class<Object> type() {
                return Object.class;
            }

            @Override
            public int computeSize(Object value) {
                throw new UnsupportedOperationException();
            }

            @Override
            public void writeTo(ProtoWriter writer, Object value) {
                throw new UnsupportedOperationException();
            }

            @Override
            public Object readFrom(ProtoReader inner) {
                int before = inner.position();
                assertThrows(NullPointerException.class, () -> inner.readMessage(null));
                assertEquals(before, inner.position());
                assertThrows(NullPointerException.class, () -> inner.readMessage(null, new Object()));
                assertEquals(before, inner.position());
                // Drain remaining bytes so outer popLimit succeeds
                inner.readTag();
                inner.readInt32();
                return new Object();
            }
        };
        assertNotNull(depthReader.readMessage(outer));
    }

    @Test
    void skipUnknownVarintAndLength() {
        // field 1 string "hi", field 2 int32 1, field 3 string "x"
        byte[] data = write(w -> {
            w.writeString(1, "hi");
            w.writeInt32(2, 1);
            w.writeString(3, "x");
        });
        ProtoReader r = reader(data);
        int tag = r.readTag();
        assertEquals(WireType.tag(1, WireType.LEN), tag);
        assertEquals("hi", r.readString());
        tag = r.readTag();
        assertEquals(WireType.tag(2, WireType.VARINT), tag);
        r.skipField();
        tag = r.readTag();
        assertEquals(WireType.tag(3, WireType.LEN), tag);
        assertEquals("x", r.readString());
        assertEquals(0, r.readTag());
    }

    @Test
    void skipGroup() {
        // start group field 5, inner int32 field 1 = 1, end group field 5
        byte[] data = write(w -> {
            w.writeTag(5, WireType.START_GROUP);
            w.writeInt32(1, 1);
            w.writeTag(5, WireType.END_GROUP);
            w.writeInt32(6, 7);
        });
        ProtoReader r = reader(data);
        int tag = r.readTag();
        assertEquals(WireType.tag(5, WireType.START_GROUP), tag);
        r.skipField();
        tag = r.readTag();
        assertEquals(WireType.tag(6, WireType.VARINT), tag);
        assertEquals(7, r.readInt32());
    }

    @Test
    void readTagRejectsFieldNumberZero() {
        // Tags 1–7 are field 0 with a non-zero wire type; official protobuf rejects them all.
        for (int wireType = 0; wireType <= 5; wireType++) {
            int tag = wireType; // field 0
            ProtoReader r = reader(bytes(tag));
            assertThrows(ProtoException.class, r::readTag, "wireType=" + wireType);
        }
    }

    @Test
    void constructorRejectsOverflowingSlice() {
        byte[] data = new byte[8];
        assertThrows(IndexOutOfBoundsException.class, () -> ProtoReader.of(data, 4, Integer.MAX_VALUE));
        assertThrows(IndexOutOfBoundsException.class, () -> ProtoReader.of(data, Integer.MAX_VALUE, 4));
    }

    @Test
    void constructorRejectsNullBufferWithNpe() {
        assertThrows(NullPointerException.class, () -> ProtoReader.of(null));
        assertThrows(NullPointerException.class, () -> ProtoReader.of(null, ProtoLimits.DEFAULT));
        assertThrows(NullPointerException.class, () -> ProtoReader.of(null, 0, 0));
        assertThrows(NullPointerException.class, () -> ProtoReader.of(null, 0, 0, ProtoLimits.DEFAULT));
        assertThrows(NullPointerException.class, () -> ProtoReader.of(new byte[4], null));
        assertThrows(NullPointerException.class, () -> ProtoReader.of(new byte[4], 0, 4, null));
    }

    @Test
    void constructorValidatesLimitsAndExposesAccessors() {
        byte[] data = new byte[4];
        ProtoLimits customLimits = ProtoLimits.of(128, 16);
        ProtoReader custom = ProtoReader.of(data, 0, 4, customLimits);
        assertSame(customLimits, custom.limits());
        assertEquals(128, custom.maxMessageSize());
        assertEquals(16, custom.maxDepth());

        ProtoReader full = ProtoReader.of(data, customLimits);
        assertSame(customLimits, full.limits());
        assertEquals(4, full.remaining());
    }

    @Test
    void pushLimitRejectsOverflow() {
        byte[] data = new byte[8];
        ProtoReader r = ProtoReader.of(data, 4, 4, ProtoLimits.of(Integer.MAX_VALUE, 100));
        assertThrows(ProtoException.class, () -> r.pushLimit(Integer.MAX_VALUE));
    }

    @Test
    void malformedVarint() {
        byte[] data = new byte[11];
        for (int i = 0; i < 11; i++) {
            data[i] = (byte) 0x80;
        }
        data[0] = 0x08; // tag field 1 varint
        for (int i = 1; i < 11; i++) {
            data[i] = (byte) 0x80;
        }
        data[10] = (byte) 0x80;
        ProtoReader r = reader(data);
        r.readTag();
        assertThrows(ProtoException.class, r::readInt64);
    }

    @Test
    void truncatedMessage() {
        ProtoReader r = reader(bytes(0x0A, 0x05, 0x61)); // string field 1, len 5, only 1 byte
        r.readTag();
        assertThrows(ProtoException.class, r::readString);
    }

    @Test
    void invalidUtf8() {
        byte[] data = write(w -> {
            w.writeTag(1, WireType.LEN);
            w.writeUInt32NoTag(2);
            w.writeRawByte(0xC3);
            w.writeRawByte(0x28); // invalid continuation
        });
        ProtoReader r = reader(data);
        r.readTag();
        assertThrows(ProtoException.class, r::readString);
    }

    @Test
    void sizeOfStringMatchesWrite() {
        String s = "héllo 世界";
        int size = CodedSize.string(1, s);
        ProtoWriter w = ProtoWriter.of(size);
        w.writeString(1, s);
        assertEquals(size, w.finish().length);
    }

    @Test
    void writeStringNoTagMatchesLengthPrefixedUtf8() {
        String s = "héllo 世界 𝄞";
        byte[] utf8 = s.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        int lenSize = CodedSize.uint32NoTag(utf8.length);
        ProtoWriter w = ProtoWriter.of(lenSize + utf8.length);
        w.writeStringNoTag(s);
        byte[] actual = w.finish();
        assertEquals(lenSize + utf8.length, actual.length);
        ProtoReader r = reader(actual);
        assertEquals(s, r.readString());
    }

    @Test
    void zigzagRoundTrip() {
        int[] values = {0, -1, 1, -2, 2, Integer.MIN_VALUE, Integer.MAX_VALUE};
        for (int v : values) {
            assertEquals(v, ZigZag.decode32(ZigZag.encode32(v)));
        }
        long[] longs = {0L, -1L, 1L, Long.MIN_VALUE, Long.MAX_VALUE};
        for (long v : longs) {
            assertEquals(v, ZigZag.decode64(ZigZag.encode64(v)));
        }
    }

    @Test
    void maxDepthExceeded() {
        NestedCodec codec = new NestedCodec();
        Nested root = new Nested(1);
        Nested cur = root;
        for (int i = 0; i < 8; i++) {
            Nested child = new Nested(i + 2);
            cur.child = child;
            cur = child;
        }
        int size = codec.computeSize(root);
        ProtoWriter w = ProtoWriter.of(size);
        codec.writeTo(w, root);
        byte[] bytes = w.finish();
        ProtoReader shallow = ProtoReader.of(bytes, ProtoLimits.of(64 * 1024, 3));
        ProtoException depthEx = assertThrows(ProtoException.class, () -> codec.readFrom(shallow));
        assertEquals(ProtoException.Kind.LIMIT_EXCEEDED, depthEx.kind());
    }

    @Test
    void tenByteVarintValidNonCanonicalAndCanonical() {
        // 80*9 00 -> 0L
        byte[] zeroNonCanonical = bytes(0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x00);
        assertEquals(0L, reader(zeroNonCanonical).readRawVarint64());
        assertEquals(0, reader(zeroNonCanonical).readRawVarint32());

        // FF*9 00 -> Long.MAX_VALUE (63 lower bits set, bit 63 clear)
        byte[] maxLongNonCanonical = bytes(0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0x00);
        assertEquals(Long.MAX_VALUE, reader(maxLongNonCanonical).readRawVarint64());

        // 80*9 02 -> 0L (bit 1 of 10th byte shifted off)
        byte[] overShiftNonCanonical = bytes(0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x02);
        assertEquals(0L, reader(overShiftNonCanonical).readRawVarint64());

        // Canonical negative 10-byte varints: FF*9 01 -> -1L, 80*9 01 -> Long.MIN_VALUE
        byte[] negOne = bytes(0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0x01);
        assertEquals(-1L, reader(negOne).readRawVarint64());

        byte[] minLong = bytes(0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x01);
        assertEquals(Long.MIN_VALUE, reader(minLong).readRawVarint64());

        // Verify skipField agrees with readRawVarint64 on valid 10-byte varints (with trailing tag)
        for (byte[] valid : new byte[][]{zeroNonCanonical, maxLongNonCanonical, overShiftNonCanonical, negOne, minLong}) {
            byte[] framed = new byte[1 + valid.length + 2];
            framed[0] = 0x08; // field 1 varint
            System.arraycopy(valid, 0, framed, 1, valid.length);
            framed[1 + valid.length] = 0x10; // field 2 varint
            framed[2 + valid.length] = 0x2A; // 42
            ProtoReader r = reader(framed);
            assertEquals(0x08, r.readTag());
            r.skipField();
            assertEquals(0x10, r.readTag());
            assertEquals(42, r.readInt32());
            assertEquals(0, r.readTag());
        }
    }

    @Test
    void tenByteVarintRejectsMalformedConsistentWithSkip() {
        byte[][] malformedCases = {
            // FF*10
            bytes(0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF),
            // 80*9 81
            bytes(0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x81),
            // 80*10
            bytes(0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80),
            // FF*11 (extra byte ensures fast path even with trailing bytes)
            bytes(0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0x01),
            // 80*9 81 00
            bytes(0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x81, 0x00),
        };
        for (byte[] payload : malformedCases) {
            assertThrows(ProtoException.class, () -> reader(payload).readRawVarint64(), toHex(payload));
            assertThrows(ProtoException.class, () -> reader(payload).readRawVarint32(), toHex(payload));

            byte[] framed = new byte[1 + payload.length];
            framed[0] = 0x08;
            System.arraycopy(payload, 0, framed, 1, payload.length);
            ProtoReader r = reader(framed);
            assertEquals(0x08, r.readTag());
            assertThrows(ProtoException.class, r::skipField, "skipField: " + toHex(payload));
        }
    }

    @Test
    void requireOverflowAtMaxIntMessageSize() {
        // field 1 LEN tag (0x0A), length = Integer.MAX_VALUE (FF FF FF FF 07), only 2 payload bytes
        byte[] data = bytes(0x0A, 0xFF, 0xFF, 0xFF, 0xFF, 0x07, 0x01, 0x02);
        ProtoReader r = ProtoReader.of(data, ProtoLimits.of(Integer.MAX_VALUE, 100));
        assertEquals(WireType.tag(1, WireType.LEN), r.readTag());
        assertThrows(ProtoException.class, r::skipField);
    }

    @Test
    void writeBytesDirectAndReadOnlyByteBufferPreservesPosition() {
        byte[] payload = {10, 20, 30, 40, 50, 60, 70, 80};

        // DirectByteBuffer with non-zero position and limit < capacity
        ByteBuffer direct = ByteBuffer.allocateDirect(12);
        direct.put(new byte[]{1, 2});
        direct.put(payload);
        direct.put(new byte[]{99, 100});
        direct.position(2);
        direct.limit(10);
        assertFalse(direct.hasArray());

        int directSize = CodedSize.bytes(1, direct);
        ProtoWriter exactDirect = ProtoWriter.of(directSize);
        exactDirect.writeBytes(1, direct);
        byte[] exactDirectBytes = exactDirect.finish();
        assertEquals(2, direct.position());
        assertEquals(10, direct.limit());

        ProtoReader rd = reader(exactDirectBytes);
        assertEquals(WireType.tag(1, WireType.LEN), rd.readTag());
        assertArrayEquals(payload, rd.readBytes());
        assertEquals(0, rd.readTag());

        // Read-only ByteBuffer (hasArray() == false)
        ByteBuffer readOnly = ByteBuffer.wrap(new byte[]{0, 1, 2, 3, 4, 5, 6}).asReadOnlyBuffer();
        readOnly.position(2);
        readOnly.limit(6);
        assertFalse(readOnly.hasArray());

        int roSize = CodedSize.bytes(2, readOnly);
        ProtoWriter exactRo = ProtoWriter.of(roSize);
        exactRo.writeBytes(2, readOnly);
        byte[] roBytes = exactRo.finish();
        assertEquals(2, readOnly.position());
        assertEquals(6, readOnly.limit());

        ProtoReader rro = reader(roBytes);
        assertEquals(WireType.tag(2, WireType.LEN), rro.readTag());
        assertArrayEquals(new byte[]{2, 3, 4, 5}, rro.readBytes());

        // Empty DirectByteBuffer and empty read-only ByteBuffer
        ByteBuffer emptyDirect = ByteBuffer.allocateDirect(4);
        emptyDirect.position(2).limit(2);
        ProtoWriter emptyW = ProtoWriter.of(CodedSize.bytes(3, emptyDirect));
        emptyW.writeBytes(3, emptyDirect);
        byte[] emptyOut = emptyW.finish();
        assertEquals(2, emptyDirect.position());
        assertEquals(2, emptyDirect.limit());
        ProtoReader rempty = reader(emptyOut);
        assertEquals(WireType.tag(3, WireType.LEN), rempty.readTag());
        assertEquals(0, rempty.readBytes().length);

        // Large DirectByteBuffer forcing growth in growing() writer
        ByteBuffer largeDirect = ByteBuffer.allocateDirect(200);
        for (int i = 0; i < 200; i++) {
            largeDirect.put((byte) i);
        }
        largeDirect.flip();
        largeDirect.position(10);
        byte[] largeEncoded = write(w -> w.writeBytes(4, largeDirect));
        assertEquals(10, largeDirect.position());
        assertEquals(200, largeDirect.limit());
        ProtoReader rlarge = reader(largeEncoded);
        assertEquals(WireType.tag(4, WireType.LEN), rlarge.readTag());
        byte[] largeDecoded = rlarge.readBytes();
        assertEquals(190, largeDecoded.length);
        for (int i = 0; i < 190; i++) {
            assertEquals((byte) (i + 10), largeDecoded[i]);
        }
    }

    @Test
    void writeBoolParity() {
        assertHex("08 01", write(w -> w.writeBool(1, true)));
        assertHex("08 00", write(w -> w.writeBool(1, false)));

        int size = CodedSize.bool(1, true) + CodedSize.bool(2, false);
        ProtoWriter exact = ProtoWriter.of(size);
        exact.writeBool(1, true);
        exact.writeBool(2, false);
        byte[] encoded = exact.finish();
        assertHex("08 01 10 00", encoded);

        ProtoReader r = reader(encoded);
        assertEquals(WireType.tag(1, WireType.VARINT), r.readTag());
        assertTrue(r.readBool());
        assertEquals(WireType.tag(2, WireType.VARINT), r.readTag());
        assertFalse(r.readBool());
        assertEquals(0, r.readTag());
    }

    @Test
    void fixed32AndFixed64EdgeValues() {
        int[] intEdges = {0, 1, -1, 0x80000000, Integer.MAX_VALUE, 0x01020304, 0xFF00AA55};
        for (int v : intEdges) {
            byte[] encoded = write(w -> w.writeFixed32(1, v));
            assertEquals(5, encoded.length);
            assertEquals((byte) v, encoded[1]);
            assertEquals((byte) (v >>> 8), encoded[2]);
            assertEquals((byte) (v >>> 16), encoded[3]);
            assertEquals((byte) (v >>> 24), encoded[4]);
            ProtoReader r = reader(encoded);
            assertEquals(WireType.tag(1, WireType.I32), r.readTag());
            assertEquals(v, r.readFixed32());
        }

        long[] longEdges = {
            0L,
            1L,
            -1L,
            Long.MIN_VALUE,
            Long.MAX_VALUE,
            0x0102030405060708L,
            Double.doubleToRawLongBits(Double.NaN),
            Double.doubleToRawLongBits(-0.0)
        };
        for (long v : longEdges) {
            byte[] encoded = write(w -> w.writeFixed64(1, v));
            assertEquals(9, encoded.length);
            for (int b = 0; b < 8; b++) {
                assertEquals((byte) (v >>> (b * 8)), encoded[1 + b]);
            }
            ProtoReader r = reader(encoded);
            assertEquals(WireType.tag(1, WireType.I64), r.readTag());
            assertEquals(v, r.readFixed64());
        }

        // Double.NaN and -0.0 bit-exact round-trip
        byte[] doubles = write(w -> {
            w.writeDouble(1, Double.NaN);
            w.writeDouble(2, -0.0);
        });
        ProtoReader rd = reader(doubles);
        assertEquals(WireType.tag(1, WireType.I64), rd.readTag());
        assertTrue(Double.isNaN(rd.readDouble()));
        assertEquals(WireType.tag(2, WireType.I64), rd.readTag());
        assertEquals(Double.doubleToRawLongBits(-0.0), Double.doubleToRawLongBits(rd.readDouble()));
    }

    @Test
    void emptyWriterSharesZeroLengthArrayAndRejectsNegativeWriteRawBytes() {
        byte[] a = ProtoWriter.of(0).finish();
        byte[] b = ProtoWriter.of(0).finish();
        byte[] c = ProtoWriter.of(0).toByteArray();
        assertEquals(0, a.length);
        assertSame(a, b);
        assertSame(a, c);

        ProtoWriter w = ProtoWriter.of(16);
        assertThrows(IndexOutOfBoundsException.class, () -> w.writeRawBytes(new byte[4], 0, -1));
        assertThrows(IndexOutOfBoundsException.class, () -> w.writeBytesNoTag(new byte[4], 0, -1));
        assertThrows(IllegalArgumentException.class, () -> ProtoWriter.of(-1));
        assertThrows(IllegalArgumentException.class, () -> WireSpi.newExactWriter(-1, SizeCache.NOOP));
        assertEquals(0, w.position());

        // Pre-tag validation: failing calls must not advance writer position
        assertThrows(NullPointerException.class, () -> w.writeString(1, null));
        assertThrows(NullPointerException.class, () -> w.writeBytes(1, (byte[]) null));
        assertThrows(NullPointerException.class, () -> w.writeBytes(1, null, 0, 0));
        assertThrows(IndexOutOfBoundsException.class, () -> w.writeBytes(1, new byte[2], 1, 2));
        assertThrows(NullPointerException.class, () -> w.writeBytes(1, (ByteBuffer) null));
        assertThrows(NullPointerException.class, () -> w.writeMessage(1, null, new Nested(1)));
        assertThrows(NullPointerException.class, () -> w.writeMessage(1, new NestedCodec(), null));
        assertThrows(NullPointerException.class, () -> w.writeRawBytes(null, 0, 0));
        assertThrows(IndexOutOfBoundsException.class, () -> w.writeRawBytes(new byte[2], 5, 0));
        assertEquals(0, w.position());

        // toByteArray() always returns a copy even when pos == buffer.length
        ProtoWriter exact = ProtoWriter.of(2);
        exact.writeRawByte(0x08);
        exact.writeRawByte(0x01);
        byte[] snap1 = exact.toByteArray();
        snap1[0] = 0x7F;
        byte[] snap2 = exact.toByteArray();
        assertArrayEquals(new byte[]{0x08, 0x01}, snap2);
        assertArrayEquals(new byte[]{0x08, 0x01}, exact.finish());

        // finish() rejects under-filled buffers with an accurate size mismatch message
        ProtoWriter underfilled = ProtoWriter.of(4);
        underfilled.writeRawByte(0x08);
        underfilled.writeRawByte(0x01);
        ProtoException underEx = assertThrows(ProtoException.class, underfilled::finish);
        assertEquals(ProtoException.Kind.ENCODE_ERROR, underEx.kind());
        assertTrue(underEx.getMessage().contains("computed 4"));
        assertTrue(underEx.getMessage().contains("wrote 2"));

        // CodedSize sfixed32 / sfixed64
        assertEquals(CodedSize.fixed32(1), CodedSize.sfixed32(1));
        assertEquals(CodedSize.fixed32(16), CodedSize.sfixed32(16));
        assertEquals(CodedSize.fixed64(1), CodedSize.sfixed64(1));
        assertEquals(CodedSize.fixed64(16), CodedSize.sfixed64(16));
    }

    @Test
    void exactWriterWriteStringNoTagAtExactBoundaryAndOverflow() {
        String longAscii = "a".repeat(200);
        String longUtf8 = "é中𝄞".repeat(50);
        for (String sample : new String[]{"", "a", "é", "中", "héllo 世界 𝄞", longAscii, longUtf8}) {
            byte[] utf8 = sample.getBytes(java.nio.charset.StandardCharsets.UTF_8);
            int encodedLen = CodedSize.uint32NoTag(utf8.length) + utf8.length;
            assertEquals(encodedLen, CodedSize.stringNoTag(sample), sample);

            ProtoWriter w = ProtoWriter.of(60 + encodedLen);
            for (int i = 0; i < 60; i++) {
                w.writeRawByte(0x55);
            }
            assertEquals(60, w.position());
            w.writeStringNoTag(sample);
            byte[] out = w.finish();
            for (int i = 0; i < 60; i++) {
                assertEquals((byte) 0x55, out[i]);
            }
            ProtoReader r = ProtoReader.of(out, 60, encodedLen);
            assertEquals(sample, r.readString());
            assertEquals(0, r.remaining());

            // 1 byte short must fail with ENCODE_ERROR
            ProtoWriter shortWriter = ProtoWriter.of(60 + encodedLen - 1);
            for (int i = 0; i < 60; i++) {
                shortWriter.writeRawByte(0x55);
            }
            ProtoException ex = assertThrows(ProtoException.class, () -> shortWriter.writeStringNoTag(sample));
            assertEquals(ProtoException.Kind.ENCODE_ERROR, ex.kind());
        }
    }

    @Test
    void writeBytesSlicedDirectReadOnlyAndHeapBuffersPreservePositionAndLimit() {
        byte[] raw = new byte[16];
        for (int i = 0; i < raw.length; i++) {
            raw[i] = (byte) (i + 1);
        }
        byte[] expected = {6, 7, 8, 9}; // raw indices 5..8

        // Sliced DirectByteBuffer with non-zero position and limit < capacity
        ByteBuffer baseDirect = ByteBuffer.allocateDirect(16);
        baseDirect.put(raw);
        baseDirect.position(3).limit(11);
        ByteBuffer slicedDirect = baseDirect.slice();
        slicedDirect.position(2).limit(6);
        assertFalse(slicedDirect.hasArray());

        // Sliced read-only ByteBuffer with non-zero position and limit < capacity
        ByteBuffer slicedReadOnly = ByteBuffer.wrap(raw).position(3).limit(11).slice().asReadOnlyBuffer();
        slicedReadOnly.position(2).limit(6);
        assertFalse(slicedReadOnly.hasArray());

        // Sliced heap ByteBuffer with non-zero arrayOffset() and non-zero position()
        ByteBuffer slicedHeap = ByteBuffer.wrap(raw).position(3).limit(11).slice();
        slicedHeap.position(2).limit(6);
        assertTrue(slicedHeap.hasArray());
        assertEquals(3, slicedHeap.arrayOffset());

        for (ByteBuffer buf : new ByteBuffer[]{slicedDirect, slicedReadOnly, slicedHeap}) {
            // Exact writer
            int size = CodedSize.bytes(1, buf);
            ProtoWriter exact = ProtoWriter.of(size);
            exact.writeBytes(1, buf);
            byte[] copied = exact.toByteArray();
            byte[] exactBytes = exact.finish();
            assertEquals(2, buf.position());
            assertEquals(6, buf.limit());

            assertArrayEquals(exactBytes, copied);
            ProtoReader r = reader(exactBytes);
            assertEquals(WireType.tag(1, WireType.LEN), r.readTag());
            assertArrayEquals(expected, r.readBytes());
            assertEquals(0, r.readTag());
        }
    }

    @Test
    void readTagFastAndSlowPathBoundaries() {
        // EOF
        assertEquals(0, reader(new byte[0]).readTag());

        // All 1-byte tags 8..127
        for (int tag = 8; tag <= 127; tag++) {
            ProtoReader r = reader(bytes(tag));
            assertEquals(tag, r.readTag(), "tag=" + tag);
            assertEquals(tag, r.lastTag());
            assertEquals(0, r.readTag());
        }

        // Invalid field 0 tags: 0..7 and overlong 0x80 0x00 / 0x87 0x00
        for (int b = 0; b <= 7; b++) {
            ProtoReader r = reader(bytes(b));
            ProtoException ex = assertThrows(ProtoException.class, r::readTag, "b=" + b);
            assertEquals(ProtoException.Kind.DECODE_ERROR, ex.kind());
        }
        for (byte[] overlongZeroField : new byte[][]{bytes(0x80, 0x00), bytes(0x81, 0x00), bytes(0x87, 0x00)}) {
            ProtoException ex = assertThrows(ProtoException.class, () -> reader(overlongZeroField).readTag());
            assertEquals(ProtoException.Kind.DECODE_ERROR, ex.kind());
        }

        // Truncated multi-byte tag at EOF (covers readTagSlow when p + 1 >= currentLimit)
        ProtoException truncatedTag = assertThrows(ProtoException.class, () -> reader(bytes(0x80)).readTag());
        assertEquals(ProtoException.Kind.DECODE_ERROR, truncatedTag.kind());
        assertTrue(truncatedTag.getMessage().contains("truncated"));

        // 2-byte tags 128..16383
        for (int tag = 128; tag <= 16383; tag++) {
            byte[] encoded = bytes((tag & 0x7F) | 0x80, tag >>> 7);
            ProtoReader r = reader(encoded);
            assertEquals(tag, r.readTag(), "tag=" + tag);
            assertEquals(0, r.readTag());
        }

        // 5-byte max field number (2^29 - 1 = 536_870_911)
        int maxField = (1 << 29) - 1;
        for (int wireType : new int[]{WireType.VARINT, WireType.LEN, WireType.I32}) {
            int tag = WireType.tag(maxField, wireType);
            byte[] encoded = write(w -> w.writeTag(maxField, wireType));
            assertEquals(5, encoded.length);
            ProtoReader r = reader(encoded);
            assertEquals(tag, r.readTag());
            assertEquals(maxField, WireType.fieldNumber(tag));
            assertEquals(wireType, WireType.wireType(tag));
            assertEquals(0, r.readTag());
        }
    }

    @Test
    void readBoolFastAndSlowPathBoundaries() {
        assertFalse(reader(bytes(0x00)).readBool());
        assertTrue(reader(bytes(0x01)).readBool());
        assertTrue(reader(bytes(0x7F)).readBool());
        assertFalse(reader(bytes(0x80, 0x00)).readBool());
        assertTrue(reader(bytes(0x80, 0x01)).readBool());
        assertTrue(reader(bytes(0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0x01)).readBool());
        assertFalse(reader(bytes(0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x00)).readBool());

        byte[][] badBools = {
            new byte[0],
            bytes(0x80),
            bytes(0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80),
            bytes(0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF),
            bytes(0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x01)
        };
        for (byte[] bad : badBools) {
            ProtoException ex = assertThrows(ProtoException.class, () -> reader(bad).readBool(), toHex(bad));
            assertEquals(ProtoException.Kind.DECODE_ERROR, ex.kind());
        }
    }

    @Test
    void varintNoTagAllWidthsExactAndOverflow() {
        int[] intValues = {
            0, 1, 127, 128, 16383, 16384, 2097151, 2097152,
            268435455, 268435456, -1, Integer.MIN_VALUE, Integer.MAX_VALUE
        };
        for (int v : intValues) {
            int width = CodedSize.uint32NoTag(v);
            ProtoWriter exact = ProtoWriter.of(width);
            exact.writeUInt32NoTag(v);
            byte[] encoded = exact.finish();
            assertEquals(width, encoded.length);
            assertEquals(v, reader(encoded).readRawVarint32());

            byte[] padded = new byte[encoded.length + 12];
            System.arraycopy(encoded, 0, padded, 0, encoded.length);
            ProtoReader pr = reader(padded);
            assertEquals(v, pr.readRawVarint32());
            assertEquals(width, pr.position());

            ProtoWriter tooShort = ProtoWriter.of(width - 1);
            ProtoException ex = assertThrows(ProtoException.class, () -> tooShort.writeUInt32NoTag(v));
            assertEquals(ProtoException.Kind.ENCODE_ERROR, ex.kind());
        }

        long[] longValues = {
            0L, 1L, 127L, 128L, 16383L, 16384L, 2097151L, 2097152L,
            268435455L, 268435456L,
            (1L << 35) - 1, 1L << 35,
            (1L << 42) - 1, 1L << 42,
            (1L << 49) - 1, 1L << 49,
            (1L << 56) - 1, 1L << 56,
            -1L, Long.MIN_VALUE, Long.MAX_VALUE
        };
        for (long v : longValues) {
            int width = CodedSize.uint64NoTag(v);
            ProtoWriter exact = ProtoWriter.of(width);
            exact.writeUInt64NoTag(v);
            byte[] encoded = exact.finish();
            assertEquals(width, encoded.length);
            assertEquals(v, reader(encoded).readRawVarint64());

            byte[] padded = new byte[encoded.length + 12];
            System.arraycopy(encoded, 0, padded, 0, encoded.length);
            ProtoReader pr = reader(padded);
            assertEquals(v, pr.readRawVarint64());
            assertEquals(width, pr.position());

            ProtoWriter tooShort = ProtoWriter.of(width - 1);
            ProtoException ex = assertThrows(ProtoException.class, () -> tooShort.writeUInt64NoTag(v));
            assertEquals(ProtoException.Kind.ENCODE_ERROR, ex.kind());
        }
    }

    @Test
    void enterMessageExitMessageAndAbortMessageManageDepthAndLimits() {
        // Normal nested read followed by sibling field.
        byte[] normal = write(w -> {
            w.writeUInt32NoTag(2);
            w.writeRawByte(0x08);
            w.writeRawByte(0x2A);
            w.writeInt32(2, 99);
        });
        ProtoReader r = ProtoReader.of(normal, ProtoLimits.of(1024, 1));
        assertEquals(0, r.depth());
        int old = WireSpi.enterMessage(r);
        assertEquals(1, r.depth());
        assertEquals(WireType.tag(1, WireType.VARINT), r.readTag());
        assertEquals(42, r.readInt32());
        assertEquals(0, r.readTag());
        WireSpi.exitMessage(r, old);
        assertEquals(0, r.depth());
        // Both depth (back to 0) and currentLimit (back to outer end) must be restored.
        assertEquals(WireType.tag(2, WireType.VARINT), r.readTag());
        assertEquals(99, r.readInt32());
        assertEquals(0, r.readTag());

        // Max-depth exceeded throws LIMIT_EXCEEDED without lowering limit or incrementing depth.
        byte[] depthData = write(w -> {
            w.writeUInt32NoTag(3);
            w.writeUInt32NoTag(2);
            w.writeRawByte(0x08);
            w.writeRawByte(0x01);
        });
        ProtoReader oneDepth = ProtoReader.of(depthData, ProtoLimits.of(1024, 1));
        int outer = WireSpi.enterMessage(oneDepth);
        assertEquals(1, oneDepth.depth());
        ProtoException depthEx = assertThrows(ProtoException.class, () -> WireSpi.enterMessage(oneDepth));
        assertEquals(ProtoException.Kind.LIMIT_EXCEEDED, depthEx.kind());
        assertEquals(1, oneDepth.depth());
        assertEquals(2, oneDepth.remaining());
        assertEquals(WireType.tag(1, WireType.VARINT), oneDepth.readTag());
        assertEquals(1, oneDepth.readInt32());
        WireSpi.exitMessage(oneDepth, outer);
        assertEquals(0, oneDepth.depth());
        assertEquals(0, oneDepth.remaining());

        // Unconsumed bytes in exitMessage throws WIRE_FORMAT AND restores depth and currentLimit.
        byte[] unconsumed = write(w -> {
            w.writeUInt32NoTag(2);
            w.writeRawByte(0x08);
            w.writeRawByte(0x07);
            w.writeUInt32NoTag(2);
            w.writeRawByte(0x08);
            w.writeRawByte(0x08);
        });
        ProtoReader ur = ProtoReader.of(unconsumed, ProtoLimits.of(1024, 1));
        int uOld = WireSpi.enterMessage(ur);
        assertEquals(1, ur.depth());
        assertEquals(WireType.tag(1, WireType.VARINT), ur.readTag());
        // Intentionally skip reading the varint value byte.
        ProtoException unconsumedEx = assertThrows(ProtoException.class, () -> WireSpi.exitMessage(ur, uOld));
        assertEquals(ProtoException.Kind.DECODE_ERROR, unconsumedEx.kind());
        assertEquals(0, ur.depth());
        // Advance past the 1 unconsumed byte and confirm depth=0 and outer limit restored via a new enterMessage.
        assertEquals(7, ur.readInt32());
        int nextOld = WireSpi.enterMessage(ur);
        assertEquals(WireType.tag(1, WireType.VARINT), ur.readTag());
        assertEquals(8, ur.readInt32());
        WireSpi.exitMessage(ur, nextOld);
        assertEquals(0, ur.depth());
        assertEquals(0, ur.remaining());

        // abortMessage restores depth and currentLimit so a sibling nested message succeeds at maxDepth=1.
        ProtoReader ar = ProtoReader.of(unconsumed, ProtoLimits.of(1024, 1));
        int aOld = WireSpi.enterMessage(ar);
        assertEquals(1, ar.depth());
        assertEquals(WireType.tag(1, WireType.VARINT), ar.readTag());
        WireSpi.abortMessage(ar, aOld);
        assertEquals(0, ar.depth());
        assertEquals(7, ar.readInt32());
        int aNext = WireSpi.enterMessage(ar);
        assertEquals(WireType.tag(1, WireType.VARINT), ar.readTag());
        assertEquals(8, ar.readInt32());
        WireSpi.exitMessage(ar, aNext);
        assertEquals(0, ar.remaining());
    }

    @Test
    void writeRawShortExactOverflowAndTagParity() {
        for (int fieldNumber : new int[]{16, 2047}) {
            for (int wireType = 0; wireType <= 5; wireType++) {
                int tag = WireType.tag(fieldNumber, wireType);
                int le2 = ((tag & 0x7F) | 0x80) | ((tag >>> 7) << 8);

                ProtoWriter ref = ProtoWriter.of(2);
                ref.writeUInt32NoTag(tag);
                byte[] expected = ref.finish();

                ProtoWriter exact = ProtoWriter.of(2);
                WireSpi.writeRawShort(exact, le2);
                assertArrayEquals(expected, exact.finish(), "f=" + fieldNumber + " wt=" + wireType);

                ProtoWriter oneShort = ProtoWriter.of(1);
                ProtoException ex1 = assertThrows(ProtoException.class, () -> WireSpi.writeRawShort(oneShort, le2));
                assertEquals(ProtoException.Kind.ENCODE_ERROR, ex1.kind());

                ProtoWriter zeroRoom = ProtoWriter.of(0);
                ProtoException ex0 = assertThrows(ProtoException.class, () -> WireSpi.writeRawShort(zeroRoom, le2));
                assertEquals(ProtoException.Kind.ENCODE_ERROR, ex0.kind());
            }
        }
    }

    @Test
    void matchTag1BoundariesMismatchAndEof() {
        // Seed non-zero lastTag via an initial readTag() so we can prove matchTag1 never mutates it.
        ProtoReader seeded = reader(bytes(0x08, 0x7F, 0x10));
        assertEquals(8, seeded.readTag());
        assertEquals(1, seeded.position());
        assertEquals(8, seeded.lastTag());

        // Match advances pos by 1 and preserves lastTag.
        assertTrue(WireSpi.matchTag1(seeded, 127));
        assertEquals(2, seeded.position());
        assertEquals(8, seeded.lastTag());

        // Mismatch returns false without changing pos or lastTag.
        assertFalse(WireSpi.matchTag1(seeded, 8));
        assertEquals(2, seeded.position());
        assertEquals(8, seeded.lastTag());

        // Match second tag (16).
        assertTrue(WireSpi.matchTag1(seeded, 16));
        assertEquals(3, seeded.position());
        assertEquals(8, seeded.lastTag());

        // EOF returns false without changing pos or lastTag.
        assertFalse(WireSpi.matchTag1(seeded, 16));
        assertEquals(3, seeded.position());
        assertEquals(8, seeded.lastTag());

        // Empty buffer EOF returns false.
        ProtoReader empty = reader(new byte[0]);
        assertFalse(WireSpi.matchTag1(empty, 8));
        assertEquals(0, empty.position());
        assertEquals(0, empty.lastTag());

        // Boundary sweep for all valid 1-byte tags 8..127.
        for (int tag = 8; tag <= 127; tag++) {
            ProtoReader r = reader(bytes(tag));
            assertTrue(WireSpi.matchTag1(r, tag), "tag=" + tag);
            assertEquals(1, r.position());
            assertEquals(0, r.lastTag());
            assertFalse(WireSpi.matchTag1(r, tag), "eof tag=" + tag);
        }

        // Multi-byte continuation byte (>= 0x80) never matches a positive 1-byte tag.
        for (byte[] multi : new byte[][]{bytes(0x80), bytes(0x88, 0x00), bytes(0xFF, 0x01)}) {
            ProtoReader r = reader(multi);
            assertFalse(WireSpi.matchTag1(r, 8), toHex(multi));
            assertFalse(WireSpi.matchTag1(r, 127), toHex(multi));
            assertEquals(0, r.position());
            assertEquals(0, r.lastTag());
        }

        // Sliced buffer respects currentLimit, not backing array length.
        byte[] backing = bytes(0x08, 0x10);
        ProtoReader sliced = ProtoReader.of(backing, 0, 1);
        assertTrue(WireSpi.matchTag1(sliced, 8));
        assertFalse(WireSpi.matchTag1(sliced, 16));
        assertEquals(1, sliced.position());
    }

    @Test
    void matchTag2BoundariesMismatchAndEof() {
        for (int fieldNumber : new int[]{16, 2047}) {
            for (int wireType = 0; wireType <= 5; wireType++) {
                int tag = WireType.tag(fieldNumber, wireType);
                int tagLE = ((tag & 0x7F) | 0x80) | ((tag >>> 7) << 8);
                int b0 = tagLE & 0xFF;
                int b1 = (tagLE >>> 8) & 0xFF;

                // Seed lastTag with a leading tag 8 byte.
                ProtoReader r = reader(bytes(0x08, b0, b1));
                assertEquals(8, r.readTag());
                assertEquals(1, r.position());
                assertEquals(8, r.lastTag());

                // Mismatch (different second byte) leaves pos and lastTag unchanged.
                assertFalse(WireSpi.matchTag2(r, tagLE ^ 0x0100), "f=" + fieldNumber + " wt=" + wireType);
                assertEquals(1, r.position());
                assertEquals(8, r.lastTag());

                // Match advances pos by 2 and leaves lastTag unchanged.
                assertTrue(WireSpi.matchTag2(r, tagLE), "f=" + fieldNumber + " wt=" + wireType);
                assertEquals(3, r.position());
                assertEquals(8, r.lastTag());

                // 0 bytes remaining returns false.
                assertFalse(WireSpi.matchTag2(r, tagLE));
                assertEquals(3, r.position());
                assertEquals(8, r.lastTag());

                // 1 byte remaining at EOF (currentLimit - p == 1) returns false without OOB.
                ProtoReader oneLeft = reader(bytes(b0));
                assertFalse(WireSpi.matchTag2(oneLeft, tagLE), "1-byte EOF f=" + fieldNumber + " wt=" + wireType);
                assertEquals(0, oneLeft.position());
                assertEquals(0, oneLeft.lastTag());

                // Sliced buffer with currentLimit - p == 1 where backing[currentLimit] matches b1.
                ProtoReader sliced = ProtoReader.of(bytes(0x08, b0, b1), 0, 2);
                assertEquals(8, sliced.readTag());
                assertEquals(1, sliced.position());
                assertFalse(WireSpi.matchTag2(sliced, tagLE), "sliced 1-byte EOF f=" + fieldNumber + " wt=" + wireType);
                assertEquals(1, sliced.position());
                assertEquals(8, sliced.lastTag());
            }
        }

        // 0 bytes remaining on empty buffer.
        ProtoReader empty = reader(new byte[0]);
        int tag16LE = ((128 & 0x7F) | 0x80) | ((128 >>> 7) << 8);
        assertFalse(WireSpi.matchTag2(empty, tag16LE));
        assertEquals(0, empty.position());
        assertEquals(0, empty.lastTag());

        // Mismatch when first byte differs or input is a 3-byte tag sequence.
        ProtoReader threeByte = reader(bytes(0x80, 0x80, 0x01));
        assertFalse(WireSpi.matchTag2(threeByte, tag16LE));
        assertEquals(0, threeByte.position());
        assertEquals(0, threeByte.lastTag());
    }

    private static byte[] write(WriterOp op) {
        ProtoWriter writer = ProtoWriter.of(4096);
        op.write(writer);
        return writer.toByteArray();
    }

    private static ProtoReader reader(byte[] data) {
        return ProtoReader.of(data);
    }

    private static byte[] bytes(int... values) {
        byte[] out = new byte[values.length];
        for (int i = 0; i < values.length; i++) {
            out[i] = (byte) values[i];
        }
        return out;
    }

    private static void assertHex(String hex, byte[] actual) {
        assertArrayEquals(parseHex(hex), actual, () -> toHex(actual));
    }

    static byte[] parseHex(String hex) {
        String[] parts = hex.trim().split("\\s+");
        byte[] out = new byte[parts.length];
        for (int i = 0; i < parts.length; i++) {
            out[i] = (byte) Integer.parseInt(parts[i], 16);
        }
        return out;
    }

    static String toHex(byte[] data) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < data.length; i++) {
            if (i > 0) {
                sb.append(' ');
            }
            sb.append(String.format("%02x", data[i] & 0xFF));
        }
        return sb.toString();
    }

    @FunctionalInterface
    interface WriterOp {
        void write(ProtoWriter w);
    }

    static final class Nested {
        final int a;
        Nested child;

        Nested(int a) {
            this.a = a;
        }
    }

    static final class NestedCodec extends ProtoCodec<Nested> {
        @Override
        public Class<Nested> type() {
            return Nested.class;
        }

        @Override
        public int computeSize(Nested value) {
            int size = 0;
            if (value.a != 0) {
                size += CodedSize.int32(1, value.a);
            }
            if (value.child != null) {
                size += CodedSize.message(2, this, value.child);
            }
            return size;
        }

        @Override
        public void writeTo(ProtoWriter writer, Nested value) {
            if (value.a != 0) {
                writer.writeInt32(1, value.a);
            }
            if (value.child != null) {
                writer.writeMessage(2, this, value.child);
            }
        }

        @Override
        public Nested readFrom(ProtoReader reader) {
            int a = 0;
            Nested child = null;
            int tag;
            while ((tag = reader.readTag()) != 0) {
                switch (tag) {
                    case 8 -> a = reader.readInt32();
                    case 18 -> child = reader.readMessage(this);
                    default -> reader.skipField();
                }
            }
            Nested n = new Nested(a);
            n.child = child;
            return n;
        }
    }

    @Test
    void writeInt32NoTagNegativeFastPathAndBoundaries() {
        int[] negatives = {
            -1, -2, -127, -128, -129, -16_383, -16_384, -(1 << 21), -(1 << 28),
            Integer.MIN_VALUE, Integer.MIN_VALUE + 1, 0x8000_0001, 0xABCD_EF01
        };
        for (int v : negatives) {
            // Independent reference 10-byte varint64 encoding of sign-extended (long) v
            byte[] expected = new byte[10];
            long u = v;
            for (int i = 0; i < 9; i++) {
                expected[i] = (byte) ((u & 0x7FL) | 0x80L);
                u >>>= 7;
            }
            expected[9] = (byte) u;

            // Exact 10-byte remaining buffer (hits fast path at pos == buffer.length - 10)
            ProtoWriter exact = ProtoWriter.of(10);
            exact.writeInt32NoTag(v);
            byte[] out10 = exact.finish();
            assertArrayEquals(expected, out10, "exact 10B v=" + v);
            assertEquals(v, ProtoReader.of(out10).readInt32());

            // 11-byte remaining buffer with 1B prefix + 1B trailer
            ProtoWriter padded = ProtoWriter.of(12);
            padded.writeRawByte(0x5A);
            padded.writeInt32NoTag(v);
            padded.writeRawByte(0x3C);
            byte[] out12 = padded.finish();
            assertEquals((byte) 0x5A, out12[0]);
            assertEquals((byte) 0x3C, out12[11]);
            assertArrayEquals(expected, java.util.Arrays.copyOfRange(out12, 1, 11), "padded v=" + v);

            // 9-byte remaining buffer throws ENCODE_ERROR
            ProtoWriter short9 = ProtoWriter.of(9);
            ProtoException ex = assertThrows(ProtoException.class, () -> short9.writeInt32NoTag(v));
            assertEquals(ProtoException.Kind.ENCODE_ERROR, ex.kind());
        }
    }
}
