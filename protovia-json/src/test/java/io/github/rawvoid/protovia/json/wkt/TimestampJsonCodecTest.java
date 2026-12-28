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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.util.List;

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
}
