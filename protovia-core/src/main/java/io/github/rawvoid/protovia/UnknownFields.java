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

import io.github.rawvoid.protovia.wire.ProtoReader;
import io.github.rawvoid.protovia.wire.ProtoWriter;
import io.github.rawvoid.protovia.wire.WireType;

import java.util.Arrays;
import java.util.Objects;

/**
 * Opaque, ordered capture of unrecognized protobuf fields (tag + payload).
 * Immutable. {@link #EMPTY} is the unset slot.
 * Use {@link Builder} for O(N) accumulation of multiple unknown fields during decoding.
 *
 * @author Rawvoid
 */
public final class UnknownFields {

    private static final byte[] EMPTY_BYTES = new byte[0];

    public static final UnknownFields EMPTY = new UnknownFields(EMPTY_BYTES);

    private final byte[] bytes;

    private UnknownFields(byte[] bytes) {
        this.bytes = bytes;
    }

    public boolean isEmpty() {
        return bytes.length == 0;
    }

    public int serializedSize() {
        return bytes.length;
    }

    /**
     * Returns a copy of the raw captured protobuf bytes (tag + payload), or a shared empty array
     * when {@link #isEmpty()} is {@code true}.
     *
     * @return captured wire bytes
     */
    public byte[] toByteArray() {
        return bytes.length == 0 ? EMPTY_BYTES : bytes.clone();
    }

    public void writeTo(ProtoWriter writer) {
        if (bytes.length != 0) {
            writer.writeRawBytes(bytes, 0, bytes.length);
        }
    }

    /**
     * Returns the serialized byte length excluding any fields whose field number appears in
     * {@code excludedFieldNumbers}.
     *
     * @param excludedFieldNumbers field numbers to exclude
     * @return filtered byte length
     * @implNote Generated-code SPI used to drop overwritten singular/oneof unknown enum entries
     *     during size calculation; subject to change between matching core/processor versions.
     */
    public int serializedSizeExcluding(int... excludedFieldNumbers) {
        if (excludedFieldNumbers == null || excludedFieldNumbers.length == 0) {
            return bytes.length;
        }
        return serializedSizeExcluding(excludedFieldNumbers, excludedFieldNumbers.length);
    }

    /**
     * Returns the serialized byte length excluding any fields whose field number appears in
     * {@code excludedFieldNumbers[0 .. count)}.
     *
     * @param excludedFieldNumbers array containing field numbers to exclude
     * @param count                number of active entries in {@code excludedFieldNumbers}
     * @return filtered byte length
     * @implNote Generated-code SPI used to drop overwritten singular/oneof unknown enum entries
     *     during size calculation; subject to change between matching core/processor versions.
     */
    public int serializedSizeExcluding(int[] excludedFieldNumbers, int count) {
        validateExcluded(excludedFieldNumbers, count);
        if (bytes.length == 0 || count == 0) {
            return bytes.length;
        }
        long queryMask = buildFieldMask(excludedFieldNumbers, count);
        if (queryMask == 0L) {
            return bytes.length;
        }
        ProtoReader r = internalReader(bytes);
        int total = 0;
        while (true) {
            int start = r.position();
            int tag = r.readTag();
            if (tag == 0) {
                break;
            }
            r.skipField(tag);
            int end = r.position();
            int fieldNumber = WireType.fieldNumber(tag);
            if ((queryMask & fieldBit(fieldNumber)) == 0L
                || !containsField(excludedFieldNumbers, count, fieldNumber)) {
                total += end - start;
            }
        }
        return total;
    }

    /**
     * Writes all captured fields except those whose field number appears in
     * {@code excludedFieldNumbers}.
     *
     * @param writer               destination writer
     * @param excludedFieldNumbers field numbers to exclude
     * @implNote Generated-code SPI used to drop overwritten singular/oneof unknown enum entries
     *     during serialization; subject to change between matching core/processor versions.
     */
    public void writeToExcluding(ProtoWriter writer, int... excludedFieldNumbers) {
        Objects.requireNonNull(writer, "writer");
        if (excludedFieldNumbers == null || excludedFieldNumbers.length == 0) {
            writeTo(writer);
            return;
        }
        writeToExcluding(writer, excludedFieldNumbers, excludedFieldNumbers.length);
    }

    /**
     * Writes all captured fields except those whose field number appears in
     * {@code excludedFieldNumbers[0 .. count)}.
     *
     * @param writer               destination writer
     * @param excludedFieldNumbers array containing field numbers to exclude
     * @param count                number of active entries in {@code excludedFieldNumbers}
     * @implNote Generated-code SPI used to drop overwritten singular/oneof unknown enum entries
     *     during serialization; subject to change between matching core/processor versions.
     */
    public void writeToExcluding(ProtoWriter writer, int[] excludedFieldNumbers, int count) {
        Objects.requireNonNull(writer, "writer");
        validateExcluded(excludedFieldNumbers, count);
        if (bytes.length == 0) {
            return;
        }
        if (count == 0) {
            writeTo(writer);
            return;
        }
        long queryMask = buildFieldMask(excludedFieldNumbers, count);
        if (queryMask == 0L) {
            writeTo(writer);
            return;
        }
        ProtoReader r = internalReader(bytes);
        int runStart = 0;
        while (true) {
            int start = r.position();
            int tag = r.readTag();
            if (tag == 0) {
                break;
            }
            r.skipField(tag);
            int end = r.position();
            int fieldNumber = WireType.fieldNumber(tag);
            if ((queryMask & fieldBit(fieldNumber)) != 0L
                && containsField(excludedFieldNumbers, count, fieldNumber)) {
                if (start > runStart) {
                    writer.writeRawBytes(bytes, runStart, start - runStart);
                }
                runStart = end;
            }
        }
        if (bytes.length > runStart) {
            writer.writeRawBytes(bytes, runStart, bytes.length - runStart);
        }
    }

    /**
     * Creates a new empty {@link Builder}.
     */
    public static Builder newBuilder() {
        return new Builder(EMPTY);
    }

    /**
     * Creates a {@link Builder} seeded with {@code existing}.
     * If no mutations are made, {@link Builder#build()} returns {@code existing} directly without copying.
     *
     * @param existing initial unknown fields; {@code null} is treated as {@link #EMPTY}
     */
    public static Builder newBuilder(UnknownFields existing) {
        return new Builder(existing == null ? EMPTY : existing);
    }

    /**
     * Creates a {@link Builder} seeded with this instance.
     */
    public Builder toBuilder() {
        return new Builder(this);
    }

    @Override
    public int hashCode() {
        return Arrays.hashCode(bytes);
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof UnknownFields other && Arrays.equals(bytes, other.bytes);
    }

    @Override
    public String toString() {
        return "UnknownFields{" + bytes.length + " bytes}";
    }

    private static ProtoReader internalReader(byte[] data) {
        return ProtoReader.of(data, 0, data.length, Integer.MAX_VALUE, Integer.MAX_VALUE);
    }

    private static void validateFieldTag(int tag) {
        int wireType = WireType.getWireType(tag);
        if (WireType.fieldNumber(tag) == 0
            || wireType == WireType.END_GROUP
            || wireType > WireType.I32) {
            throw ProtoException.invalidTag(tag);
        }
    }

    private static void validateVarintTag(int tag) {
        if (WireType.fieldNumber(tag) == 0 || WireType.getWireType(tag) != WireType.VARINT) {
            throw ProtoException.invalidTag(tag);
        }
    }

    private static void validateLengthDelimitedTag(int tag) {
        if (WireType.fieldNumber(tag) == 0 || WireType.getWireType(tag) != WireType.LEN) {
            throw ProtoException.invalidTag(tag);
        }
    }

    private static void validateExcluded(int[] excludedFieldNumbers, int count) {
        if (count < 0 || (count > 0 && (excludedFieldNumbers == null || count > excludedFieldNumbers.length))) {
            throw new IllegalArgumentException("invalid excluded count: " + count);
        }
    }

    private static long fieldBit(int fieldNumber) {
        return 1L << (fieldNumber & 63);
    }

    private static long buildFieldMask(int[] fieldNumbers, int count) {
        long mask = 0L;
        for (int i = 0; i < count; i++) {
            int fn = fieldNumbers[i];
            if (fn > 0) {
                mask |= fieldBit(fn);
            }
        }
        return mask;
    }

    private static boolean containsField(int[] fieldNumbers, int count, int target) {
        for (int i = 0; i < count; i++) {
            if (fieldNumbers[i] == target) {
                return true;
            }
        }
        return false;
    }

    /**
     * Mutable amortized-O(1) accumulator for building {@link UnknownFields}. Not thread-safe.
     * Allocates a backing {@link ProtoWriter} lazily on the first mutation; if never mutated,
     * {@link #build()} returns the seeded {@link UnknownFields} directly without copying.
     */
    public static final class Builder {

        private UnknownFields base;
        private ProtoWriter buffer;
        private long presentMask;

        private Builder(UnknownFields existing) {
            this.base = existing;
            this.presentMask = existing.isEmpty() ? 0L : -1L;
        }

        private ProtoWriter ensureBuffer() {
            if (buffer == null) {
                buffer = ProtoWriter.growing();
                if (!base.isEmpty()) {
                    buffer.writeRawBytes(base.bytes, 0, base.bytes.length);
                }
                base = EMPTY;
            }
            return buffer;
        }

        /**
         * Captures the field at {@link ProtoReader#lastTag()} and appends it in amortized O(1) time.
         *
         * @param reader positioned immediately after {@link ProtoReader#readTag()}
         * @return {@code this}
         */
        public Builder merge(ProtoReader reader) {
            Objects.requireNonNull(reader, "reader");
            int tag = reader.lastTag();
            validateFieldTag(tag);
            reader.captureFieldTo(ensureBuffer());
            presentMask |= fieldBit(WireType.fieldNumber(tag));
            return this;
        }

        /**
         * Appends an already-consumed varint field (used when an enum number is unrecognized).
         * {@code number} is encoded as proto {@code int32} (10 bytes when negative).
         *
         * @param tag    wire tag (unpacked varint)
         * @param number enum number
         * @return {@code this}
         */
        public Builder mergeVarint(int tag, int number) {
            validateVarintTag(tag);
            ProtoWriter out = ensureBuffer();
            out.writeUInt32NoTag(tag);
            out.writeInt32NoTag(number);
            presentMask |= fieldBit(WireType.fieldNumber(tag));
            return this;
        }

        /**
         * Appends a length-delimited field ({@code tag}, varint length, and raw {@code payload} bytes),
         * for example to preserve an entire map entry whose enum value was unknown.
         *
         * @param tag     wire tag (must have non-zero field number and {@link WireType#LEN})
         * @param payload raw field payload bytes
         * @return {@code this}
         */
        public Builder mergeLengthDelimited(int tag, byte[] payload) {
            Objects.requireNonNull(payload, "payload");
            validateLengthDelimitedTag(tag);
            ProtoWriter out = ensureBuffer();
            out.writeUInt32NoTag(tag);
            out.writeBytesNoTag(payload);
            presentMask |= fieldBit(WireType.fieldNumber(tag));
            return this;
        }

        /**
         * Appends all captured fields from {@code other}.
         *
         * @param other unknown fields to append; {@code null} or {@link #EMPTY} is a no-op
         * @return {@code this}
         */
        public Builder merge(UnknownFields other) {
            if (other == null || other.isEmpty()) {
                return this;
            }
            if (buffer == null && base.isEmpty()) {
                base = other;
                presentMask = -1L;
                return this;
            }
            ensureBuffer().writeRawBytes(other.bytes, 0, other.bytes.length);
            presentMask = -1L;
            return this;
        }

        /**
         * Removes all captured entries matching {@code fieldNumber}, preserving all other fields
         * in their original order. Fast no-op when empty or when {@code fieldNumber} is absent.
         *
         * @param fieldNumber protobuf field number to remove
         * @return {@code this}
         */
        public Builder removeField(int fieldNumber) {
            if (fieldNumber <= 0 || isEmpty() || (presentMask & fieldBit(fieldNumber)) == 0L) {
                return this;
            }
            return removeMatching(fieldNumber, null, 0L);
        }

        /**
         * Removes all captured entries whose field number appears in {@code fieldNumbers},
         * preserving all other fields in their original order. Fast no-op when empty or none match.
         *
         * @param fieldNumbers protobuf field numbers to remove
         * @return {@code this}
         */
        public Builder removeFields(int... fieldNumbers) {
            if (fieldNumbers == null || fieldNumbers.length == 0 || isEmpty()) {
                return this;
            }
            if (fieldNumbers.length == 1) {
                return removeField(fieldNumbers[0]);
            }
            long queryMask = buildFieldMask(fieldNumbers, fieldNumbers.length);
            if (queryMask == 0L || (presentMask & queryMask) == 0L) {
                return this;
            }
            return removeMatching(0, fieldNumbers, queryMask);
        }

        private Builder removeMatching(int singleField, int[] multiFields, long queryMask) {
            byte[] source = buffer == null ? base.bytes : buffer.toByteArray();
            ProtoReader r = internalReader(source);
            int runStart = 0;
            ProtoWriter kept = null;
            long newMask = 0L;
            while (true) {
                int start = r.position();
                int tag = r.readTag();
                if (tag == 0) {
                    break;
                }
                r.skipField(tag);
                int end = r.position();
                int fn = WireType.fieldNumber(tag);
                long bit = fieldBit(fn);
                boolean matched = multiFields == null
                    ? fn == singleField
                    : (queryMask & bit) != 0L && containsField(multiFields, multiFields.length, fn);
                if (matched) {
                    if (kept == null) {
                        kept = ProtoWriter.growing();
                    }
                    if (start > runStart) {
                        kept.writeRawBytes(source, runStart, start - runStart);
                    }
                    runStart = end;
                } else {
                    newMask |= bit;
                }
            }
            presentMask = newMask;
            if (kept == null) {
                return this;
            }
            if (source.length > runStart) {
                kept.writeRawBytes(source, runStart, source.length - runStart);
            }
            if (kept.position() == 0) {
                base = EMPTY;
                buffer = null;
            } else {
                base = EMPTY;
                buffer = kept;
            }
            return this;
        }

        public boolean isEmpty() {
            return buffer == null ? base.isEmpty() : buffer.position() == 0;
        }

        /**
         * Builds an immutable {@link UnknownFields} snapshot.
         * Returns {@link #EMPTY} if empty, or the original seeded instance if unmodified.
         */
        public UnknownFields build() {
            if (buffer == null) {
                return base;
            }
            if (buffer.position() == 0) {
                base = EMPTY;
                buffer = null;
                presentMask = 0L;
                return EMPTY;
            }
            UnknownFields built = new UnknownFields(buffer.toByteArray());
            base = built;
            buffer = null;
            return built;
        }
    }
}
