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

import io.github.rawvoid.protovia.ProtoAny;
import io.github.rawvoid.protovia.ProtoException;
import io.github.rawvoid.protovia.ProtoLimits;
import io.github.rawvoid.protovia.codec.ProtoCodec;
import io.github.rawvoid.protovia.json.JsonCodec;
import io.github.rawvoid.protovia.json.JsonOptions;
import io.github.rawvoid.protovia.json.JsonTypeRegistry;
import io.github.rawvoid.protovia.json.io.JsonReader;
import io.github.rawvoid.protovia.json.io.JsonWriter;
import io.github.rawvoid.protovia.json.runtime.JsonCodecLookup;
import io.github.rawvoid.protovia.runtime.CodecLookup;
import io.github.rawvoid.protovia.wire.CodedSize;
import io.github.rawvoid.protovia.wire.ProtoReader;
import io.github.rawvoid.protovia.wire.ProtoWriter;
import io.github.rawvoid.protovia.wkt.AnyCodec;
import io.github.rawvoid.protovia.wkt.BoolValue;
import io.github.rawvoid.protovia.wkt.BytesValue;
import io.github.rawvoid.protovia.wkt.DoubleValue;
import io.github.rawvoid.protovia.wkt.DurationCodec;
import io.github.rawvoid.protovia.wkt.FloatValue;
import io.github.rawvoid.protovia.wkt.Int32Value;
import io.github.rawvoid.protovia.wkt.Int64Value;
import io.github.rawvoid.protovia.wkt.StringValue;
import io.github.rawvoid.protovia.wkt.TimestampCodec;
import io.github.rawvoid.protovia.wkt.UInt32Value;
import io.github.rawvoid.protovia.wkt.UInt64Value;
import io.github.rawvoid.protovia.wkt.WrapperCodecs;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WktJsonCodecsTest {

    private static ProtoException assertProtoFailure(ProtoException.Kind expected, Runnable action) {
        ProtoException ex = assertThrows(ProtoException.class, action::run);
        assertEquals(expected, ex.kind(), () -> "Unexpected kind for message: " + ex.getMessage());
        return ex;
    }

    // ---- TimestampJsonCodec ----

    @Nested
    class TimestampTests {

        @Test
        void minAndMaxBoundsRoundTrip() {
            Instant min = Instant.ofEpochSecond(TimestampJsonCodec.MIN_SECONDS, 0);
            Instant max = Instant.ofEpochSecond(TimestampJsonCodec.MAX_SECONDS, 999_999_999);

            assertEquals("\"0001-01-01T00:00:00Z\"", TimestampJsonCodec.INSTANCE.toJson(min));
            assertEquals(min, TimestampJsonCodec.INSTANCE.fromJson("\"0001-01-01T00:00:00Z\""));

            assertEquals("\"9999-12-31T23:59:59.999999999Z\"", TimestampJsonCodec.INSTANCE.toJson(max));
            assertEquals(max, TimestampJsonCodec.INSTANCE.fromJson("\"9999-12-31T23:59:59.999999999Z\""));
        }

        @Test
        void leapYearsAcceptedAndNonLeapYearsRejected() {
            Instant y2000 = Instant.parse("2000-02-29T00:00:00Z");
            Instant y2024 = Instant.parse("2024-02-29T12:30:45Z");

            assertEquals("\"2000-02-29T00:00:00Z\"", TimestampJsonCodec.INSTANCE.toJson(y2000));
            assertEquals(y2000, TimestampJsonCodec.INSTANCE.fromJson("\"2000-02-29T00:00:00Z\""));

            assertEquals("\"2024-02-29T12:30:45Z\"", TimestampJsonCodec.INSTANCE.toJson(y2024));
            assertEquals(y2024, TimestampJsonCodec.INSTANCE.fromJson("\"2024-02-29T12:30:45Z\""));

            assertProtoFailure(ProtoException.Kind.WIRE_FORMAT,
                () -> TimestampJsonCodec.INSTANCE.fromJson("\"1900-02-29T00:00:00Z\""));
            assertProtoFailure(ProtoException.Kind.WIRE_FORMAT,
                () -> TimestampJsonCodec.INSTANCE.fromJson("\"2023-02-29T00:00:00Z\""));
        }

        @ParameterizedTest
        @CsvSource({
            "0, \"2026-03-04T05:06:07Z\"",
            "500000000, \"2026-03-04T05:06:07.500Z\"",
            "1000000, \"2026-03-04T05:06:07.001Z\"",
            "123400000, \"2026-03-04T05:06:07.123400Z\"",
            "123456000, \"2026-03-04T05:06:07.123456Z\"",
            "123456700, \"2026-03-04T05:06:07.123456700Z\"",
            "123456789, \"2026-03-04T05:06:07.123456789Z\""
        })
        void fractionalOutputUsesCanonicalZeroThreeSixOrNineDigits(int nanos, String expectedJson) {
            Instant instant = Instant.parse("2026-03-04T05:06:07Z").plusNanos(nanos);
            assertEquals(expectedJson, TimestampJsonCodec.INSTANCE.toJson(instant));
        }

        @ParameterizedTest
        @CsvSource({
            "\"2026-03-04T05:06:07.5Z\", 500000000",
            "\"2026-03-04T05:06:07.12Z\", 120000000",
            "\"2026-03-04T05:06:07.123Z\", 123000000",
            "\"2026-03-04T05:06:07.1234Z\", 123400000",
            "\"2026-03-04T05:06:07.12345Z\", 123450000",
            "\"2026-03-04T05:06:07.123456Z\", 123456000",
            "\"2026-03-04T05:06:07.1234567Z\", 123456700",
            "\"2026-03-04T05:06:07.12345678Z\", 123456780",
            "\"2026-03-04T05:06:07.123456789Z\", 123456789"
        })
        void fractionalInputAcceptsOneToNineDigits(String json, int expectedNanos) {
            Instant base = Instant.parse("2026-03-04T05:06:07Z");
            assertEquals(base.plusNanos(expectedNanos), TimestampJsonCodec.INSTANCE.fromJson(json));
        }

        @ParameterizedTest
        @CsvSource({
            "\"2026-03-04T05:06:07+00:00\", 2026-03-04T05:06:07Z",
            "\"2026-03-04T05:06:07-00:00\", 2026-03-04T05:06:07Z",
            "\"2026-03-04T23:59:59+23:59\", 2026-03-04T00:00:59Z",
            "\"2026-03-04T00:00:00-23:59\", 2026-03-04T23:59:00Z",
            "\"2026-03-04T10:30:00+05:30\", 2026-03-04T05:00:00Z",
            "\"0001-01-01T01:00:00+01:00\", 0001-01-01T00:00:00Z",
            "\"9999-12-31T22:59:59.999999999-01:00\", 9999-12-31T23:59:59.999999999Z"
        })
        void validTimezoneOffsetsConvertedToUtc(String json, String expectedUtc) {
            assertEquals(Instant.parse(expectedUtc), TimestampJsonCodec.INSTANCE.fromJson(json));
        }

        @ParameterizedTest
        @ValueSource(strings = {
            "\"2026-03-04T05:06:07.Z\"",
            "\"2026-03-04T05:06:07.1234567890Z\"",
            "\"2026-03-04T05:06:07+24:00\"",
            "\"2026-03-04T05:06:07-24:00\"",
            "\"2026-03-04T05:06:07+12:60\"",
            "\"2026-03-04T05:06:07\"",
            "\"0001-01-01T00:00:00+01:00\"",
            "\"0000-12-31T23:00:00-01:00\"",
            "\"0000-12-31T00:01:00-23:59\"",
            "\"9999-12-31T23:00:00-02:00\"",
            "\"2026-03-04t05:06:07Z\"",
            "\"2026-03-04T05:06:07z\"",
            "\"2026-03-04T05:06:60Z\"",
            "\"2026-03-04T05:06Z\"",
            "\"2026-00-04T05:06:07Z\"",
            "\"2026-13-04T05:06:07Z\"",
            "\"2026-03-00T05:06:07Z\"",
            "\"2026-03-32T05:06:07Z\"",
            "\"2026-04-31T05:06:07Z\"",
            "\"2026-03-04T24:00:00Z\"",
            "\"2026-03-04T05:60:00Z\"",
            "\"2026-03-04T05:06:07Z \"",
            "\"2026-03-04T05:06:07+0530\"",
            "\"\"",
            "null",
            "12345",
            "true",
            "{}",
            "[]"
        })
        void invalidTimestampsRejectedWithWireFormat(String json) {
            assertProtoFailure(ProtoException.Kind.WIRE_FORMAT,
                () -> TimestampJsonCodec.INSTANCE.fromJson(json));
        }

        @Test
        void encodeOutOfRangeRejectedWithEncodeError() {
            List<Instant> outOfRange = List.of(
                Instant.MIN,
                Instant.MAX,
                Instant.ofEpochSecond(TimestampJsonCodec.MIN_SECONDS - 1, 0),
                Instant.ofEpochSecond(TimestampJsonCodec.MAX_SECONDS + 1, 0));
            for (Instant instant : outOfRange) {
                assertProtoFailure(ProtoException.Kind.ENCODE_ERROR,
                    () -> TimestampJsonCodec.INSTANCE.toJson(instant));
            }
        }
    }

    // ---- DurationJsonCodec ----

    @Nested
    class DurationTests {

        @Test
        void canonicalEncodingAndRoundTrip() {
            assertEquals("\"0s\"", DurationJsonCodec.INSTANCE.toJson(Duration.ZERO));
            assertEquals("\"1s\"", DurationJsonCodec.INSTANCE.toJson(Duration.ofSeconds(1)));
            assertEquals("\"-1s\"", DurationJsonCodec.INSTANCE.toJson(Duration.ofSeconds(-1)));
            assertEquals("\"-0.500s\"",
                DurationJsonCodec.INSTANCE.toJson(Duration.ofSeconds(-1, 500_000_000)));
            assertEquals("\"-0.999001s\"",
                DurationJsonCodec.INSTANCE.toJson(Duration.ofSeconds(-1, 999_000)));
            assertEquals("\"-0.000000001s\"",
                DurationJsonCodec.INSTANCE.toJson(Duration.ofSeconds(-1, 999_999_999)));
            assertEquals("\"0.123456789s\"",
                DurationJsonCodec.INSTANCE.toJson(Duration.ofSeconds(0, 123_456_789)));

            Duration maxPos = Duration.ofSeconds(DurationJsonCodec.MAX_SECONDS);
            Duration maxNeg = Duration.ofSeconds(-DurationJsonCodec.MAX_SECONDS);
            Duration maxNegFrac = Duration.ofSeconds(-DurationJsonCodec.MAX_SECONDS - 1, 1);
            Duration maxPosFrac = Duration.ofSeconds(DurationJsonCodec.MAX_SECONDS, 999_999_999);

            assertEquals("\"315576000000s\"", DurationJsonCodec.INSTANCE.toJson(maxPos));
            assertEquals("\"-315576000000s\"", DurationJsonCodec.INSTANCE.toJson(maxNeg));
            assertEquals("\"-315576000000.999999999s\"", DurationJsonCodec.INSTANCE.toJson(maxNegFrac));
            assertEquals("\"315576000000.999999999s\"", DurationJsonCodec.INSTANCE.toJson(maxPosFrac));

            assertEquals(maxPos, DurationJsonCodec.INSTANCE.fromJson("\"315576000000s\""));
            assertEquals(maxNeg, DurationJsonCodec.INSTANCE.fromJson("\"-315576000000s\""));
            assertEquals(maxNegFrac, DurationJsonCodec.INSTANCE.fromJson("\"-315576000000.999999999s\""));
            assertEquals(maxPosFrac, DurationJsonCodec.INSTANCE.fromJson("\"315576000000.999999999s\""));
        }

        @Test
        void encodeOutOfRangeRejectedWithEncodeError() {
            List<Duration> outOfRange = List.of(
                Duration.ofSeconds(DurationJsonCodec.MAX_SECONDS + 1),
                Duration.ofSeconds(-DurationJsonCodec.MAX_SECONDS - 1),
                Duration.ofSeconds(Long.MIN_VALUE),
                Duration.ofSeconds(Long.MAX_VALUE));
            for (Duration duration : outOfRange) {
                assertProtoFailure(ProtoException.Kind.ENCODE_ERROR,
                    () -> DurationJsonCodec.INSTANCE.toJson(duration));
            }
        }

        @ParameterizedTest
        @CsvSource({
            "\"1.5s\", 1, 500000000",
            "\"1.12s\", 1, 120000000",
            "\"1.123s\", 1, 123000000",
            "\"1.1234s\", 1, 123400000",
            "\"1.12345s\", 1, 123450000",
            "\"1.123456s\", 1, 123456000",
            "\"1.1234567s\", 1, 123456700",
            "\"1.12345678s\", 1, 123456780",
            "\"1.123456789s\", 1, 123456789",
            "\"-0.5s\", -1, 500000000",
            "\"-1.25s\", -2, 750000000",
            "\"-0s\", 0, 0",
            "\"-0.0s\", 0, 0",
            "\"0.000000000s\", 0, 0"
        })
        void decodeFractionalAndNegativeZero(String json, long expectedSeconds, int expectedNanos) {
            assertEquals(Duration.ofSeconds(expectedSeconds, expectedNanos),
                DurationJsonCodec.INSTANCE.fromJson(json));
        }

        @ParameterizedTest
        @ValueSource(strings = {
            "\"+1s\"",
            "\".5s\"",
            "\"1.s\"",
            "\"1e3s\"",
            "\"1.1234567890s\"",
            "\"1\"",
            "\"s\"",
            "\"-s\"",
            "\"315576000001s\"",
            "\"-315576000001s\"",
            "\"999999999999999999999999999999s\"",
            "\"-999999999999999999999999999999s\"",
            "\"\"",
            "\"1s \"",
            "\" 1s\"",
            "null",
            "1",
            "false",
            "{}",
            "[]"
        })
        void invalidDurationsRejectedWithWireFormat(String json) {
            assertProtoFailure(ProtoException.Kind.WIRE_FORMAT,
                () -> DurationJsonCodec.INSTANCE.fromJson(json));
        }
    }

    // ---- WrapperJsonCodecs ----

    @Nested
    class WrapperTests {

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
                assertProtoFailure(ProtoException.Kind.WIRE_FORMAT, () -> codec.fromJson("null"));
            }
        }
    }

    // ---- JsonTypeRegistry ----

    @Nested
    class JsonTypeRegistryTests {

        @Test
        void emptyRegistryResolvesAllTwelveBuiltInWkts() {
            List<JsonTypeRegistry.Entry<?>> expected = List.of(
                new JsonTypeRegistry.Entry<>(TimestampCodec.INSTANCE, TimestampJsonCodec.INSTANCE),
                new JsonTypeRegistry.Entry<>(DurationCodec.INSTANCE, DurationJsonCodec.INSTANCE),
                new JsonTypeRegistry.Entry<>(AnyCodec.INSTANCE, AnyJsonCodec.INSTANCE),
                new JsonTypeRegistry.Entry<>(WrapperCodecs.DOUBLE, WrapperJsonCodecs.DOUBLE),
                new JsonTypeRegistry.Entry<>(WrapperCodecs.FLOAT, WrapperJsonCodecs.FLOAT),
                new JsonTypeRegistry.Entry<>(WrapperCodecs.INT64, WrapperJsonCodecs.INT64),
                new JsonTypeRegistry.Entry<>(WrapperCodecs.UINT64, WrapperJsonCodecs.UINT64),
                new JsonTypeRegistry.Entry<>(WrapperCodecs.INT32, WrapperJsonCodecs.INT32),
                new JsonTypeRegistry.Entry<>(WrapperCodecs.UINT32, WrapperJsonCodecs.UINT32),
                new JsonTypeRegistry.Entry<>(WrapperCodecs.BOOL, WrapperJsonCodecs.BOOL),
                new JsonTypeRegistry.Entry<>(WrapperCodecs.STRING, WrapperJsonCodecs.STRING),
                new JsonTypeRegistry.Entry<>(WrapperCodecs.BYTES, WrapperJsonCodecs.BYTES));

            for (JsonTypeRegistry.Entry<?> entry : expected) {
                String fullName = entry.protoCodec().protoFullName();
                assertTrue(JsonTypeRegistry.EMPTY.contains(fullName), () -> "Missing built-in: " + fullName);
                JsonTypeRegistry.Entry<?> found = JsonTypeRegistry.EMPTY.find(fullName);
                assertNotNull(found);
                assertSame(entry.protoCodec(), found.protoCodec());
                assertSame(entry.jsonCodec(), found.jsonCodec());
            }
            assertFalse(JsonTypeRegistry.EMPTY.contains("test.Unregistered"));
            assertNull(JsonTypeRegistry.EMPTY.find("test.Unregistered"));
        }

        @Test
        void emptyBuilderBuildEqualsEmptyAndHasSameHashCode() {
            JsonTypeRegistry built = JsonTypeRegistry.builder().build();
            assertSame(JsonTypeRegistry.EMPTY, built);
            assertEquals(JsonTypeRegistry.EMPTY, built);
            assertEquals(JsonTypeRegistry.EMPTY.hashCode(), built.hashCode());
        }

        @Test
        void builderMutatingAfterBuildDoesNotAffectBuiltRegistry() {
            JsonTypeRegistry.Builder builder = JsonTypeRegistry.builder()
                .add(SAMPLE_PROTO_CODEC, SAMPLE_JSON_CODEC);
            JsonTypeRegistry first = builder.build();

            builder.add(EMPTY_PROTO_CODEC, EMPTY_JSON_CODEC);
            JsonTypeRegistry second = builder.build();

            assertTrue(first.contains(SAMPLE_FULL_NAME));
            assertFalse(first.contains(EMPTY_FULL_NAME));
            assertTrue(second.contains(SAMPLE_FULL_NAME));
            assertTrue(second.contains(EMPTY_FULL_NAME));
            assertNotEquals(first, second);
        }

        @Test
        void addByClassAndAddAllWork() {
            try {
                CodecLookup.register(SampleMsg.class, SAMPLE_PROTO_CODEC);
                JsonCodecLookup.register(SampleMsg.class, SAMPLE_JSON_CODEC);

                JsonTypeRegistry r1 = JsonTypeRegistry.builder().add(SampleMsg.class).build();
                assertTrue(r1.contains(SAMPLE_FULL_NAME));

                JsonTypeRegistry r2 = JsonTypeRegistry.builder()
                    .addAll(r1)
                    .add(EMPTY_PROTO_CODEC, EMPTY_JSON_CODEC)
                    .build();
                assertTrue(r2.contains(SAMPLE_FULL_NAME));
                assertTrue(r2.contains(EMPTY_FULL_NAME));

                // Re-adding exact same entries via addAll is idempotent.
                JsonTypeRegistry r3 = JsonTypeRegistry.builder()
                    .addAll(r2)
                    .addAll(r1)
                    .build();
                assertEquals(r2, r3);
                assertEquals(r2.hashCode(), r3.hashCode());
            } finally {
                CodecLookup.unregister(SampleMsg.class);
                JsonCodecLookup.unregister(SampleMsg.class);
            }
        }

        @Test
        void reAddingExactBuiltInSingletonsIsIdempotentNoOp() {
            JsonTypeRegistry built = JsonTypeRegistry.builder()
                .add(Instant.class)
                .add(Duration.class)
                .add(ProtoAny.class)
                .add(DoubleValue.class)
                .add(FloatValue.class)
                .add(Int64Value.class)
                .add(UInt64Value.class)
                .add(Int32Value.class)
                .add(UInt32Value.class)
                .add(BoolValue.class)
                .add(StringValue.class)
                .add(BytesValue.class)
                .add(TimestampCodec.INSTANCE, TimestampJsonCodec.INSTANCE)
                .add(TimestampCodec.INSTANCE, TimestampJsonCodec.INSTANCE.withOptions(
                    JsonOptions.builder().prettyPrint(true).build()))
                .build();
            assertEquals(JsonTypeRegistry.EMPTY, built);
            assertEquals(JsonTypeRegistry.EMPTY.hashCode(), built.hashCode());
        }

        @Test
        void rejectsOverridingBuiltInByNameOrByClass() {
            ProtoCodec<Instant> altTimestampProto = new NoOpProtoCodec<>(Instant.class, "google.protobuf.Timestamp");
            JsonCodec<Instant> altTimestampJson = new NoOpJsonCodec<>(Instant.class, "google.protobuf.Timestamp");

            // Override by protoFullName with different protoCodec
            assertThrows(IllegalArgumentException.class, () ->
                JsonTypeRegistry.builder().add(altTimestampProto, TimestampJsonCodec.INSTANCE));
            // Override by protoFullName with different jsonCodec
            assertThrows(IllegalArgumentException.class, () ->
                JsonTypeRegistry.builder().add(TimestampCodec.INSTANCE, altTimestampJson));
            // Override by Java class even with custom protoFullName
            ProtoCodec<Instant> renamedInstantProto = new NoOpProtoCodec<>(Instant.class, "custom.Instant");
            JsonCodec<Instant> renamedInstantJson = new NoOpJsonCodec<>(Instant.class, "custom.Instant");
            assertThrows(IllegalArgumentException.class, () ->
                JsonTypeRegistry.builder().add(renamedInstantProto, renamedInstantJson));

            ProtoCodec<Int32Value> renamedInt32Proto = new NoOpProtoCodec<>(Int32Value.class, "custom.Int32");
            JsonCodec<Int32Value> renamedInt32Json = new NoOpJsonCodec<>(Int32Value.class, "custom.Int32");
            assertThrows(IllegalArgumentException.class, () ->
                JsonTypeRegistry.builder().add(renamedInt32Proto, renamedInt32Json));
        }

        @Test
        void rejectsInvalidDuplicateMismatchBlankAndNullArguments() {
            JsonTypeRegistry.Builder builder = JsonTypeRegistry.builder()
                .add(SAMPLE_PROTO_CODEC, SAMPLE_JSON_CODEC);

            // Duplicate custom full name mapped to different codec
            assertThrows(IllegalArgumentException.class, () ->
                builder.add(new NoOpProtoCodec<>(SampleMsg.class, SAMPLE_FULL_NAME), SAMPLE_JSON_CODEC));
            assertThrows(IllegalArgumentException.class, () ->
                builder.add(SAMPLE_PROTO_CODEC, new NoOpJsonCodec<>(SampleMsg.class, SAMPLE_FULL_NAME)));

            // Type mismatch
            addMismatchedType();

            // protoFullName mismatch
            assertThrows(IllegalArgumentException.class, () ->
                JsonTypeRegistry.builder().add(
                    new NoOpProtoCodec<>(SampleMsg.class, "test.NameA"),
                    new NoOpJsonCodec<>(SampleMsg.class, "test.NameB")));

            // Blank / null protoFullName
            assertThrows(IllegalArgumentException.class, () ->
                JsonTypeRegistry.builder().add(
                    new NoOpProtoCodec<>(SampleMsg.class, "  "),
                    new NoOpJsonCodec<>(SampleMsg.class, "  ")));
            assertThrows(IllegalArgumentException.class, () ->
                JsonTypeRegistry.builder().add(
                    new NoOpProtoCodec<>(SampleMsg.class, null),
                    new NoOpJsonCodec<>(SampleMsg.class, "test.NullName")));
            assertThrows(IllegalArgumentException.class, () ->
                JsonTypeRegistry.builder().add(
                    new NoOpProtoCodec<>(SampleMsg.class, "test.NullName"),
                    new NoOpJsonCodec<>(SampleMsg.class, "")));

            // Null args
            assertThrows(NullPointerException.class, () -> JsonTypeRegistry.builder().add(null, SAMPLE_JSON_CODEC));
            assertThrows(NullPointerException.class, () -> JsonTypeRegistry.builder().add(SAMPLE_PROTO_CODEC, null));
            assertThrows(NullPointerException.class, () -> JsonTypeRegistry.builder().add((Class<SampleMsg>) null));
            assertThrows(NullPointerException.class, () -> JsonTypeRegistry.builder().addAll(null));
            assertThrows(NullPointerException.class, () -> JsonTypeRegistry.EMPTY.find(null));
            assertThrows(NullPointerException.class, () -> JsonTypeRegistry.EMPTY.contains(null));
        }

        @SuppressWarnings({"rawtypes", "unchecked"})
        private void addMismatchedType() {
            ProtoCodec rawProto = new NoOpProtoCodec<>(SampleMsg.class, "test.Mismatch");
            JsonCodec rawJson = new NoOpJsonCodec<>(EmptyMsg.class, "test.Mismatch");
            assertThrows(IllegalArgumentException.class, () ->
                JsonTypeRegistry.builder().add(rawProto, rawJson));
        }

        @Test
        void unwrapsConfiguredJsonCodec() {
            JsonOptions pretty = JsonOptions.builder().prettyPrint(true).build();
            JsonCodec<SampleMsg> configured = SAMPLE_JSON_CODEC.withOptions(pretty);

            JsonTypeRegistry registry = JsonTypeRegistry.builder()
                .add(SAMPLE_PROTO_CODEC, configured)
                .add(SAMPLE_PROTO_CODEC, SAMPLE_JSON_CODEC)
                .build();

            JsonTypeRegistry.Entry<?> entry = registry.find(SAMPLE_FULL_NAME);
            assertNotNull(entry);
            assertSame(SAMPLE_JSON_CODEC, entry.jsonCodec());

            // Compact active options must not inherit prettyPrint baked into the configured codec passed to add().
            JsonCodec<ProtoAny> compactAny = AnyJsonCodec.INSTANCE.withOptions(
                JsonOptions.builder().typeRegistry(registry).prettyPrint(false).build());
            ProtoAny packed = SAMPLE_PROTO_CODEC.pack(new SampleMsg("ok", 3));
            assertEquals("{\"@type\":\"type.googleapis.com/test.SampleMsg\",\"name\":\"ok\",\"count\":3}",
                compactAny.toJson(packed));
        }
    }

    // ---- AnyJsonCodec ----

    @Nested
    class AnyTests {

        private final JsonTypeRegistry registry = JsonTypeRegistry.builder()
            .add(SAMPLE_PROTO_CODEC, SAMPLE_JSON_CODEC)
            .add(EMPTY_PROTO_CODEC, EMPTY_JSON_CODEC)
            .add(CHILD_PROTO_CODEC, CHILD_JSON_CODEC)
            .add(OUTER_PROTO_CODEC, OUTER_JSON_CODEC)
            .add(NODE_PROTO_CODEC, NODE_JSON_CODEC)
            .add(REPEATED_INT32_PROTO_CODEC, REPEATED_INT32_JSON_CODEC)
            .build();

        private final JsonCodec<ProtoAny> anyCodec = AnyJsonCodec.INSTANCE.withOptions(
            JsonOptions.builder().typeRegistry(registry).build());

        private final JsonCodec<ProtoAny> ignoringAnyCodec = AnyJsonCodec.INSTANCE.withOptions(
            JsonOptions.builder().typeRegistry(registry).ignoringUnknownFields(true).build());

        private final JsonCodec<ProtoAny> prettyAnyCodec = AnyJsonCodec.INSTANCE.withOptions(
            JsonOptions.builder().typeRegistry(registry).prettyPrint(true).build());

        @Test
        void emptyAnyRoundTripsAsEmptyObject() {
            ProtoAny empty = new ProtoAny("", new byte[0]);
            assertEquals("{}", anyCodec.toJson(empty));
            assertEquals(empty, anyCodec.fromJson("{}"));
            assertEquals(empty, anyCodec.fromJson("  {  }  "));
        }

        @Test
        void invalidTypeUrlsRejected() {
            ProtoAny emptyUrlWithBytes = new ProtoAny("", new byte[]{1, 2});
            assertProtoFailure(ProtoException.Kind.ENCODE_ERROR, () -> anyCodec.toJson(emptyUrlWithBytes));

            for (String badUrl : List.of("no-slash", "type.googleapis.com/", "/")) {
                ProtoAny bad = new ProtoAny(badUrl, new byte[0]);
                assertProtoFailure(ProtoException.Kind.ENCODE_ERROR, () -> anyCodec.toJson(bad));
                assertProtoFailure(ProtoException.Kind.WIRE_FORMAT,
                    () -> anyCodec.fromJson("{\"@type\":\"" + badUrl + "\"}"));
            }

            assertProtoFailure(ProtoException.Kind.WIRE_FORMAT, () -> anyCodec.fromJson("{\"@type\":\"\"}"));
        }

        @Test
        void customDomainPrefixPreservedVerbatim() {
            String customUrl = "example.com/pkg/" + SAMPLE_FULL_NAME;
            SampleMsg msg = new SampleMsg("hi", 9);
            ProtoAny packed = new ProtoAny(customUrl, SAMPLE_PROTO_CODEC.toBytes(msg));

            String json = anyCodec.toJson(packed);
            assertEquals("{\"@type\":\"" + customUrl + "\",\"name\":\"hi\",\"count\":9}", json);

            ProtoAny decoded = anyCodec.fromJson(json);
            assertEquals(customUrl, decoded.typeUrl());
            assertEquals(msg, SAMPLE_PROTO_CODEC.fromBytes(decoded.value()));
        }

        @Test
        void unregisteredTypeThrowsTypeMismatchEvenWhenIgnoringUnknownFields() {
            String unknownUrl = "type.googleapis.com/example.Unknown";
            ProtoAny unknown = new ProtoAny(unknownUrl, new byte[0]);
            assertProtoFailure(ProtoException.Kind.TYPE_MISMATCH, () -> anyCodec.toJson(unknown));
            assertProtoFailure(ProtoException.Kind.TYPE_MISMATCH, () -> ignoringAnyCodec.toJson(unknown));

            String json = "{\"@type\":\"" + unknownUrl + "\",\"x\":1}";
            assertProtoFailure(ProtoException.Kind.TYPE_MISMATCH, () -> anyCodec.fromJson(json));
            assertProtoFailure(ProtoException.Kind.TYPE_MISMATCH, () -> ignoringAnyCodec.fromJson(json));
        }

        @Test
        void regularMessageTypePositionsAndValidation() {
            SampleMsg expected = new SampleMsg("alpha", 42);
            String typeUrl = ProtoAny.typeUrl(SAMPLE_FULL_NAME);

            // @type first, middle, last
            String first = "{\"@type\":\"" + typeUrl + "\",\"name\":\"alpha\",\"count\":42}";
            String middle = "{\"name\":\"alpha\",\"@type\":\"" + typeUrl + "\",\"count\":42}";
            String last = "{\"name\":\"alpha\",\"count\":42,\"@type\":\"" + typeUrl + "\"}";
            for (String json : List.of(first, middle, last)) {
                ProtoAny decoded = anyCodec.fromJson(json);
                assertEquals(typeUrl, decoded.typeUrl());
                assertEquals(expected, SAMPLE_PROTO_CODEC.unpack(decoded));
            }
            assertEquals(first, anyCodec.toJson(SAMPLE_PROTO_CODEC.pack(expected)));

            // Duplicate @type rejected even when not first
            String dupFirst = "{\"@type\":\"" + typeUrl + "\",\"name\":\"alpha\",\"@type\":\"" + typeUrl + "\"}";
            String dupLater = "{\"name\":\"alpha\",\"@type\":\"" + typeUrl + "\",\"count\":42,\"@type\":\"" + typeUrl + "\"}";
            assertProtoFailure(ProtoException.Kind.WIRE_FORMAT, () -> anyCodec.fromJson(dupFirst));
            assertProtoFailure(ProtoException.Kind.WIRE_FORMAT, () -> anyCodec.fromJson(dupLater));

            // Missing @type in non-empty object
            assertProtoFailure(ProtoException.Kind.WIRE_FORMAT,
                () -> anyCodec.fromJson("{\"name\":\"alpha\",\"count\":42}"));

            // Empty regular message inside Any
            String emptyUrl = ProtoAny.typeUrl(EMPTY_FULL_NAME);
            ProtoAny emptyPacked = EMPTY_PROTO_CODEC.pack(EmptyMsg.INSTANCE);
            assertEquals("{\"@type\":\"" + emptyUrl + "\"}", anyCodec.toJson(emptyPacked));
            assertEquals(emptyPacked, anyCodec.fromJson("{\"@type\":\"" + emptyUrl + "\"}"));
        }

        @Test
        void nestedObjectAndNestedAnyInsideRegularMessageInsideAny() {
            ProtoAny innerWkt = WrapperCodecs.INT32.pack(new Int32Value(77));
            ChildWithTypeField child = new ChildWithTypeField("child-type-marker", "lbl");
            OuterMsg outer = new OuterMsg("root", child, innerWkt);
            ProtoAny outerPacked = OUTER_PROTO_CODEC.pack(outer);

            String json = anyCodec.toJson(outerPacked);
            assertEquals(
                "{\"@type\":\"type.googleapis.com/test.OuterMsg\","
                    + "\"name\":\"root\","
                    + "\"child\":{\"@type\":\"child-type-marker\",\"label\":\"lbl\"},"
                    + "\"nestedAny\":{\"@type\":\"type.googleapis.com/google.protobuf.Int32Value\",\"value\":77}}",
                json);

            // Put outer @type after child and nestedAny to exercise two-pass scanning + scoped ignore.
            String reordered =
                "{\"child\":{\"@type\":\"child-type-marker\",\"label\":\"lbl\"},"
                    + "\"nestedAny\":{\"@type\":\"type.googleapis.com/google.protobuf.Int32Value\",\"value\":77},"
                    + "\"@type\":\"type.googleapis.com/test.OuterMsg\","
                    + "\"name\":\"root\"}";
            OuterMsg decoded = OUTER_PROTO_CODEC.unpack(anyCodec.fromJson(reordered));
            assertEquals(outer, decoded);
            assertEquals("child-type-marker", decoded.child().atType());

            // Duplicate outer @type after nestedAny must still be rejected.
            String dupAfterNested =
                "{\"@type\":\"type.googleapis.com/test.OuterMsg\","
                    + "\"nestedAny\":{\"@type\":\"type.googleapis.com/google.protobuf.Int32Value\",\"value\":77},"
                    + "\"@type\":\"type.googleapis.com/test.OuterMsg\"}";
            assertProtoFailure(ProtoException.Kind.WIRE_FORMAT, () -> anyCodec.fromJson(dupAfterNested));

            // Nested Any wrapping another regular message inside OuterMsg inside Any.
            OuterMsg nestedRegularOuter = new OuterMsg("outer", child, SAMPLE_PROTO_CODEC.pack(new SampleMsg("inner", 5)));
            ProtoAny nestedRegularPacked = OUTER_PROTO_CODEC.pack(nestedRegularOuter);
            String nestedRegularJson = anyCodec.toJson(nestedRegularPacked);
            assertEquals(nestedRegularOuter, OUTER_PROTO_CODEC.unpack(anyCodec.fromJson(nestedRegularJson)));
        }

        @Test
        void prettyPrintInlinedAndWktAny() {
            ProtoAny samplePacked = SAMPLE_PROTO_CODEC.pack(new SampleMsg("hello", 7));
            assertEquals("""
                {
                  "@type": "type.googleapis.com/test.SampleMsg",
                  "name": "hello",
                  "count": 7
                }""", prettyAnyCodec.toJson(samplePacked));

            ProtoAny intPacked = WrapperCodecs.INT32.pack(new Int32Value(42));
            assertEquals("""
                {
                  "@type": "type.googleapis.com/google.protobuf.Int32Value",
                  "value": 42
                }""", prettyAnyCodec.toJson(intPacked));

            ProtoAny emptyPacked = EMPTY_PROTO_CODEC.pack(EmptyMsg.INSTANCE);
            assertEquals("""
                {
                  "@type": "type.googleapis.com/test.EmptyMsg"
                }""", prettyAnyCodec.toJson(emptyPacked));

            assertEquals("{}", prettyAnyCodec.toJson(new ProtoAny("", new byte[0])));

            ProtoAny nestedAny = AnyCodec.INSTANCE.pack(intPacked);
            assertEquals("""
                {
                  "@type": "type.googleapis.com/google.protobuf.Any",
                  "value": {
                    "@type": "type.googleapis.com/google.protobuf.Int32Value",
                    "value": 42
                  }
                }""", prettyAnyCodec.toJson(nestedAny));
        }

        @Test
        void regularAnyUnknownFieldsRespectIgnoringUnknownFields() {
            String json = "{\"@type\":\"type.googleapis.com/test.SampleMsg\","
                + "\"name\":\"alpha\",\"extra\":{\"nested\":[1,2]},\"count\":42}";
            assertProtoFailure(ProtoException.Kind.WIRE_FORMAT, () -> anyCodec.fromJson(json));
            ProtoAny decoded = ignoringAnyCodec.fromJson(json);
            assertEquals(new SampleMsg("alpha", 42), SAMPLE_PROTO_CODEC.unpack(decoded));
        }

        @Test
        void allTwelveBuiltInWktCodecsReportSpecialJsonMapping() {
            List<JsonCodec<?>> allBuiltIns = List.of(
                TimestampJsonCodec.INSTANCE,
                DurationJsonCodec.INSTANCE,
                AnyJsonCodec.INSTANCE,
                WrapperJsonCodecs.DOUBLE,
                WrapperJsonCodecs.FLOAT,
                WrapperJsonCodecs.INT64,
                WrapperJsonCodecs.UINT64,
                WrapperJsonCodecs.INT32,
                WrapperJsonCodecs.UINT32,
                WrapperJsonCodecs.BOOL,
                WrapperJsonCodecs.STRING,
                WrapperJsonCodecs.BYTES);
            assertEquals(12, allBuiltIns.size());
            for (JsonCodec<?> codec : allBuiltIns) {
                assertTrue(codec.hasSpecialJsonMapping(),
                    () -> "Expected hasSpecialJsonMapping() == true for " + codec.protoFullName());
            }
        }

        @Test
        void specialWktInsideAnyRoundTrips() {
            Instant ts = Instant.parse("2026-05-06T07:08:09.123Z");
            ProtoAny tsAny = TimestampCodec.INSTANCE.pack(ts);
            assertEquals("{\"@type\":\"type.googleapis.com/google.protobuf.Timestamp\",\"value\":\"2026-05-06T07:08:09.123Z\"}",
                anyCodec.toJson(tsAny));
            assertEquals(ts, TimestampCodec.INSTANCE.unpack(anyCodec.fromJson(anyCodec.toJson(tsAny))));

            Duration dur = Duration.ofSeconds(-1, 500_000_000);
            ProtoAny durAny = DurationCodec.INSTANCE.pack(dur);
            assertEquals("{\"@type\":\"type.googleapis.com/google.protobuf.Duration\",\"value\":\"-0.500s\"}",
                anyCodec.toJson(durAny));
            assertEquals(dur, DurationCodec.INSTANCE.unpack(anyCodec.fromJson(anyCodec.toJson(durAny))));

            ProtoAny intAny = WrapperCodecs.INT32.pack(new Int32Value(-12));
            assertEquals("{\"@type\":\"type.googleapis.com/google.protobuf.Int32Value\",\"value\":-12}",
                anyCodec.toJson(intAny));
            assertEquals(new Int32Value(-12), WrapperCodecs.INT32.unpack(anyCodec.fromJson(anyCodec.toJson(intAny))));

            ProtoAny doubleAny = WrapperCodecs.DOUBLE.pack(new DoubleValue(1.5));
            assertEquals("{\"@type\":\"type.googleapis.com/google.protobuf.DoubleValue\",\"value\":1.5}",
                anyCodec.toJson(doubleAny));
            assertEquals(new DoubleValue(1.5),
                WrapperCodecs.DOUBLE.unpack(anyCodec.fromJson(anyCodec.toJson(doubleAny))));

            ProtoAny floatAny = WrapperCodecs.FLOAT.pack(new FloatValue(2.5f));
            assertEquals("{\"@type\":\"type.googleapis.com/google.protobuf.FloatValue\",\"value\":2.5}",
                anyCodec.toJson(floatAny));
            assertEquals(new FloatValue(2.5f),
                WrapperCodecs.FLOAT.unpack(anyCodec.fromJson(anyCodec.toJson(floatAny))));

            ProtoAny int64Any = WrapperCodecs.INT64.pack(new Int64Value(-1234567890123L));
            assertEquals("{\"@type\":\"type.googleapis.com/google.protobuf.Int64Value\",\"value\":\"-1234567890123\"}",
                anyCodec.toJson(int64Any));
            assertEquals(new Int64Value(-1234567890123L),
                WrapperCodecs.INT64.unpack(anyCodec.fromJson(anyCodec.toJson(int64Any))));

            ProtoAny uint64Any = WrapperCodecs.UINT64.pack(new UInt64Value(-1L));
            assertEquals("{\"@type\":\"type.googleapis.com/google.protobuf.UInt64Value\",\"value\":\"18446744073709551615\"}",
                anyCodec.toJson(uint64Any));
            assertEquals(new UInt64Value(-1L),
                WrapperCodecs.UINT64.unpack(anyCodec.fromJson(anyCodec.toJson(uint64Any))));

            ProtoAny uint32Any = WrapperCodecs.UINT32.pack(new UInt32Value(-1));
            assertEquals("{\"@type\":\"type.googleapis.com/google.protobuf.UInt32Value\",\"value\":4294967295}",
                anyCodec.toJson(uint32Any));
            assertEquals(new UInt32Value(-1),
                WrapperCodecs.UINT32.unpack(anyCodec.fromJson(anyCodec.toJson(uint32Any))));

            ProtoAny boolAny = WrapperCodecs.BOOL.pack(new BoolValue(true));
            assertEquals("{\"@type\":\"type.googleapis.com/google.protobuf.BoolValue\",\"value\":true}",
                anyCodec.toJson(boolAny));
            assertEquals(new BoolValue(true),
                WrapperCodecs.BOOL.unpack(anyCodec.fromJson(anyCodec.toJson(boolAny))));

            ProtoAny strAny = WrapperCodecs.STRING.pack(new StringValue("abc"));
            assertEquals("{\"@type\":\"type.googleapis.com/google.protobuf.StringValue\",\"value\":\"abc\"}",
                anyCodec.toJson(strAny));
            assertEquals(new StringValue("abc"), WrapperCodecs.STRING.unpack(anyCodec.fromJson(anyCodec.toJson(strAny))));

            byte[] raw = {1, 2, 3};
            ProtoAny bytesAny = WrapperCodecs.BYTES.pack(new BytesValue(raw));
            assertEquals("{\"@type\":\"type.googleapis.com/google.protobuf.BytesValue\",\"value\":\"AQID\"}",
                anyCodec.toJson(bytesAny));
            assertEquals(new BytesValue(raw), WrapperCodecs.BYTES.unpack(anyCodec.fromJson(anyCodec.toJson(bytesAny))));

            ProtoAny nestedAny = AnyCodec.INSTANCE.pack(strAny);
            String nestedJson = anyCodec.toJson(nestedAny);
            assertEquals(
                "{\"@type\":\"type.googleapis.com/google.protobuf.Any\","
                    + "\"value\":{\"@type\":\"type.googleapis.com/google.protobuf.StringValue\",\"value\":\"abc\"}}",
                nestedJson);
            assertEquals(nestedAny, anyCodec.fromJson(nestedJson));
        }

        @Test
        void specialWktValidationOmittedValueNullDuplicateUnknownAndEscapedAtType() {
            String tsUrl = "type.googleapis.com/google.protobuf.Timestamp";

            // Omitted value -> empty byte[0] payload
            ProtoAny omitted = anyCodec.fromJson("{\"@type\":\"" + tsUrl + "\"}");
            assertEquals(tsUrl, omitted.typeUrl());
            assertEquals(0, omitted.value().length);

            // "value": null rejected
            assertProtoFailure(ProtoException.Kind.WIRE_FORMAT,
                () -> anyCodec.fromJson("{\"@type\":\"" + tsUrl + "\",\"value\":null}"));
            assertProtoFailure(ProtoException.Kind.WIRE_FORMAT,
                () -> anyCodec.fromJson("{\"@type\":\"type.googleapis.com/google.protobuf.Int32Value\",\"value\":null}"));
            assertProtoFailure(ProtoException.Kind.WIRE_FORMAT,
                () -> anyCodec.fromJson("{\"@type\":\"type.googleapis.com/google.protobuf.Any\",\"value\":null}"));

            // Duplicate "value" rejected
            assertProtoFailure(ProtoException.Kind.WIRE_FORMAT,
                () -> anyCodec.fromJson(
                    "{\"@type\":\"" + tsUrl + "\",\"value\":\"2026-01-01T00:00:00Z\",\"value\":\"2026-01-02T00:00:00Z\"}"));

            // Duplicate "@type" rejected
            assertProtoFailure(ProtoException.Kind.WIRE_FORMAT,
                () -> anyCodec.fromJson(
                    "{\"@type\":\"" + tsUrl + "\",\"value\":\"2026-01-01T00:00:00Z\",\"@type\":\"" + tsUrl + "\"}"));

            // Extra unknown key rejected unless ignoringUnknownFields == true
            String withExtra = "{\"@type\":\"" + tsUrl + "\",\"value\":\"2026-01-01T00:00:00Z\",\"extra\":{\"nested\":1}}";
            assertProtoFailure(ProtoException.Kind.WIRE_FORMAT, () -> anyCodec.fromJson(withExtra));
            ProtoAny ignored = ignoringAnyCodec.fromJson(withExtra);
            assertEquals(Instant.parse("2026-01-01T00:00:00Z"), TimestampCodec.INSTANCE.unpack(ignored));

            // Escaped "\u0040type" works for both WKT and regular message Any
            String escapedWkt = "{\"\\u0040type\":\"" + tsUrl + "\",\"value\":\"2026-01-01T00:00:00Z\"}";
            assertEquals(Instant.parse("2026-01-01T00:00:00Z"),
                TimestampCodec.INSTANCE.unpack(anyCodec.fromJson(escapedWkt)));

            String escapedRegular = "{\"\\u0040type\":\"type.googleapis.com/test.SampleMsg\",\"name\":\"esc\",\"count\":3}";
            assertEquals(new SampleMsg("esc", 3), SAMPLE_PROTO_CODEC.unpack(anyCodec.fromJson(escapedRegular)));

            // Special WKT Any with @type not first
            String typeAfterValue = "{\"value\":42,\"@type\":\"type.googleapis.com/google.protobuf.Int32Value\"}";
            assertEquals(new Int32Value(42), WrapperCodecs.INT32.unpack(anyCodec.fromJson(typeAfterValue)));

            // Unknown field before @type on special WKT Any
            String unknownBeforeType =
                "{\"extra\":{\"nested\":1},\"@type\":\"type.googleapis.com/google.protobuf.Int32Value\",\"value\":42}";
            assertProtoFailure(ProtoException.Kind.WIRE_FORMAT, () -> anyCodec.fromJson(unknownBeforeType));
            assertEquals(new Int32Value(42),
                WrapperCodecs.INT32.unpack(ignoringAnyCodec.fromJson(unknownBeforeType)));

            // Non-string @type rejected with WIRE_FORMAT
            assertProtoFailure(ProtoException.Kind.WIRE_FORMAT, () -> anyCodec.fromJson("{\"@type\":null}"));
            assertProtoFailure(ProtoException.Kind.WIRE_FORMAT, () -> anyCodec.fromJson("{\"@type\":123}"));
        }

        @Test
        void embeddedBinaryLimitsAndErrors() {
            // toJson when ProtoAny.value().length > maxMessageSize -> LIMIT_EXCEEDED
            JsonOptions smallSizeOpts = JsonOptions.builder()
                .limits(ProtoLimits.of(16, 10))
                .typeRegistry(registry)
                .build();
            ProtoAny oversized = SAMPLE_PROTO_CODEC.pack(new SampleMsg("12345678901234567890", 1));
            assertTrue(oversized.value().length > 16);
            assertProtoFailure(ProtoException.Kind.LIMIT_EXCEEDED,
                () -> AnyJsonCodec.INSTANCE.withOptions(smallSizeOpts).toJson(oversized));

            // toJson when nested binary message inside Any exceeds maxDepth - writer.depth() -> LIMIT_EXCEEDED
            JsonOptions depth3Opts = JsonOptions.builder()
                .limits(ProtoLimits.of(65_536, 3))
                .typeRegistry(registry)
                .build();
            JsonOptions depth2Opts = JsonOptions.builder()
                .limits(ProtoLimits.of(65_536, 2))
                .typeRegistry(registry)
                .build();
            ProtoAny threeLevel = NODE_PROTO_CODEC.pack(new NodeMsg(new NodeMsg(new NodeMsg(null))));
            // Top-level writer.depth() == 0 with maxDepth = 3 succeeds (2 nested binary reads, 3 JSON objects).
            assertEquals(
                "{\"@type\":\"type.googleapis.com/test.NodeMsg\",\"child\":{\"child\":{}}}",
                AnyJsonCodec.INSTANCE.withOptions(depth3Opts).toJson(threeLevel));
            // Inside an object writer.depth() == 1 with maxDepth = 2 leaves remaining maxDepth = 1,
            // so binary decoding fails on the 2nd nested read before JSON encoding begins.
            JsonWriter nestedWriter = JsonWriter.of(depth2Opts);
            nestedWriter.beginObject();
            nestedWriter.writeFieldName("any");
            ProtoException depthEx = assertProtoFailure(ProtoException.Kind.LIMIT_EXCEEDED,
                () -> AnyJsonCodec.INSTANCE.writeTo(nestedWriter, threeLevel));
            assertTrue(depthEx.getMessage().contains("message nesting exceeds max depth 1"),
                () -> "Expected binary depth failure, got: " + depthEx.getMessage());

            // toJson with corrupted binary payload inside Any -> WIRE_FORMAT
            ProtoAny corrupted = new ProtoAny(ProtoAny.typeUrl(SAMPLE_FULL_NAME), new byte[]{0x08});
            assertProtoFailure(ProtoException.Kind.WIRE_FORMAT, () -> anyCodec.toJson(corrupted));

            // toJson with out-of-range binary Timestamp / Duration inside Any -> ENCODE_ERROR
            ProtoAny badTs = TimestampCodec.INSTANCE.pack(
                Instant.ofEpochSecond(TimestampJsonCodec.MAX_SECONDS + 1, 0));
            assertProtoFailure(ProtoException.Kind.ENCODE_ERROR, () -> anyCodec.toJson(badTs));

            ProtoAny badDur = DurationCodec.INSTANCE.pack(
                Duration.ofSeconds(DurationJsonCodec.MAX_SECONDS + 1));
            assertProtoFailure(ProtoException.Kind.ENCODE_ERROR, () -> anyCodec.toJson(badDur));

            // fromJson where JSON fits maxMessageSize but re-encoded binary exceeds maxMessageSize -> LIMIT_EXCEEDED
            String expandingJson = "{\"@type\":\"type.googleapis.com/" + REPEATED_INT32_FULL_NAME + "\","
                + "\"values\":[-1,-1,-1,-1,-1,-1,-1,-1,-1,-1]}";
            byte[] binaryBytes = REPEATED_INT32_PROTO_CODEC.toBytes(
                new RepeatedInt32Msg(List.of(-1, -1, -1, -1, -1, -1, -1, -1, -1, -1)));
            int maxSize = 100;
            assertTrue(expandingJson.getBytes(StandardCharsets.UTF_8).length <= maxSize);
            assertTrue(binaryBytes.length > maxSize);
            JsonOptions expansionLimitOpts = JsonOptions.builder()
                .limits(ProtoLimits.of(maxSize, 10))
                .typeRegistry(registry)
                .build();
            assertProtoFailure(ProtoException.Kind.LIMIT_EXCEEDED,
                () -> AnyJsonCodec.INSTANCE.withOptions(expansionLimitOpts).fromJson(expandingJson));
        }

        @Test
        void depthLimitExceededThrowsLimitExceededNotIllegalArgument() {
            JsonOptions depth1Opts = JsonOptions.builder()
                .limits(ProtoLimits.of(65_536, 1))
                .typeRegistry(registry)
                .build();

            ProtoAny leaf = WrapperCodecs.INT32.pack(new Int32Value(7));
            ProtoAny nested = AnyCodec.INSTANCE.pack(leaf);

            // Encode at depth == maxDepth (1): outer Any opens '{' (depth becomes 1), then inner Any checks depth >= maxDepth.
            assertProtoFailure(ProtoException.Kind.LIMIT_EXCEEDED,
                () -> AnyJsonCodec.INSTANCE.withOptions(depth1Opts).toJson(nested));

            // Encode Any directly inside a container object at depth == maxDepth (1).
            JsonWriter writer = JsonWriter.of(depth1Opts);
            writer.beginObject();
            writer.writeFieldName("any");
            assertProtoFailure(ProtoException.Kind.LIMIT_EXCEEDED,
                () -> AnyJsonCodec.INSTANCE.writeTo(writer, leaf));

            // Decode at depth == maxDepth (1): outer Any opens '{' (depth becomes 1), then inner Any calls beginObject().
            String nestedJson = "{\"@type\":\"type.googleapis.com/google.protobuf.Any\","
                + "\"value\":{\"@type\":\"type.googleapis.com/google.protobuf.Int32Value\",\"value\":7}}";
            assertProtoFailure(ProtoException.Kind.LIMIT_EXCEEDED,
                () -> AnyJsonCodec.INSTANCE.withOptions(depth1Opts).fromJson(nestedJson));

            // Decode Any directly inside a container object at depth == maxDepth (1).
            JsonReader reader = JsonReader.of("{\"any\":{\"@type\":\"type.googleapis.com/google.protobuf.Int32Value\",\"value\":7}}",
                depth1Opts);
            reader.beginObject();
            assertTrue(reader.nextField());
            assertProtoFailure(ProtoException.Kind.LIMIT_EXCEEDED,
                () -> AnyJsonCodec.INSTANCE.readFrom(reader));
        }
    }

    // ---- Hand-written test fixtures ----

    private static final String SAMPLE_FULL_NAME = "test.SampleMsg";
    private static final String EMPTY_FULL_NAME = "test.EmptyMsg";
    private static final String CHILD_FULL_NAME = "test.ChildWithTypeField";
    private static final String OUTER_FULL_NAME = "test.OuterMsg";
    private static final String NODE_FULL_NAME = "test.NodeMsg";
    private static final String REPEATED_INT32_FULL_NAME = "test.RepeatedInt32Msg";

    private record SampleMsg(String name, int count) {
    }

    private record EmptyMsg() {
        static final EmptyMsg INSTANCE = new EmptyMsg();
    }

    private record ChildWithTypeField(String atType, String label) {
    }

    private record OuterMsg(String name, ChildWithTypeField child, ProtoAny nestedAny) {
    }

    private record NodeMsg(NodeMsg child) {
    }

    private record RepeatedInt32Msg(List<Integer> values) {
    }

    private static final ProtoCodec<SampleMsg> SAMPLE_PROTO_CODEC = new ProtoCodec<>() {
        @Override
        public Class<SampleMsg> type() {
            return SampleMsg.class;
        }

        @Override
        public String protoFullName() {
            return SAMPLE_FULL_NAME;
        }

        @Override
        public int computeSize(SampleMsg v) {
            int size = 0;
            if (!v.name().isEmpty()) {
                size += CodedSize.string(1, v.name());
            }
            if (v.count() != 0) {
                size += CodedSize.int32(2, v.count());
            }
            return size;
        }

        @Override
        public void writeTo(ProtoWriter w, SampleMsg v) {
            if (!v.name().isEmpty()) {
                w.writeString(1, v.name());
            }
            if (v.count() != 0) {
                w.writeInt32(2, v.count());
            }
        }

        @Override
        public SampleMsg readFrom(ProtoReader r) {
            String name = "";
            int count = 0;
            while (r.readTag() != 0) {
                switch (r.fieldNumber()) {
                    case 1 -> name = r.readString();
                    case 2 -> count = r.readInt32();
                    default -> r.skipField();
                }
            }
            return new SampleMsg(name, count);
        }
    };

    private static final byte[] KEY_NAME = "\"name\":".getBytes(StandardCharsets.UTF_8);
    private static final byte[] KEY_COUNT = "\"count\":".getBytes(StandardCharsets.UTF_8);
    private static final byte[] KEY_AT_TYPE = "\"@type\":".getBytes(StandardCharsets.UTF_8);
    private static final byte[] KEY_LABEL = "\"label\":".getBytes(StandardCharsets.UTF_8);
    private static final byte[] KEY_CHILD = "\"child\":".getBytes(StandardCharsets.UTF_8);
    private static final byte[] KEY_NESTED_ANY = "\"nestedAny\":".getBytes(StandardCharsets.UTF_8);
    private static final byte[] KEY_VALUES = "\"values\":".getBytes(StandardCharsets.UTF_8);

    private static final JsonCodec<SampleMsg> SAMPLE_JSON_CODEC = new JsonCodec<>() {
        @Override
        public Class<SampleMsg> type() {
            return SampleMsg.class;
        }

        @Override
        public String protoFullName() {
            return SAMPLE_FULL_NAME;
        }

        @Override
        public void writeTo(JsonWriter w, SampleMsg v) {
            w.beginObject();
            if (!v.name().isEmpty()) {
                w.writeRawFieldName(KEY_NAME);
                w.writeString(v.name());
            }
            if (v.count() != 0) {
                w.writeRawFieldName(KEY_COUNT);
                w.writeInt32(v.count());
            }
            w.endObject();
        }

        @Override
        public SampleMsg readFrom(JsonReader r) {
            String name = "";
            int count = 0;
            r.beginObject();
            while (r.nextField()) {
                switch (r.fieldName()) {
                    case "name" -> name = r.readString();
                    case "count" -> count = r.readInt32();
                    default -> {
                        if (r.options().ignoringUnknownFields()) {
                            r.skipValue();
                        } else {
                            throw ProtoException.wireFormat("unknown field: " + r.fieldName());
                        }
                    }
                }
            }
            r.endObject();
            return new SampleMsg(name, count);
        }
    };

    private static final ProtoCodec<EmptyMsg> EMPTY_PROTO_CODEC = new ProtoCodec<>() {
        @Override
        public Class<EmptyMsg> type() {
            return EmptyMsg.class;
        }

        @Override
        public String protoFullName() {
            return EMPTY_FULL_NAME;
        }

        @Override
        public int computeSize(EmptyMsg v) {
            return 0;
        }

        @Override
        public void writeTo(ProtoWriter w, EmptyMsg v) {
        }

        @Override
        public EmptyMsg readFrom(ProtoReader r) {
            while (r.readTag() != 0) {
                r.skipField();
            }
            return EmptyMsg.INSTANCE;
        }
    };

    private static final JsonCodec<EmptyMsg> EMPTY_JSON_CODEC = new JsonCodec<>() {
        @Override
        public Class<EmptyMsg> type() {
            return EmptyMsg.class;
        }

        @Override
        public String protoFullName() {
            return EMPTY_FULL_NAME;
        }

        @Override
        public void writeTo(JsonWriter w, EmptyMsg v) {
            w.beginObject();
            w.endObject();
        }

        @Override
        public EmptyMsg readFrom(JsonReader r) {
            r.beginObject();
            while (r.nextField()) {
                if (r.options().ignoringUnknownFields()) {
                    r.skipValue();
                } else {
                    throw ProtoException.wireFormat("unknown field: " + r.fieldName());
                }
            }
            r.endObject();
            return EmptyMsg.INSTANCE;
        }
    };

    private static final ProtoCodec<ChildWithTypeField> CHILD_PROTO_CODEC = new ProtoCodec<>() {
        @Override
        public Class<ChildWithTypeField> type() {
            return ChildWithTypeField.class;
        }

        @Override
        public String protoFullName() {
            return CHILD_FULL_NAME;
        }

        @Override
        public int computeSize(ChildWithTypeField v) {
            int size = 0;
            if (!v.atType().isEmpty()) {
                size += CodedSize.string(1, v.atType());
            }
            if (!v.label().isEmpty()) {
                size += CodedSize.string(2, v.label());
            }
            return size;
        }

        @Override
        public void writeTo(ProtoWriter w, ChildWithTypeField v) {
            if (!v.atType().isEmpty()) {
                w.writeString(1, v.atType());
            }
            if (!v.label().isEmpty()) {
                w.writeString(2, v.label());
            }
        }

        @Override
        public ChildWithTypeField readFrom(ProtoReader r) {
            String atType = "";
            String label = "";
            while (r.readTag() != 0) {
                switch (r.fieldNumber()) {
                    case 1 -> atType = r.readString();
                    case 2 -> label = r.readString();
                    default -> r.skipField();
                }
            }
            return new ChildWithTypeField(atType, label);
        }
    };

    private static final JsonCodec<ChildWithTypeField> CHILD_JSON_CODEC = new JsonCodec<>() {
        @Override
        public Class<ChildWithTypeField> type() {
            return ChildWithTypeField.class;
        }

        @Override
        public String protoFullName() {
            return CHILD_FULL_NAME;
        }

        @Override
        public void writeTo(JsonWriter w, ChildWithTypeField v) {
            w.beginObject();
            if (!v.atType().isEmpty()) {
                w.writeRawFieldName(KEY_AT_TYPE);
                w.writeString(v.atType());
            }
            if (!v.label().isEmpty()) {
                w.writeRawFieldName(KEY_LABEL);
                w.writeString(v.label());
            }
            w.endObject();
        }

        @Override
        public ChildWithTypeField readFrom(JsonReader r) {
            String atType = "";
            String label = "";
            r.beginObject();
            while (r.nextField()) {
                switch (r.fieldName()) {
                    case "@type" -> atType = r.readString();
                    case "label" -> label = r.readString();
                    default -> {
                        if (r.options().ignoringUnknownFields()) {
                            r.skipValue();
                        } else {
                            throw ProtoException.wireFormat("unknown field: " + r.fieldName());
                        }
                    }
                }
            }
            r.endObject();
            return new ChildWithTypeField(atType, label);
        }
    };

    private static final ProtoCodec<OuterMsg> OUTER_PROTO_CODEC = new ProtoCodec<>() {
        @Override
        public Class<OuterMsg> type() {
            return OuterMsg.class;
        }

        @Override
        public String protoFullName() {
            return OUTER_FULL_NAME;
        }

        @Override
        public int computeSize(OuterMsg v) {
            int size = 0;
            if (!v.name().isEmpty()) {
                size += CodedSize.string(1, v.name());
            }
            if (v.child() != null) {
                size += CodedSize.message(2, CHILD_PROTO_CODEC, v.child());
            }
            if (v.nestedAny() != null) {
                size += CodedSize.message(3, AnyCodec.INSTANCE, v.nestedAny());
            }
            return size;
        }

        @Override
        public void writeTo(ProtoWriter w, OuterMsg v) {
            if (!v.name().isEmpty()) {
                w.writeString(1, v.name());
            }
            if (v.child() != null) {
                w.writeMessage(2, CHILD_PROTO_CODEC, v.child());
            }
            if (v.nestedAny() != null) {
                w.writeMessage(3, AnyCodec.INSTANCE, v.nestedAny());
            }
        }

        @Override
        public OuterMsg readFrom(ProtoReader r) {
            String name = "";
            ChildWithTypeField child = null;
            ProtoAny nestedAny = null;
            while (r.readTag() != 0) {
                switch (r.fieldNumber()) {
                    case 1 -> name = r.readString();
                    case 2 -> child = r.readMessage(CHILD_PROTO_CODEC);
                    case 3 -> nestedAny = r.readMessage(AnyCodec.INSTANCE);
                    default -> r.skipField();
                }
            }
            return new OuterMsg(name, child, nestedAny);
        }
    };

    private static final JsonCodec<OuterMsg> OUTER_JSON_CODEC = new JsonCodec<>() {
        @Override
        public Class<OuterMsg> type() {
            return OuterMsg.class;
        }

        @Override
        public String protoFullName() {
            return OUTER_FULL_NAME;
        }

        @Override
        public void writeTo(JsonWriter w, OuterMsg v) {
            w.beginObject();
            if (!v.name().isEmpty()) {
                w.writeRawFieldName(KEY_NAME);
                w.writeString(v.name());
            }
            if (v.child() != null) {
                w.writeRawFieldName(KEY_CHILD);
                CHILD_JSON_CODEC.writeTo(w, v.child());
            }
            if (v.nestedAny() != null) {
                w.writeRawFieldName(KEY_NESTED_ANY);
                AnyJsonCodec.INSTANCE.writeTo(w, v.nestedAny());
            }
            w.endObject();
        }

        @Override
        public OuterMsg readFrom(JsonReader r) {
            String name = "";
            ChildWithTypeField child = null;
            ProtoAny nestedAny = null;
            r.beginObject();
            while (r.nextField()) {
                switch (r.fieldName()) {
                    case "name" -> name = r.readString();
                    case "child" -> child = CHILD_JSON_CODEC.readFrom(r);
                    case "nestedAny" -> nestedAny = AnyJsonCodec.INSTANCE.readFrom(r);
                    default -> {
                        if (r.options().ignoringUnknownFields()) {
                            r.skipValue();
                        } else {
                            throw ProtoException.wireFormat("unknown field: " + r.fieldName());
                        }
                    }
                }
            }
            r.endObject();
            return new OuterMsg(name, child, nestedAny);
        }
    };

    private static final ProtoCodec<NodeMsg> NODE_PROTO_CODEC = new ProtoCodec<>() {
        @Override
        public Class<NodeMsg> type() {
            return NodeMsg.class;
        }

        @Override
        public String protoFullName() {
            return NODE_FULL_NAME;
        }

        @Override
        public int computeSize(NodeMsg v) {
            return v.child() == null ? 0 : CodedSize.message(1, this, v.child());
        }

        @Override
        public void writeTo(ProtoWriter w, NodeMsg v) {
            if (v.child() != null) {
                w.writeMessage(1, this, v.child());
            }
        }

        @Override
        public NodeMsg readFrom(ProtoReader r) {
            NodeMsg child = null;
            while (r.readTag() != 0) {
                if (r.fieldNumber() == 1) {
                    child = r.readMessage(this);
                } else {
                    r.skipField();
                }
            }
            return new NodeMsg(child);
        }
    };

    private static final JsonCodec<NodeMsg> NODE_JSON_CODEC = new JsonCodec<>() {
        @Override
        public Class<NodeMsg> type() {
            return NodeMsg.class;
        }

        @Override
        public String protoFullName() {
            return NODE_FULL_NAME;
        }

        @Override
        public void writeTo(JsonWriter w, NodeMsg v) {
            w.beginObject();
            if (v.child() != null) {
                w.writeRawFieldName(KEY_CHILD);
                writeTo(w, v.child());
            }
            w.endObject();
        }

        @Override
        public NodeMsg readFrom(JsonReader r) {
            NodeMsg child = null;
            r.beginObject();
            while (r.nextField()) {
                if ("child".equals(r.fieldName())) {
                    child = readFrom(r);
                } else if (r.options().ignoringUnknownFields()) {
                    r.skipValue();
                } else {
                    throw ProtoException.wireFormat("unknown field: " + r.fieldName());
                }
            }
            r.endObject();
            return new NodeMsg(child);
        }
    };

    private static final ProtoCodec<RepeatedInt32Msg> REPEATED_INT32_PROTO_CODEC = new ProtoCodec<>() {
        @Override
        public Class<RepeatedInt32Msg> type() {
            return RepeatedInt32Msg.class;
        }

        @Override
        public String protoFullName() {
            return REPEATED_INT32_FULL_NAME;
        }

        @Override
        public int computeSize(RepeatedInt32Msg v) {
            if (v.values().isEmpty()) {
                return 0;
            }
            int payload = 0;
            for (int n : v.values()) {
                payload += CodedSize.int32(n);
            }
            return CodedSize.lengthDelimited(1, payload);
        }

        @Override
        public void writeTo(ProtoWriter w, RepeatedInt32Msg v) {
            if (v.values().isEmpty()) {
                return;
            }
            int payload = 0;
            for (int n : v.values()) {
                payload += CodedSize.int32(n);
            }
            w.writeUInt32NoTag(10);
            w.writeUInt32NoTag(payload);
            for (int n : v.values()) {
                w.writeInt32NoTag(n);
            }
        }

        @Override
        public RepeatedInt32Msg readFrom(ProtoReader r) {
            List<Integer> values = new ArrayList<>();
            while (r.readTag() != 0) {
                if (r.fieldNumber() == 1) {
                    int oldLimit = r.pushLengthDelimited();
                    while (r.remaining() > 0) {
                        values.add(r.readInt32());
                    }
                    r.popLimit(oldLimit);
                } else {
                    r.skipField();
                }
            }
            return new RepeatedInt32Msg(values);
        }
    };

    private static final JsonCodec<RepeatedInt32Msg> REPEATED_INT32_JSON_CODEC = new JsonCodec<>() {
        @Override
        public Class<RepeatedInt32Msg> type() {
            return RepeatedInt32Msg.class;
        }

        @Override
        public String protoFullName() {
            return REPEATED_INT32_FULL_NAME;
        }

        @Override
        public void writeTo(JsonWriter w, RepeatedInt32Msg v) {
            w.beginObject();
            if (!v.values().isEmpty()) {
                w.writeRawFieldName(KEY_VALUES);
                w.beginArray();
                for (int n : v.values()) {
                    w.writeInt32(n);
                }
                w.endArray();
            }
            w.endObject();
        }

        @Override
        public RepeatedInt32Msg readFrom(JsonReader r) {
            List<Integer> values = new ArrayList<>();
            r.beginObject();
            while (r.nextField()) {
                if ("values".equals(r.fieldName())) {
                    r.beginArray();
                    while (r.nextElement()) {
                        values.add(r.readInt32());
                    }
                    r.endArray();
                } else if (r.options().ignoringUnknownFields()) {
                    r.skipValue();
                } else {
                    throw ProtoException.wireFormat("unknown field: " + r.fieldName());
                }
            }
            r.endObject();
            return new RepeatedInt32Msg(values);
        }
    };

    private static final class NoOpProtoCodec<T> extends ProtoCodec<T> {
        private final Class<T> type;
        private final String fullName;

        NoOpProtoCodec(Class<T> type, String fullName) {
            this.type = type;
            this.fullName = fullName;
        }

        @Override
        public Class<T> type() {
            return type;
        }

        @Override
        public String protoFullName() {
            return fullName;
        }

        @Override
        public int computeSize(T value) {
            return 0;
        }

        @Override
        public void writeTo(ProtoWriter writer, T value) {
        }

        @Override
        public T readFrom(ProtoReader reader) {
            return null;
        }
    }

    private static final class NoOpJsonCodec<T> extends JsonCodec<T> {
        private final Class<T> type;
        private final String fullName;

        NoOpJsonCodec(Class<T> type, String fullName) {
            this.type = type;
            this.fullName = fullName;
        }

        @Override
        public Class<T> type() {
            return type;
        }

        @Override
        public String protoFullName() {
            return fullName;
        }

        @Override
        public void writeTo(JsonWriter writer, T value) {
        }

        @Override
        public T readFrom(JsonReader reader) {
            return null;
        }
    }
}
