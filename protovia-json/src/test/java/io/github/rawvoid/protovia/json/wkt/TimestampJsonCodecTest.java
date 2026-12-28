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
import io.github.rawvoid.protovia.ProtoLimits;
import io.github.rawvoid.protovia.json.JsonOptions;
import io.github.rawvoid.protovia.json.io.JsonReader;
import io.github.rawvoid.protovia.json.io.JsonSpi;
import io.github.rawvoid.protovia.json.io.JsonWriter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class TimestampJsonCodecTest {

    private static ProtoException assertProtoFailure(ProtoException.Kind expected, Runnable action) {
        ProtoException ex = assertThrows(ProtoException.class, action::run);
        assertEquals(expected, ex.kind(), () -> "Unexpected kind for message: " + ex.getMessage());
        return ex;
    }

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

        assertProtoFailure(ProtoException.Kind.DECODE_ERROR,
            () -> TimestampJsonCodec.INSTANCE.fromJson("\"1900-02-29T00:00:00Z\""));
        assertProtoFailure(ProtoException.Kind.DECODE_ERROR,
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
        assertProtoFailure(ProtoException.Kind.DECODE_ERROR,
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

    @Test
    void utf8ByteAndStringModesMatchAcrossContainersAndPromotedCharBuffer() {
        Instant t0 = Instant.parse("2026-03-04T05:06:07Z");
        Instant t3 = Instant.parse("2026-03-04T05:06:07.120Z");
        Instant t6 = Instant.parse("2026-03-04T05:06:07.123456Z");
        Instant t9 = Instant.parse("9999-12-31T23:59:59.999999999Z");

        // UTF-8 byte[] round-trip
        byte[] utf8 = TimestampJsonCodec.INSTANCE.toBytes(t9);
        assertArrayEquals("\"9999-12-31T23:59:59.999999999Z\"".getBytes(StandardCharsets.UTF_8), utf8);
        assertEquals(t9, TimestampJsonCodec.INSTANCE.fromBytes(utf8));

        // Object fields and array elements (UTF-8 writer, compact + pretty)
        for (boolean pretty : new boolean[]{false, true}) {
            JsonOptions opts = JsonOptions.builder().prettyPrint(pretty).build();
            JsonWriter byteWriter = JsonWriter.of(opts);
            writeTimestampContainer(byteWriter, "ascii", t0, t3, t6, t9);
            String expected = byteWriter.toJsonString();

            // Promoted char[] buffer (non-Latin-1 prefix triggers cbuf promotion on String writer)
            JsonWriter charWriter = JsonSpi.newStringWriter(opts, 64);
            writeTimestampContainer(charWriter, "中文😀", t0, t3, t6, t9);
            String charJson = charWriter.toJsonString();
            assertEquals(expected.replace("\"ascii\"", "\"中文😀\""), charJson);

            // Verify both UTF-8 and String readers decode every element identically
            assertReadTimestampContainer(JsonReader.of(charJson.getBytes(StandardCharsets.UTF_8)), t0, t3, t6, t9);
            assertReadTimestampContainer(JsonReader.of(charJson), t0, t3, t6, t9);
        }
    }

    @Test
    void escapedAndNonAsciiInputsInUtf8AndStringModes() {
        Instant expectedZ = Instant.parse("2026-03-04T05:06:07Z");
        Instant expectedOff = Instant.parse("2026-03-04T00:06:07.123Z");

        String escapedZ = "\"2026-03-04T05:06:07\\u005a\"";
        String escapedOff = "\"2026\\u002d03-04T05:06:07.123\\u002b05:00\"";

        assertEquals(expectedZ, TimestampJsonCodec.INSTANCE.fromJson(escapedZ));
        assertEquals(expectedZ,
            TimestampJsonCodec.INSTANCE.fromBytes(escapedZ.getBytes(StandardCharsets.UTF_8)));
        assertEquals(expectedOff, TimestampJsonCodec.INSTANCE.fromJson(escapedOff));
        assertEquals(expectedOff,
            TimestampJsonCodec.INSTANCE.fromBytes(escapedOff.getBytes(StandardCharsets.UTF_8)));

        for (String bad : List.of(
            "\"2026-03-04T05:06:07😀\"",
            "\"2026-03-04T05:06:07\\u0080\"",
            "\"2026-03-04T05:06:07\\u007a\"",
            "\"\\u0032026-03-04T05:06:07.1234567890Z\"",
            "\"2026-03-04T05:06:07+05:60\"",
            "null",
            "123")) {
            assertProtoFailure(ProtoException.Kind.DECODE_ERROR,
                () -> TimestampJsonCodec.INSTANCE.fromJson(bad));
            assertProtoFailure(ProtoException.Kind.DECODE_ERROR,
                () -> TimestampJsonCodec.INSTANCE.fromBytes(bad.getBytes(StandardCharsets.UTF_8)));
        }
    }

    @Test
    void exactMaxMessageSizeAndPendingAnyGuard() {
        Instant t0 = Instant.parse("2026-03-04T05:06:07Z"); // 22 bytes: "2026-03-04T05:06:07Z"
        JsonOptions exact = JsonOptions.builder().limits(ProtoLimits.of(22, 10)).build();
        JsonOptions tooSmall = JsonOptions.builder().limits(ProtoLimits.of(21, 10)).build();

        assertEquals("\"2026-03-04T05:06:07Z\"",
            TimestampJsonCodec.INSTANCE.withOptions(exact).toJson(t0));
        assertArrayEquals("\"2026-03-04T05:06:07Z\"".getBytes(StandardCharsets.UTF_8),
            TimestampJsonCodec.INSTANCE.withOptions(exact).toBytes(t0));
        assertProtoFailure(ProtoException.Kind.LIMIT_EXCEEDED,
            () -> TimestampJsonCodec.INSTANCE.withOptions(tooSmall).toJson(t0));
        assertProtoFailure(ProtoException.Kind.LIMIT_EXCEEDED,
            () -> TimestampJsonCodec.INSTANCE.withOptions(tooSmall).toBytes(t0));

        // Exact limit in promoted char[] buffer mode: {"k":"中","t":"2026-03-04T05:06:07Z"}
        // UTF-8 byte length: {"k":" (6) + 中 (3) + ","t": (6) + 22 + } (1) = 38 bytes
        JsonWriter okChar = JsonSpi.newStringWriter(
            JsonOptions.builder().limits(ProtoLimits.of(38, 10)).build(), 8);
        okChar.beginObject();
        okChar.writeFieldName("k");
        okChar.writeString("中");
        okChar.writeFieldName("t");
        TimestampJsonCodec.INSTANCE.writeTo(okChar, t0);
        okChar.endObject();
        assertEquals("{\"k\":\"中\",\"t\":\"2026-03-04T05:06:07Z\"}", okChar.toJsonString());

        JsonWriter smallChar = JsonSpi.newStringWriter(
            JsonOptions.builder().limits(ProtoLimits.of(36, 10)).build(), 8);
        smallChar.beginObject();
        smallChar.writeFieldName("k");
        smallChar.writeString("中");
        smallChar.writeFieldName("t");
        assertProtoFailure(ProtoException.Kind.LIMIT_EXCEEDED,
            () -> TimestampJsonCodec.INSTANCE.writeTo(smallChar, t0));

        // Pending Any object guard rejects scalar Timestamp write
        JsonWriter pendingAny = JsonWriter.of();
        JsonSpi.beginAnyObject(pendingAny, "type.googleapis.com/test.X");
        assertProtoFailure(ProtoException.Kind.ENCODE_ERROR,
            () -> TimestampJsonCodec.INSTANCE.writeTo(pendingAny, t0));
    }

    private static void writeTimestampContainer(
        JsonWriter w, String prefix, Instant t0, Instant t3, Instant t6, Instant t9) {
        w.beginObject();
        w.writeFieldName("p");
        w.writeString(prefix);
        w.writeFieldName("t0");
        TimestampJsonCodec.INSTANCE.writeTo(w, t0);
        w.writeFieldName("arr");
        w.beginArray();
        TimestampJsonCodec.INSTANCE.writeTo(w, t3);
        TimestampJsonCodec.INSTANCE.writeTo(w, t6);
        TimestampJsonCodec.INSTANCE.writeTo(w, t9);
        w.endArray();
        w.endObject();
    }

    private static void assertReadTimestampContainer(
        JsonReader r, Instant t0, Instant t3, Instant t6, Instant t9) {
        r.beginObject();
        while (r.nextField()) {
            switch (r.fieldName()) {
                case "p" -> r.readString();
                case "t0" -> assertEquals(t0, TimestampJsonCodec.INSTANCE.readFrom(r));
                case "arr" -> {
                    r.beginArray();
                    assertEquals(true, r.nextElement());
                    assertEquals(t3, TimestampJsonCodec.INSTANCE.readFrom(r));
                    assertEquals(true, r.nextElement());
                    assertEquals(t6, TimestampJsonCodec.INSTANCE.readFrom(r));
                    assertEquals(true, r.nextElement());
                    assertEquals(t9, TimestampJsonCodec.INSTANCE.readFrom(r));
                    assertEquals(false, r.nextElement());
                    r.endArray();
                }
                default -> throw new AssertionError("unexpected field: " + r.fieldName());
            }
        }
        r.endObject();
        r.ensureEnd();
    }
}
