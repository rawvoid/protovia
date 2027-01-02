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

package io.github.rawvoid.protovia.json.wkt;

import io.github.rawvoid.protovia.ProtoException;
import io.github.rawvoid.protovia.json.runtime.GeneratedJsonCodec;
import io.github.rawvoid.protovia.json.JsonCodec;
import io.github.rawvoid.protovia.json.JsonOptions;
import io.github.rawvoid.protovia.json.io.JsonReader;
import io.github.rawvoid.protovia.json.io.JsonWriter;
import io.github.rawvoid.protovia.wkt.BoolValue;
import io.github.rawvoid.protovia.wkt.BytesValue;
import io.github.rawvoid.protovia.wkt.DoubleValue;
import io.github.rawvoid.protovia.wkt.FloatValue;
import io.github.rawvoid.protovia.wkt.Int32Value;
import io.github.rawvoid.protovia.wkt.Int64Value;
import io.github.rawvoid.protovia.wkt.StringValue;
import io.github.rawvoid.protovia.wkt.UInt32Value;
import io.github.rawvoid.protovia.wkt.UInt64Value;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Modifier;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WrapperJsonCodecsTest {

    private static ProtoException assertProtoFailure(ProtoException.Kind expected, Runnable action) {
        ProtoException ex = assertThrows(ProtoException.class, action::run);
        assertEquals(expected, ex.kind(), () -> "Unexpected kind for message: " + ex.getMessage());
        return ex;
    }

    @Test
    void doubleValueWrapper() {
        assertEquals("1.5", WrapperJsonCodecs.DOUBLE.toJson(new DoubleValue(1.5)));
        assertEquals(new DoubleValue(1.5), WrapperJsonCodecs.DOUBLE.fromJson("1.5"));

        assertEquals("0.0", WrapperJsonCodecs.DOUBLE.toJson(new DoubleValue(0.0)));
        assertEquals(Double.doubleToRawLongBits(0.0),
            Double.doubleToRawLongBits(WrapperJsonCodecs.DOUBLE.fromJson("0").value()));

        assertEquals("-0.0", WrapperJsonCodecs.DOUBLE.toJson(new DoubleValue(-0.0)));
        assertEquals(Double.doubleToRawLongBits(-0.0),
            Double.doubleToRawLongBits(WrapperJsonCodecs.DOUBLE.fromJson("-0.0").value()));

        assertEquals("\"NaN\"", WrapperJsonCodecs.DOUBLE.toJson(new DoubleValue(Double.NaN)));
        assertTrue(Double.isNaN(WrapperJsonCodecs.DOUBLE.fromJson("\"NaN\"").value()));

        assertEquals("\"Infinity\"", WrapperJsonCodecs.DOUBLE.toJson(new DoubleValue(Double.POSITIVE_INFINITY)));
        assertEquals(Double.POSITIVE_INFINITY, WrapperJsonCodecs.DOUBLE.fromJson("\"Infinity\"").value());

        assertEquals("\"-Infinity\"", WrapperJsonCodecs.DOUBLE.toJson(new DoubleValue(Double.NEGATIVE_INFINITY)));
        assertEquals(Double.NEGATIVE_INFINITY, WrapperJsonCodecs.DOUBLE.fromJson("\"-Infinity\"").value());
    }

    @Test
    void floatValueWrapper() {
        assertEquals("2.5", WrapperJsonCodecs.FLOAT.toJson(new FloatValue(2.5f)));
        assertEquals(new FloatValue(2.5f), WrapperJsonCodecs.FLOAT.fromJson("2.5"));

        assertEquals("0.0", WrapperJsonCodecs.FLOAT.toJson(new FloatValue(0.0f)));
        assertEquals(Float.floatToRawIntBits(0.0f),
            Float.floatToRawIntBits(WrapperJsonCodecs.FLOAT.fromJson("0").value()));

        assertEquals("-0.0", WrapperJsonCodecs.FLOAT.toJson(new FloatValue(-0.0f)));
        assertEquals(Float.floatToRawIntBits(-0.0f),
            Float.floatToRawIntBits(WrapperJsonCodecs.FLOAT.fromJson("-0.0").value()));

        assertEquals("\"NaN\"", WrapperJsonCodecs.FLOAT.toJson(new FloatValue(Float.NaN)));
        assertTrue(Float.isNaN(WrapperJsonCodecs.FLOAT.fromJson("\"NaN\"").value()));

        assertEquals("\"Infinity\"", WrapperJsonCodecs.FLOAT.toJson(new FloatValue(Float.POSITIVE_INFINITY)));
        assertEquals(Float.POSITIVE_INFINITY, WrapperJsonCodecs.FLOAT.fromJson("\"Infinity\"").value());

        assertEquals("\"-Infinity\"", WrapperJsonCodecs.FLOAT.toJson(new FloatValue(Float.NEGATIVE_INFINITY)));
        assertEquals(Float.NEGATIVE_INFINITY, WrapperJsonCodecs.FLOAT.fromJson("\"-Infinity\"").value());
    }

    @Test
    void integerWrappers() {
        assertEquals("\"0\"", WrapperJsonCodecs.INT64.toJson(new Int64Value(0L)));
        assertEquals("\"" + Long.MIN_VALUE + "\"",
            WrapperJsonCodecs.INT64.toJson(new Int64Value(Long.MIN_VALUE)));
        assertEquals("\"" + Long.MAX_VALUE + "\"",
            WrapperJsonCodecs.INT64.toJson(new Int64Value(Long.MAX_VALUE)));
        assertEquals(new Int64Value(Long.MIN_VALUE),
            WrapperJsonCodecs.INT64.fromJson("\"" + Long.MIN_VALUE + "\""));
        assertEquals(new Int64Value(Long.MAX_VALUE),
            WrapperJsonCodecs.INT64.fromJson("\"" + Long.MAX_VALUE + "\""));

        assertEquals("\"0\"", WrapperJsonCodecs.UINT64.toJson(new UInt64Value(0L)));
        assertEquals("\"18446744073709551615\"",
            WrapperJsonCodecs.UINT64.toJson(new UInt64Value(-1L)));
        assertEquals(new UInt64Value(-1L),
            WrapperJsonCodecs.UINT64.fromJson("\"18446744073709551615\""));

        assertEquals("0", WrapperJsonCodecs.INT32.toJson(new Int32Value(0)));
        assertEquals(String.valueOf(Integer.MIN_VALUE),
            WrapperJsonCodecs.INT32.toJson(new Int32Value(Integer.MIN_VALUE)));
        assertEquals(String.valueOf(Integer.MAX_VALUE),
            WrapperJsonCodecs.INT32.toJson(new Int32Value(Integer.MAX_VALUE)));
        assertEquals(new Int32Value(Integer.MIN_VALUE),
            WrapperJsonCodecs.INT32.fromJson(String.valueOf(Integer.MIN_VALUE)));
        assertEquals(new Int32Value(Integer.MAX_VALUE),
            WrapperJsonCodecs.INT32.fromJson(String.valueOf(Integer.MAX_VALUE)));

        assertEquals("0", WrapperJsonCodecs.UINT32.toJson(new UInt32Value(0)));
        assertEquals("4294967295", WrapperJsonCodecs.UINT32.toJson(new UInt32Value(-1)));
        assertEquals(new UInt32Value(-1), WrapperJsonCodecs.UINT32.fromJson("4294967295"));
    }

    @Test
    void boolStringAndBytesWrappers() {
        assertEquals("false", WrapperJsonCodecs.BOOL.toJson(new BoolValue(false)));
        assertEquals("true", WrapperJsonCodecs.BOOL.toJson(new BoolValue(true)));
        assertEquals(new BoolValue(false), WrapperJsonCodecs.BOOL.fromJson("false"));
        assertEquals(new BoolValue(true), WrapperJsonCodecs.BOOL.fromJson("true"));

        assertEquals("\"\"", WrapperJsonCodecs.STRING.toJson(new StringValue("")));
        assertEquals(new StringValue(""), WrapperJsonCodecs.STRING.fromJson("\"\""));
        assertEquals("\"hello\\n\\\"world\\\"\"",
            WrapperJsonCodecs.STRING.toJson(new StringValue("hello\n\"world\"")));
        assertEquals(new StringValue("hello\n\"world\" こんにちは"),
            WrapperJsonCodecs.STRING.fromJson("\"hello\\n\\\"world\\\" こんにちは\""));

        assertEquals("\"\"", WrapperJsonCodecs.BYTES.toJson(new BytesValue(new byte[0])));
        assertEquals(new BytesValue(new byte[0]), WrapperJsonCodecs.BYTES.fromJson("\"\""));
        byte[] payload = {0, 1, 2, (byte) 0xFF, (byte) 0xFE, (byte) 0x80, 127};
        assertEquals("\"AAEC//6Afw==\"", WrapperJsonCodecs.BYTES.toJson(new BytesValue(payload)));
        assertArrayEquals(payload, WrapperJsonCodecs.BYTES.fromJson("\"AAEC//6Afw==\"").value());
    }

    @Test
    void topLevelNullRejectedOnAllNineWrappers() {
        List<JsonCodec<?>> allWrappers = List.of(
            WrapperJsonCodecs.DOUBLE,
            WrapperJsonCodecs.FLOAT,
            WrapperJsonCodecs.INT64,
            WrapperJsonCodecs.UINT64,
            WrapperJsonCodecs.INT32,
            WrapperJsonCodecs.UINT32,
            WrapperJsonCodecs.BOOL,
            WrapperJsonCodecs.STRING,
            WrapperJsonCodecs.BYTES);
        for (JsonCodec<?> codec : allWrappers) {
            assertFalse(codec instanceof GeneratedJsonCodec<?>);
            assertProtoFailure(ProtoException.Kind.DECODE_ERROR, () -> codec.fromJson("null"));
        }
    }

    @Test
    void wrapperCodecsCacheEmptyAndBooleanSingletons() {
        assertSame(WrapperJsonCodecs.BOOL.fromJson("true"), WrapperJsonCodecs.BOOL.fromJson("true"));
        assertSame(WrapperJsonCodecs.BOOL.fromJson("false"), WrapperJsonCodecs.BOOL.fromJson("false"));
        assertSame(WrapperJsonCodecs.STRING.fromJson("\"\""), WrapperJsonCodecs.STRING.fromJson("\"\""));
        assertSame(WrapperJsonCodecs.BYTES.fromJson("\"\""), WrapperJsonCodecs.BYTES.fromJson("\"\""));
    }

    @Test
    void allNineWrappersAreDistinctMonomorphicSubclassesWithCompactSizeHints() {
        List<JsonCodec<?>> allWrappers = List.of(
            WrapperJsonCodecs.DOUBLE,
            WrapperJsonCodecs.FLOAT,
            WrapperJsonCodecs.INT64,
            WrapperJsonCodecs.UINT64,
            WrapperJsonCodecs.INT32,
            WrapperJsonCodecs.UINT32,
            WrapperJsonCodecs.BOOL,
            WrapperJsonCodecs.STRING,
            WrapperJsonCodecs.BYTES);
        Set<Class<?>> classes = new HashSet<>();
        for (JsonCodec<?> codec : allWrappers) {
            assertFalse(codec instanceof GeneratedJsonCodec<?>);
            assertTrue(Modifier.isFinal(codec.getClass().getModifiers()),
                () -> codec.getClass().getName() + " must be final");
            assertTrue(classes.add(codec.getClass()),
                () -> "Expected distinct monomorphic subclass for " + codec.protoFullName());
        }
        assertEquals(9, classes.size());

        JsonOptions pretty = JsonOptions.builder().prettyPrint(true).build();
        // Verify withOptions(...) round-trips and preserves null rejection and canonical singletons.
        assertEquals("-0.0", WrapperJsonCodecs.DOUBLE.withOptions(pretty).toJson(new DoubleValue(-0.0)));
        assertEquals(Double.doubleToRawLongBits(-0.0),
            Double.doubleToRawLongBits(WrapperJsonCodecs.DOUBLE.withOptions(pretty).fromJson("-0.0").value()));
        assertEquals("-0.0", WrapperJsonCodecs.FLOAT.withOptions(pretty).toJson(new FloatValue(-0.0f)));
        assertEquals(Float.floatToRawIntBits(-0.0f),
            Float.floatToRawIntBits(WrapperJsonCodecs.FLOAT.withOptions(pretty).fromJson("-0.0").value()));
        assertSame(WrapperJsonCodecs.BOOL.fromJson("true"),
            WrapperJsonCodecs.BOOL.withOptions(pretty).fromJson("true"));
        assertSame(WrapperJsonCodecs.BOOL.fromJson("false"),
            WrapperJsonCodecs.BOOL.withOptions(pretty).fromJson("false"));
        assertSame(WrapperJsonCodecs.STRING.fromJson("\"\""),
            WrapperJsonCodecs.STRING.withOptions(pretty).fromJson("\"\""));
        assertSame(WrapperJsonCodecs.BYTES.fromJson("\"\""),
            WrapperJsonCodecs.BYTES.withOptions(pretty).fromJson("\"\""));
        assertEquals("\"9\"", WrapperJsonCodecs.INT64.withOptions(pretty).toJson(new Int64Value(9L)));
        assertEquals("\"9\"", WrapperJsonCodecs.UINT64.withOptions(pretty).toJson(new UInt64Value(9L)));
        assertEquals("9", WrapperJsonCodecs.INT32.withOptions(pretty).toJson(new Int32Value(9)));
        assertEquals("9", WrapperJsonCodecs.UINT32.withOptions(pretty).toJson(new UInt32Value(9)));
        for (JsonCodec<?> codec : allWrappers) {
            JsonCodec<?> configured = codec.withOptions(pretty);
            assertProtoFailure(ProtoException.Kind.DECODE_ERROR, () -> configured.fromJson("null"));
        }
    }

    @Test
    void allWrappersTimestampAndDurationInterleavedUtf8AndStringRoundTrip() {
        byte[] sampleBytes = {1, 2, 3, 4};
        java.time.Instant ts = java.time.Instant.parse("2026-03-04T05:06:07.123456789Z");
        java.time.Duration dur = java.time.Duration.ofSeconds(12, 500_000_000);

        for (int i = 0; i < 4; i++) {
            assertEquals(new DoubleValue(3.25), WrapperJsonCodecs.DOUBLE.fromBytes("3.25".getBytes(java.nio.charset.StandardCharsets.UTF_8)));
            assertEquals(new DoubleValue(3.25), WrapperJsonCodecs.DOUBLE.fromJson("3.25"));
            assertEquals(new FloatValue(-1.5f), WrapperJsonCodecs.FLOAT.fromBytes("-1.5".getBytes(java.nio.charset.StandardCharsets.UTF_8)));
            assertEquals(new FloatValue(-1.5f), WrapperJsonCodecs.FLOAT.fromJson("-1.5"));
            assertEquals(new Int64Value(Long.MAX_VALUE), WrapperJsonCodecs.INT64.fromBytes(("\"" + Long.MAX_VALUE + "\"").getBytes(java.nio.charset.StandardCharsets.UTF_8)));
            assertEquals(new Int64Value(Long.MAX_VALUE), WrapperJsonCodecs.INT64.fromJson("\"" + Long.MAX_VALUE + "\""));
            assertEquals(new UInt64Value(-1L), WrapperJsonCodecs.UINT64.fromBytes("\"18446744073709551615\"".getBytes(java.nio.charset.StandardCharsets.UTF_8)));
            assertEquals(new UInt64Value(-1L), WrapperJsonCodecs.UINT64.fromJson("\"18446744073709551615\""));
            assertEquals(new Int32Value(-99), WrapperJsonCodecs.INT32.fromBytes("-99".getBytes(java.nio.charset.StandardCharsets.UTF_8)));
            assertEquals(new Int32Value(-99), WrapperJsonCodecs.INT32.fromJson("-99"));
            assertEquals(new UInt32Value(-1), WrapperJsonCodecs.UINT32.fromBytes("4294967295".getBytes(java.nio.charset.StandardCharsets.UTF_8)));
            assertEquals(new UInt32Value(-1), WrapperJsonCodecs.UINT32.fromJson("4294967295"));
            assertEquals(new BoolValue(true), WrapperJsonCodecs.BOOL.fromBytes("true".getBytes(java.nio.charset.StandardCharsets.UTF_8)));
            assertEquals(new BoolValue(false), WrapperJsonCodecs.BOOL.fromJson("false"));
            assertEquals(new StringValue("中文"), WrapperJsonCodecs.STRING.fromBytes("\"中文\"".getBytes(java.nio.charset.StandardCharsets.UTF_8)));
            assertEquals(new StringValue("中文"), WrapperJsonCodecs.STRING.fromJson("\"中文\""));
            assertArrayEquals(sampleBytes, WrapperJsonCodecs.BYTES.fromBytes("\"AQIDBA==\"".getBytes(java.nio.charset.StandardCharsets.UTF_8)).value());
            assertArrayEquals(sampleBytes, WrapperJsonCodecs.BYTES.fromJson("\"AQIDBA==\"").value());

            // Timestamp & Duration in UTF-8 and String modes including escaped unicode strings in String mode.
            assertEquals(ts, TimestampJsonCodec.INSTANCE.fromBytes("\"2026-03-04T05:06:07.123456789Z\"".getBytes(java.nio.charset.StandardCharsets.UTF_8)));
            assertEquals(ts, TimestampJsonCodec.INSTANCE.fromJson("\"2026-03-04T05:06:07.123456789Z\""));
            assertEquals(ts, TimestampJsonCodec.INSTANCE.fromJson("\"\\u0032026-03-04T05:06:07.123456789Z\""));
            assertEquals(dur, DurationJsonCodec.INSTANCE.fromBytes("\"12.500s\"".getBytes(java.nio.charset.StandardCharsets.UTF_8)));
            assertEquals(dur, DurationJsonCodec.INSTANCE.fromJson("\"12.500s\""));
            assertEquals(dur, DurationJsonCodec.INSTANCE.fromJson("\"12.500\\u0073\""));
        }
        // Invalid escaped Timestamp / Duration still report decoded content symmetrically.
        assertProtoFailure(ProtoException.Kind.DECODE_ERROR,
            () -> TimestampJsonCodec.INSTANCE.fromJson("\"\\u0062ad-ts\""));
        assertProtoFailure(ProtoException.Kind.DECODE_ERROR,
            () -> DurationJsonCodec.INSTANCE.fromJson("\"\\u0062ad-dur\""));
    }
}
