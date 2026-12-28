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

import java.util.Objects;

/**
 * Unchecked failure while encoding, decoding, or looking up a codec.
 * Callers can inspect {@link #kind()} to distinguish wire corruption, safety-limit rejection,
 * type mismatches, missing/broken codecs, and encoding errors without parsing exception messages.
 *
 * @author Rawvoid
 */
public class ProtoException extends RuntimeException {

    /**
     * Error category exposed by {@link #kind()}.
     */
    public enum Kind {
        /** Malformed, truncated, or semantically invalid data (e.g. bad varint, UTF-8, JSON, or WKT range). */
        DECODE_ERROR,
        /** Input, serialized size, or nesting depth exceeded configured {@link ProtoLimits}. */
        LIMIT_EXCEEDED,
        /** Packed {@link ProtoAny} type mismatch or unexpected runtime {@code @ProtoOneof} case type. */
        TYPE_MISMATCH,
        /** No {@code ProtoCodec} found, or a discovered generated codec class is malformed. */
        CODEC_NOT_FOUND,
        /** Failure while encoding a value (size mismatch, overflow, null element, or out-of-range value). */
        ENCODE_ERROR,
        /** Uncategorized failure (default for custom callers using constructors without an explicit {@link Kind}). */
        OTHER
    }

    private final Kind kind;

    public ProtoException(String message) {
        this(Kind.OTHER, message);
    }

    public ProtoException(String message, Throwable cause) {
        this(Kind.OTHER, message, cause);
    }

    public ProtoException(Kind kind, String message) {
        super(message);
        this.kind = Objects.requireNonNull(kind, "kind");
    }

    public ProtoException(Kind kind, String message, Throwable cause) {
        super(message, cause);
        this.kind = Objects.requireNonNull(kind, "kind");
    }

    /**
     * @return non-null error category describing this failure
     */
    public Kind kind() {
        return kind;
    }

    public static ProtoException invalidTag(int tag) {
        return decodeError("invalid tag " + tag);
    }

    public static ProtoException malformedVarint() {
        return decodeError("malformed varint");
    }

    public static ProtoException truncatedVarint() {
        return decodeError("truncated varint");
    }

    public static ProtoException truncated(int needed) {
        return decodeError("truncated message, needed " + needed + " bytes");
    }

    public static ProtoException truncated(String detail) {
        return decodeError("truncated message: " + detail);
    }

    public static ProtoException negativeSize() {
        return decodeError("negative length-delimited size");
    }

    public static ProtoException decodeError(String message) {
        return new ProtoException(Kind.DECODE_ERROR, message);
    }

    public static ProtoException decodeError(String message, Throwable cause) {
        return new ProtoException(Kind.DECODE_ERROR, message, cause);
    }

    public static ProtoException limitExceeded(String message) {
        return new ProtoException(Kind.LIMIT_EXCEEDED, message);
    }

    public static ProtoException typeMismatch(String message) {
        return new ProtoException(Kind.TYPE_MISMATCH, message);
    }

    public static ProtoException codecNotFound(String message) {
        return new ProtoException(Kind.CODEC_NOT_FOUND, message);
    }

    public static ProtoException codecNotFound(String message, Throwable cause) {
        return new ProtoException(Kind.CODEC_NOT_FOUND, message, cause);
    }

    public static ProtoException encodeError(String message) {
        return new ProtoException(Kind.ENCODE_ERROR, message);
    }

    public static ProtoException encodeError(String message, Throwable cause) {
        return new ProtoException(Kind.ENCODE_ERROR, message, cause);
    }
}
