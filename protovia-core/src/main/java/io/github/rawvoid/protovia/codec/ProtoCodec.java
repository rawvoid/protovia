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
import io.github.rawvoid.protovia.ProtoLimits;
import io.github.rawvoid.protovia.wire.ProtoReader;
import io.github.rawvoid.protovia.wire.ProtoWriter;
import io.github.rawvoid.protovia.wire.SizeCache;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.util.Objects;

/**
 * Stateless, thread-safe binary codec for one message type.
 * Implementations are generated at compile time; they may also be written by hand for
 * unannotated third-party types or tests.
 *
 * <p>Calling high-level methods directly on generated codecs (e.g.
 * {@code UserProtoCodec.INSTANCE.toBytes(user)}) bypasses reflective lookup completely and
 * enables full tree-shaking under GraalVM Native Image. Use {@link #withLimits(ProtoLimits)}
 * or {@link #withLimits(int, int)} to apply isolated per-trust-domain safety limits.
 *
 * <p>Custom implementations should only implement or override the low-level wire, metadata, and
 * limits hooks ({@link #type()}, {@link #protoFullName()}, {@link #computeSize(Object)},
 * {@link #computeSize(Object, SizeCache)}, {@link #needsSizeCache()},
 * {@link #writeTo(ProtoWriter, Object)}, {@link #readFrom(ProtoReader)},
 * {@link #mergeFrom(ProtoReader, Object)}, {@link #limits()}, and
 * {@link #withLimits(ProtoLimits)}). Do not override the high-level encode/decode/pack/unpack
 * {@code default} convenience methods, which {@link #withLimits(ProtoLimits)} relies on to
 * enforce limits.
 *
 * @param <T> entity type this codec reads and writes
 * @author Rawvoid
 */
public interface ProtoCodec<T> {

    /**
     * @return the Java type this codec handles
     */
    Class<T> type();

    /**
     * Protobuf full name ({@code package.Message}) used by Any {@code type_url}.
     * Generated codecs use {@code @ProtoMessage(packageName, name)}, defaulting
     * {@code packageName} to the Java package; well-known types return
     * {@code google.protobuf.*}. Hand-written codecs default to
     * {@code <javaPackage>.<simpleName>} (or {@code <simpleName>} in the unnamed package).
     *
     * @return protobuf full name
     */
    default String protoFullName() {
        Class<T> t = Objects.requireNonNull(type(), "type()");
        String pkg = t.getPackageName();
        return pkg.isEmpty() ? t.getSimpleName() : pkg + "." + t.getSimpleName();
    }

    /**
     * @param value message to measure; must not be {@code null}
     * @return encoded size in bytes, excluding any outer length prefix
     */
    int computeSize(T value);

    /**
     * Computes the serialized size and records nested / packed / map-entry lengths in {@code cache}.
     * Hand-written codecs may ignore the cache; generated codecs fill it so {@link #writeTo}
     * does not walk the tree again.
     *
     * @param value message to measure
     * @param cache pre-order size table filled by generated codecs
     * @return encoded size in bytes
     */
    default int computeSize(T value, SizeCache cache) {
        return computeSize(value);
    }

    /**
     * Whether top-level serialization should allocate a {@link SizeCache} when encoding this type.
     * Generated codecs for flat messages (no nested messages, maps, packed repeated fields, or
     * non-empty-message oneofs) and flat well-known codecs return {@code false} so
     * {@link #toBytes(Object)} skips allocating a {@link SizeCache} and passes {@link SizeCache#NOOP}.
     *
     * @return {@code true} if top-level encoding should allocate a {@link SizeCache}
     */
    default boolean needsSizeCache() {
        return true;
    }

    /**
     * Writes {@code value} at the current writer position (no outer length prefix).
     *
     * @param writer destination
     * @param value  message to encode
     */
    void writeTo(ProtoWriter writer, T value);

    /**
     * Reads one message from {@code reader} up to the current limit.
     *
     * @param reader source positioned at the first field tag
     * @return a new instance
     */
    T readFrom(ProtoReader reader);

    /**
     * Merges one wire message into {@code existing} (proto3: scalars overwrite, repeated append,
     * nested messages merge). Generated and built-in well-known codecs always override this method.
     * Hand-written codecs that do not implement merging throw {@link UnsupportedOperationException}.
     *
     * @param reader   source positioned at the first field tag
     * @param existing value to merge into; may be {@code null}
     * @return the merged instance (may be {@code existing} or a new object)
     */
    default T mergeFrom(ProtoReader reader, T existing) {
        throw new UnsupportedOperationException(getClass().getName() + " does not implement mergeFrom");
    }

    /**
     * @return safety limits applied by high-level methods on this codec
     */
    default ProtoLimits limits() {
        return ProtoLimits.DEFAULT;
    }

    /**
     * Returns a view of this codec applying the specified safety limits on top-level operations.
     * Nested messages decoded via {@link ProtoReader#readMessage(ProtoCodec)} automatically inherit
     * the outer reader's limits and depth.
     *
     * @param maxMessageSize positive byte cap
     * @param maxDepth       positive nesting depth cap
     * @return codec enforcing the given limits
     */
    default ProtoCodec<T> withLimits(int maxMessageSize, int maxDepth) {
        return withLimits(ProtoLimits.of(maxMessageSize, maxDepth));
    }

    /**
     * Returns a view of this codec applying {@code limits} on top-level operations.
     * Returns {@code this} if {@code limits} equals {@link #limits()}.
     *
     * @param limits safety limits to enforce
     * @return codec enforcing {@code limits}
     */
    default ProtoCodec<T> withLimits(ProtoLimits limits) {
        Objects.requireNonNull(limits, "limits");
        ProtoLimits current = Objects.requireNonNull(limits(), "limits()");
        if (current.equals(limits)) {
            return this;
        }
        return new BoundedProtoCodec<>(this, limits);
    }

    /**
     * Encodes {@code value} to proto3 bytes using an exact-size buffer.
     * Enforces {@link #limits()}{@code .maxMessageSize()}.
     *
     * @param value entity to encode
     * @return wire bytes
     */
    default byte[] toBytes(T value) {
        return CodecOperations.toBytes(this, value);
    }

    /**
     * Decodes a message from {@code data} using {@link #limits()}.
     *
     * @param data complete message bytes
     * @return decoded instance
     */
    default T fromBytes(byte[] data) {
        return CodecOperations.fromBytes(this, data);
    }

    /**
     * Decodes a message from {@code data[offset..offset+length)} using {@link #limits()}.
     *
     * @param data   buffer holding the message
     * @param offset start index in {@code data}
     * @param length number of bytes to parse
     * @return decoded instance
     */
    default T fromBytes(byte[] data, int offset, int length) {
        return CodecOperations.fromBytes(this, data, offset, length);
    }

    /**
     * Decodes one message from the remaining bytes {@code [buffer.position(), buffer.limit())}
     * without mutating {@code buffer}'s position or limit. Heap-backed buffers are decoded
     * zero-copy; direct and read-only buffers are bounds-checked against
     * {@link #limits()}{@code .maxMessageSize()} before copying.
     *
     * @param buffer source byte buffer
     * @return decoded instance
     */
    default T fromByteBuffer(ByteBuffer buffer) {
        return CodecOperations.fromByteBuffer(this, buffer);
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
    default T mergeFrom(byte[] data, T existing) {
        return CodecOperations.mergeFrom(this, data, existing);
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
    default T mergeFrom(byte[] data, int offset, int length, T existing) {
        return CodecOperations.mergeFrom(this, data, offset, length, existing);
    }

    /**
     * Merges one message from {@code [buffer.position(), buffer.limit())} into {@code existing}
     * without mutating {@code buffer}'s position or limit. Heap-backed buffers are decoded
     * zero-copy; direct and read-only buffers are bounds-checked against
     * {@link #limits()}{@code .maxMessageSize()} before copying.
     *
     * @param buffer   source byte buffer
     * @param existing existing entity instance to merge into
     * @return merged instance (may be {@code existing} or a new object)
     */
    default T mergeFrom(ByteBuffer buffer, T existing) {
        return CodecOperations.mergeFrom(this, buffer, existing);
    }

    /**
     * Merges the remainder of {@code in} (capped at {@link #limits()}{@code .maxMessageSize()})
     * into {@code existing}. Validates arguments before reading from {@code in}.
     *
     * @param in       source stream
     * @param existing existing entity instance to merge into
     * @return merged instance (may be {@code existing} or a new object)
     * @throws IOException if reading from {@code in} fails
     */
    default T mergeFrom(InputStream in, T existing) throws IOException {
        return CodecOperations.mergeFrom(this, in, existing);
    }

    /**
     * Writes one message as {@link #toBytes(Object)} to {@code out} with no length prefix.
     *
     * @param out   destination stream
     * @param value entity to encode
     * @throws IOException if writing to {@code out} fails
     */
    default void write(OutputStream out, T value) throws IOException {
        CodecOperations.write(this, out, value);
    }

    /**
     * Reads the remainder of {@code in} (capped at {@link #limits()}{@code .maxMessageSize()})
     * as one message.
     *
     * @param in source stream
     * @return decoded instance
     * @throws IOException if reading from {@code in} fails
     */
    default T read(InputStream in) throws IOException {
        return CodecOperations.read(this, in);
    }

    /**
     * Writes a varint32 byte length prefix followed by the encoded message bytes to {@code out},
     * matching official protobuf {@code writeDelimitedTo}. Respects {@link #limits()}.
     *
     * @param out   destination stream
     * @param value entity to encode
     * @throws IOException if writing to {@code out} fails
     */
    default void writeDelimited(OutputStream out, T value) throws IOException {
        CodecOperations.writeDelimited(this, out, value);
    }

    /**
     * Reads one varint32 length-delimited message from {@code in}, matching official protobuf
     * {@code parseDelimitedFrom}. Returns {@code null} on clean EOF before any header byte is read.
     *
     * @param in source stream
     * @return decoded instance, or {@code null} on clean EOF
     * @throws IOException if reading from {@code in} fails
     */
    default T readDelimited(InputStream in) throws IOException {
        return CodecOperations.readDelimited(this, in);
    }

    /**
     * Packs {@code value} as {@code google.protobuf.Any}.
     * {@code type_url} is {@link ProtoAny#TYPE_URL_PREFIX}{@code /} plus {@link #protoFullName()}.
     *
     * @param value entity to pack
     * @return Any envelope
     */
    default ProtoAny pack(T value) {
        return CodecOperations.pack(this, value, ProtoAny.TYPE_URL_PREFIX);
    }

    /**
     * Packs {@code value} as {@code google.protobuf.Any} with {@code typeUrlPrefix}.
     *
     * @param value         entity to pack
     * @param typeUrlPrefix prefix such as {@code type.googleapis.com}; a trailing {@code /} is optional
     * @return Any envelope
     */
    default ProtoAny pack(T value, String typeUrlPrefix) {
        return CodecOperations.pack(this, value, typeUrlPrefix);
    }

    /**
     * Unpacks {@code any} using this codec and {@link #limits()}.
     *
     * @param any packed Any
     * @return unpacked instance
     * @throws io.github.rawvoid.protovia.ProtoException if {@code any} does not match this codec
     */
    default T unpack(ProtoAny any) {
        return CodecOperations.unpack(this, any);
    }
}
