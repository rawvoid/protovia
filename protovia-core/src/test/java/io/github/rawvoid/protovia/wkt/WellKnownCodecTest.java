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
import io.github.rawvoid.protovia.codec.ProtoCodec;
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
        assertEquals(-0.0f, decode(WrapperCodecs.FLOAT, bits).value());
    }

    @Test
    void anyOmitsEmptyFields() {
        assertEquals(0, encode(AnyCodec.INSTANCE, new ProtoAny("", new byte[0])).length);
        ProtoAny packed = new ProtoAny("type.googleapis.com/User", new byte[]{0x0A, 0x01, 'a'});
        ProtoAny back = decode(AnyCodec.INSTANCE, encode(AnyCodec.INSTANCE, packed));
        assertEquals(packed, back);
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
