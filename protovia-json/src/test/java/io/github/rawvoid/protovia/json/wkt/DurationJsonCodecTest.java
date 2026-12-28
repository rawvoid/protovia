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

import java.time.Duration;
import java.util.List;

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
    }
}
