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
import io.github.rawvoid.protovia.json.JsonCodec;
import io.github.rawvoid.protovia.json.io.JsonReader;
import io.github.rawvoid.protovia.json.io.JsonSpi;
import io.github.rawvoid.protovia.json.io.JsonWriter;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Objects;

/**
 * Proto3 JSON codec for {@code google.protobuf.Duration} ({@link Duration}).
 *
 * <p>Formats signed decimal seconds suffixed with {@code s} using 0, 3, 6, or 9 fractional digits,
 * and parses Proto3 JSON durations within {@code [-315576000000.999999999s, 315576000000.999999999s]}.
 *
 * @author Rawvoid
 */
public final class DurationJsonCodec extends JsonCodec<Duration> {

    public static final DurationJsonCodec INSTANCE = new DurationJsonCodec();

    /** Maximum absolute Duration whole seconds ({@code 315,576,000,000}, approx. 10,000 years). */
    public static final long MAX_SECONDS = 315_576_000_000L;

    private static final JsonSpi.ByteSliceParser<Duration> BYTE_PARSER = DurationJsonCodec::parseBytes;
    private static final JsonSpi.CharSliceParser<Duration> CHAR_PARSER = DurationJsonCodec::parseChars;

    private DurationJsonCodec() {
    }

    @Override
    public Class<Duration> type() {
        return Duration.class;
    }

    @Override
    public String protoFullName() {
        return "google.protobuf.Duration";
    }

    @Override
    public boolean hasSpecialJsonMapping() {
        return true;
    }

    @Override
    public void writeTo(JsonWriter writer, Duration value) {
        Objects.requireNonNull(value, "value");
        long seconds = value.getSeconds();
        int nanos = value.getNano();
        if (seconds < 0 && nanos > 0) {
            seconds += 1;
            nanos -= 1_000_000_000;
        }
        if (seconds < -MAX_SECONDS || seconds > MAX_SECONDS) {
            throw ProtoException.encodeError("Duration out of range: " + value);
        }

        boolean negative = seconds < 0 || nanos < 0;
        long absSeconds = Math.abs(seconds);
        int absNanos = Math.abs(nanos);

        int fracDigits;
        int fracValue;
        if (absNanos == 0) {
            fracDigits = 0;
            fracValue = 0;
        } else if (absNanos % 1_000_000 == 0) {
            fracDigits = 3;
            fracValue = absNanos / 1_000_000;
        } else if (absNanos % 1_000 == 0) {
            fracDigits = 6;
            fracValue = absNanos / 1_000;
        } else {
            fracDigits = 9;
            fracValue = absNanos;
        }

        JsonSpi.writeDuration(writer, negative, absSeconds, fracValue, fracDigits);
    }

    @Override
    public Duration readFrom(JsonReader reader) {
        return JsonSpi.isUtf8(reader)
            ? JsonSpi.readStringSliceUtf8(reader, BYTE_PARSER)
            : JsonSpi.readStringSliceStr(reader, CHAR_PARSER);
    }

    private static Duration parseBytes(byte[] buf, int start, int end) {
        if (end - start < 2 || buf[end - 1] != 's') {
            throw invalidDuration(buf, start, end);
        }

        int last = end - 1;
        int pos = start;
        boolean negative = false;
        if (buf[pos] == '-') {
            negative = true;
            pos++;
        }

        int intStart = pos;
        long seconds = 0L;
        while (pos < last) {
            byte c = buf[pos];
            if (c == '.') {
                break;
            }
            int d = c - '0';
            if (d < 0 || d > 9) {
                throw invalidDuration(buf, start, end);
            }
            seconds = seconds * 10L + d;
            if (seconds > MAX_SECONDS) {
                throw invalidDuration(buf, start, end);
            }
            pos++;
        }
        if (pos == intStart) {
            throw invalidDuration(buf, start, end);
        }

        int nanos = 0;
        if (pos < last) {
            pos++; // skip '.'
            int fracStart = pos;
            int scale = 100_000_000;
            while (pos < last) {
                int d = buf[pos] - '0';
                if (d < 0 || d > 9 || pos - fracStart >= 9) {
                    throw invalidDuration(buf, start, end);
                }
                nanos += d * scale;
                scale /= 10;
                pos++;
            }
            if (pos == fracStart) {
                throw invalidDuration(buf, start, end);
            }
        }

        if (negative) {
            seconds = -seconds;
            nanos = -nanos;
        }
        return Duration.ofSeconds(seconds, nanos);
    }

    private static Duration parseChars(String s, int start, int end) {
        if (end - start < 2 || s.charAt(end - 1) != 's') {
            throw invalidDuration(s, start, end);
        }

        int last = end - 1;
        int pos = start;
        boolean negative = false;
        if (s.charAt(pos) == '-') {
            negative = true;
            pos++;
        }

        int intStart = pos;
        long seconds = 0L;
        while (pos < last) {
            char c = s.charAt(pos);
            if (c == '.') {
                break;
            }
            int d = c - '0';
            if (d < 0 || d > 9) {
                throw invalidDuration(s, start, end);
            }
            seconds = seconds * 10L + d;
            if (seconds > MAX_SECONDS) {
                throw invalidDuration(s, start, end);
            }
            pos++;
        }
        if (pos == intStart) {
            throw invalidDuration(s, start, end);
        }

        int nanos = 0;
        if (pos < last) {
            pos++; // skip '.'
            int fracStart = pos;
            int scale = 100_000_000;
            while (pos < last) {
                int d = s.charAt(pos) - '0';
                if (d < 0 || d > 9 || pos - fracStart >= 9) {
                    throw invalidDuration(s, start, end);
                }
                nanos += d * scale;
                scale /= 10;
                pos++;
            }
            if (pos == fracStart) {
                throw invalidDuration(s, start, end);
            }
        }

        if (negative) {
            seconds = -seconds;
            nanos = -nanos;
        }
        return Duration.ofSeconds(seconds, nanos);
    }

    private static ProtoException invalidDuration(byte[] buf, int start, int end) {
        return ProtoException.decodeError(
            "Invalid Duration: " + new String(buf, start, end - start, StandardCharsets.UTF_8));
    }

    private static ProtoException invalidDuration(String s, int start, int end) {
        return ProtoException.decodeError("Invalid Duration: " + s.substring(start, end));
    }
}
