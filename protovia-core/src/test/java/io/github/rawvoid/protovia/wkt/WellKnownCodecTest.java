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
        assertEquals(0, encode(WrapperCodecs.INT32, new Int32Value(0)).length);
        assertArrayEquals(new byte[]{0x08, 0x2A}, encode(WrapperCodecs.INT32, new Int32Value(42)));
        assertEquals(new Int32Value(42), decode(WrapperCodecs.INT32, new byte[]{0x08, 0x2A}));
        assertEquals(new Int32Value(0), decode(WrapperCodecs.INT32, new byte[0]));
    }

    @Test
    void stringAndBytesOmitEmpty() {
        assertEquals(0, encode(WrapperCodecs.STRING, new StringValue("")).length);
        assertArrayEquals(new byte[]{0x0A, 0x02, 'h', 'i'}, encode(WrapperCodecs.STRING, new StringValue("hi")));
        assertEquals(0, encode(WrapperCodecs.BYTES, new BytesValue(new byte[0])).length);
        assertEquals(new BytesValue(new byte[]{1, 2}), decode(WrapperCodecs.BYTES, new byte[]{0x0A, 0x02, 1, 2}));
        assertSame(new BytesValue(null).value(), new BytesValue(new byte[0]).value());
        assertEquals("BytesValue{0 bytes}", new BytesValue(null).toString());
        assertEquals("BytesValue{3 bytes}", new BytesValue(new byte[]{1, 2, 3}).toString());
    }

    @Test
    void floatWritesNegativeZero() {
        byte[] bits = encode(WrapperCodecs.FLOAT, new FloatValue(-0.0f));
        assertTrue(bits.length > 0);
        assertEquals(Float.floatToRawIntBits(-0.0f),
            Float.floatToRawIntBits(decode(WrapperCodecs.FLOAT, bits).value()));
    }

    @Test
    void allNineWrappersDefaultNonZeroSignBitMergeAndUnknownSkip() {
        assertWrapperContract(WrapperCodecs.DOUBLE, new DoubleValue(0D), new DoubleValue(3.25D));
        assertWrapperContract(WrapperCodecs.FLOAT, new FloatValue(0F), new FloatValue(-2.5F));
        assertWrapperContract(WrapperCodecs.INT64, new Int64Value(0L), new Int64Value(-1234567890123L));
        assertWrapperContract(WrapperCodecs.UINT64, new UInt64Value(0L), new UInt64Value(-1L));
        assertWrapperContract(WrapperCodecs.INT32, new Int32Value(0), new Int32Value(-42));
        assertWrapperContract(WrapperCodecs.UINT32, new UInt32Value(0), new UInt32Value(Integer.MAX_VALUE));
        assertWrapperContract(WrapperCodecs.BOOL, new BoolValue(false), new BoolValue(true));
        assertWrapperContract(WrapperCodecs.STRING, new StringValue(""), new StringValue("héllo 世界"));
        assertWrapperContract(WrapperCodecs.BYTES, new BytesValue(new byte[0]), new BytesValue(new byte[]{1, 2, 3}));

        // Double -0.0 sign bit preserved
        byte[] negZeroDouble = encode(WrapperCodecs.DOUBLE, new DoubleValue(-0.0D));
        assertEquals(9, negZeroDouble.length);
        assertEquals(Double.doubleToRawLongBits(-0.0D),
            Double.doubleToRawLongBits(decode(WrapperCodecs.DOUBLE, negZeroDouble).value()));

        // Double merge preserves existing on empty/unknown, overrides on field 1
        byte[] unknownOnly = encodeUnknownFields();
        assertEquals(Double.doubleToRawLongBits(-0.0D),
            Double.doubleToRawLongBits(
                WrapperCodecs.DOUBLE.mergeFrom(ProtoReader.of(unknownOnly), new DoubleValue(-0.0D)).value()));

        // BoolValue explicit false on wire overrides existing true
        BoolValue mergedFalse = WrapperCodecs.BOOL.mergeFrom(
            ProtoReader.of(new byte[]{0x08, 0x00}), new BoolValue(true));
        assertFalse(mergedFalse.value());

        // Int32Value explicit zero on wire overrides existing non-zero
        Int32Value mergedZero = WrapperCodecs.INT32.mergeFrom(
            ProtoReader.of(new byte[]{0x08, 0x00}), new Int32Value(99));
        assertEquals(0, mergedZero.value());

        // StringValue & BytesValue explicit empty on wire override existing non-empty
        assertEquals("", WrapperCodecs.STRING.mergeFrom(
            ProtoReader.of(new byte[]{0x0A, 0x00}), new StringValue("kept")).value());
        assertArrayEquals(new byte[0], WrapperCodecs.BYTES.mergeFrom(
            ProtoReader.of(new byte[]{0x0A, 0x00}), new BytesValue(new byte[]{9})).value());

        // Unknown fields before and after field 1 are skipped cleanly for every wrapper
        byte[] wrappedWithUnknown = concat(unknownOnly, encode(WrapperCodecs.INT64, new Int64Value(777L)), unknownOnly);
        assertEquals(new Int64Value(777L), decode(WrapperCodecs.INT64, wrappedWithUnknown));
        assertEquals(new UInt64Value(777L),
            decode(WrapperCodecs.UINT64, concat(unknownOnly, encode(WrapperCodecs.UINT64, new UInt64Value(777L)))));
        assertEquals(new UInt32Value(123),
            decode(WrapperCodecs.UINT32, concat(unknownOnly, encode(WrapperCodecs.UINT32, new UInt32Value(123)))));
        assertEquals(new BoolValue(true),
            decode(WrapperCodecs.BOOL, concat(unknownOnly, encode(WrapperCodecs.BOOL, new BoolValue(true)))));
        assertEquals(new StringValue("ok"),
            decode(WrapperCodecs.STRING, concat(unknownOnly, encode(WrapperCodecs.STRING, new StringValue("ok")))));
        assertEquals(new BytesValue(new byte[]{7}),
            decode(WrapperCodecs.BYTES,
                concat(unknownOnly, encode(WrapperCodecs.BYTES, new BytesValue(new byte[]{7})))));
        assertEquals(new FloatValue(1.5F),
            decode(WrapperCodecs.FLOAT, concat(unknownOnly, encode(WrapperCodecs.FLOAT, new FloatValue(1.5F)))));
        assertEquals(new DoubleValue(2.5D),
            decode(WrapperCodecs.DOUBLE, concat(unknownOnly, encode(WrapperCodecs.DOUBLE, new DoubleValue(2.5D)))));
    }

    @Test
    void anyOmitsEmptyFields() {
        assertEquals(0, encode(AnyCodec.INSTANCE, new ProtoAny("", new byte[0])).length);
        ProtoAny emptyRead = decode(AnyCodec.INSTANCE, new byte[0]);
        assertEquals("", emptyRead.typeUrl());
        assertEquals(0, emptyRead.value().length);

        ProtoAny packed = new ProtoAny("type.googleapis.com/User", new byte[]{0x0A, 0x01, 'a'});
        ProtoAny back = decode(AnyCodec.INSTANCE, encode(AnyCodec.INSTANCE, packed));
        assertEquals(packed, back);

        // mergeFrom keeps missing fields and skips unknown fields
        ProtoAny onlyUrl = new ProtoAny("type.googleapis.com/Other", new byte[0]);
        ProtoAny mergedUrl = AnyCodec.INSTANCE.mergeFrom(
            ProtoReader.of(concat(encode(AnyCodec.INSTANCE, onlyUrl), encodeUnknownFields())), packed);
        assertEquals("type.googleapis.com/Other", mergedUrl.typeUrl());
        assertArrayEquals(new byte[]{0x0A, 0x01, 'a'}, mergedUrl.value());

        ProtoAny onlyPayload = new ProtoAny("", new byte[]{0x10, 0x02});
        ProtoAny mergedPayload = AnyCodec.INSTANCE.mergeFrom(
            ProtoReader.of(encode(AnyCodec.INSTANCE, onlyPayload)), packed);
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
        byte[] onlySeconds = encode(TimestampCodec.INSTANCE, Instant.ofEpochSecond(20, 0));
        Instant merged = TimestampCodec.INSTANCE.mergeFrom(
            ProtoReader.of(onlySeconds), existing);
        assertEquals(Instant.ofEpochSecond(20, 250), merged);
    }

    @Test
    void timestampRejectsOutOfRangeSeconds() {
        ProtoException high = assertThrows(ProtoException.class,
            () -> decode(TimestampCodec.INSTANCE, encodeSecondsAndNanos(Long.MAX_VALUE, 0)));
        assertInstanceOf(DateTimeException.class, high.getCause());

        ProtoException low = assertThrows(ProtoException.class,
            () -> decode(TimestampCodec.INSTANCE, encodeSecondsAndNanos(Long.MIN_VALUE, 0)));
        assertInstanceOf(DateTimeException.class, low.getCause());
    }

    @Test
    void durationRejectsOutOfRange() {
        ProtoException overflow = assertThrows(ProtoException.class,
            () -> decode(DurationCodec.INSTANCE, encodeSecondsAndNanos(Long.MIN_VALUE, -1)));
        assertInstanceOf(ArithmeticException.class, overflow.getCause());

        assertThrows(ProtoException.class,
            () -> decode(DurationCodec.INSTANCE, encodeSecondsAndNanos(1L, -1)));
        assertThrows(ProtoException.class,
            () -> decode(DurationCodec.INSTANCE, encodeSecondsAndNanos(0L, 1_000_000_000)));
        assertThrows(ProtoException.class,
            () -> decode(DurationCodec.INSTANCE, encodeSecondsAndNanos(0L, -1_000_000_000)));
    }

    @Test
    void durationNegativeRoundTrip() {
        Duration d = Duration.ofSeconds(-2, 750_000_000); // -1.25s -> wire (-1, -250_000_000)
        assertEquals(d, decode(DurationCodec.INSTANCE, encode(DurationCodec.INSTANCE, d)));

        Duration minSec = Duration.ofSeconds(Long.MIN_VALUE, 0);
        assertEquals(minSec, decode(DurationCodec.INSTANCE, encode(DurationCodec.INSTANCE, minSec)));
    }

    @Test
    void wrapperFullNames() {
        assertEquals("google.protobuf.DoubleValue", WrapperCodecs.DOUBLE.protoFullName());
        assertEquals("google.protobuf.FloatValue", WrapperCodecs.FLOAT.protoFullName());
        assertEquals("google.protobuf.Int64Value", WrapperCodecs.INT64.protoFullName());
        assertEquals("google.protobuf.UInt64Value", WrapperCodecs.UINT64.protoFullName());
        assertEquals("google.protobuf.Int32Value", WrapperCodecs.INT32.protoFullName());
        assertEquals("google.protobuf.UInt32Value", WrapperCodecs.UINT32.protoFullName());
        assertEquals("google.protobuf.BoolValue", WrapperCodecs.BOOL.protoFullName());
        assertEquals("google.protobuf.StringValue", WrapperCodecs.STRING.protoFullName());
        assertEquals("google.protobuf.BytesValue", WrapperCodecs.BYTES.protoFullName());
        assertEquals("google.protobuf.Any", AnyCodec.INSTANCE.protoFullName());
        assertEquals("google.protobuf.Timestamp", TimestampCodec.INSTANCE.protoFullName());
        assertEquals("google.protobuf.Duration", DurationCodec.INSTANCE.protoFullName());
    }

    @Test
    void timestampSpeculativeAndFallbackPaths() {
        // Canonical [1, 2]
        byte[] canonical = encodeSecondsAndNanos(100L, 250);
        assertEquals(Instant.ofEpochSecond(100L, 250), decode(TimestampCodec.INSTANCE, canonical));

        // Omitted field 1, omitted field 2, both omitted
        Instant base = Instant.ofEpochSecond(50L, 750);
        assertEquals(Instant.ofEpochSecond(50L, 999),
            TimestampCodec.INSTANCE.mergeFrom(ProtoReader.of(encodeSecondsAndNanos(0L, 999)), base));
        assertEquals(Instant.ofEpochSecond(88L, 750),
            TimestampCodec.INSTANCE.mergeFrom(ProtoReader.of(encodeSecondsAndNanos(88L, 0)), base));
        assertEquals(base, TimestampCodec.INSTANCE.mergeFrom(ProtoReader.of(new byte[0]), base));

        // Reversed [2, 1]
        byte[] reversed = concat(encodeSecondsAndNanos(0L, 333), encodeSecondsAndNanos(77L, 0));
        assertEquals(Instant.ofEpochSecond(77L, 333), decode(TimestampCodec.INSTANCE, reversed));
        assertEquals(Instant.ofEpochSecond(77L, 333),
            TimestampCodec.INSTANCE.mergeFrom(ProtoReader.of(reversed), base));

        // Duplicate tags [1, 1] and [2, 2] (last-wins)
        byte[] dupSec = concat(encodeSecondsAndNanos(10L, 0), encodeSecondsAndNanos(20L, 0));
        assertEquals(Instant.ofEpochSecond(20L, 0), decode(TimestampCodec.INSTANCE, dupSec));
        byte[] dupNanos = concat(encodeSecondsAndNanos(0L, 11), encodeSecondsAndNanos(0L, 22));
        assertEquals(Instant.ofEpochSecond(0L, 22), decode(TimestampCodec.INSTANCE, dupNanos));
        byte[] dupBoth = concat(
            encodeSecondsAndNanos(1L, 0),
            encodeSecondsAndNanos(2L, 0),
            encodeSecondsAndNanos(0L, 3),
            encodeSecondsAndNanos(0L, 4));
        assertEquals(Instant.ofEpochSecond(2L, 4), decode(TimestampCodec.INSTANCE, dupBoth));

        // Interleaved unknown fields [99, 1, 100, 2]
        byte[] interleaved = concat(
            encodeUnknownVarint(99, 1),
            encodeSecondsAndNanos(123L, 0),
            encodeUnknownString(100, "skip"),
            encodeSecondsAndNanos(0L, 456));
        assertEquals(Instant.ofEpochSecond(123L, 456), decode(TimestampCodec.INSTANCE, interleaved));

        // Overlong varint tag 0x88 0x00 for tag 8 (field 1 varint)
        byte[] overlong = new byte[]{(byte) 0x88, 0x00, 0x2A, (byte) 0x90, 0x00, 0x07};
        assertEquals(Instant.ofEpochSecond(42L, 7), decode(TimestampCodec.INSTANCE, overlong));
    }

    @Test
    void durationSpeculativeAndFallbackPaths() {
        // Canonical [1, 2]
        byte[] canonical = encodeSecondsAndNanos(12L, 345);
        assertEquals(Duration.ofSeconds(12L, 345), decode(DurationCodec.INSTANCE, canonical));

        // Omitted field 1, omitted field 2, both omitted
        Duration base = Duration.ofSeconds(30L, 500);
        assertEquals(Duration.ofSeconds(30L, 900),
            DurationCodec.INSTANCE.mergeFrom(ProtoReader.of(encodeSecondsAndNanos(0L, 900)), base));
        assertEquals(Duration.ofSeconds(40L, 500),
            DurationCodec.INSTANCE.mergeFrom(ProtoReader.of(encodeSecondsAndNanos(40L, 0)), base));
        assertEquals(base, DurationCodec.INSTANCE.mergeFrom(ProtoReader.of(new byte[0]), base));

        // Reversed [2, 1]
        byte[] reversed = concat(encodeSecondsAndNanos(0L, 222), encodeSecondsAndNanos(55L, 0));
        assertEquals(Duration.ofSeconds(55L, 222), decode(DurationCodec.INSTANCE, reversed));
        assertEquals(Duration.ofSeconds(55L, 222),
            DurationCodec.INSTANCE.mergeFrom(ProtoReader.of(reversed), base));

        // Duplicate tags [1, 1] and [2, 2] (last-wins)
        byte[] dupSec = concat(encodeSecondsAndNanos(5L, 0), encodeSecondsAndNanos(9L, 0));
        assertEquals(Duration.ofSeconds(9L, 0), decode(DurationCodec.INSTANCE, dupSec));
        byte[] dupNanos = concat(encodeSecondsAndNanos(0L, 10), encodeSecondsAndNanos(0L, 20));
        assertEquals(Duration.ofSeconds(0L, 20), decode(DurationCodec.INSTANCE, dupNanos));

        // Interleaved unknown fields [99, 1, 100, 2]
        byte[] interleaved = concat(
            encodeUnknownVarint(99, 7),
            encodeSecondsAndNanos(15L, 0),
            encodeUnknownString(100, "x"),
            encodeSecondsAndNanos(0L, 888));
        assertEquals(Duration.ofSeconds(15L, 888), decode(DurationCodec.INSTANCE, interleaved));

        // Overlong varint tag 0x88 0x00 for tag 8 and 0x90 0x00 for tag 16
        byte[] overlong = new byte[]{(byte) 0x88, 0x00, 0x0B, (byte) 0x90, 0x00, 0x09};
        assertEquals(Duration.ofSeconds(11L, 9), decode(DurationCodec.INSTANCE, overlong));
    }

    @Test
    void anySpeculativeAndFallbackPaths() {
        ProtoAny urlPart = new ProtoAny("type.googleapis.com/A", new byte[0]);
        ProtoAny valPart = new ProtoAny("", new byte[]{1, 2, 3});
        ProtoAny base = new ProtoAny("type.googleapis.com/Base", new byte[]{9});

        // Canonical [1, 2]
        byte[] canonical = encode(AnyCodec.INSTANCE, new ProtoAny("type.googleapis.com/A", new byte[]{1, 2, 3}));
        assertEquals(new ProtoAny("type.googleapis.com/A", new byte[]{1, 2, 3}), decode(AnyCodec.INSTANCE, canonical));

        // Omitted field 1, omitted field 2
        assertEquals(new ProtoAny("type.googleapis.com/Base", new byte[]{1, 2, 3}),
            AnyCodec.INSTANCE.mergeFrom(ProtoReader.of(encode(AnyCodec.INSTANCE, valPart)), base));
        assertEquals(new ProtoAny("type.googleapis.com/A", new byte[]{9}),
            AnyCodec.INSTANCE.mergeFrom(ProtoReader.of(encode(AnyCodec.INSTANCE, urlPart)), base));

        // Reversed [2, 1]
        byte[] reversed = concat(encode(AnyCodec.INSTANCE, valPart), encode(AnyCodec.INSTANCE, urlPart));
        assertEquals(new ProtoAny("type.googleapis.com/A", new byte[]{1, 2, 3}), decode(AnyCodec.INSTANCE, reversed));

        // Duplicate [1, 1] and [2, 2] (last-wins)
        byte[] dupUrl = concat(
            encode(AnyCodec.INSTANCE, new ProtoAny("old", new byte[0])),
            encode(AnyCodec.INSTANCE, new ProtoAny("new", new byte[0])));
        assertEquals(new ProtoAny("new", new byte[0]), decode(AnyCodec.INSTANCE, dupUrl));
        byte[] dupVal = concat(
            encode(AnyCodec.INSTANCE, new ProtoAny("", new byte[]{1})),
            encode(AnyCodec.INSTANCE, new ProtoAny("", new byte[]{2, 3})));
        assertEquals(new ProtoAny("", new byte[]{2, 3}), decode(AnyCodec.INSTANCE, dupVal));

        // Interleaved unknown fields [99, 1, 100, 2]
        byte[] interleaved = concat(
            encodeUnknownVarint(99, 42),
            encode(AnyCodec.INSTANCE, urlPart),
            encodeUnknownString(100, "mid"),
            encode(AnyCodec.INSTANCE, valPart));
        assertEquals(new ProtoAny("type.googleapis.com/A", new byte[]{1, 2, 3}),
            decode(AnyCodec.INSTANCE, interleaved));

        // Overlong varint tag 0x8A 0x00 for tag 10 (field 1 LEN) and 0x92 0x00 for tag 18 (field 2 LEN)
        byte[] overlong = new byte[]{
            (byte) 0x8A, 0x00, 0x02, 'h', 'i',
            (byte) 0x92, 0x00, 0x02, 0x04, 0x05
        };
        assertEquals(new ProtoAny("hi", new byte[]{4, 5}), decode(AnyCodec.INSTANCE, overlong));
    }

    @Test
    void allNineWrappersDuplicateInterleavedAndOverlongTags() {
        assertWrapperFallbacks(WrapperCodecs.DOUBLE, new DoubleValue(1.5D), new DoubleValue(2.5D),
            new byte[]{(byte) 0x89, 0x00, 0, 0, 0, 0, 0, 0, 0, 0x40}, new DoubleValue(2.0D));
        assertWrapperFallbacks(WrapperCodecs.FLOAT, new FloatValue(1.5F), new FloatValue(3.5F),
            new byte[]{(byte) 0x8D, 0x00, 0, 0, 0, 0x40}, new FloatValue(2.0F));
        assertWrapperFallbacks(WrapperCodecs.INT64, new Int64Value(10L), new Int64Value(20L),
            new byte[]{(byte) 0x88, 0x00, 0x2A}, new Int64Value(42L));
        assertWrapperFallbacks(WrapperCodecs.UINT64, new UInt64Value(11L), new UInt64Value(21L),
            new byte[]{(byte) 0x88, 0x00, 0x2A}, new UInt64Value(42L));
        assertWrapperFallbacks(WrapperCodecs.INT32, new Int32Value(12), new Int32Value(22),
            new byte[]{(byte) 0x88, 0x00, 0x2A}, new Int32Value(42));
        assertWrapperFallbacks(WrapperCodecs.UINT32, new UInt32Value(13), new UInt32Value(23),
            new byte[]{(byte) 0x88, 0x00, 0x2A}, new UInt32Value(42));
        assertWrapperFallbacks(WrapperCodecs.BOOL, new BoolValue(false), new BoolValue(true),
            new byte[]{(byte) 0x88, 0x00, 0x01}, new BoolValue(true));
        assertWrapperFallbacks(WrapperCodecs.STRING, new StringValue("a"), new StringValue("b"),
            new byte[]{(byte) 0x8A, 0x00, 0x02, 'o', 'k'}, new StringValue("ok"));
        assertWrapperFallbacks(WrapperCodecs.BYTES,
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
