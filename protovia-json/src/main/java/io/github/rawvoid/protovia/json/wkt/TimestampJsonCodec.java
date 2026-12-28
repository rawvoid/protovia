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

import java.time.Instant;
import java.util.Objects;

/**
 * Proto3 JSON codec for {@code google.protobuf.Timestamp} ({@link Instant}).
 *
 * <p>Formats UTC timestamps in canonical RFC 3339 form with {@code Z} and 0, 3, 6, or 9
 * fractional digits, and parses strict RFC 3339 timestamps with {@code Z} or {@code ±HH:MM}
 * offsets within {@code [0001-01-01T00:00:00Z, 9999-12-31T23:59:59.999999999Z]}.
 *
 * @author Rawvoid
 */
public final class TimestampJsonCodec extends JsonCodec<Instant> {

    public static final TimestampJsonCodec INSTANCE = new TimestampJsonCodec();

    /** Minimum valid Timestamp epoch second ({@code 0001-01-01T00:00:00Z}). */
    public static final long MIN_SECONDS = -62_135_596_800L;

    /** Maximum valid Timestamp epoch second ({@code 9999-12-31T23:59:59Z}). */
    public static final long MAX_SECONDS = 253_402_300_799L;

    private static final long SECONDS_PER_DAY = 86_400L;
    private static final int SECONDS_PER_DAY_INT = 86_400;

    private TimestampJsonCodec() {
    }

    @Override
    public Class<Instant> type() {
        return Instant.class;
    }

    @Override
    public String protoFullName() {
        return "google.protobuf.Timestamp";
    }

    @Override
    public boolean hasSpecialJsonMapping() {
        return true;
    }

    @Override
    public void writeTo(JsonWriter writer, Instant value) {
        Objects.requireNonNull(value, "value");
        long seconds = value.getEpochSecond();
        int nanos = value.getNano();
        if (seconds < MIN_SECONDS || seconds > MAX_SECONDS) {
            throw ProtoException.encodeError("Timestamp out of range: " + value);
        }

        long epochDay = Math.floorDiv(seconds, SECONDS_PER_DAY);
        int secOfDay = Math.floorMod(seconds, SECONDS_PER_DAY_INT);

        // Howard Hinnant's civil-from-days algorithm (proleptic Gregorian calendar).
        long z = epochDay + 719_468L;
        long era = (z >= 0 ? z : z - 146_096L) / 146_097L;
        long doe = z - era * 146_097L;
        long yoe = (doe - doe / 1460L + doe / 36_524L - doe / 146_096L) / 365L;
        long y = yoe + era * 400L;
        long doy = doe - (365L * yoe + yoe / 4L - yoe / 100L);
        long mp = (5L * doy + 2L) / 153L;
        int day = (int) (doy - (153L * mp + 2L) / 5L + 1L);
        int month = (int) (mp + (mp < 10L ? 3L : -9L));
        int year = (int) (y + (month <= 2 ? 1L : 0L));

        int hour = secOfDay / 3600;
        int rem = secOfDay - hour * 3600;
        int minute = rem / 60;
        int second = rem - minute * 60;

        int fracDigits;
        int fracValue;
        if (nanos == 0) {
            fracDigits = 0;
            fracValue = 0;
        } else if (nanos % 1_000_000 == 0) {
            fracDigits = 3;
            fracValue = nanos / 1_000_000;
        } else if (nanos % 1_000 == 0) {
            fracDigits = 6;
            fracValue = nanos / 1_000;
        } else {
            fracDigits = 9;
            fracValue = nanos;
        }

        byte[] buf = new byte[fracDigits == 0 ? 22 : 23 + fracDigits];
        buf[0] = '"';
        putDigits(buf, 1, year, 4);
        buf[5] = '-';
        put2Digits(buf, 6, month);
        buf[8] = '-';
        put2Digits(buf, 9, day);
        buf[11] = 'T';
        put2Digits(buf, 12, hour);
        buf[14] = ':';
        put2Digits(buf, 15, minute);
        buf[17] = ':';
        put2Digits(buf, 18, second);
        if (fracDigits > 0) {
            buf[20] = '.';
            putDigits(buf, 21, fracValue, fracDigits);
            buf[21 + fracDigits] = 'Z';
            buf[22 + fracDigits] = '"';
        } else {
            buf[20] = 'Z';
            buf[21] = '"';
        }
        JsonSpi.writeRawQuotedAscii(writer, buf);
    }

    @Override
    public Instant readFrom(JsonReader reader) {
        String s = reader.readString();
        int len = s.length();
        if (len < 20
            || s.charAt(4) != '-'
            || s.charAt(7) != '-'
            || s.charAt(10) != 'T'
            || s.charAt(13) != ':'
            || s.charAt(16) != ':') {
            throw ProtoException.decodeError("Invalid Timestamp: " + s);
        }

        int year = parse4Digits(s, 0);
        int month = parse2Digits(s, 5);
        int day = parse2Digits(s, 8);
        int hour = parse2Digits(s, 11);
        int minute = parse2Digits(s, 14);
        int second = parse2Digits(s, 17);

        if (year < 1 || month < 1 || month > 12
            || day < 1 || day > daysInMonth(year, month)
            || hour > 23
            || minute > 59
            || second > 59) {
            throw ProtoException.decodeError("Invalid Timestamp date/time: " + s);
        }

        int pos = 19;
        int nanos = 0;
        if (s.charAt(pos) == '.') {
            pos++;
            int fracDigits = 0;
            int scale = 100_000_000;
            while (pos < len) {
                int d = s.charAt(pos) - '0';
                if (d < 0 || d > 9) {
                    break;
                }
                fracDigits++;
                if (fracDigits > 9) {
                    throw ProtoException.decodeError("Timestamp fractional seconds exceed 9 digits: " + s);
                }
                nanos += d * scale;
                scale /= 10;
                pos++;
            }
            if (fracDigits == 0) {
                throw ProtoException.decodeError("Invalid Timestamp fractional seconds: " + s);
            }
        }

        if (pos >= len) {
            throw ProtoException.decodeError("Timestamp missing timezone offset: " + s);
        }

        int offsetSeconds;
        char tz = s.charAt(pos);
        if (tz == 'Z') {
            if (pos + 1 != len) {
                throw ProtoException.decodeError("Invalid Timestamp trailing characters: " + s);
            }
            offsetSeconds = 0;
        } else if (tz == '+' || tz == '-') {
            if (pos + 6 != len || s.charAt(pos + 3) != ':') {
                throw ProtoException.decodeError("Invalid Timestamp timezone offset: " + s);
            }
            int tzHour = parse2Digits(s, pos + 1);
            int tzMin = parse2Digits(s, pos + 4);
            if (tzHour > 23 || tzMin > 59) {
                throw ProtoException.decodeError("Invalid Timestamp timezone offset: " + s);
            }
            int absOffset = tzHour * 3600 + tzMin * 60;
            offsetSeconds = tz == '+' ? absOffset : -absOffset;
        } else {
            throw ProtoException.decodeError("Invalid Timestamp timezone designator: " + s);
        }

        long epochDay = daysFromCivil(year, month, day);
        long epochSecond = epochDay * SECONDS_PER_DAY
            + hour * 3600L
            + minute * 60L
            + second
            - offsetSeconds;
        if (epochSecond < MIN_SECONDS || epochSecond > MAX_SECONDS) {
            throw ProtoException.decodeError("Timestamp out of range: " + s);
        }
        return Instant.ofEpochSecond(epochSecond, nanos);
    }

    private static long daysFromCivil(int year, int month, int day) {
        long y = month <= 2 ? year - 1L : year;
        long era = (y >= 0 ? y : y - 399L) / 400L;
        long yoe = y - era * 400L;
        long doy = (153L * (month + (month > 2 ? -3 : 9)) + 2L) / 5L + day - 1L;
        long doe = yoe * 365L + yoe / 4L - yoe / 100L + doy;
        return era * 146_097L + doe - 719_468L;
    }

    private static int daysInMonth(int year, int month) {
        return switch (month) {
            case 1, 3, 5, 7, 8, 10, 12 -> 31;
            case 4, 6, 9, 11 -> 30;
            case 2 -> isLeapYear(year) ? 29 : 28;
            default -> 0;
        };
    }

    private static boolean isLeapYear(int year) {
        return (year & 3) == 0 && (year % 100 != 0 || year % 400 == 0);
    }

    private static int parse2Digits(String s, int offset) {
        int d0 = s.charAt(offset) - '0';
        int d1 = s.charAt(offset + 1) - '0';
        if ((d0 | d1) < 0 || d0 > 9 || d1 > 9) {
            throw ProtoException.decodeError("Invalid Timestamp: " + s);
        }
        return d0 * 10 + d1;
    }

    private static int parse4Digits(String s, int offset) {
        int d0 = s.charAt(offset) - '0';
        int d1 = s.charAt(offset + 1) - '0';
        int d2 = s.charAt(offset + 2) - '0';
        int d3 = s.charAt(offset + 3) - '0';
        if ((d0 | d1 | d2 | d3) < 0 || d0 > 9 || d1 > 9 || d2 > 9 || d3 > 9) {
            throw ProtoException.decodeError("Invalid Timestamp: " + s);
        }
        return d0 * 1000 + d1 * 100 + d2 * 10 + d3;
    }

    private static void put2Digits(byte[] buf, int offset, int value) {
        int tens = value / 10;
        buf[offset] = (byte) ('0' + tens);
        buf[offset + 1] = (byte) ('0' + (value - tens * 10));
    }

    private static void putDigits(byte[] buf, int offset, int value, int width) {
        int v = value;
        for (int i = offset + width - 1; i >= offset; i--) {
            int q = v / 10;
            buf[i] = (byte) ('0' + (v - q * 10));
            v = q;
        }
    }
}
