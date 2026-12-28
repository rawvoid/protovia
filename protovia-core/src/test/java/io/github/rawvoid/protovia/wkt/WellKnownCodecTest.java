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

package io.github.rawvoid.protovia.wkt;

import io.github.rawvoid.protovia.ProtoAny;
import io.github.rawvoid.protovia.ProtoException;
import io.github.rawvoid.protovia.ProtoCodec;
import io.github.rawvoid.protovia.wire.CodedSize;
import io.github.rawvoid.protovia.wire.ProtoReader;
import io.github.rawvoid.protovia.wire.ProtoWriter;
import org.junit.jupiter.api.Test;

import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

/**
 * @author Rawvoid
 */
class WellKnownCodecTest {

    @Test
    void int32ValueOmitsZero() {
        assertEquals(0, encode(WrapperProtoCodecs.INT32, new Int32Value(0)).length);
        assertArrayEquals(new byte[]{0x08, 0x2A}, encode(WrapperProtoCodecs.INT32, new Int32Value(42)));
        assertEquals(new Int32Value(42), decode(WrapperProtoCodecs.INT32, new byte[]{0x08, 0x2A}));
        assertEquals(new Int32Value(0), decode(WrapperProtoCodecs.INT32, new byte[0]));
    }

    @Test
    void stringAndBytesOmitEmpty() {
        assertEquals(0, encode(WrapperProtoCodecs.STRING, new StringValue("")).length);
        assertArrayEquals(new byte[]{0x0A, 0x02, 'h', 'i'}, encode(WrapperProtoCodecs.STRING, new StringValue("hi")));
        assertEquals(0, encode(WrapperProtoCodecs.BYTES, new BytesValue(new byte[0])).length);
        assertEquals(new BytesValue(new byte[]{1, 2}), decode(WrapperProtoCodecs.BYTES, new byte[]{0x0A, 0x02, 1, 2}));
        assertSame(new BytesValue(null).value(), new BytesValue(new byte[0]).value());
        assertEquals("BytesValue{0 bytes}", new BytesValue(null).toString());
        assertEquals("BytesValue{3 bytes}", new BytesValue(new byte[]{1, 2, 3}).toString());
    }

    @Test
    void floatWritesNegativeZero() {
        byte[] bits = encode(WrapperProtoCodecs.FLOAT, new FloatValue(-0.0f));
        assertTrue(bits.length > 0);
        assertEquals(Float.floatToRawIntBits(-0.0f),
            Float.floatToRawIntBits(decode(WrapperProtoCodecs.FLOAT, bits).value()));
    }

    @Test
    void allNineWrappersDefaultNonZeroSignBitMergeAndUnknownSkip() {
        assertWrapperContract(WrapperProtoCodecs.DOUBLE, new DoubleValue(0D), new DoubleValue(3.25D));
        assertWrapperContract(WrapperProtoCodecs.FLOAT, new FloatValue(0F), new FloatValue(-2.5F));
        assertWrapperContract(WrapperProtoCodecs.INT64, new Int64Value(0L), new Int64Value(-1234567890123L));
        assertWrapperContract(WrapperProtoCodecs.UINT64, new UInt64Value(0L), new UInt64Value(-1L));
        assertWrapperContract(WrapperProtoCodecs.INT32, new Int32Value(0), new Int32Value(-42));
        assertWrapperContract(WrapperProtoCodecs.UINT32, new UInt32Value(0), new UInt32Value(Integer.MAX_VALUE));
        assertWrapperContract(WrapperProtoCodecs.BOOL, new BoolValue(false), new BoolValue(true));
        assertWrapperContract(WrapperProtoCodecs.STRING, new StringValue(""), new StringValue("héllo 世界"));
        assertWrapperContract(WrapperProtoCodecs.BYTES, new BytesValue(new byte[0]), new BytesValue(new byte[]{1, 2, 3}));

        // Double -0.0 sign bit preserved
        byte[] negZeroDouble = encode(WrapperProtoCodecs.DOUBLE, new DoubleValue(-0.0D));
        assertEquals(9, negZeroDouble.length);
        assertEquals(Double.doubleToRawLongBits(-0.0D),
            Double.doubleToRawLongBits(decode(WrapperProtoCodecs.DOUBLE, negZeroDouble).value()));

        // Double merge preserves existing on empty/unknown, overrides on field 1
        byte[] unknownOnly = encodeUnknownFields();
        assertEquals(Double.doubleToRawLongBits(-0.0D),
            Double.doubleToRawLongBits(
                WrapperProtoCodecs.DOUBLE.mergeFrom(ProtoReader.of(unknownOnly), new DoubleValue(-0.0D)).value()));

        // BoolValue explicit false on wire overrides existing true
        BoolValue mergedFalse = WrapperProtoCodecs.BOOL.mergeFrom(
            ProtoReader.of(new byte[]{0x08, 0x00}), new BoolValue(true));
        assertFalse(mergedFalse.value());

        // Int32Value explicit zero on wire overrides existing non-zero
        Int32Value mergedZero = WrapperProtoCodecs.INT32.mergeFrom(
            ProtoReader.of(new byte[]{0x08, 0x00}), new Int32Value(99));
        assertEquals(0, mergedZero.value());

        // StringValue & BytesValue explicit empty on wire override existing non-empty
        assertEquals("", WrapperProtoCodecs.STRING.mergeFrom(
            ProtoReader.of(new byte[]{0x0A, 0x00}), new StringValue("kept")).value());
        assertArrayEquals(new byte[0], WrapperProtoCodecs.BYTES.mergeFrom(
            ProtoReader.of(new byte[]{0x0A, 0x00}), new BytesValue(new byte[]{9})).value());

        // Unknown fields before and after field 1 are skipped cleanly for every wrapper
        byte[] wrappedWithUnknown = concat(unknownOnly, encode(WrapperProtoCodecs.INT64, new Int64Value(777L)), unknownOnly);
        assertEquals(new Int64Value(777L), decode(WrapperProtoCodecs.INT64, wrappedWithUnknown));
        assertEquals(new UInt64Value(777L),
            decode(WrapperProtoCodecs.UINT64, concat(unknownOnly, encode(WrapperProtoCodecs.UINT64, new UInt64Value(777L)))));
        assertEquals(new UInt32Value(123),
            decode(WrapperProtoCodecs.UINT32, concat(unknownOnly, encode(WrapperProtoCodecs.UINT32, new UInt32Value(123)))));
        assertEquals(new BoolValue(true),
            decode(WrapperProtoCodecs.BOOL, concat(unknownOnly, encode(WrapperProtoCodecs.BOOL, new BoolValue(true)))));
        assertEquals(new StringValue("ok"),
            decode(WrapperProtoCodecs.STRING, concat(unknownOnly, encode(WrapperProtoCodecs.STRING, new StringValue("ok")))));
        assertEquals(new BytesValue(new byte[]{7}),
            decode(WrapperProtoCodecs.BYTES,
                concat(unknownOnly, encode(WrapperProtoCodecs.BYTES, new BytesValue(new byte[]{7})))));
        assertEquals(new FloatValue(1.5F),
            decode(WrapperProtoCodecs.FLOAT, concat(unknownOnly, encode(WrapperProtoCodecs.FLOAT, new FloatValue(1.5F)))));
        assertEquals(new DoubleValue(2.5D),
            decode(WrapperProtoCodecs.DOUBLE, concat(unknownOnly, encode(WrapperProtoCodecs.DOUBLE, new DoubleValue(2.5D)))));
    }

    @Test
    void anyOmitsEmptyFields() {
        assertEquals(0, encode(AnyProtoCodec.INSTANCE, new ProtoAny("", new byte[0])).length);
        ProtoAny emptyRead = decode(AnyProtoCodec.INSTANCE, new byte[0]);
        assertEquals("", emptyRead.typeUrl());
        assertEquals(0, emptyRead.value().length);

        ProtoAny packed = new ProtoAny("type.googleapis.com/User", new byte[]{0x0A, 0x01, 'a'});
        ProtoAny back = decode(AnyProtoCodec.INSTANCE, encode(AnyProtoCodec.INSTANCE, packed));
        assertEquals(packed, back);

        // mergeFrom keeps missing fields and skips unknown fields
        ProtoAny onlyUrl = new ProtoAny("type.googleapis.com/Other", new byte[0]);
        ProtoAny mergedUrl = AnyProtoCodec.INSTANCE.mergeFrom(
            ProtoReader.of(concat(encode(AnyProtoCodec.INSTANCE, onlyUrl), encodeUnknownFields())), packed);
        assertEquals("type.googleapis.com/Other", mergedUrl.typeUrl());
        assertArrayEquals(new byte[]{0x0A, 0x01, 'a'}, mergedUrl.value());

        ProtoAny onlyPayload = new ProtoAny("", new byte[]{0x10, 0x02});
        ProtoAny mergedPayload = AnyProtoCodec.INSTANCE.mergeFrom(
            ProtoReader.of(encode(AnyProtoCodec.INSTANCE, onlyPayload)), packed);
        assertEquals("type.googleapis.com/User", mergedPayload.typeUrl());
        assertArrayEquals(new byte[]{0x10, 0x02}, mergedPayload.value());
    }

    private static <T> void assertWrapperContract(ProtoCodec<T> codec, T zero, T nonZero) {
        assertEquals(0, codec.computeSize(zero));
        assertEquals(0, encode(codec, zero).length);
        assertEquals(zero, decode(codec, new byte[0]));
        assertEquals(zero, codec.mergeFrom(ProtoReader.of(new byte[0]), null));
        assertEquals(nonZero, codec.mergeFrom(ProtoReader.of(new byte[0]), nonZero));

        byte[] encoded = encode(codec, nonZero);
        assertTrue(encoded.length > 0);
        assertEquals(nonZero, decode(codec, encoded));
        assertEquals(nonZero, codec.mergeFrom(ProtoReader.of(encoded), zero));
    }

    private static byte[] encodeUnknownFields() {
        int size = CodedSize.int32(9, 123)
            + CodedSize.string(10, "skip")
            + CodedSize.fixed32(11)
            + CodedSize.fixed64(12);
        ProtoWriter w = ProtoWriter.of(size);
        w.writeInt32(9, 123);
        w.writeString(10, "skip");
        w.writeFixed32(11, 0x11223344);
        w.writeFixed64(12, 0x1122334455667788L);
        return w.finish();
    }

    private static byte[] concat(byte[]... arrays) {
        int len = 0;
        for (byte[] a : arrays) {
            len += a.length;
        }
        byte[] out = new byte[len];
        int pos = 0;
        for (byte[] a : arrays) {
            System.arraycopy(a, 0, out, pos, a.length);
            pos += a.length;
        }
        return out;
    }

    @Test
    void timestampMergeKeepsExistingNanos() {
        Instant existing = Instant.ofEpochSecond(10, 250);
        byte[] onlySeconds = encode(TimestampProtoCodec.INSTANCE, Instant.ofEpochSecond(20, 0));
        Instant merged = TimestampProtoCodec.INSTANCE.mergeFrom(
            ProtoReader.of(onlySeconds), existing);
        assertEquals(Instant.ofEpochSecond(20, 250), merged);
    }

    @Test
    void timestampRejectsOutOfRangeSeconds() {
        ProtoException high = assertThrows(ProtoException.class,
            () -> decode(TimestampProtoCodec.INSTANCE, encodeSecondsAndNanos(Long.MAX_VALUE, 0)));
        assertInstanceOf(DateTimeException.class, high.getCause());

        ProtoException low = assertThrows(ProtoException.class,
            () -> decode(TimestampProtoCodec.INSTANCE, encodeSecondsAndNanos(Long.MIN_VALUE, 0)));
        assertInstanceOf(DateTimeException.class, low.getCause());
    }

    @Test
    void durationRejectsOutOfRange() {
        ProtoException overflow = assertThrows(ProtoException.class,
            () -> decode(DurationProtoCodec.INSTANCE, encodeSecondsAndNanos(Long.MIN_VALUE, -1)));
        assertInstanceOf(ArithmeticException.class, overflow.getCause());

        assertThrows(ProtoException.class,
            () -> decode(DurationProtoCodec.INSTANCE, encodeSecondsAndNanos(1L, -1)));
        assertThrows(ProtoException.class,
            () -> decode(DurationProtoCodec.INSTANCE, encodeSecondsAndNanos(0L, 1_000_000_000)));
        assertThrows(ProtoException.class,
            () -> decode(DurationProtoCodec.INSTANCE, encodeSecondsAndNanos(0L, -1_000_000_000)));
    }

    @Test
    void durationNegativeRoundTrip() {
        Duration d = Duration.ofSeconds(-2, 750_000_000); // -1.25s -> wire (-1, -250_000_000)
        assertEquals(d, decode(DurationProtoCodec.INSTANCE, encode(DurationProtoCodec.INSTANCE, d)));

        Duration minSec = Duration.ofSeconds(Long.MIN_VALUE, 0);
        assertEquals(minSec, decode(DurationProtoCodec.INSTANCE, encode(DurationProtoCodec.INSTANCE, minSec)));
    }

    @Test
    void wrapperFullNames() {
        assertEquals("google.protobuf.DoubleValue", WrapperProtoCodecs.DOUBLE.protoFullName());
        assertEquals("google.protobuf.FloatValue", WrapperProtoCodecs.FLOAT.protoFullName());
        assertEquals("google.protobuf.Int64Value", WrapperProtoCodecs.INT64.protoFullName());
        assertEquals("google.protobuf.UInt64Value", WrapperProtoCodecs.UINT64.protoFullName());
        assertEquals("google.protobuf.Int32Value", WrapperProtoCodecs.INT32.protoFullName());
        assertEquals("google.protobuf.UInt32Value", WrapperProtoCodecs.UINT32.protoFullName());
        assertEquals("google.protobuf.BoolValue", WrapperProtoCodecs.BOOL.protoFullName());
        assertEquals("google.protobuf.StringValue", WrapperProtoCodecs.STRING.protoFullName());
        assertEquals("google.protobuf.BytesValue", WrapperProtoCodecs.BYTES.protoFullName());
        assertEquals("google.protobuf.Any", AnyProtoCodec.INSTANCE.protoFullName());
        assertEquals("google.protobuf.Timestamp", TimestampProtoCodec.INSTANCE.protoFullName());
        assertEquals("google.protobuf.Duration", DurationProtoCodec.INSTANCE.protoFullName());
    }

    @Test
    void timestampSpeculativeAndFallbackPaths() {
        // Canonical [1, 2]
        byte[] canonical = encodeSecondsAndNanos(100L, 250);
        assertEquals(Instant.ofEpochSecond(100L, 250), decode(TimestampProtoCodec.INSTANCE, canonical));

        // Omitted field 1, omitted field 2, both omitted
        Instant base = Instant.ofEpochSecond(50L, 750);
        assertEquals(Instant.ofEpochSecond(50L, 999),
            TimestampProtoCodec.INSTANCE.mergeFrom(ProtoReader.of(encodeSecondsAndNanos(0L, 999)), base));
        assertEquals(Instant.ofEpochSecond(88L, 750),
            TimestampProtoCodec.INSTANCE.mergeFrom(ProtoReader.of(encodeSecondsAndNanos(88L, 0)), base));
        assertEquals(base, TimestampProtoCodec.INSTANCE.mergeFrom(ProtoReader.of(new byte[0]), base));

        // Reversed [2, 1]
        byte[] reversed = concat(encodeSecondsAndNanos(0L, 333), encodeSecondsAndNanos(77L, 0));
        assertEquals(Instant.ofEpochSecond(77L, 333), decode(TimestampProtoCodec.INSTANCE, reversed));
        assertEquals(Instant.ofEpochSecond(77L, 333),
            TimestampProtoCodec.INSTANCE.mergeFrom(ProtoReader.of(reversed), base));

        // Duplicate tags [1, 1] and [2, 2] (last-wins)
        byte[] dupSec = concat(encodeSecondsAndNanos(10L, 0), encodeSecondsAndNanos(20L, 0));
        assertEquals(Instant.ofEpochSecond(20L, 0), decode(TimestampProtoCodec.INSTANCE, dupSec));
        byte[] dupNanos = concat(encodeSecondsAndNanos(0L, 11), encodeSecondsAndNanos(0L, 22));
        assertEquals(Instant.ofEpochSecond(0L, 22), decode(TimestampProtoCodec.INSTANCE, dupNanos));
        byte[] dupBoth = concat(
            encodeSecondsAndNanos(1L, 0),
            encodeSecondsAndNanos(2L, 0),
            encodeSecondsAndNanos(0L, 3),
            encodeSecondsAndNanos(0L, 4));
        assertEquals(Instant.ofEpochSecond(2L, 4), decode(TimestampProtoCodec.INSTANCE, dupBoth));

        // Interleaved unknown fields [99, 1, 100, 2]
        byte[] interleaved = concat(
            encodeUnknownVarint(99, 1),
            encodeSecondsAndNanos(123L, 0),
            encodeUnknownString(100, "skip"),
            encodeSecondsAndNanos(0L, 456));
        assertEquals(Instant.ofEpochSecond(123L, 456), decode(TimestampProtoCodec.INSTANCE, interleaved));

        // Overlong varint tag 0x88 0x00 for tag 8 (field 1 varint)
        byte[] overlong = new byte[]{(byte) 0x88, 0x00, 0x2A, (byte) 0x90, 0x00, 0x07};
        assertEquals(Instant.ofEpochSecond(42L, 7), decode(TimestampProtoCodec.INSTANCE, overlong));
    }

    @Test
    void durationSpeculativeAndFallbackPaths() {
        // Canonical [1, 2]
        byte[] canonical = encodeSecondsAndNanos(12L, 345);
        assertEquals(Duration.ofSeconds(12L, 345), decode(DurationProtoCodec.INSTANCE, canonical));

        // Omitted field 1, omitted field 2, both omitted
        Duration base = Duration.ofSeconds(30L, 500);
        assertEquals(Duration.ofSeconds(30L, 900),
            DurationProtoCodec.INSTANCE.mergeFrom(ProtoReader.of(encodeSecondsAndNanos(0L, 900)), base));
        assertEquals(Duration.ofSeconds(40L, 500),
            DurationProtoCodec.INSTANCE.mergeFrom(ProtoReader.of(encodeSecondsAndNanos(40L, 0)), base));
        assertEquals(base, DurationProtoCodec.INSTANCE.mergeFrom(ProtoReader.of(new byte[0]), base));

        // Reversed [2, 1]
        byte[] reversed = concat(encodeSecondsAndNanos(0L, 222), encodeSecondsAndNanos(55L, 0));
        assertEquals(Duration.ofSeconds(55L, 222), decode(DurationProtoCodec.INSTANCE, reversed));
        assertEquals(Duration.ofSeconds(55L, 222),
            DurationProtoCodec.INSTANCE.mergeFrom(ProtoReader.of(reversed), base));

        // Duplicate tags [1, 1] and [2, 2] (last-wins)
        byte[] dupSec = concat(encodeSecondsAndNanos(5L, 0), encodeSecondsAndNanos(9L, 0));
        assertEquals(Duration.ofSeconds(9L, 0), decode(DurationProtoCodec.INSTANCE, dupSec));
        byte[] dupNanos = concat(encodeSecondsAndNanos(0L, 10), encodeSecondsAndNanos(0L, 20));
        assertEquals(Duration.ofSeconds(0L, 20), decode(DurationProtoCodec.INSTANCE, dupNanos));

        // Interleaved unknown fields [99, 1, 100, 2]
        byte[] interleaved = concat(
            encodeUnknownVarint(99, 7),
            encodeSecondsAndNanos(15L, 0),
            encodeUnknownString(100, "x"),
            encodeSecondsAndNanos(0L, 888));
        assertEquals(Duration.ofSeconds(15L, 888), decode(DurationProtoCodec.INSTANCE, interleaved));

        // Overlong varint tag 0x88 0x00 for tag 8 and 0x90 0x00 for tag 16
        byte[] overlong = new byte[]{(byte) 0x88, 0x00, 0x0B, (byte) 0x90, 0x00, 0x09};
        assertEquals(Duration.ofSeconds(11L, 9), decode(DurationProtoCodec.INSTANCE, overlong));
    }

    @Test
    void anySpeculativeAndFallbackPaths() {
        ProtoAny urlPart = new ProtoAny("type.googleapis.com/A", new byte[0]);
        ProtoAny valPart = new ProtoAny("", new byte[]{1, 2, 3});
        ProtoAny base = new ProtoAny("type.googleapis.com/Base", new byte[]{9});

        // Canonical [1, 2]
        byte[] canonical = encode(AnyProtoCodec.INSTANCE, new ProtoAny("type.googleapis.com/A", new byte[]{1, 2, 3}));
        assertEquals(new ProtoAny("type.googleapis.com/A", new byte[]{1, 2, 3}), decode(AnyProtoCodec.INSTANCE, canonical));

        // Omitted field 1, omitted field 2
        assertEquals(new ProtoAny("type.googleapis.com/Base", new byte[]{1, 2, 3}),
            AnyProtoCodec.INSTANCE.mergeFrom(ProtoReader.of(encode(AnyProtoCodec.INSTANCE, valPart)), base));
        assertEquals(new ProtoAny("type.googleapis.com/A", new byte[]{9}),
            AnyProtoCodec.INSTANCE.mergeFrom(ProtoReader.of(encode(AnyProtoCodec.INSTANCE, urlPart)), base));

        // Reversed [2, 1]
        byte[] reversed = concat(encode(AnyProtoCodec.INSTANCE, valPart), encode(AnyProtoCodec.INSTANCE, urlPart));
        assertEquals(new ProtoAny("type.googleapis.com/A", new byte[]{1, 2, 3}), decode(AnyProtoCodec.INSTANCE, reversed));

        // Duplicate [1, 1] and [2, 2] (last-wins)
        byte[] dupUrl = concat(
            encode(AnyProtoCodec.INSTANCE, new ProtoAny("old", new byte[0])),
            encode(AnyProtoCodec.INSTANCE, new ProtoAny("new", new byte[0])));
        assertEquals(new ProtoAny("new", new byte[0]), decode(AnyProtoCodec.INSTANCE, dupUrl));
        byte[] dupVal = concat(
            encode(AnyProtoCodec.INSTANCE, new ProtoAny("", new byte[]{1})),
            encode(AnyProtoCodec.INSTANCE, new ProtoAny("", new byte[]{2, 3})));
        assertEquals(new ProtoAny("", new byte[]{2, 3}), decode(AnyProtoCodec.INSTANCE, dupVal));

        // Interleaved unknown fields [99, 1, 100, 2]
        byte[] interleaved = concat(
            encodeUnknownVarint(99, 42),
            encode(AnyProtoCodec.INSTANCE, urlPart),
            encodeUnknownString(100, "mid"),
            encode(AnyProtoCodec.INSTANCE, valPart));
        assertEquals(new ProtoAny("type.googleapis.com/A", new byte[]{1, 2, 3}),
            decode(AnyProtoCodec.INSTANCE, interleaved));

        // Overlong varint tag 0x8A 0x00 for tag 10 (field 1 LEN) and 0x92 0x00 for tag 18 (field 2 LEN)
        byte[] overlong = new byte[]{
            (byte) 0x8A, 0x00, 0x02, 'h', 'i',
            (byte) 0x92, 0x00, 0x02, 0x04, 0x05
        };
        assertEquals(new ProtoAny("hi", new byte[]{4, 5}), decode(AnyProtoCodec.INSTANCE, overlong));
    }

    @Test
    void allNineWrappersDuplicateInterleavedAndOverlongTags() {
        assertWrapperFallbacks(WrapperProtoCodecs.DOUBLE, new DoubleValue(1.5D), new DoubleValue(2.5D),
            new byte[]{(byte) 0x89, 0x00, 0, 0, 0, 0, 0, 0, 0, 0x40}, new DoubleValue(2.0D));
        assertWrapperFallbacks(WrapperProtoCodecs.FLOAT, new FloatValue(1.5F), new FloatValue(3.5F),
            new byte[]{(byte) 0x8D, 0x00, 0, 0, 0, 0x40}, new FloatValue(2.0F));
        assertWrapperFallbacks(WrapperProtoCodecs.INT64, new Int64Value(10L), new Int64Value(20L),
            new byte[]{(byte) 0x88, 0x00, 0x2A}, new Int64Value(42L));
        assertWrapperFallbacks(WrapperProtoCodecs.UINT64, new UInt64Value(11L), new UInt64Value(21L),
            new byte[]{(byte) 0x88, 0x00, 0x2A}, new UInt64Value(42L));
        assertWrapperFallbacks(WrapperProtoCodecs.INT32, new Int32Value(12), new Int32Value(22),
            new byte[]{(byte) 0x88, 0x00, 0x2A}, new Int32Value(42));
        assertWrapperFallbacks(WrapperProtoCodecs.UINT32, new UInt32Value(13), new UInt32Value(23),
            new byte[]{(byte) 0x88, 0x00, 0x2A}, new UInt32Value(42));
        assertWrapperFallbacks(WrapperProtoCodecs.BOOL, new BoolValue(false), new BoolValue(true),
            new byte[]{(byte) 0x88, 0x00, 0x01}, new BoolValue(true));
        assertWrapperFallbacks(WrapperProtoCodecs.STRING, new StringValue("a"), new StringValue("b"),
            new byte[]{(byte) 0x8A, 0x00, 0x02, 'o', 'k'}, new StringValue("ok"));
        assertWrapperFallbacks(WrapperProtoCodecs.BYTES,
            new BytesValue(new byte[]{1}), new BytesValue(new byte[]{2, 3}),
            new byte[]{(byte) 0x8A, 0x00, 0x02, 7, 8}, new BytesValue(new byte[]{7, 8}));
    }

    private static <T> void assertWrapperFallbacks(
        ProtoCodec<T> codec, T first, T second, byte[] overlongWire, T overlongExpected) {
        // Duplicate [1, 1] -> last-wins
        byte[] dup = concat(encode(codec, first), encode(codec, second));
        assertEquals(second, decode(codec, dup), codec.protoFullName() + " duplicate");

        // Interleaved unknowns [99, 1, 100]
        byte[] interleaved = concat(encodeUnknownVarint(99, 1), encode(codec, second), encodeUnknownString(100, "z"));
        assertEquals(second, decode(codec, interleaved), codec.protoFullName() + " interleaved");

        // Overlong varint tag falls back cleanly
        assertEquals(overlongExpected, decode(codec, overlongWire), codec.protoFullName() + " overlong");
    }

    private static byte[] encodeUnknownVarint(int fieldNumber, int value) {
        ProtoWriter w = ProtoWriter.of(CodedSize.int32(fieldNumber, value));
        w.writeInt32(fieldNumber, value);
        return w.finish();
    }

    private static byte[] encodeUnknownString(int fieldNumber, String value) {
        ProtoWriter w = ProtoWriter.of(CodedSize.string(fieldNumber, value));
        w.writeString(fieldNumber, value);
        return w.finish();
    }

    private static <T> byte[] encode(ProtoCodec<T> codec, T value) {
        int size = codec.computeSize(value);
        ProtoWriter writer = ProtoWriter.of(size);
        codec.writeTo(writer, value);
        return writer.finish();
    }

    private static <T> T decode(ProtoCodec<T> codec, byte[] bytes) {
        return codec.readFrom(ProtoReader.of(bytes));
    }

    private static byte[] encodeSecondsAndNanos(long seconds, int nanos) {
        int size = 0;
        if (seconds != 0L) {
            size += CodedSize.int64(1, seconds);
        }
        if (nanos != 0) {
            size += CodedSize.int32(2, nanos);
        }
        ProtoWriter writer = ProtoWriter.of(size);
        if (seconds != 0L) {
            writer.writeInt64(1, seconds);
        }
        if (nanos != 0) {
            writer.writeInt32(2, nanos);
        }
        return writer.finish();
    }
}
