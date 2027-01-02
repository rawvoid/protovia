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

import io.github.rawvoid.protovia.ProtoAny;
import io.github.rawvoid.protovia.ProtoException;
import io.github.rawvoid.protovia.ProtoLimits;
import io.github.rawvoid.protovia.json.JsonCodec;
import io.github.rawvoid.protovia.json.JsonOptions;
import io.github.rawvoid.protovia.json.JsonTypeRegistry;
import io.github.rawvoid.protovia.json.io.JsonReader;
import io.github.rawvoid.protovia.json.io.JsonSpi;
import io.github.rawvoid.protovia.json.io.JsonWriter;
import io.github.rawvoid.protovia.json.runtime.GeneratedJsonCodec;
import io.github.rawvoid.protovia.wire.ProtoReader;

import java.nio.charset.StandardCharsets;
import java.util.Objects;

/**
 * Proto3 JSON codec for {@code google.protobuf.Any} ({@link ProtoAny}).
 *
 * <p>Resolves packed message types through {@link JsonTypeRegistry} configured on the active
 * {@link io.github.rawvoid.protovia.json.JsonOptions}: regular messages are inlined alongside
 * {@code "@type"}, while types with {@link JsonCodec#hasSpecialJsonMapping()} are wrapped in a
 * {@code "value"} property.
 *
 * @author Rawvoid
 */
public final class AnyJsonCodec extends JsonCodec<ProtoAny> {

    public static final AnyJsonCodec INSTANCE = new AnyJsonCodec();

    private static final byte[] KEY_AT_TYPE = "\"@type\":".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] KEY_VALUE = "\"value\":".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] NAME_AT_TYPE = "@type".getBytes(StandardCharsets.UTF_8);
    private static final byte[] NAME_VALUE = "value".getBytes(StandardCharsets.UTF_8);
    private static final int HASH_AT_TYPE = JsonSpi.hashFieldName(NAME_AT_TYPE);
    private static final int HASH_VALUE = JsonSpi.hashFieldName(NAME_VALUE);
    private static final byte[] EMPTY = new byte[0];

    private AnyJsonCodec() {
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
    public boolean hasSpecialJsonMapping() {
        return true;
    }

    @Override
    public void writeTo(JsonWriter writer, ProtoAny value) {
        Objects.requireNonNull(value, "value");
        String typeUrl = value.typeUrl();
        if (typeUrl.isEmpty()) {
            if (value.value().length == 0) {
                writer.beginObject();
                writer.endObject();
                return;
            }
            throw ProtoException.encodeError("Any with empty type_url cannot have non-empty value");
        }

        String typeName = ProtoAny.typeName(typeUrl);
        if (typeName.isEmpty()) {
            throw ProtoException.encodeError("Invalid Any type_url: " + typeUrl);
        }

        JsonOptions options = writer.options();
        JsonTypeRegistry.Entry<?> entry = options.typeRegistry().find(typeName);
        if (entry == null) {
            throw ProtoException.typeMismatch("Unregistered Any type: " + typeUrl);
        }

        ProtoLimits limits = options.limits();
        int depth = writer.depth();
        int maxDepth = limits.maxDepth();
        if (depth >= maxDepth) {
            throw ProtoException.limitExceeded("max nesting depth exceeded: " + maxDepth);
        }
        ProtoLimits remaining = depth == 0
            ? limits
            : ProtoLimits.of(limits.maxMessageSize(), maxDepth - depth);
        writeEntry(writer, typeUrl, value.value(), remaining, entry);
    }

    private static <T> void writeEntry(
        JsonWriter writer,
        String typeUrl,
        byte[] payload,
        ProtoLimits remaining,
        JsonTypeRegistry.Entry<T> entry) {
        T decoded = entry.protoCodec().readFrom(ProtoReader.of(payload, 0, payload.length, remaining));
        JsonCodec<T> jsonCodec = entry.jsonCodec();
        if (jsonCodec.hasSpecialJsonMapping()) {
            writer.beginObject();
            JsonSpi.writeRawAsciiFieldName(writer, KEY_AT_TYPE);
            writer.writeString(typeUrl);
            JsonSpi.writeRawAsciiFieldName(writer, KEY_VALUE);
            jsonCodec.writeTo(writer, decoded);
            writer.endObject();
        } else {
            JsonSpi.beginAnyObject(writer, typeUrl);
            boolean completed = false;
            try {
                jsonCodec.writeTo(writer, decoded);
                completed = true;
            } finally {
                if (!completed) {
                    JsonSpi.abortAnyObject(writer);
                }
            }
            JsonSpi.endAnyObject(writer);
        }
    }

    @Override
    public ProtoAny readFrom(JsonReader reader) {
        return JsonSpi.isUtf8(reader) ? readFromUtf8(reader) : readFromStr(reader);
    }

    private static ProtoAny readFromUtf8(JsonReader reader) {
        String firstTypeUrl = JsonSpi.tryBeginAnyAtTypeUtf8(reader);
        if (firstTypeUrl != null) {
            if (firstTypeUrl.isEmpty()) {
                return new ProtoAny("", EMPTY);
            }
            JsonTypeRegistry.Entry<?> entry = resolveEntry(reader, firstTypeUrl);
            return readEntryAfterAtTypeUtf8(reader, firstTypeUrl, entry);
        }
        return readFromSlowUtf8(reader);
    }

    private static ProtoAny readFromStr(JsonReader reader) {
        String firstTypeUrl = JsonSpi.tryBeginAnyAtTypeStr(reader);
        if (firstTypeUrl != null) {
            if (firstTypeUrl.isEmpty()) {
                return new ProtoAny("", EMPTY);
            }
            JsonTypeRegistry.Entry<?> entry = resolveEntry(reader, firstTypeUrl);
            return readEntryAfterAtTypeStr(reader, firstTypeUrl, entry);
        }
        return readFromSlowStr(reader);
    }

    private static ProtoAny readFromSlowUtf8(JsonReader reader) {
        JsonSpi.Mark mark = JsonSpi.mark(reader);
        JsonSpi.beginObjectUtf8(reader);
        boolean anyField = false;
        String typeUrl = null;
        while (JsonSpi.nextFieldUtf8(reader)) {
            anyField = true;
            if (JsonSpi.fieldNameHash(reader) == HASH_AT_TYPE
                && JsonSpi.fieldNameEqualsUtf8(reader, NAME_AT_TYPE)) {
                typeUrl = JsonSpi.readStringUtf8(reader);
                break;
            }
            reader.skipValue();
        }
        if (!anyField) {
            JsonSpi.endObjectUtf8(reader);
            return new ProtoAny("", EMPTY);
        }
        if (typeUrl == null) {
            throw ProtoException.decodeError("missing @type field in Any");
        }

        JsonTypeRegistry.Entry<?> entry = resolveEntry(reader, typeUrl);
        return readEntryFromMarkUtf8(reader, mark, typeUrl, entry);
    }

    private static ProtoAny readFromSlowStr(JsonReader reader) {
        JsonSpi.Mark mark = JsonSpi.mark(reader);
        JsonSpi.beginObjectStr(reader);
        boolean anyField = false;
        String typeUrl = null;
        while (JsonSpi.nextFieldStr(reader)) {
            anyField = true;
            if (JsonSpi.fieldNameHash(reader) == HASH_AT_TYPE
                && JsonSpi.fieldNameEqualsStr(reader, NAME_AT_TYPE, "@type")) {
                typeUrl = JsonSpi.readStringStr(reader);
                break;
            }
            reader.skipValue();
        }
        if (!anyField) {
            JsonSpi.endObjectStr(reader);
            return new ProtoAny("", EMPTY);
        }
        if (typeUrl == null) {
            throw ProtoException.decodeError("missing @type field in Any");
        }

        JsonTypeRegistry.Entry<?> entry = resolveEntry(reader, typeUrl);
        return readEntryFromMarkStr(reader, mark, typeUrl, entry);
    }

    private static JsonTypeRegistry.Entry<?> resolveEntry(JsonReader reader, String typeUrl) {
        String typeName = ProtoAny.typeName(typeUrl);
        if (typeName.isEmpty()) {
            throw ProtoException.decodeError("invalid @type in Any: " + typeUrl);
        }
        JsonTypeRegistry.Entry<?> entry = reader.options().typeRegistry().find(typeName);
        if (entry == null) {
            throw ProtoException.typeMismatch("Unregistered Any type: " + typeUrl);
        }
        return entry;
    }

    private static <T> ProtoAny readEntryAfterAtTypeUtf8(
        JsonReader reader,
        String typeUrl,
        JsonTypeRegistry.Entry<T> entry) {
        JsonCodec<T> jsonCodec = entry.jsonCodec();
        if (jsonCodec.hasSpecialJsonMapping()) {
            return readSpecialEntryBodyUtf8(reader, typeUrl, entry, true);
        }

        int token = JsonSpi.beginOpenedAnyObject(reader);
        boolean completed = false;
        T decoded;
        try {
            decoded = jsonCodec instanceof GeneratedJsonCodec<T> gen
                ? gen.readFromUtf8(reader)
                : jsonCodec.readFrom(reader);
            completed = true;
        } finally {
            JsonSpi.endOpenedAnyObject(reader, token, completed);
        }
        return new ProtoAny(
            typeUrl,
            entry.protoCodec().withLimits(reader.options().limits()).toBytes(decoded));
    }

    private static <T> ProtoAny readEntryAfterAtTypeStr(
        JsonReader reader,
        String typeUrl,
        JsonTypeRegistry.Entry<T> entry) {
        JsonCodec<T> jsonCodec = entry.jsonCodec();
        if (jsonCodec.hasSpecialJsonMapping()) {
            return readSpecialEntryBodyStr(reader, typeUrl, entry, true);
        }

        int token = JsonSpi.beginOpenedAnyObject(reader);
        boolean completed = false;
        T decoded;
        try {
            decoded = jsonCodec instanceof GeneratedJsonCodec<T> gen
                ? gen.readFromStr(reader)
                : jsonCodec.readFrom(reader);
            completed = true;
        } finally {
            JsonSpi.endOpenedAnyObject(reader, token, completed);
        }
        return new ProtoAny(
            typeUrl,
            entry.protoCodec().withLimits(reader.options().limits()).toBytes(decoded));
    }

    private static <T> ProtoAny readEntryFromMarkUtf8(
        JsonReader reader,
        JsonSpi.Mark mark,
        String typeUrl,
        JsonTypeRegistry.Entry<T> entry) {
        JsonCodec<T> jsonCodec = entry.jsonCodec();
        if (jsonCodec.hasSpecialJsonMapping()) {
            JsonSpi.rewindTo(reader, mark);
            JsonSpi.beginObjectUtf8(reader);
            return readSpecialEntryBodyUtf8(reader, typeUrl, entry, false);
        }

        JsonSpi.rewindTo(reader, mark);
        int token = JsonSpi.pushIgnoreAtTypeForNextObject(reader);
        T decoded;
        try {
            decoded = jsonCodec instanceof GeneratedJsonCodec<T> gen
                ? gen.readFromUtf8(reader)
                : jsonCodec.readFrom(reader);
        } finally {
            JsonSpi.popIgnoreAtType(reader, token);
        }
        return new ProtoAny(
            typeUrl,
            entry.protoCodec().withLimits(reader.options().limits()).toBytes(decoded));
    }

    private static <T> ProtoAny readEntryFromMarkStr(
        JsonReader reader,
        JsonSpi.Mark mark,
        String typeUrl,
        JsonTypeRegistry.Entry<T> entry) {
        JsonCodec<T> jsonCodec = entry.jsonCodec();
        if (jsonCodec.hasSpecialJsonMapping()) {
            JsonSpi.rewindTo(reader, mark);
            JsonSpi.beginObjectStr(reader);
            return readSpecialEntryBodyStr(reader, typeUrl, entry, false);
        }

        JsonSpi.rewindTo(reader, mark);
        int token = JsonSpi.pushIgnoreAtTypeForNextObject(reader);
        T decoded;
        try {
            decoded = jsonCodec instanceof GeneratedJsonCodec<T> gen
                ? gen.readFromStr(reader)
                : jsonCodec.readFrom(reader);
        } finally {
            JsonSpi.popIgnoreAtType(reader, token);
        }
        return new ProtoAny(
            typeUrl,
            entry.protoCodec().withLimits(reader.options().limits()).toBytes(decoded));
    }

    private static <T> ProtoAny readSpecialEntryBodyUtf8(
        JsonReader reader,
        String typeUrl,
        JsonTypeRegistry.Entry<T> entry,
        boolean alreadySeenType) {
        JsonCodec<T> jsonCodec = entry.jsonCodec();
        boolean seenType = alreadySeenType;
        boolean seenValue = false;
        T decoded = null;
        while (JsonSpi.nextFieldUtf8(reader)) {
            int hash = JsonSpi.fieldNameHash(reader);
            if (hash == HASH_AT_TYPE && JsonSpi.fieldNameEqualsUtf8(reader, NAME_AT_TYPE)) {
                if (seenType) {
                    throw ProtoException.decodeError("duplicate @type field in Any");
                }
                JsonSpi.readStringUtf8(reader);
                seenType = true;
            } else if (hash == HASH_VALUE && JsonSpi.fieldNameEqualsUtf8(reader, NAME_VALUE)) {
                if (seenValue) {
                    throw ProtoException.decodeError("duplicate value field in Any");
                }
                decoded = jsonCodec instanceof GeneratedJsonCodec<T> gen
                    ? gen.readFromUtf8(reader)
                    : jsonCodec.readFrom(reader);
                seenValue = true;
            } else if (reader.options().ignoreUnknownFields()) {
                reader.skipValue();
            } else {
                throw ProtoException.decodeError("unknown field in Any: " + JsonSpi.fieldNameUtf8(reader));
            }
        }
        JsonSpi.endObjectUtf8(reader);
        if (!seenValue) {
            return new ProtoAny(typeUrl, EMPTY);
        }
        return new ProtoAny(
            typeUrl,
            entry.protoCodec().withLimits(reader.options().limits()).toBytes(decoded));
    }

    private static <T> ProtoAny readSpecialEntryBodyStr(
        JsonReader reader,
        String typeUrl,
        JsonTypeRegistry.Entry<T> entry,
        boolean alreadySeenType) {
        JsonCodec<T> jsonCodec = entry.jsonCodec();
        boolean seenType = alreadySeenType;
        boolean seenValue = false;
        T decoded = null;
        while (JsonSpi.nextFieldStr(reader)) {
            int hash = JsonSpi.fieldNameHash(reader);
            if (hash == HASH_AT_TYPE && JsonSpi.fieldNameEqualsStr(reader, NAME_AT_TYPE, "@type")) {
                if (seenType) {
                    throw ProtoException.decodeError("duplicate @type field in Any");
                }
                JsonSpi.readStringStr(reader);
                seenType = true;
            } else if (hash == HASH_VALUE && JsonSpi.fieldNameEqualsStr(reader, NAME_VALUE, "value")) {
                if (seenValue) {
                    throw ProtoException.decodeError("duplicate value field in Any");
                }
                decoded = jsonCodec instanceof GeneratedJsonCodec<T> gen
                    ? gen.readFromStr(reader)
                    : jsonCodec.readFrom(reader);
                seenValue = true;
            } else if (reader.options().ignoreUnknownFields()) {
                reader.skipValue();
            } else {
                throw ProtoException.decodeError("unknown field in Any: " + JsonSpi.fieldNameStr(reader));
            }
        }
        JsonSpi.endObjectStr(reader);
        if (!seenValue) {
            return new ProtoAny(typeUrl, EMPTY);
        }
        return new ProtoAny(
            typeUrl,
            entry.protoCodec().withLimits(reader.options().limits()).toBytes(decoded));
    }
}
