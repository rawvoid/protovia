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

        int secDigits = decimalLength(absSeconds);
        int totalLen = 2 + (negative ? 1 : 0) + secDigits + (fracDigits == 0 ? 0 : 1 + fracDigits) + 1;
        byte[] buf = new byte[totalLen];
        int pos = 0;
        buf[pos++] = '"';
        if (negative) {
            buf[pos++] = '-';
        }
        long s = absSeconds;
        for (int i = pos + secDigits - 1; i >= pos; i--) {
            long q = s / 10L;
            buf[i] = (byte) ('0' + (s - q * 10L));
            s = q;
        }
        pos += secDigits;
        if (fracDigits > 0) {
            buf[pos++] = '.';
            int v = fracValue;
            for (int i = pos + fracDigits - 1; i >= pos; i--) {
                int q = v / 10;
                buf[i] = (byte) ('0' + (v - q * 10));
                v = q;
            }
            pos += fracDigits;
        }
        buf[pos++] = 's';
        buf[pos] = '"';
        JsonSpi.writeRawQuotedAscii(writer, buf);
    }

    @Override
    public Duration readFrom(JsonReader reader) {
        String s = reader.readString();
        int len = s.length();
        if (len < 2 || s.charAt(len - 1) != 's') {
            throw ProtoException.decodeError("Invalid Duration: " + s);
        }

        int end = len - 1;
        int pos = 0;
        boolean negative = false;
        if (s.charAt(0) == '-') {
            negative = true;
            pos = 1;
        }

        long seconds = 0L;
        int intDigits = 0;
        while (pos < end) {
            char c = s.charAt(pos);
            if (c == '.') {
                break;
            }
            int d = c - '0';
            if (d < 0 || d > 9) {
                throw ProtoException.decodeError("Invalid Duration: " + s);
            }
            seconds = seconds * 10L + d;
            if (seconds > MAX_SECONDS) {
                throw ProtoException.decodeError("Duration out of range: " + s);
            }
            intDigits++;
            pos++;
        }
        if (intDigits == 0) {
            throw ProtoException.decodeError("Invalid Duration: " + s);
        }

        int nanos = 0;
        if (pos < end) {
            pos++; // skip '.'
            int fracDigits = 0;
            int scale = 100_000_000;
            while (pos < end) {
                int d = s.charAt(pos) - '0';
                if (d < 0 || d > 9) {
                    throw ProtoException.decodeError("Invalid Duration: " + s);
                }
                fracDigits++;
                if (fracDigits > 9) {
                    throw ProtoException.decodeError("Duration fractional seconds exceed 9 digits: " + s);
                }
                nanos += d * scale;
                scale /= 10;
                pos++;
            }
            if (fracDigits == 0) {
                throw ProtoException.decodeError("Invalid Duration: " + s);
            }
        }

        if (negative) {
            seconds = -seconds;
            nanos = -nanos;
        }
        return Duration.ofSeconds(seconds, nanos);
    }

    private static int decimalLength(long value) {
        int len = 1;
        long threshold = 10L;
        while (value >= threshold) {
            len++;
            threshold *= 10L;
        }
        return len;
    }
}
