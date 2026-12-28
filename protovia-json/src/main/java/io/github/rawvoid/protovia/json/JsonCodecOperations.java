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

package io.github.rawvoid.protovia.json;

import io.github.rawvoid.protovia.ProtoException;
import io.github.rawvoid.protovia.json.io.JsonReader;
import io.github.rawvoid.protovia.json.io.JsonSpi;
import io.github.rawvoid.protovia.json.io.JsonWriter;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.util.Objects;

/**
 * Single implementation of high-level encoding, decoding, and streaming operations shared by
 * {@link JsonCodec} final methods.
 *
 * @author Rawvoid
 */
final class JsonCodecOperations {

    private static final byte[] EMPTY_BYTES = new byte[0];

    private JsonCodecOperations() {
    }

    private static <T> JsonCodec<T> unwrap(JsonCodec<T> codec) {
        return codec instanceof ConfiguredJsonCodec<T> c ? c.delegate() : codec;
    }

    private static <T> int estimateCapacity(JsonCodec<T> raw, T value) {
        int estimate = raw instanceof GeneratedJsonCodec<T> gen
            ? gen.estimateJsonSize(value, 0)
            : 256;
        return Math.clamp(estimate, 64, 262_144);
    }

    private static <T> JsonWriter newWriter(JsonCodec<T> raw, JsonOptions options, T value) {
        return JsonWriter.of(options, estimateCapacity(raw, value));
    }

    private static <T> JsonWriter newStringWriter(JsonCodec<T> raw, JsonOptions options, T value) {
        return JsonSpi.newStringWriter(options, estimateCapacity(raw, value));
    }

    static <T> String toJson(JsonCodec<T> codec, T value) {
        Objects.requireNonNull(value, "value");
        JsonCodec<T> raw = unwrap(codec);
        JsonWriter writer = newStringWriter(raw, codec.options(), value);
        raw.writeTo(writer, value);
        return writer.toJsonString();
    }

    static <T> byte[] toUtf8Bytes(JsonCodec<T> codec, T value) {
        Objects.requireNonNull(value, "value");
        JsonCodec<T> raw = unwrap(codec);
        JsonWriter writer = newWriter(raw, codec.options(), value);
        raw.writeTo(writer, value);
        return writer.toUtf8Bytes();
    }

    static <T> void write(JsonCodec<T> codec, OutputStream out, T value) throws IOException {
        Objects.requireNonNull(out, "out");
        Objects.requireNonNull(value, "value");
        JsonCodec<T> raw = unwrap(codec);
        JsonWriter writer = newWriter(raw, codec.options(), value);
        raw.writeTo(writer, value);
        writer.writeTo(out);
    }

    static <T> T fromJson(JsonCodec<T> codec, String json) {
        Objects.requireNonNull(json, "json");
        JsonReader reader = JsonReader.of(json, codec.options());
        T result = unwrap(codec).readFrom(reader);
        reader.ensureEnd();
        return result;
    }

    static <T> T fromUtf8Bytes(JsonCodec<T> codec, byte[] utf8) {
        Objects.requireNonNull(utf8, "utf8");
        return fromUtf8Bytes(codec, utf8, 0, utf8.length);
    }

    static <T> T fromUtf8Bytes(JsonCodec<T> codec, byte[] utf8, int offset, int length) {
        Objects.requireNonNull(utf8, "utf8");
        return readFrom(codec, utf8, offset, length, codec.options());
    }

    static <T> T fromByteBuffer(JsonCodec<T> codec, ByteBuffer utf8) {
        Objects.requireNonNull(utf8, "utf8");
        JsonOptions options = codec.options();
        if (utf8.hasArray()) {
            return readFrom(
                codec,
                utf8.array(),
                utf8.arrayOffset() + utf8.position(),
                utf8.remaining(),
                options);
        }
        byte[] copy = readNonHeapBytes(utf8, options.limits().maxMessageSize());
        return readFrom(codec, copy, 0, copy.length, options);
    }

    static <T> T read(JsonCodec<T> codec, InputStream in) throws IOException {
        Objects.requireNonNull(in, "in");
        JsonOptions options = codec.options();
        byte[] data = readBounded(in, options.limits().maxMessageSize());
        return readFrom(codec, data, 0, data.length, options);
    }

    private static <T> T readFrom(
        JsonCodec<T> codec, byte[] utf8, int offset, int length, JsonOptions options) {
        JsonReader reader = JsonReader.of(utf8, offset, length, options);
        T result = unwrap(codec).readFrom(reader);
        reader.ensureEnd();
        return result;
    }

    private static byte[] readBounded(InputStream in, int max) throws IOException {
        if (max == Integer.MAX_VALUE) {
            return in.readAllBytes();
        }
        byte[] buf = in.readNBytes(max + 1);
        if (buf.length > max) {
            throw ProtoException.limitExceeded("input exceeds max message size " + max);
        }
        return buf;
    }

    private static byte[] readNonHeapBytes(ByteBuffer buffer, int maxMessageSize) {
        int remaining = buffer.remaining();
        if (remaining > maxMessageSize) {
            throw ProtoException.limitExceeded("message exceeds max size " + maxMessageSize);
        }
        if (remaining == 0) {
            return EMPTY_BYTES;
        }
        byte[] copy = new byte[remaining];
        buffer.get(buffer.position(), copy, 0, remaining);
        return copy;
    }
}
