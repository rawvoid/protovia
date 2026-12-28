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
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class DurationJsonCodecTest {

    private static ProtoException assertProtoFailure(ProtoException.Kind expected, Runnable action) {
        ProtoException ex = assertThrows(ProtoException.class, action::run);
        assertEquals(expected, ex.kind(), () -> "Unexpected kind for message: " + ex.getMessage());
        return ex;
    }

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
        assertProtoFailure(ProtoException.Kind.DECODE_ERROR,
            () -> DurationJsonCodec.INSTANCE.fromJson(json));
        assertProtoFailure(ProtoException.Kind.DECODE_ERROR,
            () -> DurationJsonCodec.INSTANCE.fromBytes(json.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void utf8ByteAndStringModesMatchAcrossContainersAndPromotedCharBuffer() {
        Duration d0 = Duration.ZERO;
        Duration dNeg = Duration.ofSeconds(-1, 500_000_000);
        Duration dMicro = Duration.ofSeconds(42, 123_456_000);
        Duration dMaxNeg = Duration.ofSeconds(-DurationJsonCodec.MAX_SECONDS - 1, 1);

        byte[] utf8 = DurationJsonCodec.INSTANCE.toBytes(dMaxNeg);
        assertArrayEquals("\"-315576000000.999999999s\"".getBytes(StandardCharsets.UTF_8), utf8);
        assertEquals(dMaxNeg, DurationJsonCodec.INSTANCE.fromBytes(utf8));

        for (boolean pretty : new boolean[]{false, true}) {
            JsonOptions opts = JsonOptions.builder().prettyPrint(pretty).build();
            JsonWriter byteWriter = JsonWriter.of(opts);
            writeDurationContainer(byteWriter, "ascii", d0, dNeg, dMicro, dMaxNeg);
            String expected = byteWriter.toJsonString();

            JsonWriter charWriter = JsonSpi.newStringWriter(opts, 64);
            writeDurationContainer(charWriter, "中文😀", d0, dNeg, dMicro, dMaxNeg);
            String charJson = charWriter.toJsonString();
            assertEquals(expected.replace("\"ascii\"", "\"中文😀\""), charJson);

            assertReadDurationContainer(
                JsonReader.of(charJson.getBytes(StandardCharsets.UTF_8)), d0, dNeg, dMicro, dMaxNeg);
            assertReadDurationContainer(JsonReader.of(charJson), d0, dNeg, dMicro, dMaxNeg);
        }
    }

    @Test
    void escapedAndNonAsciiInputsInUtf8AndStringModes() {
        String escPos = "\"1\\u0073\"";
        String escNeg = "\"\\u002d0.5\\u0073\"";
        String escMax = "\"315576000000.999999999\\u0073\"";

        assertEquals(Duration.ofSeconds(1), DurationJsonCodec.INSTANCE.fromJson(escPos));
        assertEquals(Duration.ofSeconds(1),
            DurationJsonCodec.INSTANCE.fromBytes(escPos.getBytes(StandardCharsets.UTF_8)));
        assertEquals(Duration.ofSeconds(-1, 500_000_000), DurationJsonCodec.INSTANCE.fromJson(escNeg));
        assertEquals(Duration.ofSeconds(-1, 500_000_000),
            DurationJsonCodec.INSTANCE.fromBytes(escNeg.getBytes(StandardCharsets.UTF_8)));
        assertEquals(Duration.ofSeconds(DurationJsonCodec.MAX_SECONDS, 999_999_999),
            DurationJsonCodec.INSTANCE.fromJson(escMax));
        assertEquals(Duration.ofSeconds(DurationJsonCodec.MAX_SECONDS, 999_999_999),
            DurationJsonCodec.INSTANCE.fromBytes(escMax.getBytes(StandardCharsets.UTF_8)));

        for (String bad : List.of("\"1😀s\"", "\"1\\u0080s\"", "\"\\u002b1s\"", "\"1.1234567890\\u0073\"")) {
            assertProtoFailure(ProtoException.Kind.DECODE_ERROR,
                () -> DurationJsonCodec.INSTANCE.fromJson(bad));
            assertProtoFailure(ProtoException.Kind.DECODE_ERROR,
                () -> DurationJsonCodec.INSTANCE.fromBytes(bad.getBytes(StandardCharsets.UTF_8)));
        }
    }

    @Test
    void exactMaxMessageSizeAndPendingAnyGuard() {
        Duration zero = Duration.ZERO; // 4 bytes: "0s"
        JsonOptions exact = JsonOptions.builder().limits(ProtoLimits.of(4, 10)).build();
        JsonOptions tooSmall = JsonOptions.builder().limits(ProtoLimits.of(3, 10)).build();

        assertEquals("\"0s\"", DurationJsonCodec.INSTANCE.withOptions(exact).toJson(zero));
        assertArrayEquals("\"0s\"".getBytes(StandardCharsets.UTF_8),
            DurationJsonCodec.INSTANCE.withOptions(exact).toBytes(zero));
        assertProtoFailure(ProtoException.Kind.LIMIT_EXCEEDED,
            () -> DurationJsonCodec.INSTANCE.withOptions(tooSmall).toJson(zero));
        assertProtoFailure(ProtoException.Kind.LIMIT_EXCEEDED,
            () -> DurationJsonCodec.INSTANCE.withOptions(tooSmall).toBytes(zero));

        // Promoted char[] buffer exact limit: {"k":"中","d":"0s"} -> 6 + 3 + 6 + 4 + 1 = 20 bytes
        JsonWriter okChar = JsonSpi.newStringWriter(
            JsonOptions.builder().limits(ProtoLimits.of(20, 10)).build(), 8);
        okChar.beginObject();
        okChar.writeFieldName("k");
        okChar.writeString("中");
        okChar.writeFieldName("d");
        DurationJsonCodec.INSTANCE.writeTo(okChar, zero);
        okChar.endObject();
        assertEquals("{\"k\":\"中\",\"d\":\"0s\"}", okChar.toJsonString());

        JsonWriter smallChar = JsonSpi.newStringWriter(
            JsonOptions.builder().limits(ProtoLimits.of(18, 10)).build(), 8);
        smallChar.beginObject();
        smallChar.writeFieldName("k");
        smallChar.writeString("中");
        smallChar.writeFieldName("d");
        assertProtoFailure(ProtoException.Kind.LIMIT_EXCEEDED,
            () -> DurationJsonCodec.INSTANCE.writeTo(smallChar, zero));

        JsonWriter pendingAny = JsonWriter.of();
        JsonSpi.beginAnyObject(pendingAny, "type.googleapis.com/test.X");
        assertProtoFailure(ProtoException.Kind.ENCODE_ERROR,
            () -> DurationJsonCodec.INSTANCE.writeTo(pendingAny, zero));
    }

    private static void writeDurationContainer(
        JsonWriter w, String prefix, Duration d0, Duration dNeg, Duration dMicro, Duration dMaxNeg) {
        w.beginObject();
        w.writeFieldName("p");
        w.writeString(prefix);
        w.writeFieldName("d0");
        DurationJsonCodec.INSTANCE.writeTo(w, d0);
        w.writeFieldName("arr");
        w.beginArray();
        DurationJsonCodec.INSTANCE.writeTo(w, dNeg);
        DurationJsonCodec.INSTANCE.writeTo(w, dMicro);
        DurationJsonCodec.INSTANCE.writeTo(w, dMaxNeg);
        w.endArray();
        w.endObject();
    }

    private static void assertReadDurationContainer(
        JsonReader r, Duration d0, Duration dNeg, Duration dMicro, Duration dMaxNeg) {
        r.beginObject();
        while (r.nextField()) {
            switch (r.fieldName()) {
                case "p" -> r.readString();
                case "d0" -> assertEquals(d0, DurationJsonCodec.INSTANCE.readFrom(r));
                case "arr" -> {
                    r.beginArray();
                    assertEquals(true, r.nextElement());
                    assertEquals(dNeg, DurationJsonCodec.INSTANCE.readFrom(r));
                    assertEquals(true, r.nextElement());
                    assertEquals(dMicro, DurationJsonCodec.INSTANCE.readFrom(r));
                    assertEquals(true, r.nextElement());
                    assertEquals(dMaxNeg, DurationJsonCodec.INSTANCE.readFrom(r));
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
