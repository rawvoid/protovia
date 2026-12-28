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
import java.time.Instant;

/**
 * {@code google.protobuf.Timestamp}: {@code int64 seconds = 1; int32 nanos = 2}.
 *
 * @author Rawvoid
 */
public final class TimestampProtoCodec extends ProtoCodec<Instant> {

    public static final TimestampProtoCodec INSTANCE = new TimestampProtoCodec();

    private TimestampProtoCodec() {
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
    public int computeSize(Instant value) {
        int size = 0;
        long seconds = value.getEpochSecond();
        int nanos = value.getNano();
        if (seconds != 0L) {
            size += CodedSize.int64(1, seconds);
        }
        if (nanos != 0) {
            size += CodedSize.int32(2, nanos);
        }
        return size;
    }

    @Override
    public void writeTo(ProtoWriter writer, Instant value) {
        long seconds = value.getEpochSecond();
        int nanos = value.getNano();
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
    public Instant readFrom(ProtoReader reader) {
        return mergeFrom(reader, null);
    }

    @Override
    public Instant mergeFrom(ProtoReader reader, Instant existing) {
        long seconds = existing != null ? existing.getEpochSecond() : 0L;
        int nanos = existing != null ? existing.getNano() : 0;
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
        if (nanos < 0 || nanos > 999_999_999) {
            throw ProtoException.decodeError("Timestamp nanos out of range: " + nanos);
        }
        try {
            return Instant.ofEpochSecond(seconds, nanos);
        } catch (DateTimeException e) {
            throw ProtoException.decodeError("Timestamp out of range: seconds=" + seconds + ", nanos=" + nanos, e);
        }
    }
}
