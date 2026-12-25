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

package io.github.rawvoid.protovia;

import io.github.rawvoid.protovia.codec.ProtoCodec;
import io.github.rawvoid.protovia.runtime.CodecLookup;
import io.github.rawvoid.protovia.wire.ProtoReader;
import io.github.rawvoid.protovia.wire.ProtoWriter;
import io.github.rawvoid.protovia.wire.SizeCache;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Entry point for Protobuf serialization of {@code @ProtoMessage} entities.
 * Every operation is available in both {@code Class<T>} form (resolving generated codecs through
 * {@link CodecLookup}) and direct {@link ProtoCodec} form (e.g. {@code UserProtoCodec.INSTANCE})
 * for zero-reflection static dispatch and full tree-shaking under GraalVM Native Image.
 *
 * <p>Default safety limits are {@link #DEFAULT_MAX_MESSAGE_SIZE} (64 MiB) and
 * {@link #DEFAULT_MAX_DEPTH} (100) and can be adjusted process-wide via
 * {@link #setMaxMessageSize(int)} and {@link #setMaxDepth(int)}. For per-call custom limits,
 * construct {@link ProtoReader#of(byte[], int, int, int, int)} directly or use
 * {@link ProtoAny#unpack(ProtoCodec, int, int)}.
 *
 * @author Rawvoid
 */
public final class Protovia {

    public static final int DEFAULT_MAX_MESSAGE_SIZE = ProtoReader.DEFAULT_MAX_MESSAGE_SIZE;
    public static final int DEFAULT_MAX_DEPTH = ProtoReader.DEFAULT_MAX_DEPTH;

    private static final byte[] EMPTY_BYTES = new byte[0];
    private static final AtomicReference<Limits> LIMITS =
        new AtomicReference<>(new Limits(DEFAULT_MAX_MESSAGE_SIZE, DEFAULT_MAX_DEPTH));

    private record Limits(int maxMessageSize, int maxDepth) {
    }

    private Protovia() {
    }

    /**
     * Caps encoded size and decoding input length for {@code Protovia} operations.
     * Default is {@link #DEFAULT_MAX_MESSAGE_SIZE}. Intended for startup configuration.
     *
     * @param maxMessageSize positive byte limit
     */
    public static void setMaxMessageSize(int maxMessageSize) {
        if (maxMessageSize <= 0) {
            throw new IllegalArgumentException("maxMessageSize must be positive: " + maxMessageSize);
        }
        LIMITS.updateAndGet(cur -> cur.maxMessageSize == maxMessageSize
            ? cur
            : new Limits(maxMessageSize, cur.maxDepth));
    }

    /**
     * Caps nested-message depth while parsing for {@code Protovia} operations.
     * Default is {@link #DEFAULT_MAX_DEPTH}. Intended for startup configuration.
     *
     * @param maxDepth positive nesting limit
     */
    public static void setMaxDepth(int maxDepth) {
        if (maxDepth <= 0) {
            throw new IllegalArgumentException("maxDepth must be positive: " + maxDepth);
        }
        LIMITS.updateAndGet(cur -> cur.maxDepth == maxDepth
            ? cur
            : new Limits(cur.maxMessageSize, maxDepth));
    }

    public static int maxMessageSize() {
        return LIMITS.get().maxMessageSize;
    }

    public static int maxDepth() {
        return LIMITS.get().maxDepth;
    }

    /**
     * @param type entity class
     * @return codec for {@code type} (generated, well-known, or {@link #register registered})
     */
    public static <T> ProtoCodec<T> codec(Class<T> type) {
        return CodecLookup.get(type);
    }

    /**
     * Overrides top-level codec lookup for {@code type} (used by {@code Protovia.*}, including
     * {@link #unpack(ProtoAny, Class)}). Generated codecs invoke child {@code XxxProtoCodec.INSTANCE}
     * directly for static dispatch, so registering a child type does not intercept parent-generated
     * codecs.
     *
     * @param type  entity class
     * @param codec codec to use
     */
    public static <T> void register(Class<T> type, ProtoCodec<T> codec) {
        CodecLookup.register(type, codec);
    }

    /**
     * Removes a manual override registered via {@link #register(Class, ProtoCodec)}, restoring
     * default generated or well-known codec lookup for {@code type}.
     *
     * @param type entity class
     * @return {@code true} if an override was present and removed
     */
    public static boolean unregister(Class<?> type) {
        return CodecLookup.unregister(type);
    }

    /**
     * @param message entity to measure
     * @return encoded size in bytes
     */
    @SuppressWarnings("unchecked")
    public static int sizeOf(Object message) {
        Objects.requireNonNull(message, "message");
        return sizeOf(message, CodecLookup.get((Class<Object>) message.getClass()));
    }

    /**
     * @param message entity to measure
     * @param codec   codec to use directly without {@link CodecLookup}
     * @return encoded size in bytes
     */
    public static <T> int sizeOf(T message, ProtoCodec<T> codec) {
        Objects.requireNonNull(message, "message");
        Objects.requireNonNull(codec, "codec");
        return codec.computeSize(message);
    }

    /**
     * Encodes {@code message} to proto3 bytes using an exact-size buffer.
     *
     * @param message entity to encode
     * @return wire bytes
     */
    @SuppressWarnings("unchecked")
    public static byte[] toBytes(Object message) {
        Objects.requireNonNull(message, "message");
        return toBytes(message, CodecLookup.get((Class<Object>) message.getClass()));
    }

    /**
     * Encodes {@code message} to proto3 bytes using an exact-size buffer and {@code codec} directly
     * without {@link CodecLookup}.
     *
     * @param message entity to encode
     * @param codec   codec to use
     * @return wire bytes
     */
    public static <T> byte[] toBytes(T message, ProtoCodec<T> codec) {
        Objects.requireNonNull(message, "message");
        Objects.requireNonNull(codec, "codec");
        int maxMessageSize = LIMITS.get().maxMessageSize;
        SizeCache sizes = codec.needsSizeCache() ? new SizeCache() : SizeCache.NOOP;
        int size = codec.computeSize(message, sizes);
        if (size < 0) {
            throw new ProtoException("negative computed size: " + size);
        }
        if (size > maxMessageSize) {
            throw new ProtoException("serialized size " + size + " exceeds max " + maxMessageSize);
        }
        if (size == 0) {
            return EMPTY_BYTES;
        }
        ProtoWriter writer = ProtoWriter.of(size, sizes);
        codec.writeTo(writer, message);
        return writer.finish();
    }

    /**
     * Encodes {@code message} to a heap {@link ByteBuffer} wrapping {@link #toBytes(Object)}.
     *
     * @param message entity to encode
     * @return read-ready byte buffer positioned at {@code 0}
     */
    public static ByteBuffer toByteBuffer(Object message) {
        return ByteBuffer.wrap(toBytes(message));
    }

    /**
     * Encodes {@code message} to a heap {@link ByteBuffer} wrapping
     * {@link #toBytes(Object, ProtoCodec)} without {@link CodecLookup}.
     *
     * @param message entity to encode
     * @param codec   codec to use
     * @return read-ready byte buffer positioned at {@code 0}
     */
    public static <T> ByteBuffer toByteBuffer(T message, ProtoCodec<T> codec) {
        return ByteBuffer.wrap(toBytes(message, codec));
    }

    /**
     * @param data complete message bytes
     * @param type entity class
     * @return decoded instance
     */
    public static <T> T fromBytes(byte[] data, Class<T> type) {
        Objects.requireNonNull(data, "data");
        return fromBytes(data, 0, data.length, type);
    }

    /**
     * @param data  complete message bytes
     * @param codec codec to use directly without {@link CodecLookup}
     * @return decoded instance
     */
    public static <T> T fromBytes(byte[] data, ProtoCodec<T> codec) {
        Objects.requireNonNull(data, "data");
        return fromBytes(data, 0, data.length, codec);
    }

    /**
     * @param data   buffer holding the message
     * @param offset start index in {@code data}
     * @param length number of bytes to parse
     * @param type   entity class
     * @return decoded instance
     */
    public static <T> T fromBytes(byte[] data, int offset, int length, Class<T> type) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(data, "data");
        return fromBytes(data, offset, length, CodecLookup.get(type));
    }

    /**
     * @param data   buffer holding the message
     * @param offset start index in {@code data}
     * @param length number of bytes to parse
     * @param codec  codec to use directly without {@link CodecLookup}
     * @return decoded instance
     */
    public static <T> T fromBytes(byte[] data, int offset, int length, ProtoCodec<T> codec) {
        Objects.requireNonNull(codec, "codec");
        Objects.requireNonNull(data, "data");
        return readFrom(data, offset, length, codec, LIMITS.get());
    }

    /**
     * Decodes one message from the remaining bytes {@code [buffer.position(), buffer.limit())}
     * without mutating {@code buffer}'s position or limit. Heap-backed buffers are decoded
     * zero-copy; direct and read-only buffers are bounds-checked against {@link #maxMessageSize()}
     * before copying.
     *
     * @param buffer source byte buffer
     * @param type   entity class
     * @return decoded instance
     */
    public static <T> T fromByteBuffer(ByteBuffer buffer, Class<T> type) {
        Objects.requireNonNull(buffer, "buffer");
        Objects.requireNonNull(type, "type");
        return fromByteBuffer(buffer, CodecLookup.get(type));
    }

    /**
     * Decodes one message from {@code [buffer.position(), buffer.limit())} using {@code codec}
     * directly without {@link CodecLookup} and without mutating {@code buffer}'s position or limit.
     *
     * @param buffer source byte buffer
     * @param codec  codec to use
     * @return decoded instance
     */
    public static <T> T fromByteBuffer(ByteBuffer buffer, ProtoCodec<T> codec) {
        Objects.requireNonNull(buffer, "buffer");
        Objects.requireNonNull(codec, "codec");
        Limits limits = LIMITS.get();
        if (buffer.hasArray()) {
            return readFrom(
                buffer.array(),
                buffer.arrayOffset() + buffer.position(),
                buffer.remaining(),
                codec,
                limits);
        }
        byte[] copy = readNonHeapBytes(buffer, limits.maxMessageSize);
        return readFrom(copy, 0, copy.length, codec, limits);
    }

    /**
     * Merges wire bytes into {@code existing} according to proto3 merge semantics
     * (scalars overwrite, repeated fields append, nested messages merge).
     *
     * @param data     complete message bytes to merge
     * @param existing existing entity instance to merge into
     * @return merged instance (may be {@code existing} or a new object)
     */
    public static <T> T mergeFrom(byte[] data, T existing) {
        Objects.requireNonNull(data, "data");
        return mergeFrom(data, 0, data.length, existing);
    }

    /**
     * Merges wire bytes into {@code existing} using {@code codec} directly without
     * {@link CodecLookup}.
     *
     * @param data     complete message bytes to merge
     * @param existing existing entity instance to merge into
     * @param codec    codec to use
     * @return merged instance (may be {@code existing} or a new object)
     */
    public static <T> T mergeFrom(byte[] data, T existing, ProtoCodec<T> codec) {
        Objects.requireNonNull(data, "data");
        return mergeFrom(data, 0, data.length, existing, codec);
    }

    /**
     * Merges a byte slice into {@code existing} according to proto3 merge semantics.
     *
     * @param data     buffer holding the message
     * @param offset   start index in {@code data}
     * @param length   number of bytes to parse
     * @param existing existing entity instance to merge into
     * @return merged instance (may be {@code existing} or a new object)
     */
    @SuppressWarnings("unchecked")
    public static <T> T mergeFrom(byte[] data, int offset, int length, T existing) {
        Objects.requireNonNull(existing, "existing");
        Objects.requireNonNull(data, "data");
        return mergeFrom(data, offset, length, existing, CodecLookup.get((Class<T>) existing.getClass()));
    }

    /**
     * Merges a byte slice into {@code existing} using {@code codec} directly without
     * {@link CodecLookup}.
     *
     * @param data     buffer holding the message
     * @param offset   start index in {@code data}
     * @param length   number of bytes to parse
     * @param existing existing entity instance to merge into
     * @param codec    codec to use
     * @return merged instance (may be {@code existing} or a new object)
     */
    public static <T> T mergeFrom(byte[] data, int offset, int length, T existing, ProtoCodec<T> codec) {
        Objects.requireNonNull(existing, "existing");
        Objects.requireNonNull(codec, "codec");
        Objects.requireNonNull(data, "data");
        return mergeFrom(data, offset, length, existing, codec, LIMITS.get());
    }

    /**
     * Merges one message from {@code [buffer.position(), buffer.limit())} into {@code existing}
     * without mutating {@code buffer}'s position or limit. Heap-backed buffers are decoded
     * zero-copy; direct and read-only buffers are bounds-checked against {@link #maxMessageSize()}
     * before copying.
     *
     * @param buffer   source byte buffer
     * @param existing existing entity instance to merge into
     * @return merged instance (may be {@code existing} or a new object)
     */
    @SuppressWarnings("unchecked")
    public static <T> T mergeFrom(ByteBuffer buffer, T existing) {
        Objects.requireNonNull(buffer, "buffer");
        Objects.requireNonNull(existing, "existing");
        return mergeFrom(buffer, existing, CodecLookup.get((Class<T>) existing.getClass()));
    }

    /**
     * Merges one message from {@code [buffer.position(), buffer.limit())} into {@code existing}
     * using {@code codec} directly without {@link CodecLookup} and without mutating
     * {@code buffer}'s position or limit.
     *
     * @param buffer   source byte buffer
     * @param existing existing entity instance to merge into
     * @param codec    codec to use
     * @return merged instance (may be {@code existing} or a new object)
     */
    public static <T> T mergeFrom(ByteBuffer buffer, T existing, ProtoCodec<T> codec) {
        Objects.requireNonNull(buffer, "buffer");
        Objects.requireNonNull(existing, "existing");
        Objects.requireNonNull(codec, "codec");
        Limits limits = LIMITS.get();
        if (buffer.hasArray()) {
            return mergeFrom(
                buffer.array(),
                buffer.arrayOffset() + buffer.position(),
                buffer.remaining(),
                existing,
                codec,
                limits);
        }
        byte[] copy = readNonHeapBytes(buffer, limits.maxMessageSize);
        return mergeFrom(copy, 0, copy.length, existing, codec, limits);
    }

    private static byte[] readNonHeapBytes(ByteBuffer buffer, int maxMessageSize) {
        int remaining = buffer.remaining();
        if (remaining > maxMessageSize) {
            throw new ProtoException("message exceeds max size " + maxMessageSize);
        }
        if (remaining == 0) {
            return EMPTY_BYTES;
        }
        byte[] copy = new byte[remaining];
        buffer.get(buffer.position(), copy, 0, remaining);
        return copy;
    }

    /**
     * Merges the remainder of {@code in} (capped at {@link #maxMessageSize()}) into
     * {@code existing}. Validates arguments before reading from {@code in}.
     *
     * @param in       source
     * @param existing existing entity instance to merge into
     * @return merged instance (may be {@code existing} or a new object)
     */
    @SuppressWarnings("unchecked")
    public static <T> T mergeFrom(InputStream in, T existing) {
        Objects.requireNonNull(in, "in");
        Objects.requireNonNull(existing, "existing");
        return mergeFrom(in, existing, CodecLookup.get((Class<T>) existing.getClass()));
    }

    /**
     * Merges the remainder of {@code in} (capped at {@link #maxMessageSize()}) into
     * {@code existing} using {@code codec} directly without {@link CodecLookup}.
     * Validates arguments before reading from {@code in}.
     *
     * @param in       source
     * @param existing existing entity instance to merge into
     * @param codec    codec to use
     * @return merged instance (may be {@code existing} or a new object)
     */
    public static <T> T mergeFrom(InputStream in, T existing, ProtoCodec<T> codec) {
        Objects.requireNonNull(in, "in");
        Objects.requireNonNull(existing, "existing");
        Objects.requireNonNull(codec, "codec");
        Limits limits = LIMITS.get();
        try {
            byte[] data = readBounded(in, limits.maxMessageSize);
            return mergeFrom(data, 0, data.length, existing, codec, limits);
        } catch (IOException e) {
            throw new ProtoException("failed to read protobuf message", e);
        }
    }

    private static <T> T mergeFrom(
        byte[] data, int offset, int length, T existing, ProtoCodec<T> codec, Limits limits) {
        ProtoReader reader = ProtoReader.of(data, offset, length, limits.maxMessageSize, limits.maxDepth);
        return codec.mergeFrom(reader, existing);
    }

    /**
     * Writes one message as {@link #toBytes(Object)} to {@code out}.
     * There is no length prefix — this matches official {@code toByteArray}
     * followed by a stream write; see {@link #writeDelimited(OutputStream, Object)} for framed output.
     *
     * @param out     destination
     * @param message entity to encode
     */
    @SuppressWarnings("unchecked")
    public static void write(OutputStream out, Object message) {
        Objects.requireNonNull(out, "out");
        Objects.requireNonNull(message, "message");
        write(out, message, CodecLookup.get((Class<Object>) message.getClass()));
    }

    /**
     * Writes one message to {@code out} with no length prefix using {@code codec} directly
     * without {@link CodecLookup}.
     *
     * @param out     destination
     * @param message entity to encode
     * @param codec   codec to use
     */
    public static <T> void write(OutputStream out, T message, ProtoCodec<T> codec) {
        Objects.requireNonNull(out, "out");
        byte[] bytes = toBytes(message, codec);
        try {
            out.write(bytes);
        } catch (IOException e) {
            throw new ProtoException("failed to write protobuf message", e);
        }
    }

    /**
     * Reads the remainder of {@code in} (capped at {@link #maxMessageSize()}) as
     * one message. Same boundary as official {@code parseFrom(InputStream)};
     * see {@link #readDelimited(InputStream, Class)} for framed multi-message streams.
     *
     * @param in   source
     * @param type entity class
     * @return decoded instance
     */
    public static <T> T read(InputStream in, Class<T> type) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(in, "in");
        return read(in, CodecLookup.get(type));
    }

    /**
     * Reads the remainder of {@code in} (capped at {@link #maxMessageSize()}) as one message using
     * {@code codec} directly without {@link CodecLookup}.
     *
     * @param in    source
     * @param codec codec to use
     * @return decoded instance
     */
    public static <T> T read(InputStream in, ProtoCodec<T> codec) {
        Objects.requireNonNull(codec, "codec");
        Objects.requireNonNull(in, "in");
        Limits limits = LIMITS.get();
        try {
            byte[] data = readBounded(in, limits.maxMessageSize);
            return readFrom(data, 0, data.length, codec, limits);
        } catch (IOException e) {
            throw new ProtoException("failed to read protobuf message", e);
        }
    }

    /**
     * Writes a varint32 byte length prefix followed by the encoded message bytes to {@code out},
     * matching official protobuf {@code writeDelimitedTo}. Respects {@link #maxMessageSize()}.
     *
     * @param out     destination
     * @param message entity to encode
     */
    @SuppressWarnings("unchecked")
    public static void writeDelimited(OutputStream out, Object message) {
        Objects.requireNonNull(out, "out");
        Objects.requireNonNull(message, "message");
        writeDelimited(out, message, CodecLookup.get((Class<Object>) message.getClass()));
    }

    /**
     * Writes a varint32 byte length prefix followed by the encoded message bytes to {@code out}
     * using {@code codec} directly without {@link CodecLookup}.
     *
     * @param out     destination
     * @param message entity to encode
     * @param codec   codec to use
     */
    public static <T> void writeDelimited(OutputStream out, T message, ProtoCodec<T> codec) {
        Objects.requireNonNull(out, "out");
        byte[] bytes = toBytes(message, codec);
        int length = bytes.length;
        try {
            writeRawVarint32(out, length);
            if (length > 0) {
                out.write(bytes);
            }
        } catch (IOException e) {
            throw new ProtoException("failed to write delimited protobuf message", e);
        }
    }

    /**
     * Reads one varint32 length-delimited message from {@code in}, matching official protobuf
     * {@code parseDelimitedFrom}. Returns {@code null} on clean EOF before any header byte is read.
     *
     * @param in   source
     * @param type entity class
     * @return decoded instance, or {@code null} on clean EOF
     */
    public static <T> T readDelimited(InputStream in, Class<T> type) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(in, "in");
        return readDelimited(in, CodecLookup.get(type));
    }

    /**
     * Reads one varint32 length-delimited message from {@code in} using {@code codec} directly
     * without {@link CodecLookup}. Returns {@code null} on clean EOF before any header byte is read.
     *
     * @param in    source
     * @param codec codec to use
     * @return decoded instance, or {@code null} on clean EOF
     */
    public static <T> T readDelimited(InputStream in, ProtoCodec<T> codec) {
        Objects.requireNonNull(codec, "codec");
        Objects.requireNonNull(in, "in");
        Limits limits = LIMITS.get();
        try {
            int firstByte = in.read();
            if (firstByte == -1) {
                return null;
            }
            int length = readRawVarint32(firstByte, in);
            if (length < 0) {
                throw ProtoException.negativeSize();
            }
            if (length > limits.maxMessageSize) {
                throw new ProtoException("message exceeds max size " + limits.maxMessageSize);
            }
            if (length == 0) {
                return readFrom(EMPTY_BYTES, 0, 0, codec, limits);
            }
            byte[] data = in.readNBytes(length);
            if (data.length < length) {
                throw ProtoException.truncated(length);
            }
            return readFrom(data, 0, data.length, codec, limits);
        } catch (IOException e) {
            throw new ProtoException("failed to read delimited protobuf message", e);
        }
    }

    /**
     * Packs {@code message} as {@code google.protobuf.Any}.
     * {@code type_url} is {@code type.googleapis.com/} plus {@link ProtoCodec#protoFullName()}.
     *
     * @param message entity to pack
     * @return Any envelope
     */
    public static ProtoAny pack(Object message) {
        return pack(message, ProtoAny.TYPE_URL_PREFIX);
    }

    /**
     * Packs {@code message} as {@code google.protobuf.Any} using {@code codec} directly without
     * {@link CodecLookup}.
     *
     * @param message entity to pack
     * @param codec   codec to use
     * @return Any envelope
     */
    public static <T> ProtoAny pack(T message, ProtoCodec<T> codec) {
        return pack(message, ProtoAny.TYPE_URL_PREFIX, codec);
    }

    /**
     * @param message       entity to pack
     * @param typeUrlPrefix prefix such as {@code type.googleapis.com}; a trailing {@code /} is optional
     * @return Any envelope
     */
    @SuppressWarnings("unchecked")
    public static ProtoAny pack(Object message, String typeUrlPrefix) {
        Objects.requireNonNull(message, "message");
        Objects.requireNonNull(typeUrlPrefix, "typeUrlPrefix");
        return pack(message, typeUrlPrefix, CodecLookup.get((Class<Object>) message.getClass()));
    }

    /**
     * Packs {@code message} as {@code google.protobuf.Any} with {@code typeUrlPrefix} using
     * {@code codec} directly without {@link CodecLookup}.
     *
     * @param message       entity to pack
     * @param typeUrlPrefix prefix such as {@code type.googleapis.com}; a trailing {@code /} is optional
     * @param codec         codec to use
     * @return Any envelope
     */
    public static <T> ProtoAny pack(T message, String typeUrlPrefix, ProtoCodec<T> codec) {
        Objects.requireNonNull(message, "message");
        Objects.requireNonNull(typeUrlPrefix, "typeUrlPrefix");
        Objects.requireNonNull(codec, "codec");
        return new ProtoAny(
            ProtoAny.typeUrl(typeUrlPrefix, codec.protoFullName()),
            toBytes(message, codec));
    }

    /**
     * @param any  packed Any
     * @param type expected entity class
     * @return unpacked instance
     * @throws ProtoException if {@code any} is not {@code type}
     */
    public static <T> T unpack(ProtoAny any, Class<T> type) {
        Objects.requireNonNull(any, "any");
        return unpack(any, CodecLookup.get(type));
    }

    /**
     * Unpacks {@code any} using {@code codec} directly without {@link CodecLookup}.
     *
     * @param any   packed Any
     * @param codec codec whose {@link ProtoCodec#protoFullName()} must match this Any
     * @return unpacked instance
     * @throws ProtoException if {@code any} does not match {@code codec}
     */
    public static <T> T unpack(ProtoAny any, ProtoCodec<T> codec) {
        Objects.requireNonNull(any, "any");
        Limits limits = LIMITS.get();
        return any.unpack(codec, limits.maxMessageSize, limits.maxDepth);
    }

    /**
     * @param any  packed Any
     * @param type candidate entity class
     * @return {@code true} if {@code any}'s type URL names {@code type}
     */
    public static boolean is(ProtoAny any, Class<?> type) {
        Objects.requireNonNull(any, "any");
        return is(any, CodecLookup.get(type));
    }

    /**
     * @param any   packed Any
     * @param codec candidate codec
     * @return {@code true} if {@code any}'s type URL names {@code codec}'s proto full name
     */
    public static boolean is(ProtoAny any, ProtoCodec<?> codec) {
        Objects.requireNonNull(any, "any");
        return any.is(codec);
    }

    static byte[] readBounded(InputStream in, int max) throws IOException {
        if (max == Integer.MAX_VALUE) {
            return in.readAllBytes();
        }
        byte[] buf = in.readNBytes(max + 1);
        if (buf.length > max) {
            throw new ProtoException("input exceeds max message size " + max);
        }
        return buf;
    }

    private static <T> T readFrom(byte[] data, int offset, int length, ProtoCodec<T> codec, Limits limits) {
        ProtoReader reader = ProtoReader.of(data, offset, length, limits.maxMessageSize, limits.maxDepth);
        return codec.readFrom(reader);
    }

    private static void writeRawVarint32(OutputStream out, int value) throws IOException {
        if ((value & ~0x7F) == 0) {
            out.write(value);
            return;
        }
        byte[] header = new byte[5];
        int i = 0;
        while ((value & ~0x7F) != 0) {
            header[i++] = (byte) (value | 0x80);
            value >>>= 7;
        }
        header[i++] = (byte) value;
        out.write(header, 0, i);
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
