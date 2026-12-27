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

package io.github.rawvoid.protovia.codec;

import io.github.rawvoid.protovia.ProtoAny;
import io.github.rawvoid.protovia.ProtoException;
import io.github.rawvoid.protovia.ProtoLimits;
import io.github.rawvoid.protovia.wire.CodedSize;
import io.github.rawvoid.protovia.wire.ProtoReader;
import io.github.rawvoid.protovia.wire.ProtoWriter;
import io.github.rawvoid.protovia.wire.SizeCache;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.util.Objects;

/**
 * Single implementation of high-level encoding, decoding, merging, streaming, delimited framing,
 * and {@link ProtoAny} operations shared by {@link ProtoCodec} final methods.
 *
 * @author Rawvoid
 */
final class CodecOperations {

    private static final byte[] EMPTY_BYTES = new byte[0];

    private CodecOperations() {
    }

    private static <T> ProtoCodec<T> unwrap(ProtoCodec<T> codec) {
        return codec instanceof BoundedProtoCodec<T> b ? b.delegate() : codec;
    }

    static <T> byte[] toBytes(ProtoCodec<T> codec, T value) {
        Objects.requireNonNull(value, "value");
        ProtoLimits limits = codec.limits();
        ProtoCodec<T> root = unwrap(codec);
        SizeCache sizes;
        int size;
        if (root instanceof GeneratedProtoCodec<T> gen && gen.needsSizeCache()) {
            sizes = new SizeCache();
            size = gen.computeSize(value, sizes);
        } else {
            sizes = SizeCache.NOOP;
            size = root.computeSize(value);
        }
        if (size < 0) {
            throw ProtoException.encodeError("negative computed size (possible overflow): " + size);
        }
        if (size > limits.maxMessageSize()) {
            throw ProtoException.limitExceeded(
                "serialized size " + size + " exceeds max " + limits.maxMessageSize());
        }
        if (size == 0) {
            return EMPTY_BYTES;
        }
        ProtoWriter writer = ProtoWriter.of(size, sizes);
        root.writeTo(writer, value);
        return writer.finish();
    }

    static <T> T fromBytes(ProtoCodec<T> codec, byte[] data) {
        Objects.requireNonNull(data, "data");
        return fromBytes(codec, data, 0, data.length);
    }

    static <T> T fromBytes(ProtoCodec<T> codec, byte[] data, int offset, int length) {
        Objects.requireNonNull(data, "data");
        return readFrom(codec, data, offset, length, codec.limits());
    }

    static <T> T fromByteBuffer(ProtoCodec<T> codec, ByteBuffer buffer) {
        Objects.requireNonNull(buffer, "buffer");
        ProtoLimits limits = codec.limits();
        if (buffer.hasArray()) {
            return readFrom(
                codec,
                buffer.array(),
                buffer.arrayOffset() + buffer.position(),
                buffer.remaining(),
                limits);
        }
        byte[] copy = readNonHeapBytes(buffer, limits.maxMessageSize());
        return readFrom(codec, copy, 0, copy.length, limits);
    }

    static <T> T mergeFrom(ProtoCodec<T> codec, byte[] data, T existing) {
        Objects.requireNonNull(data, "data");
        return mergeFrom(codec, data, 0, data.length, existing);
    }

    static <T> T mergeFrom(ProtoCodec<T> codec, byte[] data, int offset, int length, T existing) {
        Objects.requireNonNull(data, "data");
        Objects.requireNonNull(existing, "existing");
        return mergeFrom(codec, data, offset, length, existing, codec.limits());
    }

    static <T> T mergeFrom(ProtoCodec<T> codec, ByteBuffer buffer, T existing) {
        Objects.requireNonNull(buffer, "buffer");
        Objects.requireNonNull(existing, "existing");
        ProtoLimits limits = codec.limits();
        if (buffer.hasArray()) {
            return mergeFrom(
                codec,
                buffer.array(),
                buffer.arrayOffset() + buffer.position(),
                buffer.remaining(),
                existing,
                limits);
        }
        byte[] copy = readNonHeapBytes(buffer, limits.maxMessageSize());
        return mergeFrom(codec, copy, 0, copy.length, existing, limits);
    }

    static <T> T mergeFrom(ProtoCodec<T> codec, InputStream in, T existing) throws IOException {
        Objects.requireNonNull(in, "in");
        Objects.requireNonNull(existing, "existing");
        ProtoLimits limits = codec.limits();
        byte[] data = readBounded(in, limits.maxMessageSize());
        return mergeFrom(codec, data, 0, data.length, existing, limits);
    }

    static <T> void write(ProtoCodec<T> codec, OutputStream out, T value) throws IOException {
        Objects.requireNonNull(out, "out");
        byte[] bytes = toBytes(codec, value);
        out.write(bytes);
    }

    static <T> T read(ProtoCodec<T> codec, InputStream in) throws IOException {
        Objects.requireNonNull(in, "in");
        ProtoLimits limits = codec.limits();
        byte[] data = readBounded(in, limits.maxMessageSize());
        return readFrom(codec, data, 0, data.length, limits);
    }

    static <T> void writeDelimited(ProtoCodec<T> codec, OutputStream out, T value) throws IOException {
        Objects.requireNonNull(out, "out");
        Objects.requireNonNull(value, "value");
        ProtoLimits limits = codec.limits();
        ProtoCodec<T> root = unwrap(codec);
        SizeCache sizes;
        int size;
        if (root instanceof GeneratedProtoCodec<T> gen && gen.needsSizeCache()) {
            sizes = new SizeCache();
            size = gen.computeSize(value, sizes);
        } else {
            sizes = SizeCache.NOOP;
            size = root.computeSize(value);
        }
        if (size < 0) {
            throw ProtoException.encodeError("negative computed size (possible overflow): " + size);
        }
        if (size > limits.maxMessageSize()) {
            throw ProtoException.limitExceeded(
                "serialized size " + size + " exceeds max " + limits.maxMessageSize());
        }
        if (size == 0) {
            out.write(0);
            return;
        }
        int prefix = CodedSize.uint32(size);
        if (size > Integer.MAX_VALUE - prefix) {
            throw ProtoException.encodeError(
                "delimited serialized size overflows int: " + ((long) size + prefix));
        }
        ProtoWriter writer = ProtoWriter.of(prefix + size, sizes);
        writer.writeUInt32NoTag(size);
        root.writeTo(writer, value);
        out.write(writer.finish());
    }

    static <T> T readDelimited(ProtoCodec<T> codec, InputStream in) throws IOException {
        Objects.requireNonNull(in, "in");
        ProtoLimits limits = codec.limits();
        int firstByte = in.read();
        if (firstByte == -1) {
            return null;
        }
        int length = readRawVarint32(firstByte, in);
        if (length < 0) {
            throw ProtoException.negativeSize();
        }
        if (length > limits.maxMessageSize()) {
            throw ProtoException.limitExceeded("message exceeds max size " + limits.maxMessageSize());
        }
        if (length == 0) {
            return readFrom(codec, EMPTY_BYTES, 0, 0, limits);
        }
        byte[] data = in.readNBytes(length);
        if (data.length < length) {
            throw ProtoException.truncated(length);
        }
        return readFrom(codec, data, 0, data.length, limits);
    }

    static <T> ProtoAny pack(ProtoCodec<T> codec, T value, String typeUrlPrefix) {
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(typeUrlPrefix, "typeUrlPrefix");
        return new ProtoAny(
            ProtoAny.typeUrl(typeUrlPrefix, codec.protoFullName()),
            toBytes(codec, value));
    }

    static <T> T unpack(ProtoCodec<T> codec, ProtoAny any) {
        Objects.requireNonNull(any, "any");
        if (!any.is(codec)) {
            throw ProtoException.typeMismatch(
                "Any type mismatch: " + any.typeUrl() + " is not " + codec.protoFullName());
        }
        ProtoLimits limits = codec.limits();
        byte[] bytes = any.value();
        return readFrom(codec, bytes, 0, bytes.length, limits);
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

    private static <T> T readFrom(ProtoCodec<T> codec, byte[] data, int offset, int length, ProtoLimits limits) {
        ProtoReader reader = ProtoReader.of(data, offset, length, limits);
        return unwrap(codec).readFrom(reader);
    }

    private static <T> T mergeFrom(
        ProtoCodec<T> codec, byte[] data, int offset, int length, T existing, ProtoLimits limits) {
        ProtoReader reader = ProtoReader.of(data, offset, length, limits);
        return unwrap(codec).mergeFrom(reader, existing);
    }

    private static int readRawVarint32(int firstByte, InputStream in) throws IOException {
        if ((firstByte & 0x80) == 0) {
            return firstByte;
        }
        int result = firstByte & 0x7F;
        int offset = 7;
        for (; offset < 32; offset += 7) {
            int b = in.read();
            if (b == -1) {
                throw ProtoException.truncatedVarint();
            }
            result |= (b & 0x7F) << offset;
            if ((b & 0x80) == 0) {
                return result;
            }
        }
        for (; offset < 64; offset += 7) {
            int b = in.read();
            if (b == -1) {
                throw ProtoException.truncatedVarint();
            }
            if ((b & 0x80) == 0) {
                return result;
            }
        }
        throw ProtoException.malformedVarint();
    }
}
