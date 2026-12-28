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

import io.github.rawvoid.protovia.ProtoAny;
import io.github.rawvoid.protovia.ProtoCodec;
import io.github.rawvoid.protovia.wire.CodedSize;
import io.github.rawvoid.protovia.wire.ProtoReader;
import io.github.rawvoid.protovia.wire.ProtoWriter;
import io.github.rawvoid.protovia.wire.WireSpi;

/**
 * {@code google.protobuf.Any}: {@code string type_url = 1; bytes value = 2}.
 *
 * @author Rawvoid
 */
public final class AnyProtoCodec extends ProtoCodec<ProtoAny> {

    public static final AnyProtoCodec INSTANCE = new AnyProtoCodec();

    private static final byte[] EMPTY = new byte[0];

    private AnyProtoCodec() {
    }

    @Override
    public Class<ProtoAny> type() {
        return ProtoAny.class;
    }

    @Override
    public String protoFullName() {
        return "google.protobuf.Any";
    }

    @Override
    public int computeSize(ProtoAny value) {
        int size = 0;
        String typeUrl = value.typeUrl();
        if (!typeUrl.isEmpty()) {
            size += CodedSize.string(1, typeUrl);
        }
        byte[] payload = value.value();
        if (payload.length != 0) {
            size += CodedSize.bytes(2, payload);
        }
        return size;
    }

    @Override
    public void writeTo(ProtoWriter writer, ProtoAny value) {
        String typeUrl = value.typeUrl();
        if (!typeUrl.isEmpty()) {
            writer.writeRawByte(10);
            writer.writeStringNoTag(typeUrl);
        }
        byte[] payload = value.value();
        if (payload.length != 0) {
            writer.writeRawByte(18);
            writer.writeBytesNoTag(payload);
        }
    }

    @Override
    public ProtoAny readFrom(ProtoReader reader) {
        return mergeFrom(reader, null);
    }

    @Override
    public ProtoAny mergeFrom(ProtoReader reader, ProtoAny existing) {
        String typeUrl = existing != null ? existing.typeUrl() : "";
        byte[] value = existing != null ? existing.value() : EMPTY;
        if (WireSpi.matchTag1(reader, 10)) {
            typeUrl = reader.readString();
        }
        if (WireSpi.matchTag1(reader, 18)) {
            value = reader.readBytes();
        }
        if (reader.remaining() > 0) {
            int tag;
            while ((tag = reader.readTag()) != 0) {
                switch (tag) {
                    case 10 -> typeUrl = reader.readString();
                    case 18 -> value = reader.readBytes();
                    default -> reader.skipField();
                }
            }
        }
        return new ProtoAny(typeUrl, value);
    }
}
