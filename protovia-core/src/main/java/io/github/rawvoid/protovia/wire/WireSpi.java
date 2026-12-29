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

package io.github.rawvoid.protovia.wire;

import java.util.Objects;

/**
 * Generated-code and runtime wire SPI gateway colocated in {@code io.github.rawvoid.protovia.wire}
 * so {@link ProtoReader} and {@link ProtoWriter} expose only clean, stable user APIs.
 *
 * @implNote Generated-code runtime SPI; not a stable user API. Generated codecs and
 *     {@code protovia-core} must come from matching versions.
 * @author Rawvoid
 */
public final class WireSpi {

    private WireSpi() {
    }

    /**
     * Consumer receiving the validated wire tag and raw payload slice of an unknown field without
     * intermediate byte-array allocation.
     *
     * @implNote Internal runtime SPI used by {@link io.github.rawvoid.protovia.UnknownFields.Builder}.
     */
    @FunctionalInterface
    public interface RawFieldSink {

        /**
         * Appends one raw captured field ({@code tag} varint plus {@code buffer[offset..offset+length)}).
         *
         * @param tag    validated protobuf wire tag
         * @param buffer source backing buffer
         * @param offset payload start offset in {@code buffer}
         * @param length payload byte count
         */
        void appendRawField(int tag, byte[] buffer, int offset, int length);
    }

    /**
     * Speculatively matches a 1-byte wire tag at the current position without mutating
     * {@link ProtoReader#lastTag()} or advancing on mismatch.
     *
     * @param reader source reader
     * @param tag    expected 1-byte wire tag value ({@code 8..127})
     * @return {@code true} if the next byte equals {@code tag} and the reader advanced by 1 byte
     */
    public static boolean matchTag1(ProtoReader reader, int tag) {
        int p = reader.pos;
        if (p < reader.currentLimit && reader.buffer[p] == (byte) tag) {
            reader.pos = p + 1;
            return true;
        }
        return false;
    }

    /**
     * Speculatively matches a 2-byte varint wire tag in little-endian {@code short} order
     * at the current position without mutating {@link ProtoReader#lastTag()} or advancing on mismatch.
     *
     * @param reader source reader
     * @param tagLE  little-endian 2-byte varint encoding of the expected tag
     * @return {@code true} if the next 2 bytes equal {@code tagLE} and the reader advanced by 2 bytes
     */
    public static boolean matchTag2(ProtoReader reader, int tagLE) {
        int p = reader.pos;
        if (reader.currentLimit - p >= 2
            && (short) WireVarHandles.SHORT_LE.get(reader.buffer, p) == (short) tagLE) {
            reader.pos = p + 2;
            return true;
        }
        return false;
    }

    /**
     * Consumes a nested message length prefix, checks nesting depth, and restricts subsequent
     * reads to the nested span. Every successful call must be paired with either
     * {@link #exitMessage(ProtoReader, int)} or {@link #abortMessage(ProtoReader, int)}.
     *
     * @param reader source reader
     * @return previous limit to pass to {@link #exitMessage} or {@link #abortMessage}
     */
    public static int enterMessage(ProtoReader reader) {
        return reader.enterMessage();
    }

    /**
     * Completes a nested message read opened by {@link #enterMessage(ProtoReader)}, restoring
     * {@code oldLimit} and decrementing nesting depth.
     *
     * @param reader   source reader
     * @param oldLimit value returned by {@link #enterMessage(ProtoReader)}
     */
    public static void exitMessage(ProtoReader reader, int oldLimit) {
        reader.exitMessage(oldLimit);
    }

    /**
     * Restores {@code oldLimit} and decrements nesting depth after a nested message read fails.
     *
     * @param reader   source reader
     * @param oldLimit value returned by {@link #enterMessage(ProtoReader)}
     */
    public static void abortMessage(ProtoReader reader, int oldLimit) {
        reader.abortMessage(oldLimit);
    }

    /**
     * Captures the field at {@link ProtoReader#lastTag()}, advances past its payload, and passes
     * the tag and backing payload slice directly to {@code sink}.
     *
     * @param reader source reader positioned immediately after {@link ProtoReader#readTag()}
     * @param sink   destination raw field sink
     */
    public static void captureField(ProtoReader reader, RawFieldSink sink) {
        Objects.requireNonNull(reader, "reader");
        Objects.requireNonNull(sink, "sink");
        reader.captureField(sink);
    }

    /**
     * Writes two pre-encoded little-endian bytes (such as a 2-byte varint field tag).
     *
     * @param writer   destination writer
     * @param le2Bytes two bytes packed in little-endian order: low byte in bits {@code 0..7},
     *                 high byte in bits {@code 8..15}
     */
    public static void writeRawShort(ProtoWriter writer, int le2Bytes) {
        byte[] buf = writer.buffer;
        int p = writer.pos;
        if (buf.length - p >= 2) {
            WireVarHandles.SHORT_LE.set(buf, p, (short) le2Bytes);
            writer.pos = p + 2;
            return;
        }
        throw writer.overflow(2);
    }

    /**
     * Writes a 1-byte wire tag fused with a signed varint {@code int32} or {@code enum} value.
     *
     * @param writer destination writer
     * @param tag    1-byte wire tag ({@code 8..127})
     * @param value  signed 32-bit integer value
     */
    public static void writeTag1Int32(ProtoWriter writer, int tag, int value) {
        writer.writeTag1Int32(tag, value);
    }

    /**
     * Writes a 1-byte wire tag fused with an unsigned varint {@code uint32} or length prefix.
     *
     * @param writer destination writer
     * @param tag    1-byte wire tag ({@code 8..127})
     * @param value  unsigned 32-bit integer or non-negative length
     */
    public static void writeTag1UInt32(ProtoWriter writer, int tag, int value) {
        writer.writeTag1UInt32(tag, value);
    }

    /**
     * Writes a 1-byte wire tag fused with a ZigZag-encoded {@code sint32} value.
     *
     * @param writer destination writer
     * @param tag    1-byte wire tag ({@code 8..127})
     * @param value  signed 32-bit integer value
     */
    public static void writeTag1SInt32(ProtoWriter writer, int tag, int value) {
        writer.writeTag1UInt32(tag, ZigZag.encode32(value));
    }

    /**
     * Writes a 1-byte wire tag fused with a 64-bit varint ({@code int64} or {@code uint64}).
     *
     * @param writer destination writer
     * @param tag    1-byte wire tag ({@code 8..127})
     * @param value  64-bit integer value
     */
    public static void writeTag1Int64(ProtoWriter writer, int tag, long value) {
        writer.writeTag1Int64(tag, value);
    }

    /**
     * Writes a 1-byte wire tag fused with a ZigZag-encoded {@code sint64} value.
     *
     * @param writer destination writer
     * @param tag    1-byte wire tag ({@code 8..127})
     * @param value  signed 64-bit integer value
     */
    public static void writeTag1SInt64(ProtoWriter writer, int tag, long value) {
        writer.writeTag1Int64(tag, ZigZag.encode64(value));
    }

    /**
     * Writes a 1-byte wire tag fused with a 32-bit little-endian fixed value
     * ({@code fixed32} or {@code sfixed32}).
     *
     * @param writer destination writer
     * @param tag    1-byte wire tag ({@code 8..127})
     * @param value  32-bit value
     */
    public static void writeTag1Fixed32(ProtoWriter writer, int tag, int value) {
        writer.writeTag1Fixed32(tag, value);
    }

    /**
     * Writes a 1-byte wire tag fused with a 32-bit IEEE 754 {@code float} value.
     *
     * @param writer destination writer
     * @param tag    1-byte wire tag ({@code 8..127})
     * @param value  float value
     */
    public static void writeTag1Float(ProtoWriter writer, int tag, float value) {
        writer.writeTag1Fixed32(tag, Float.floatToRawIntBits(value));
    }

    /**
     * Writes a 1-byte wire tag fused with a 64-bit little-endian fixed value
     * ({@code fixed64} or {@code sfixed64}).
     *
     * @param writer destination writer
     * @param tag    1-byte wire tag ({@code 8..127})
     * @param value  64-bit value
     */
    public static void writeTag1Fixed64(ProtoWriter writer, int tag, long value) {
        writer.writeTag1Fixed64(tag, value);
    }

    /**
     * Writes a 1-byte wire tag fused with a 64-bit IEEE 754 {@code double} value.
     *
     * @param writer destination writer
     * @param tag    1-byte wire tag ({@code 8..127})
     * @param value  double value
     */
    public static void writeTag1Double(ProtoWriter writer, int tag, double value) {
        writer.writeTag1Fixed64(tag, Double.doubleToRawLongBits(value));
    }

    /**
     * Writes a 2-byte little-endian varint wire tag fused with a {@code true} boolean payload byte.
     *
     * @param writer destination writer
     * @param tagLe  little-endian 2-byte varint encoding of the field tag
     */
    public static void writeTag2BoolTrue(ProtoWriter writer, int tagLe) {
        writer.writeTag2BoolTrue(tagLe);
    }

    /**
     * Writes a 2-byte little-endian varint wire tag fused with a signed varint {@code int32}
     * or {@code enum} value.
     *
     * @param writer destination writer
     * @param tagLe  little-endian 2-byte varint encoding of the field tag
     * @param value  signed 32-bit integer value
     */
    public static void writeTag2Int32(ProtoWriter writer, int tagLe, int value) {
        writer.writeTag2Int32(tagLe, value);
    }

    /**
     * Writes a 2-byte little-endian varint wire tag fused with a 64-bit little-endian fixed value
     * ({@code fixed64} or {@code sfixed64}).
     *
     * @param writer destination writer
     * @param tagLe  little-endian 2-byte varint encoding of the field tag
     * @param value  64-bit value
     */
    public static void writeTag2Fixed64(ProtoWriter writer, int tagLe, long value) {
        writer.writeTag2Fixed64(tagLe, value);
    }

    /**
     * Writes a 2-byte little-endian varint wire tag fused with a 64-bit IEEE 754 {@code double} value.
     *
     * @param writer destination writer
     * @param tagLe  little-endian 2-byte varint encoding of the field tag
     * @param value  double value
     */
    public static void writeTag2Double(ProtoWriter writer, int tagLe, double value) {
        writer.writeTag2Fixed64(tagLe, Double.doubleToRawLongBits(value));
    }

    /**
     * Returns the next precomputed size from {@code writer}'s {@link SizeCache}, or {@code -1} if
     * none is queued.
     *
     * @param writer destination writer
     * @return next precomputed size, or {@code -1} when exhausted
     */
    public static int takeSizeOrNegative(ProtoWriter writer) {
        return writer.takeSizeOrNegative();
    }

    /**
     * Returns the next cached auxiliary object from {@code writer}'s {@link SizeCache}, or
     * {@code null} if none is queued.
     *
     * @param writer destination writer
     * @param <T>    expected cached object type
     * @return next cached auxiliary object, or {@code null} when exhausted
     */
    public static <T> T takeObjectOrNull(ProtoWriter writer) {
        return writer.takeObjectOrNull();
    }

    /**
     * Creates an exact-size {@link ProtoWriter} wired to a precomputed {@link SizeCache}.
     *
     * @param size  exact encoded size
     * @param sizes cache filled by {@code computeSize(value, cache)}
     * @return exact-size writer
     */
    public static ProtoWriter newExactWriter(int size, SizeCache sizes) {
        return ProtoWriter.of(size, sizes);
    }
}
