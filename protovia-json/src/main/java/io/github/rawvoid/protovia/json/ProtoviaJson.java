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

import io.github.rawvoid.protovia.json.runtime.JsonCodecLookup;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.util.Objects;

/**
 * Convenience static facade for Proto3 JSON serialization of {@code @ProtoMessage} entities using
 * {@code Class<T>} codec lookup via {@link JsonCodecLookup}. Each operation applies the resolved
 * codec's {@link JsonCodec#options()} ({@link JsonOptions#DEFAULT} for all built-in and generated
 * codecs, or custom options when configured on a fallback codec registered via
 * {@link #register(Class, JsonCodec)}).
 *
 * <p>Methods taking an entity instance look up codecs by exact runtime class ({@code getClass()}).
 * Dynamic proxy subclasses (e.g. Spring, Hibernate, Mockito) should be unwrapped first or handled
 * directly via the generated {@code XxxJsonCodec.INSTANCE}.
 *
 * <p>For zero-reflection static dispatch (recommended for GraalVM Native Image) or isolated
 * per-caller {@link JsonOptions}, invoke the methods directly on the generated codec
 * (e.g. {@code UserJsonCodec.INSTANCE.toJson(user)} or
 * {@code UserJsonCodec.INSTANCE.withOptions(options).fromJson(json)}).
 *
 * @author Rawvoid
 */
public final class ProtoviaJson {

    private ProtoviaJson() {
    }

    /**
     * @param type entity class
     * @param <T>  entity type
     * @return codec for {@code type} (built-in, generated, or custom fallback via
     *     {@link #register(Class, JsonCodec)})
     */
    public static <T> JsonCodec<T> codec(Class<T> type) {
        return JsonCodecLookup.get(type);
    }

    /**
     * Registers a fallback codec for an unannotated third-party {@code type} that has no built-in
     * or compile-time generated codec. Rejects overriding built-in or generated codecs so top-level
     * and statically dispatched nested calls never diverge.
     *
     * @param type  entity class
     * @param codec codec to register
     * @param <T>   entity type
     * @throws IllegalArgumentException if {@code codec.type()} does not match {@code type}, or if
     *                                  {@code type} already has a built-in or generated codec
     */
    public static <T> void register(Class<T> type, JsonCodec<T> codec) {
        JsonCodecLookup.register(type, codec);
    }

    /**
     * Removes a custom fallback codec registered via {@link #register(Class, JsonCodec)}.
     *
     * @param type entity class
     * @return {@code true} if a custom codec was present and removed
     */
    public static boolean unregister(Class<?> type) {
        return JsonCodecLookup.unregister(type);
    }

    /**
     * Encodes {@code message} to a Proto3 JSON string using the resolved codec's
     * {@link JsonCodec#options()}.
     *
     * @param message entity to encode
     * @return JSON text
     */
    @SuppressWarnings("unchecked")
    public static String toJson(Object message) {
        Objects.requireNonNull(message, "message");
        return JsonCodecLookup.get((Class<Object>) message.getClass()).toJson(message);
    }

    /**
     * Encodes {@code message} to UTF-8 Proto3 JSON bytes using the resolved codec's
     * {@link JsonCodec#options()}.
     *
     * @param message entity to encode
     * @return UTF-8 JSON bytes
     */
    @SuppressWarnings("unchecked")
    public static byte[] toUtf8Bytes(Object message) {
        Objects.requireNonNull(message, "message");
        return JsonCodecLookup.get((Class<Object>) message.getClass()).toUtf8Bytes(message);
    }

    /**
     * Writes {@code message} as UTF-8 Proto3 JSON directly to {@code out} using the resolved
     * codec's {@link JsonCodec#options()}.
     *
     * @param out     destination stream
     * @param message entity to encode
     * @throws IOException if writing to {@code out} fails
     */
    @SuppressWarnings("unchecked")
    public static void write(OutputStream out, Object message) throws IOException {
        Objects.requireNonNull(out, "out");
        Objects.requireNonNull(message, "message");
        JsonCodecLookup.get((Class<Object>) message.getClass()).write(out, message);
    }

    /**
     * Decodes a message from a Proto3 JSON string using the resolved codec's
     * {@link JsonCodec#options()}.
     *
     * @param json JSON text
     * @param type entity class
     * @param <T>  entity type
     * @return decoded instance
     */
    public static <T> T fromJson(String json, Class<T> type) {
        Objects.requireNonNull(json, "json");
        Objects.requireNonNull(type, "type");
        return JsonCodecLookup.get(type).fromJson(json);
    }

    /**
     * Decodes a message from UTF-8 Proto3 JSON bytes using the resolved codec's
     * {@link JsonCodec#options()}.
     *
     * @param utf8 complete UTF-8 JSON bytes
     * @param type entity class
     * @param <T>  entity type
     * @return decoded instance
     */
    public static <T> T fromUtf8Bytes(byte[] utf8, Class<T> type) {
        Objects.requireNonNull(utf8, "utf8");
        Objects.requireNonNull(type, "type");
        return JsonCodecLookup.get(type).fromUtf8Bytes(utf8);
    }

    /**
     * Decodes a message from {@code utf8[offset..offset+length)} using the resolved codec's
     * {@link JsonCodec#options()}.
     *
     * @param utf8   buffer holding UTF-8 JSON bytes
     * @param offset start index in {@code utf8}
     * @param length number of bytes to parse
     * @param type   entity class
     * @param <T>    entity type
     * @return decoded instance
     */
    public static <T> T fromUtf8Bytes(byte[] utf8, int offset, int length, Class<T> type) {
        Objects.requireNonNull(utf8, "utf8");
        Objects.requireNonNull(type, "type");
        return JsonCodecLookup.get(type).fromUtf8Bytes(utf8, offset, length);
    }

    /**
     * Decodes one message from the remaining UTF-8 bytes {@code [utf8.position(), utf8.limit())}
     * without mutating {@code utf8}'s position or limit, using the resolved codec's
     * {@link JsonCodec#options()}.
     *
     * @param utf8 source byte buffer
     * @param type entity class
     * @param <T>  entity type
     * @return decoded instance
     */
    public static <T> T fromByteBuffer(ByteBuffer utf8, Class<T> type) {
        Objects.requireNonNull(utf8, "utf8");
        Objects.requireNonNull(type, "type");
        return JsonCodecLookup.get(type).fromByteBuffer(utf8);
    }

    /**
     * Reads the remainder of {@code in} (capped at the resolved codec's
     * {@link JsonCodec#options()}{@code .limits().maxMessageSize()}) as one UTF-8 Proto3 JSON
     * message.
     *
     * @param in   source stream
     * @param type entity class
     * @param <T>  entity type
     * @return decoded instance
     * @throws IOException if reading from {@code in} fails
     */
    public static <T> T read(InputStream in, Class<T> type) throws IOException {
        Objects.requireNonNull(in, "in");
        Objects.requireNonNull(type, "type");
        return JsonCodecLookup.get(type).read(in);
    }
}
