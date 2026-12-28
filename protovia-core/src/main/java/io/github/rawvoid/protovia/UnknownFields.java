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

import io.github.rawvoid.protovia.runtime.UnknownFieldsSupport;
import io.github.rawvoid.protovia.wire.ProtoReader;
import io.github.rawvoid.protovia.wire.ProtoWriter;
import io.github.rawvoid.protovia.wire.WireSpi;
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
    private static final ProtoLimits UNLIMITED = ProtoLimits.of(Integer.MAX_VALUE, Integer.MAX_VALUE);

    public static final UnknownFields EMPTY = new UnknownFields(EMPTY_BYTES);

    static {
        UnknownFieldsSupport.register(new UnknownFieldsSupport.Access() {
            @Override
            public int serializedSizeExcluding(UnknownFields fields, int[] excludedFieldNumbers, int count) {
                return fields.serializedSizeExcluding(excludedFieldNumbers, count);
            }

            @Override
            public void writeToExcluding(
                UnknownFields fields, ProtoWriter writer, int[] excludedFieldNumbers, int count) {
                fields.writeToExcluding(writer, excludedFieldNumbers, count);
            }
        });
    }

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

    private int serializedSizeExcluding(int[] excludedFieldNumbers, int count) {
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

    private void writeToExcluding(ProtoWriter writer, int[] excludedFieldNumbers, int count) {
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
        return ProtoReader.of(data, UNLIMITED);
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
     * Allocates its backing buffer lazily on the first mutation; if never mutated,
     * {@link #build()} returns the seeded {@link UnknownFields} directly without copying.
     */
    public static final class Builder {

        private UnknownFields base;
        private RawBuffer buffer;
        private long presentMask;

        private Builder(UnknownFields existing) {
            this.base = existing;
            this.presentMask = existing.isEmpty() ? 0L : -1L;
        }

        private RawBuffer ensureBuffer() {
            if (buffer == null) {
                int initial = Math.max(64, base.bytes.length);
                buffer = new RawBuffer(initial);
                if (!base.isEmpty()) {
                    buffer.writeBytes(base.bytes, 0, base.bytes.length);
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
            WireSpi.captureField(reader, ensureBuffer());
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
            RawBuffer out = ensureBuffer();
            out.writeVarint32(tag);
            out.writeInt32(number);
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
            RawBuffer out = ensureBuffer();
            out.writeVarint32(tag);
            out.writeVarint32(payload.length);
            out.writeBytes(payload, 0, payload.length);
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
            ensureBuffer().writeBytes(other.bytes, 0, other.bytes.length);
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
            byte[] source = buffer == null ? base.bytes : buffer.buf;
            int sourceLen = buffer == null ? base.bytes.length : buffer.pos;
            ProtoReader r = ProtoReader.of(source, 0, sourceLen, UNLIMITED);
            int runStart = 0;
            RawBuffer kept = null;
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
                        kept = new RawBuffer(Math.max(64, sourceLen));
                    }
                    if (start > runStart) {
                        kept.writeBytes(source, runStart, start - runStart);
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
            if (sourceLen > runStart) {
                kept.writeBytes(source, runStart, sourceLen - runStart);
            }
            if (kept.pos == 0) {
                base = EMPTY;
                buffer = null;
            } else {
                base = EMPTY;
                buffer = kept;
            }
            return this;
        }

        public boolean isEmpty() {
            return buffer == null ? base.isEmpty() : buffer.pos == 0;
        }

        /**
         * Builds an immutable {@link UnknownFields} snapshot.
         * Returns {@link #EMPTY} if empty, or the original seeded instance if unmodified.
         */
        public UnknownFields build() {
            if (buffer == null) {
                return base;
            }
            if (buffer.pos == 0) {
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

    private static final class RawBuffer implements WireSpi.RawFieldSink {

        private static final int MAX_ARRAY_SIZE = Integer.MAX_VALUE - 8;

        byte[] buf;
        int pos;

        RawBuffer(int initialCapacity) {
            this.buf = new byte[initialCapacity];
        }

        void ensure(int needed) {
            if (needed <= buf.length - pos) {
                return;
            }
            if (needed > MAX_ARRAY_SIZE - pos) {
                throw ProtoException.encodeError("unknown fields buffer overflow: need " + needed + " bytes at " + pos);
            }
            int minCap = pos + needed;
            int doubled = buf.length > (MAX_ARRAY_SIZE >>> 1) ? MAX_ARRAY_SIZE : buf.length << 1;
            buf = Arrays.copyOf(buf, Math.max(doubled, minCap));
        }

        void writeVarint32(int value) {
            ensure(5);
            int p = pos;
            while ((value & ~0x7F) != 0) {
                buf[p++] = (byte) (value | 0x80);
                value >>>= 7;
            }
            buf[p++] = (byte) value;
            pos = p;
        }

        void writeInt32(int value) {
            if (value >= 0) {
                writeVarint32(value);
                return;
            }
            ensure(10);
            long v = value;
            int p = pos;
            while ((v & ~0x7FL) != 0L) {
                buf[p++] = (byte) ((int) v | 0x80);
                v >>>= 7;
            }
            buf[p++] = (byte) v;
            pos = p;
        }

        void writeBytes(byte[] src, int offset, int length) {
            if (length == 0) {
                return;
            }
            ensure(length);
            System.arraycopy(src, offset, buf, pos, length);
            pos += length;
        }

        @Override
        public void appendRawField(int tag, byte[] src, int offset, int length) {
            writeVarint32(tag);
            writeBytes(src, offset, length);
        }

        byte[] toByteArray() {
            return pos == 0 ? EMPTY_BYTES : Arrays.copyOf(buf, pos);
        }
    }
}
