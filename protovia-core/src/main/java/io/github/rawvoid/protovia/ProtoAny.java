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

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.Objects;

/**
 * {@code google.protobuf.Any}: a type URL plus the serialized payload.
 * Pack and unpack via {@link ProtoCodec#pack(Object)}, {@link ProtoCodec#unpack(ProtoAny)}, or
 * {@link #unpack(ProtoCodec)} (applying per-trust-domain limits via
 * {@link ProtoCodec#withLimits(ProtoLimits)}).
 *
 * <p>{@code type_url} is {@code type.googleapis.com/<protoFullName>}. The proto
 * full name comes from {@code @ProtoMessage(packageName, name)}, not the Java
 * FQCN. Blank {@code packageName} defaults to the Java package of the type.
 *
 * @author Rawvoid
 */
public final class ProtoAny {

    public static final String TYPE_URL_PREFIX = "type.googleapis.com";

    private static final byte[] EMPTY = new byte[0];

    private final String typeUrl;
    private final byte[] value;

    /**
     * Stores {@code value} without defensive copying for zero-copy performance; callers must not
     * mutate the passed array after constructing this instance.
     *
     * @param typeUrl {@code type.googleapis.com/<fullName>}; {@code null} becomes empty
     * @param value   serialized payload; {@code null} or empty is stored as a shared empty array
     */
    public ProtoAny(String typeUrl, byte[] value) {
        this.typeUrl = typeUrl == null ? "" : typeUrl;
        this.value = value == null || value.length == 0 ? EMPTY : value;
    }

    public String typeUrl() {
        return typeUrl;
    }

    /**
     * Returns the backing payload array without defensive copying; callers must treat the returned
     * array as read-only and must not mutate it.
     *
     * @return serialized payload bytes
     */
    public byte[] value() {
        return value;
    }

    /**
     * Returns a zero-copy read-only {@link ByteBuffer} view over the serialized payload.
     *
     * @return read-only buffer positioned at {@code 0} with limit equal to payload length
     */
    public ByteBuffer asReadOnlyByteBuffer() {
        return ByteBuffer.wrap(value).asReadOnlyBuffer();
    }

    /**
     * @param protoFullName protobuf full name, e.g. {@code example.v1.User}
     * @return {@code true} if this Any names that type
     */
    public boolean is(String protoFullName) {
        if (protoFullName == null) {
            return false;
        }
        int slash = typeUrl.lastIndexOf('/');
        if (slash < 0) {
            return protoFullName.isEmpty();
        }
        int nameStart = slash + 1;
        int nameLen = typeUrl.length() - nameStart;
        return protoFullName.length() == nameLen
            && typeUrl.regionMatches(nameStart, protoFullName, 0, nameLen);
    }

    public boolean is(ProtoCodec<?> codec) {
        Objects.requireNonNull(codec, "codec");
        return is(codec.protoFullName());
    }

    /**
     * Unpacks the payload using {@code codec} and {@link ProtoCodec#limits()}.
     *
     * @param codec codec whose {@link ProtoCodec#protoFullName()} must match this Any
     * @return decoded payload
     * @throws ProtoException if this Any does not match {@code codec}
     */
    public <T> T unpack(ProtoCodec<T> codec) {
        Objects.requireNonNull(codec, "codec");
        return codec.unpack(this);
    }

    @Override
    public int hashCode() {
        return 31 * typeUrl.hashCode() + Arrays.hashCode(value);
    }

    @Override
    public boolean equals(Object obj) {
        return obj instanceof ProtoAny other
            && typeUrl.equals(other.typeUrl)
            && Arrays.equals(value, other.value);
    }

    @Override
    public String toString() {
        return "ProtoAny{" + typeUrl + ", " + value.length + " bytes}";
    }

    /**
     * Type name after the last {@code /}, matching official {@code Any}.
     * No slash means the name is empty.
     *
     * @param typeUrl full type URL
     * @return proto full name, or {@code ""}
     */
    public static String typeName(String typeUrl) {
        if (typeUrl == null) {
            return "";
        }
        int slash = typeUrl.lastIndexOf('/');
        return slash < 0 ? "" : typeUrl.substring(slash + 1);
    }

    /**
     * @param protoFullName protobuf full name
     * @return {@code type.googleapis.com/<protoFullName>}
     */
    public static String typeUrl(String protoFullName) {
        return typeUrl(TYPE_URL_PREFIX, protoFullName);
    }

    /**
     * @param prefix        host prefix; a trailing {@code /} is optional
     * @param protoFullName protobuf full name
     * @return {@code prefix/protoFullName}
     */
    public static String typeUrl(String prefix, String protoFullName) {
        Objects.requireNonNull(prefix, "prefix");
        Objects.requireNonNull(protoFullName, "protoFullName");
        return prefix.endsWith("/") ? prefix + protoFullName : prefix + "/" + protoFullName;
    }
}
