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

import io.github.rawvoid.protovia.json.io.JsonReader;
import io.github.rawvoid.protovia.json.io.JsonWriter;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.util.Objects;

/**
 * Stateless, thread-safe Proto3 JSON codec for one message type.
 * Implementations are generated at compile time; they may also be written by hand for
 * unannotated third-party types or tests.
 *
 * <p>Calling high-level methods directly on generated codecs (e.g.
 * {@code UserJsonCodec.INSTANCE.toJson(user)}) bypasses reflective lookup completely and
 * enables full tree-shaking under GraalVM Native Image. Use {@link #withOptions(JsonOptions)}
 * to apply isolated per-caller formatting, compatibility, registry, and safety-limit settings.
 *
 * <p>All option and high-level encode/decode/stream methods are {@code final} so
 * {@link #withOptions(JsonOptions)} cannot be bypassed by subclass overrides. Hand-written
 * subclasses only implement the core JSON and metadata hooks ({@link #type()},
 * {@link #writeTo(JsonWriter, Object)}, {@link #readFrom(JsonReader)}, and optionally
 * {@link #protoFullName()} and {@link #hasSpecialJsonMapping()}).
 *
 * @param <T> entity type this codec reads and writes
 * @author Rawvoid
 */
public abstract class JsonCodec<T> {

    private final JsonOptions options;

    /**
     * Constructs a codec using {@link JsonOptions#DEFAULT}.
     */
    protected JsonCodec() {
        this(JsonOptions.DEFAULT);
    }

    /**
     * Constructs a codec using {@code options}.
     *
     * @param options non-null options for top-level operations
     */
    protected JsonCodec(JsonOptions options) {
        this.options = Objects.requireNonNull(options, "options");
    }

    /**
     * @return the Java type this codec handles
     */
    public abstract Class<T> type();

    /**
     * Protobuf full name ({@code package.Message}) used by {@code google.protobuf.Any}
     * {@code @type} URLs. Generated codecs use {@code @ProtoMessage(packageName, name)}, defaulting
     * {@code packageName} to the Java package; well-known types return {@code google.protobuf.*}.
     * Hand-written codecs default to {@code <javaPackage>.<simpleName>} (or {@code <simpleName>}
     * in the unnamed package).
     *
     * @return protobuf full name
     */
    public String protoFullName() {
        Class<T> t = Objects.requireNonNull(type(), "type()");
        String pkg = t.getPackageName();
        return pkg.isEmpty() ? t.getSimpleName() : pkg + "." + t.getSimpleName();
    }

    /**
     * Writes {@code value} as a Proto3 JSON value to {@code writer}.
     *
     * @param writer destination
     * @param value  message to encode; must not be {@code null}
     */
    public abstract void writeTo(JsonWriter writer, T value);

    /**
     * Reads one non-null Proto3 JSON value from {@code reader}.
     * Top-level JSON {@code null} must be rejected.
     *
     * @param reader source positioned at the value to decode
     * @return decoded instance (never {@code null})
     */
    public abstract T readFrom(JsonReader reader);

    /**
     * Returns whether this type uses a special Proto3 JSON mapping (for example {@code Timestamp},
     * {@code Duration}, {@code Any}, or wrapper types) that wraps payloads in a {@code "value"}
     * property when embedded inside {@code google.protobuf.Any}.
     *
     * @return {@code true} if this codec has a special Proto3 JSON mapping
     */
    public boolean hasSpecialJsonMapping() {
        return false;
    }

    /**
     * Returns an O(1) initial UTF-8 buffer capacity hint for encoding {@code value}.
     * High-level encoding operations clamp the returned value to {@code [64, 262144]}.
     *
     * <p>The default implementation delegates to {@link #estimateJsonSize(Object, int)} with
     * depth {@code 0}. Compile-time generated codecs override {@link #estimateJsonSize(Object, int)}
     * with a lightweight bounded estimate based on field lengths, collection sizes, and nested
     * messages.
     *
     * @param value message to encode; must not be {@code null}
     * @return estimated encoded UTF-8 byte length (hint only; need not be exact)
     */
    protected int estimateJsonSize(T value) {
        return estimateJsonSize(value, 0);
    }

    /**
     * Returns an initial UTF-8 buffer capacity hint for encoding {@code value} at nesting
     * {@code depth}.
     *
     * <p>The default implementation returns {@code 256}. Compile-time generated codecs override
     * this method with a bounded estimate based on field lengths, collection sizes, and nested
     * messages.
     *
     * @param value message to encode; must not be {@code null}
     * @param depth current nesting depth ({@code 0} at top level)
     * @return estimated encoded UTF-8 byte length (hint only; need not be exact)
     */
    protected int estimateJsonSize(T value, int depth) {
        return 256;
    }

    /**
     * Delegates to {@code codec.estimateJsonSize(value, depth)} without receiver-type restrictions
     * across packages for compile-time generated nested size estimation.
     *
     * @param codec target message codec
     * @param value non-null message instance
     * @param depth current nesting depth
     * @param <U>   message type
     * @return estimated encoded UTF-8 byte length
     * @implNote Generated-code SPI used by {@code XxxJsonCodec} subclasses.
     */
    protected static <U> int estimateNestedJsonSize(JsonCodec<U> codec, U value, int depth) {
        return codec.estimateJsonSize(value, depth);
    }

    /**
     * @return non-null options applied by high-level methods on this codec
     */
    public final JsonOptions options() {
        return options;
    }

    /**
     * Returns a view of this codec applying {@code options} on top-level operations.
     * Returns {@code this} if {@code options} equals {@link #options()}, and unwraps back to the
     * underlying codec without nesting when reset to its original options.
     *
     * @param options non-null options to apply
     * @return codec enforcing {@code options}
     */
    public final JsonCodec<T> withOptions(JsonOptions options) {
        Objects.requireNonNull(options, "options");
        if (this.options.equals(options)) {
            return this;
        }
        JsonCodec<T> root = this instanceof ConfiguredJsonCodec<T> c ? c.delegate() : this;
        if (root.options.equals(options)) {
            return root;
        }
        return new ConfiguredJsonCodec<>(root, options);
    }

    /**
     * Encodes {@code value} to a Proto3 JSON string using {@link #options()}.
     *
     * @param value entity to encode
     * @return JSON text
     */
    public final String toJson(T value) {
        return JsonCodecOperations.toJson(this, value);
    }

    /**
     * Encodes {@code value} to UTF-8 Proto3 JSON bytes using {@link #options()}.
     *
     * @param value entity to encode
     * @return UTF-8 JSON bytes
     */
    public final byte[] toUtf8Bytes(T value) {
        return JsonCodecOperations.toUtf8Bytes(this, value);
    }

    /**
     * Writes {@code value} as UTF-8 Proto3 JSON directly to {@code out} using {@link #options()}.
     *
     * @param out   destination stream
     * @param value entity to encode
     * @throws IOException if writing to {@code out} fails
     */
    public final void write(OutputStream out, T value) throws IOException {
        JsonCodecOperations.write(this, out, value);
    }

    /**
     * Decodes a message from a Proto3 JSON string using {@link #options()}.
     *
     * @param json JSON text
     * @return decoded instance
     */
    public final T fromJson(String json) {
        return JsonCodecOperations.fromJson(this, json);
    }

    /**
     * Decodes a message from UTF-8 Proto3 JSON bytes using {@link #options()}.
     *
     * @param utf8 complete UTF-8 JSON bytes
     * @return decoded instance
     */
    public final T fromUtf8Bytes(byte[] utf8) {
        return JsonCodecOperations.fromUtf8Bytes(this, utf8);
    }

    /**
     * Decodes a message from {@code utf8[offset..offset+length)} using {@link #options()}.
     *
     * @param utf8   buffer holding UTF-8 JSON bytes
     * @param offset start index in {@code utf8}
     * @param length number of bytes to parse
     * @return decoded instance
     */
    public final T fromUtf8Bytes(byte[] utf8, int offset, int length) {
        return JsonCodecOperations.fromUtf8Bytes(this, utf8, offset, length);
    }

    /**
     * Decodes one message from the remaining UTF-8 bytes {@code [utf8.position(), utf8.limit())}
     * without mutating {@code utf8}'s position or limit. Heap-backed buffers are decoded zero-copy;
     * direct and read-only buffers are bounds-checked against
     * {@link #options()}{@code .limits().maxMessageSize()} before copying.
     *
     * @param utf8 source byte buffer
     * @return decoded instance
     */
    public final T fromByteBuffer(ByteBuffer utf8) {
        return JsonCodecOperations.fromByteBuffer(this, utf8);
    }

    /**
     * Reads the remainder of {@code in} (capped at
     * {@link #options()}{@code .limits().maxMessageSize()}) as one UTF-8 Proto3 JSON message.
     *
     * @param in source stream
     * @return decoded instance
     * @throws IOException if reading from {@code in} fails
     */
    public final T read(InputStream in) throws IOException {
        return JsonCodecOperations.read(this, in);
    }
}
