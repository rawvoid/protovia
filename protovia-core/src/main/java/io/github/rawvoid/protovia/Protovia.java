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

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.util.Objects;

/**
 * Convenience static facade for Protobuf serialization of {@code @ProtoMessage} entities using
 * {@code Class<T>} codec lookup via {@link CodecLookup}. Each operation applies the resolved
 * codec's {@link ProtoCodec#limits()} ({@link ProtoLimits#DEFAULT} for all built-in and generated
 * codecs, or custom limits when configured on a fallback codec registered via
 * {@link #register(Class, ProtoCodec)}).
 *
 * <p>Methods taking an entity instance (encoding and {@code mergeFrom}) look up codecs by exact
 * runtime class ({@code getClass()}). Dynamic proxy subclasses (e.g. Spring, Hibernate, Mockito)
 * should be unwrapped first or handled directly via the generated {@code XxxProtoCodec.INSTANCE}.
 *
 * <p>For zero-reflection static dispatch (recommended for GraalVM Native Image) or isolated
 * per-trust-domain safety limits, invoke the methods directly on the generated codec
 * (e.g. {@code UserProtoCodec.INSTANCE.toBytes(user)} or
 * {@code UserProtoCodec.INSTANCE.withLimits(1024 * 1024, 32).fromBytes(data)}).
 *
 * @author Rawvoid
 */
public final class Protovia {

    private Protovia() {
    }

    /**
     * @param type entity class
     * @return codec for {@code type} (built-in, generated, or custom fallback via {@link #register(Class, ProtoCodec)})
     */
    public static <T> ProtoCodec<T> codec(Class<T> type) {
        return CodecLookup.get(type);
    }

    /**
     * Registers a fallback codec for an unannotated third-party {@code type} that has no built-in
     * or compile-time generated codec. Rejects overriding built-in or generated codecs so top-level
     * and statically dispatched nested calls never diverge.
     *
     * @param type  entity class
     * @param codec codec to register
     * @throws IllegalArgumentException if {@code codec.type()} does not match {@code type}, or if
     *                                  {@code type} already has a built-in or generated codec
     */
    public static <T> void register(Class<T> type, ProtoCodec<T> codec) {
        CodecLookup.register(type, codec);
    }

    /**
     * Removes a custom fallback codec registered via {@link #register(Class, ProtoCodec)}.
     *
     * @param type entity class
     * @return {@code true} if a custom codec was present and removed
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
        return CodecLookup.get((Class<Object>) message.getClass()).computeSize(message);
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
        return CodecLookup.get((Class<Object>) message.getClass()).toBytes(message);
    }

    /**
     * @param data complete message bytes
     * @param type entity class
     * @return decoded instance
     */
    public static <T> T fromBytes(byte[] data, Class<T> type) {
        Objects.requireNonNull(data, "data");
        Objects.requireNonNull(type, "type");
        return CodecLookup.get(type).fromBytes(data);
    }

    /**
     * @param data   buffer holding the message
     * @param offset start index in {@code data}
     * @param length number of bytes to parse
     * @param type   entity class
     * @return decoded instance
     */
    public static <T> T fromBytes(byte[] data, int offset, int length, Class<T> type) {
        Objects.requireNonNull(data, "data");
        Objects.requireNonNull(type, "type");
        return CodecLookup.get(type).fromBytes(data, offset, length);
    }

    /**
     * Decodes one message from the remaining bytes {@code [buffer.position(), buffer.limit())}
     * without mutating {@code buffer}'s position or limit. Heap-backed buffers are decoded
     * zero-copy; direct and read-only buffers are bounds-checked against the resolved codec's
     * {@link ProtoCodec#limits()}{@code .maxMessageSize()} ({@link ProtoLimits#DEFAULT_MAX_MESSAGE_SIZE}
     * for built-in and generated codecs) before copying.
     *
     * @param buffer source byte buffer
     * @param type   entity class
     * @return decoded instance
     */
    public static <T> T fromByteBuffer(ByteBuffer buffer, Class<T> type) {
        Objects.requireNonNull(buffer, "buffer");
        Objects.requireNonNull(type, "type");
        return CodecLookup.get(type).fromByteBuffer(buffer);
    }

    /**
     * Merges wire bytes into {@code existing} according to proto3 merge semantics
     * (scalars overwrite, repeated fields append, nested messages merge).
     * Mutable POJOs are updated in place and returned; records and immutable classes
     * return a new merged instance.
     *
     * @param data     complete message bytes to merge
     * @param existing existing entity instance to merge into
     * @return merged instance (may be {@code existing} or a new object)
     */
    @SuppressWarnings("unchecked")
    public static <T> T mergeFrom(byte[] data, T existing) {
        Objects.requireNonNull(data, "data");
        Objects.requireNonNull(existing, "existing");
        return CodecLookup.get((Class<T>) existing.getClass()).mergeFrom(data, existing);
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
        Objects.requireNonNull(data, "data");
        Objects.requireNonNull(existing, "existing");
        return CodecLookup.get((Class<T>) existing.getClass()).mergeFrom(data, offset, length, existing);
    }

    /**
     * Merges one message from {@code [buffer.position(), buffer.limit())} into {@code existing}
     * without mutating {@code buffer}'s position or limit. Heap-backed buffers are decoded
     * zero-copy; direct and read-only buffers are bounds-checked against the resolved codec's
     * {@link ProtoCodec#limits()}{@code .maxMessageSize()} ({@link ProtoLimits#DEFAULT_MAX_MESSAGE_SIZE}
     * for built-in and generated codecs) before copying.
     *
     * @param buffer   source byte buffer
     * @param existing existing entity instance to merge into
     * @return merged instance (may be {@code existing} or a new object)
     */
    @SuppressWarnings("unchecked")
    public static <T> T mergeFrom(ByteBuffer buffer, T existing) {
        Objects.requireNonNull(buffer, "buffer");
        Objects.requireNonNull(existing, "existing");
        return CodecLookup.get((Class<T>) existing.getClass()).mergeFrom(buffer, existing);
    }

    /**
     * Merges the remainder of {@code in} (capped at the resolved codec's
     * {@link ProtoCodec#limits()}{@code .maxMessageSize()}, {@link ProtoLimits#DEFAULT_MAX_MESSAGE_SIZE}
     * for built-in and generated codecs) into {@code existing}. Validates arguments before reading from {@code in}.
     *
     * @param in       source stream
     * @param existing existing entity instance to merge into
     * @return merged instance (may be {@code existing} or a new object)
     * @throws IOException if reading from {@code in} fails
     */
    @SuppressWarnings("unchecked")
    public static <T> T mergeFrom(InputStream in, T existing) throws IOException {
        Objects.requireNonNull(in, "in");
        Objects.requireNonNull(existing, "existing");
        return CodecLookup.get((Class<T>) existing.getClass()).mergeFrom(in, existing);
    }

    /**
     * Writes one message as {@link #toBytes(Object)} to {@code out} with no length prefix.
     *
     * @param out     destination stream
     * @param message entity to encode
     * @throws IOException if writing to {@code out} fails
     */
    @SuppressWarnings("unchecked")
    public static void write(OutputStream out, Object message) throws IOException {
        Objects.requireNonNull(out, "out");
        Objects.requireNonNull(message, "message");
        CodecLookup.get((Class<Object>) message.getClass()).write(out, message);
    }

    /**
     * Reads the remainder of {@code in} (capped at the resolved codec's
     * {@link ProtoCodec#limits()}{@code .maxMessageSize()}, {@link ProtoLimits#DEFAULT_MAX_MESSAGE_SIZE}
     * for built-in and generated codecs) as one message.
     *
     * @param in   source stream
     * @param type entity class
     * @return decoded instance
     * @throws IOException if reading from {@code in} fails
     */
    public static <T> T read(InputStream in, Class<T> type) throws IOException {
        Objects.requireNonNull(in, "in");
        Objects.requireNonNull(type, "type");
        return CodecLookup.get(type).read(in);
    }

    /**
     * Writes a varint32 byte length prefix followed by the encoded message bytes to {@code out},
     * matching official protobuf {@code writeDelimitedTo}.
     *
     * @param out     destination stream
     * @param message entity to encode
     * @throws IOException if writing to {@code out} fails
     */
    @SuppressWarnings("unchecked")
    public static void writeDelimited(OutputStream out, Object message) throws IOException {
        Objects.requireNonNull(out, "out");
        Objects.requireNonNull(message, "message");
        CodecLookup.get((Class<Object>) message.getClass()).writeDelimited(out, message);
    }

    /**
     * Reads one varint32 length-delimited message from {@code in}, matching official protobuf
     * {@code parseDelimitedFrom}. Returns {@code null} on clean EOF before any header byte is read.
     *
     * @param in   source stream
     * @param type entity class
     * @return decoded instance, or {@code null} on clean EOF
     * @throws IOException if reading from {@code in} fails
     */
    public static <T> T readDelimited(InputStream in, Class<T> type) throws IOException {
        Objects.requireNonNull(in, "in");
        Objects.requireNonNull(type, "type");
        return CodecLookup.get(type).readDelimited(in);
    }

    /**
     * Packs {@code message} as {@code google.protobuf.Any}.
     * {@code type_url} is {@link ProtoAny#TYPE_URL_PREFIX}{@code /} plus {@link ProtoCodec#protoFullName()}.
     *
     * @param message entity to pack
     * @return Any envelope
     */
    @SuppressWarnings("unchecked")
    public static ProtoAny pack(Object message) {
        Objects.requireNonNull(message, "message");
        return CodecLookup.get((Class<Object>) message.getClass()).pack(message);
    }

    /**
     * Packs {@code message} as {@code google.protobuf.Any} with {@code typeUrlPrefix}.
     *
     * @param message       entity to pack
     * @param typeUrlPrefix prefix such as {@code type.googleapis.com}; a trailing {@code /} is optional
     * @return Any envelope
     */
    @SuppressWarnings("unchecked")
    public static ProtoAny pack(Object message, String typeUrlPrefix) {
        Objects.requireNonNull(message, "message");
        Objects.requireNonNull(typeUrlPrefix, "typeUrlPrefix");
        return CodecLookup.get((Class<Object>) message.getClass()).pack(message, typeUrlPrefix);
    }

    /**
     * @param any  packed Any
     * @param type expected entity class
     * @return unpacked instance
     * @throws ProtoException if {@code any} is not {@code type}
     */
    public static <T> T unpack(ProtoAny any, Class<T> type) {
        Objects.requireNonNull(any, "any");
        Objects.requireNonNull(type, "type");
        return CodecLookup.get(type).unpack(any);
    }
}
