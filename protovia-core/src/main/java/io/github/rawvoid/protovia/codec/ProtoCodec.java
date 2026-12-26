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
 * <p>All safety-limit and high-level encode/decode/stream/Any methods are {@code final} so
 * {@link #withLimits(ProtoLimits)} cannot be bypassed by subclass overrides. Hand-written
 * subclasses only implement the core wire and metadata hooks ({@link #type()},
 * {@link #computeSize(Object)}, {@link #writeTo(ProtoWriter, Object)},
 * {@link #readFrom(ProtoReader)}, and optionally {@link #protoFullName()} and
 * {@link #mergeFrom(ProtoReader, Object)}).
 *
 * @param <T> entity type this codec reads and writes
 * @author Rawvoid
 */
public abstract class ProtoCodec<T> {

    private final ProtoLimits limits;

    /**
     * Constructs a codec enforcing {@link ProtoLimits#DEFAULT}.
     */
    protected ProtoCodec() {
        this(ProtoLimits.DEFAULT);
    }

    /**
     * Constructs a codec enforcing {@code limits}.
     *
     * @param limits non-null safety limits for top-level operations
     */
    protected ProtoCodec(ProtoLimits limits) {
        this.limits = Objects.requireNonNull(limits, "limits");
    }

    /**
     * @return the Java type this codec handles
     */
    public abstract Class<T> type();

    /**
     * Protobuf full name ({@code package.Message}) used by Any {@code type_url}.
     * Generated codecs use {@code @ProtoMessage(packageName, name)}, defaulting
     * {@code packageName} to the Java package; well-known types return
     * {@code google.protobuf.*}. Hand-written codecs default to
     * {@code <javaPackage>.<simpleName>} (or {@code <simpleName>} in the unnamed package).
     *
     * @return protobuf full name
     */
    public String protoFullName() {
        Class<T> t = Objects.requireNonNull(type(), "type()");
        String pkg = t.getPackageName();
        return pkg.isEmpty() ? t.getSimpleName() : pkg + "." + t.getSimpleName();
    }

    /**
     * Computes the encoded size of {@code value} in bytes, excluding any outer length prefix.
     *
     * <p>Serialized messages exceeding {@link Integer#MAX_VALUE} bytes (~2 GiB) are not supported
     * and may overflow {@code int}; negative results are rejected during encoding with
     * {@link io.github.rawvoid.protovia.ProtoException.Kind#ENCODE_ERROR}.
     *
     * @param value message to measure; must not be {@code null}
     * @return encoded size in bytes, excluding any outer length prefix
     */
    public abstract int computeSize(T value);

    /**
     * Writes {@code value} at the current writer position (no outer length prefix).
     *
     * @param writer destination
     * @param value  message to encode
     */
    public abstract void writeTo(ProtoWriter writer, T value);

    /**
     * Reads one message from {@code reader} up to the current limit.
     *
     * @param reader source positioned at the first field tag
     * @return a new instance
     */
    public abstract T readFrom(ProtoReader reader);

    /**
     * Merges one wire message into {@code existing} (proto3: scalars overwrite, repeated append,
     * nested messages merge). Generated and built-in well-known codecs always override this method.
     * Hand-written codecs that do not implement merging throw {@link UnsupportedOperationException}.
     *
     * @param reader   source positioned at the first field tag
     * @param existing value to merge into; may be {@code null}
     * @return the merged instance (may be {@code existing} or a new object)
     */
    public T mergeFrom(ProtoReader reader, T existing) {
        throw new UnsupportedOperationException(getClass().getName() + " does not implement mergeFrom");
    }

    /**
     * @return non-null safety limits applied by high-level methods on this codec
     */
    public final ProtoLimits limits() {
        return limits;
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
    public final ProtoCodec<T> withLimits(int maxMessageSize, int maxDepth) {
        return withLimits(ProtoLimits.of(maxMessageSize, maxDepth));
    }

    /**
     * Returns a view of this codec applying {@code limits} on top-level operations.
     * Returns {@code this} if {@code limits} equals {@link #limits()}, and unwraps back to the
     * underlying codec without nesting when reset to its original limits.
     *
     * @param limits safety limits to enforce
     * @return codec enforcing {@code limits}
     */
    public final ProtoCodec<T> withLimits(ProtoLimits limits) {
        Objects.requireNonNull(limits, "limits");
        if (this.limits.equals(limits)) {
            return this;
        }
        ProtoCodec<T> root = this instanceof BoundedProtoCodec<T> b ? b.delegate() : this;
        if (root.limits.equals(limits)) {
            return root;
        }
        return new BoundedProtoCodec<>(root, limits);
    }

    /**
     * Encodes {@code value} to proto3 bytes using an exact-size buffer.
     * Enforces {@link #limits()}{@code .maxMessageSize()}.
     *
     * @param value entity to encode
     * @return wire bytes
     */
    public final byte[] toBytes(T value) {
        return CodecOperations.toBytes(this, value);
    }

    /**
     * Decodes a message from {@code data} using {@link #limits()}.
     *
     * @param data complete message bytes
     * @return decoded instance
     */
    public final T fromBytes(byte[] data) {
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
    public final T fromBytes(byte[] data, int offset, int length) {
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
    public final T fromByteBuffer(ByteBuffer buffer) {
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
    public final T mergeFrom(byte[] data, T existing) {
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
    public final T mergeFrom(byte[] data, int offset, int length, T existing) {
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
    public final T mergeFrom(ByteBuffer buffer, T existing) {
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
    public final T mergeFrom(InputStream in, T existing) throws IOException {
        return CodecOperations.mergeFrom(this, in, existing);
    }

    /**
     * Writes one message as {@link #toBytes(Object)} to {@code out} with no length prefix.
     *
     * @param out   destination stream
     * @param value entity to encode
     * @throws IOException if writing to {@code out} fails
     */
    public final void write(OutputStream out, T value) throws IOException {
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
    public final T read(InputStream in) throws IOException {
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
    public final void writeDelimited(OutputStream out, T value) throws IOException {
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
    public final T readDelimited(InputStream in) throws IOException {
        return CodecOperations.readDelimited(this, in);
    }

    /**
     * Packs {@code value} as {@code google.protobuf.Any}.
     * {@code type_url} is {@link ProtoAny#TYPE_URL_PREFIX}{@code /} plus {@link #protoFullName()}.
     *
     * @param value entity to pack
     * @return Any envelope
     */
    public final ProtoAny pack(T value) {
        return CodecOperations.pack(this, value, ProtoAny.TYPE_URL_PREFIX);
    }

    /**
     * Packs {@code value} as {@code google.protobuf.Any} with {@code typeUrlPrefix}.
     *
     * @param value         entity to pack
     * @param typeUrlPrefix prefix such as {@code type.googleapis.com}; a trailing {@code /} is optional
     * @return Any envelope
     */
    public final ProtoAny pack(T value, String typeUrlPrefix) {
        return CodecOperations.pack(this, value, typeUrlPrefix);
    }

    /**
     * Unpacks {@code any} using this codec and {@link #limits()}.
     *
     * @param any packed Any
     * @return unpacked instance
     * @throws io.github.rawvoid.protovia.ProtoException if {@code any} does not match this codec
     */
    public final T unpack(ProtoAny any) {
        return CodecOperations.unpack(this, any);
    }
}
