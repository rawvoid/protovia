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

import io.github.rawvoid.protovia.ProtoCodec;
import io.github.rawvoid.protovia.ProtoException;
import io.github.rawvoid.protovia.wire.CodedSize;
import io.github.rawvoid.protovia.wire.ProtoReader;
import io.github.rawvoid.protovia.wire.ProtoWriter;
import io.github.rawvoid.protovia.wire.WireSpi;

import java.time.DateTimeException;
import java.time.Duration;

/**
 * {@code google.protobuf.Duration}: {@code int64 seconds = 1; int32 nanos = 2}.
 *
 * @author Rawvoid
 */
public final class DurationProtoCodec extends ProtoCodec<Duration> {

    public static final DurationProtoCodec INSTANCE = new DurationProtoCodec();

    private DurationProtoCodec() {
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
    public int computeSize(Duration value) {
        int size = 0;
        long seconds = value.getSeconds();
        int nanos = value.getNano();
        if (seconds < 0 && nanos > 0) {
            seconds += 1;
            nanos -= 1_000_000_000;
        }
        if (seconds != 0L) {
            size += CodedSize.int64(1, seconds);
        }
        if (nanos != 0) {
            size += CodedSize.int32(2, nanos);
        }
        return size;
    }

    @Override
    public void writeTo(ProtoWriter writer, Duration value) {
        long seconds = value.getSeconds();
        int nanos = value.getNano();
        if (seconds < 0 && nanos > 0) {
            seconds += 1;
            nanos -= 1_000_000_000;
        }
        if (seconds != 0L) {
            writer.writeRawByte(8);
            writer.writeUInt64NoTag(seconds);
        }
        if (nanos != 0) {
            writer.writeRawByte(16);
            writer.writeInt32NoTag(nanos);
        }
    }

    @Override
    public Duration readFrom(ProtoReader reader) {
        return mergeFrom(reader, null);
    }

    @Override
    public Duration mergeFrom(ProtoReader reader, Duration existing) {
        long seconds = 0L;
        int nanos = 0;
        if (existing != null) {
            seconds = existing.getSeconds();
            nanos = existing.getNano();
            if (seconds < 0 && nanos > 0) {
                seconds += 1;
                nanos -= 1_000_000_000;
            }
        }
        if (WireSpi.matchTag1(reader, 8)) {
            seconds = reader.readInt64();
        }
        if (WireSpi.matchTag1(reader, 16)) {
            nanos = reader.readInt32();
        }
        if (reader.remaining() > 0) {
            int tag;
            while ((tag = reader.readTag()) != 0) {
                switch (tag) {
                    case 8 -> seconds = reader.readInt64();
                    case 16 -> nanos = reader.readInt32();
                    default -> reader.skipField();
                }
            }
        }
        if (nanos <= -1_000_000_000 || nanos >= 1_000_000_000) {
            throw ProtoException.decodeError("Duration nanos out of range: " + nanos);
        }
        if (seconds > 0 && nanos < 0 || seconds < 0 && nanos > 0) {
            throw ProtoException.decodeError("Duration seconds and nanos must have the same sign");
        }
        try {
            return Duration.ofSeconds(seconds, nanos);
        } catch (ArithmeticException | DateTimeException e) {
            throw ProtoException.decodeError("Duration out of range: seconds=" + seconds + ", nanos=" + nanos, e);
        }
    }
}
