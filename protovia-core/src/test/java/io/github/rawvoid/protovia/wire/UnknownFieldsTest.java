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

import io.github.rawvoid.protovia.ProtoException;
import io.github.rawvoid.protovia.ProtoLimits;
import io.github.rawvoid.protovia.UnknownFields;
import io.github.rawvoid.protovia.runtime.UnknownFieldsSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * @author Rawvoid
 */
class UnknownFieldsTest {

    @Test
    void mergeUnknownInt32AndRewrite() {
        ProtoWriter in = scratch();
        in.writeString(1, "a");
        in.writeInt32(15, 7);
        byte[] input = in.toByteArray();

        ProtoReader r = ProtoReader.of(input);
        String name = null;
        UnknownFields.Builder ub = UnknownFields.newBuilder();
        int tag;
        while ((tag = r.readTag()) != 0) {
            if (tag == WireType.tag(1, WireType.LEN)) {
                name = r.readString();
            } else {
                ub.merge(r);
            }
        }
        UnknownFields unknown = ub.build();
        assertEquals("a", name);

        int size = CodedSize.string(1, name) + unknown.serializedSize();
        ProtoWriter out = ProtoWriter.of(size);
        out.writeString(1, name);
        unknown.writeTo(out);

        ProtoReader back = ProtoReader.of(out.finish());
        int extra = 0;
        while ((tag = back.readTag()) != 0) {
            if (tag == WireType.tag(1, WireType.LEN)) {
                assertEquals("a", back.readString());
            } else if (tag == WireType.tag(15, WireType.VARINT)) {
                extra = back.readInt32();
            } else {
                back.skipField();
            }
        }
        assertEquals(7, extra);
    }

    @Test
    void captureLengthDelimitedUnknown() {
        ProtoWriter in = scratch();
        in.writeString(9, "xyz");
        byte[] input = in.toByteArray();

        ProtoReader r = ProtoReader.of(input);
        assertEquals(WireType.tag(9, WireType.LEN), r.readTag());
        UnknownFields unknown = UnknownFields.newBuilder().merge(r).build();
        assertEquals(input.length, unknown.serializedSize());

        ProtoWriter out = ProtoWriter.of(unknown.serializedSize());
        unknown.writeTo(out);
        assertArrayEquals(input, out.finish());
    }

    @Test
    void mergeVarintUsesInt32EncodingForNegatives() {
        UnknownFields unknown = UnknownFields.newBuilder().mergeVarint(56, -1).build();
        assertEquals(CodedSize.uint32(56) + CodedSize.int32(-1), unknown.serializedSize());
        assertEquals(11, unknown.serializedSize());
        ProtoWriter out = ProtoWriter.of(unknown.serializedSize());
        unknown.writeTo(out);
        ProtoReader back = ProtoReader.of(out.finish());
        assertEquals(56, back.readTag());
        assertEquals(-1, back.readInt32());
    }

    @Test
    void emptyIsNoop() {
        assertTrue(UnknownFields.EMPTY.isEmpty());
        assertEquals(0, UnknownFields.EMPTY.serializedSize());
        ProtoWriter w = ProtoWriter.of(0);
        UnknownFields.EMPTY.writeTo(w);
        assertArrayEquals(new byte[0], w.finish());
    }

    @Test
    void builderFiftyThousandUnknownFieldsIsLinearTimeAndRoundTrips() {
        final int fieldCount = 50_000;
        ProtoWriter in = ProtoWriter.of(1_000_000);
        for (int i = 0; i < fieldCount; i++) {
            int fieldNumber = (i % 500) + 10;
            if ((i & 1) == 0) {
                in.writeInt32(fieldNumber, i - 25_000);
            } else {
                in.writeString(fieldNumber, "v" + i);
            }
        }
        byte[] input = in.toByteArray();

        ProtoReader reader = ProtoReader.of(input);
        UnknownFields.Builder builder = UnknownFields.newBuilder();
        long startNanos = System.nanoTime();
        while (reader.readTag() != 0) {
            builder.merge(reader);
        }
        UnknownFields unknown = builder.build();
        long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L;

        assertTrue(elapsedMs < 1_000L,
            "Capturing " + fieldCount + " unknown fields took " + elapsedMs + " ms (expected O(N) < 1000 ms)");
        assertFalse(unknown.isEmpty());
        assertEquals(input.length, unknown.serializedSize());

        ProtoWriter out = ProtoWriter.of(unknown.serializedSize());
        unknown.writeTo(out);
        byte[] written = out.finish();
        assertArrayEquals(input, written);

        // Verify all 50,000 fields parse back identically
        ProtoReader verify = ProtoReader.of(written);
        int seen = 0;
        int tag;
        while ((tag = verify.readTag()) != 0) {
            int expectedField = (seen % 500) + 10;
            assertEquals(expectedField, WireType.fieldNumber(tag));
            if ((seen & 1) == 0) {
                assertEquals(WireType.VARINT, WireType.getWireType(tag));
                assertEquals(seen - 25_000, verify.readInt32());
            } else {
                assertEquals(WireType.LEN, WireType.getWireType(tag));
                assertEquals("v" + seen, verify.readString());
            }
            seen++;
        }
        assertEquals(fieldCount, seen);
    }

    @Test
    void builderSeededFromExistingReturnsSameInstanceWhenUnmodified() {
        assertTrue(UnknownFields.newBuilder().isEmpty());
        assertSame(UnknownFields.EMPTY, UnknownFields.newBuilder().build());
        assertSame(UnknownFields.EMPTY, UnknownFields.newBuilder(null).build());
        assertSame(UnknownFields.EMPTY, UnknownFields.EMPTY.toBuilder().build());

        UnknownFields existing = UnknownFields.newBuilder()
            .mergeVarint(WireType.tag(3, WireType.VARINT), 42)
            .mergeVarint(WireType.tag(5, WireType.VARINT), -9)
            .build();

        assertSame(existing, UnknownFields.newBuilder(existing).build());
        assertSame(existing, existing.toBuilder().build());
        assertSame(existing, existing.toBuilder()
            .merge((UnknownFields) null)
            .merge(UnknownFields.EMPTY)
            .removeField(0)
            .removeField(-1)
            .removeField(99)
            .removeFields()
            .removeFields((int[]) null)
            .removeFields(98, 99)
            .build());
    }

    @Test
    void builderModificationDoesNotMutateOriginalOrEarlierSnapshots() {
        UnknownFields original = UnknownFields.newBuilder()
            .mergeVarint(WireType.tag(1, WireType.VARINT), 10)
            .build();
        byte[] originalBytes = toBytes(original);

        UnknownFields.Builder builder = original.toBuilder();
        assertFalse(builder.isEmpty());
        builder.mergeVarint(WireType.tag(2, WireType.VARINT), 20);
        UnknownFields snap1 = builder.build();
        byte[] snap1Bytes = toBytes(snap1);

        assertArrayEquals(originalBytes, toBytes(original));
        assertNotEquals(original, snap1);
        assertSame(snap1, builder.build());

        // Grow to exactly 64 bytes (initial builder buffer capacity) to exercise exact-capacity snapshot copy
        UnknownFields.Builder exact64 = UnknownFields.newBuilder();
        for (int i = 0; i < 32; i++) {
            exact64.mergeVarint(WireType.tag(1, WireType.VARINT), i);
        }
        UnknownFields snap64 = exact64.build();
        assertEquals(64, snap64.serializedSize());
        byte[] snap64Bytes = toBytes(snap64);

        exact64.mergeVarint(WireType.tag(2, WireType.VARINT), 99);
        UnknownFields snap66 = exact64.build();
        assertEquals(64, snap64.serializedSize());
        assertArrayEquals(snap64Bytes, toBytes(snap64));
        assertEquals(66, snap66.serializedSize());

        // Removing from builder after build() must not mutate earlier snapshot
        builder.removeField(1);
        UnknownFields snap2 = builder.build();
        assertArrayEquals(snap1Bytes, toBytes(snap1));
        assertEquals(2, snap2.serializedSize());
    }

    @Test
    void builderMergeVarintHandlesNegativesAndValidatesTag() {
        int tag7 = WireType.tag(7, WireType.VARINT);
        int tag100 = WireType.tag(100, WireType.VARINT);
        UnknownFields u = UnknownFields.newBuilder()
            .mergeVarint(tag7, -1)
            .mergeVarint(tag100, Integer.MIN_VALUE)
            .mergeVarint(tag7, 0)
            .mergeVarint(tag100, Integer.MAX_VALUE)
            .build();

        int expectedSize = CodedSize.uint32(tag7) + CodedSize.int32(-1)
            + CodedSize.uint32(tag100) + CodedSize.int32(Integer.MIN_VALUE)
            + CodedSize.uint32(tag7) + CodedSize.int32(0)
            + CodedSize.uint32(tag100) + CodedSize.int32(Integer.MAX_VALUE);
        assertEquals(expectedSize, u.serializedSize());

        ProtoReader back = ProtoReader.of(toBytes(u));
        assertEquals(tag7, back.readTag());
        assertEquals(-1, back.readInt32());
        assertEquals(tag100, back.readTag());
        assertEquals(Integer.MIN_VALUE, back.readInt32());
        assertEquals(tag7, back.readTag());
        assertEquals(0, back.readInt32());
        assertEquals(tag100, back.readTag());
        assertEquals(Integer.MAX_VALUE, back.readInt32());
        assertEquals(0, back.readTag());

        UnknownFields.Builder b = UnknownFields.newBuilder();
        assertThrows(ProtoException.class, () -> b.mergeVarint(0, 1));
        assertThrows(ProtoException.class, () -> b.mergeVarint(WireType.tag(0, WireType.VARINT), 1));
        assertThrows(ProtoException.class, () -> b.mergeVarint(WireType.tag(7, WireType.LEN), 1));
        assertThrows(ProtoException.class, () -> b.mergeVarint(WireType.tag(7, WireType.I32), 1));
    }

    @Test
    void builderMergeLengthDelimitedCapturesMapEntryLosslesslyAndValidates() {
        // Build two map entries on field 4:
        //   entry 1: key="unknown", value=999 (unrecognized enum), extra unknown inner field #7="keep"
        //   entry 2: key="known",   value=1   (recognized enum)
        ProtoWriter entry1Body = scratch();
        entry1Body.writeString(1, "unknown");
        entry1Body.writeEnum(2, 999);
        entry1Body.writeString(7, "keep");
        byte[] entry1Bytes = entry1Body.toByteArray();

        ProtoWriter entry2Body = scratch();
        entry2Body.writeString(1, "known");
        entry2Body.writeEnum(2, 1);
        byte[] entry2Bytes = entry2Body.toByteArray();

        ProtoWriter msg = scratch();
        msg.writeString(1, "header");
        msg.writeBytes(4, entry1Bytes);
        msg.writeBytes(4, entry2Bytes);
        msg.writeInt32(9, 123);
        byte[] msgBytes = msg.toByteArray();

        // Embed message at a non-zero offset to verify subReader decoding
        int offset = 7;
        byte[] padded = new byte[offset + msgBytes.length + 5];
        System.arraycopy(msgBytes, 0, padded, offset, msgBytes.length);

        ProtoReader reader = ProtoReader.of(padded, offset, msgBytes.length);
        assertEquals(offset, reader.position());
        UnknownFields.Builder unknownBuilder = UnknownFields.newBuilder();
        int mapTag = WireType.tag(4, WireType.LEN);
        int tag;
        while ((tag = reader.readTag()) != 0) {
            if (tag == WireType.tag(1, WireType.LEN)) {
                assertEquals("header", reader.readString());
            } else if (tag == mapTag) {
                byte[] entryBytes = reader.readBytes();
                ProtoReader entryReader = reader.subReader(entryBytes);
                int enumVal = 0;
                int innerTag;
                while ((innerTag = entryReader.readTag()) != 0) {
                    if (innerTag == WireType.tag(1, WireType.LEN)) {
                        entryReader.readString();
                    } else if (innerTag == WireType.tag(2, WireType.VARINT)) {
                        enumVal = entryReader.readEnum();
                    } else {
                        entryReader.skipField(innerTag);
                    }
                }
                if (enumVal == 999) {
                    unknownBuilder.mergeLengthDelimited(tag, entryBytes);
                }
            } else {
                unknownBuilder.merge(reader);
            }
        }
        UnknownFields captured = unknownBuilder.build();

        ProtoWriter expected = scratch();
        expected.writeBytes(4, entry1Bytes);
        expected.writeInt32(9, 123);
        assertArrayEquals(expected.toByteArray(), toBytes(captured));
        byte[] exported = captured.toByteArray();
        assertArrayEquals(expected.toByteArray(), exported);
        // Mutating the exported copy must not affect UnknownFields
        exported[0] ^= (byte) 0xFF;
        assertArrayEquals(expected.toByteArray(), captured.toByteArray());
        assertEquals(0, UnknownFields.EMPTY.toByteArray().length);
        assertSame(UnknownFields.EMPTY.toByteArray(), UnknownFields.EMPTY.toByteArray());
        assertEquals("UnknownFields{" + toBytes(captured).length + " bytes}", captured.toString());
        assertEquals("UnknownFields{0 bytes}", UnknownFields.EMPTY.toString());

        // Empty payload is allowed
        UnknownFields emptyEntry = UnknownFields.newBuilder()
            .mergeLengthDelimited(mapTag, new byte[0])
            .build();
        ProtoWriter expectedEmpty = scratch();
        expectedEmpty.writeBytes(4, new byte[0]);
        assertArrayEquals(expectedEmpty.toByteArray(), toBytes(emptyEntry));

        // Invalid tags and null payload must reject without mutating Builder
        UnknownFields.Builder untouched = UnknownFields.newBuilder();
        assertThrows(NullPointerException.class, () -> untouched.mergeLengthDelimited(mapTag, null));
        assertThrows(ProtoException.class, () -> untouched.mergeLengthDelimited(0, entry1Bytes));
        assertThrows(ProtoException.class, () -> untouched.mergeLengthDelimited(WireType.tag(0, WireType.LEN), entry1Bytes));
        assertThrows(ProtoException.class, () -> untouched.mergeLengthDelimited(WireType.tag(4, WireType.VARINT), entry1Bytes));
        assertThrows(ProtoException.class, () -> untouched.mergeLengthDelimited(WireType.tag(4, WireType.END_GROUP), entry1Bytes));
        assertThrows(ProtoException.class, () -> untouched.mergeLengthDelimited(WireType.tag(4, WireType.I32), entry1Bytes));
        assertThrows(ProtoException.class, () -> untouched.mergeLengthDelimited(WireType.tag(4, 6), entry1Bytes));
        assertThrows(ProtoException.class, () -> untouched.mergeLengthDelimited(WireType.tag(4, 7), entry1Bytes));
        assertTrue(untouched.isEmpty());

        // captureField before readTag() (lastTag == 0) must reject invalid tag
        ProtoReader fresh = ProtoReader.of(msgBytes);
        assertThrows(ProtoException.class,
            () -> WireSpi.captureField(fresh, (t, b, o, l) -> fail("sink must not be invoked")));
        assertThrows(ProtoException.class, () -> UnknownFields.newBuilder().merge(fresh));
    }

    @Test
    void builderMergeOtherUnknownFields() {
        UnknownFields u1 = UnknownFields.newBuilder()
            .mergeVarint(WireType.tag(1, WireType.VARINT), 11)
            .build();
        UnknownFields u2 = UnknownFields.newBuilder()
            .mergeVarint(WireType.tag(2, WireType.VARINT), 22)
            .build();

        assertSame(u1, UnknownFields.newBuilder().merge(u1).build());

        UnknownFields combined = u1.toBuilder().merge(u2).build();
        ProtoWriter expected = scratch();
        expected.writeInt32(1, 11);
        expected.writeInt32(2, 22);
        assertArrayEquals(expected.toByteArray(), toBytes(combined));
        assertEquals(2, u1.serializedSize());
        assertEquals(2, u2.serializedSize());
    }

    @Test
    void builderRemoveFieldAndRemoveFieldsAcrossAllWireTypesIncludingGroups() {
        UnknownFields all = buildAllWireTypesUnknownFields();

        // Remove field 1 (VARINT, appears twice at outer level, AND once inside group #5 which must stay intact)
        UnknownFields without1 = all.toBuilder().removeField(1).build();
        ProtoWriter expectedWithout1 = scratch();
        writeI64Field(expectedWithout1);
        writeLenField(expectedWithout1);
        writeI32Field(expectedWithout1);
        writeGroupField(expectedWithout1);
        writeCollidingField65(expectedWithout1);
        assertArrayEquals(expectedWithout1.toByteArray(), toBytes(without1));

        // Remove field 2 (I64)
        UnknownFields without2 = all.toBuilder().removeField(2).build();
        ProtoWriter expectedWithout2 = scratch();
        writeFirstVarintField(expectedWithout2);
        writeLenField(expectedWithout2);
        writeI32Field(expectedWithout2);
        writeGroupField(expectedWithout2);
        writeSecondVarintField(expectedWithout2);
        writeCollidingField65(expectedWithout2);
        assertArrayEquals(expectedWithout2.toByteArray(), toBytes(without2));

        // Remove field 3 (LEN)
        UnknownFields without3 = all.toBuilder().removeField(3).build();
        ProtoWriter expectedWithout3 = scratch();
        writeFirstVarintField(expectedWithout3);
        writeI64Field(expectedWithout3);
        writeI32Field(expectedWithout3);
        writeGroupField(expectedWithout3);
        writeSecondVarintField(expectedWithout3);
        writeCollidingField65(expectedWithout3);
        assertArrayEquals(expectedWithout3.toByteArray(), toBytes(without3));

        // Remove field 4 (I32)
        UnknownFields without4 = all.toBuilder().removeField(4).build();
        ProtoWriter expectedWithout4 = scratch();
        writeFirstVarintField(expectedWithout4);
        writeI64Field(expectedWithout4);
        writeLenField(expectedWithout4);
        writeGroupField(expectedWithout4);
        writeSecondVarintField(expectedWithout4);
        writeCollidingField65(expectedWithout4);
        assertArrayEquals(expectedWithout4.toByteArray(), toBytes(without4));

        // Remove field 5 (START_GROUP / END_GROUP including nested group #6)
        UnknownFields without5 = all.toBuilder().removeField(5).build();
        ProtoWriter expectedWithout5 = scratch();
        writeFirstVarintField(expectedWithout5);
        writeI64Field(expectedWithout5);
        writeLenField(expectedWithout5);
        writeI32Field(expectedWithout5);
        writeSecondVarintField(expectedWithout5);
        writeCollidingField65(expectedWithout5);
        assertArrayEquals(expectedWithout5.toByteArray(), toBytes(without5));

        // Remove multiple fields at once via removeFields(int...)
        UnknownFields without245 = all.toBuilder().removeFields(2, 4, 5).build();
        ProtoWriter expectedWithout245 = scratch();
        writeFirstVarintField(expectedWithout245);
        writeLenField(expectedWithout245);
        writeSecondVarintField(expectedWithout245);
        writeCollidingField65(expectedWithout245);
        assertArrayEquals(expectedWithout245.toByteArray(), toBytes(without245));

        // Remove all fields yields EMPTY
        UnknownFields.Builder drain = all.toBuilder().removeFields(1, 2, 3, 4, 5, 65);
        assertTrue(drain.isEmpty());
        assertSame(UnknownFields.EMPTY, drain.build());
    }

    @Test
    void builderRemoveFieldHandlesBitmaskCollisionsAndRepeatedCallsFastPath() {
        // 7, 71 (= 7 + 64), and 135 (= 7 + 128) all map to the same bit (bit 7) in the 64-bit mask
        UnknownFields.Builder b = UnknownFields.newBuilder()
            .mergeVarint(WireType.tag(7, WireType.VARINT), 100)
            .mergeVarint(WireType.tag(71, WireType.VARINT), 200)
            .mergeVarint(WireType.tag(135, WireType.VARINT), 300);

        b.removeField(7);
        ProtoWriter expected71And135 = scratch();
        expected71And135.writeInt32(71, 200);
        expected71And135.writeInt32(135, 300);
        assertArrayEquals(expected71And135.toByteArray(), toBytes(b.build()));

        b.removeField(71);
        ProtoWriter expected135 = scratch();
        expected135.writeInt32(135, 300);
        assertArrayEquals(expected135.toByteArray(), toBytes(b.build()));

        b.removeField(135);
        assertTrue(b.isEmpty());
        assertSame(UnknownFields.EMPTY, b.build());

        // Fast-path regression: repeated removeField(7) when builder holds large field #99 must be O(1)
        ProtoWriter large = ProtoWriter.of(20 * 1024);
        large.writeBytes(99, new byte[16 * 1024]);
        ProtoReader reader = ProtoReader.of(large.toByteArray());
        assertNotEquals(0, reader.readTag());
        UnknownFields.Builder largeBuilder = UnknownFields.newBuilder().merge(reader);
        long startNanos = System.nanoTime();
        for (int i = 0; i < 50_000; i++) {
            largeBuilder.removeField(7);
        }
        long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L;
        assertTrue(elapsedMs < 500L, "50,000 absent removeField calls took " + elapsedMs + " ms");
        assertEquals(large.toByteArray().length, largeBuilder.build().serializedSize());
    }

    @Test
    void serializedSizeExcludingAndWriteToExcludingCoverAllWireTypesAndOverloads() {
        UnknownFields all = buildAllWireTypesUnknownFields();
        byte[] allBytes = toBytes(all);

        // EMPTY cases
        assertExcluding(UnknownFields.EMPTY, new byte[0]);
        assertExcluding(UnknownFields.EMPTY, new byte[0], 1, 2);
        assertExcludingPartial(UnknownFields.EMPTY, new byte[0], new int[]{1, 2}, 0);
        assertExcludingPartial(UnknownFields.EMPTY, new byte[0], new int[]{1, 2}, 2);

        // count == 0 fast path (empty and partial array count == 0)
        assertExcluding(all, allBytes);
        assertExcludingPartial(all, allBytes, new int[]{1, 2, 3}, 0);
        assertExcludingPartial(all, allBytes, null, 0);

        // Absent / non-positive excluded field numbers
        assertExcluding(all, allBytes, 99, 100);
        assertExcluding(all, allBytes, 0, -5);

        // Exclude each wire type individually: VARINT (#1), I64 (#2), LEN (#3), I32 (#4), GROUP (#5)
        ProtoWriter expectedNo1 = scratch();
        writeI64Field(expectedNo1);
        writeLenField(expectedNo1);
        writeI32Field(expectedNo1);
        writeGroupField(expectedNo1);
        writeCollidingField65(expectedNo1);
        assertExcluding(all, expectedNo1.toByteArray(), 1);
        assertExcludingPartial(all, expectedNo1.toByteArray(), new int[]{1, 2, 3, 4}, 1);

        ProtoWriter expectedNo2 = scratch();
        writeFirstVarintField(expectedNo2);
        writeLenField(expectedNo2);
        writeI32Field(expectedNo2);
        writeGroupField(expectedNo2);
        writeSecondVarintField(expectedNo2);
        writeCollidingField65(expectedNo2);
        assertExcluding(all, expectedNo2.toByteArray(), 2);

        ProtoWriter expectedNo3 = scratch();
        writeFirstVarintField(expectedNo3);
        writeI64Field(expectedNo3);
        writeI32Field(expectedNo3);
        writeGroupField(expectedNo3);
        writeSecondVarintField(expectedNo3);
        writeCollidingField65(expectedNo3);
        assertExcluding(all, expectedNo3.toByteArray(), 3);

        ProtoWriter expectedNo4 = scratch();
        writeFirstVarintField(expectedNo4);
        writeI64Field(expectedNo4);
        writeLenField(expectedNo4);
        writeGroupField(expectedNo4);
        writeSecondVarintField(expectedNo4);
        writeCollidingField65(expectedNo4);
        assertExcluding(all, expectedNo4.toByteArray(), 4);

        ProtoWriter expectedNo5 = scratch();
        writeFirstVarintField(expectedNo5);
        writeI64Field(expectedNo5);
        writeLenField(expectedNo5);
        writeI32Field(expectedNo5);
        writeSecondVarintField(expectedNo5);
        writeCollidingField65(expectedNo5);
        assertExcluding(all, expectedNo5.toByteArray(), 5);

        // Exclude subset using partial array (only first 2 entries active: #1 and #5; trailing #2 and #3 ignored!)
        ProtoWriter expectedNo1And5 = scratch();
        writeI64Field(expectedNo1And5);
        writeLenField(expectedNo1And5);
        writeI32Field(expectedNo1And5);
        writeCollidingField65(expectedNo1And5);
        assertExcludingPartial(all, expectedNo1And5.toByteArray(), new int[]{1, 5, 2, 3}, 2);
        assertExcluding(all, expectedNo1And5.toByteArray(), 1, 5);

        // Exclude last field only (#65) to verify bitmask collision with #1 keeps #1 intact
        ProtoWriter expectedNo65 = scratch();
        writeFirstVarintField(expectedNo65);
        writeI64Field(expectedNo65);
        writeLenField(expectedNo65);
        writeI32Field(expectedNo65);
        writeGroupField(expectedNo65);
        writeSecondVarintField(expectedNo65);
        assertExcluding(all, expectedNo65.toByteArray(), 65);

        // Exclude all fields -> size 0, writes 0 bytes
        assertExcluding(all, new byte[0], 1, 2, 3, 4, 5, 65);
        assertExcludingPartial(all, new byte[0], new int[]{1, 2, 3, 4, 5, 65, 99}, 6);

        // Invalid count checks
        ProtoWriter scratch = scratch();
        assertThrows(IllegalArgumentException.class,
            () -> UnknownFieldsSupport.serializedSizeExcluding(all, new int[]{1}, -1));
        assertThrows(IllegalArgumentException.class,
            () -> UnknownFieldsSupport.serializedSizeExcluding(all, new int[]{1}, 2));
        assertThrows(IllegalArgumentException.class,
            () -> UnknownFieldsSupport.serializedSizeExcluding(all, null, 1));
        assertThrows(IllegalArgumentException.class,
            () -> UnknownFieldsSupport.writeToExcluding(all, scratch, new int[]{1}, -1));
        assertThrows(IllegalArgumentException.class,
            () -> UnknownFieldsSupport.writeToExcluding(all, scratch, new int[]{1}, 2));
        assertThrows(IllegalArgumentException.class,
            () -> UnknownFieldsSupport.writeToExcluding(all, scratch, null, 1));
    }

    @Test
    void builderSeededWithNullExistingStartsEmpty() {
        ProtoWriter in = scratch();
        in.writeInt32(8, 55);
        ProtoReader r = ProtoReader.of(in.toByteArray());
        assertEquals(WireType.tag(8, WireType.VARINT), r.readTag());

        UnknownFields u1 = UnknownFields.newBuilder(null).merge(r).build();
        assertArrayEquals(in.toByteArray(), toBytes(u1));

        UnknownFields u2 = UnknownFields.newBuilder(null)
            .mergeVarint(WireType.tag(9, WireType.VARINT), -3)
            .build();
        ProtoWriter expected = scratch();
        expected.writeInt32(9, -3);
        assertArrayEquals(expected.toByteArray(), toBytes(u2));
    }

    @Test
    void deepNestedGroupExceedingDefaultMaxDepthCanBeFilteredAndRemoved() {
        final int depth = 120;
        ProtoWriter groupWriter = scratch();
        for (int i = 0; i < depth; i++) {
            groupWriter.writeTag(i == 0 ? 5 : 6, WireType.START_GROUP);
        }
        groupWriter.writeInt32(1, 42);
        for (int i = depth - 1; i >= 0; i--) {
            groupWriter.writeTag(i == 0 ? 5 : 6, WireType.END_GROUP);
        }
        byte[] groupBytes = groupWriter.toByteArray();

        ProtoWriter siblingWriter = scratch();
        siblingWriter.writeInt32(9, 77);
        byte[] siblingBytes = siblingWriter.toByteArray();

        ProtoWriter allWriter = scratch();
        allWriter.writeRawBytes(groupBytes, 0, groupBytes.length);
        allWriter.writeRawBytes(siblingBytes, 0, siblingBytes.length);
        byte[] raw = allWriter.toByteArray();

        // Sanity check: default maxDepth (100) rejects depth 120
        ProtoReader defaultDepthReader = ProtoReader.of(raw);
        assertEquals(WireType.tag(5, WireType.START_GROUP), defaultDepthReader.readTag());
        assertThrows(ProtoException.class, () -> UnknownFields.newBuilder().merge(defaultDepthReader));

        // Capture with higher caller-configured maxDepth = 200
        ProtoReader deepReader = ProtoReader.of(raw, ProtoLimits.of(ProtoLimits.DEFAULT_MAX_MESSAGE_SIZE, 200));
        UnknownFields.Builder builder = UnknownFields.newBuilder();
        while (deepReader.readTag() != 0) {
            builder.merge(deepReader);
        }
        UnknownFields captured = builder.build();
        assertArrayEquals(raw, toBytes(captured));

        // Filtering and removing must succeed even though depth (120) > DEFAULT_MAX_DEPTH (100)
        assertExcluding(captured, siblingBytes, 5);
        assertExcluding(captured, groupBytes, 9);
        assertExcludingPartial(captured, siblingBytes, new int[]{5, 9}, 1);
        assertExcludingPartial(captured, new byte[0], new int[]{5, 9}, 2);

        assertArrayEquals(siblingBytes, toBytes(captured.toBuilder().removeField(5).build()));
        assertArrayEquals(groupBytes, toBytes(captured.toBuilder().removeField(9).build()));
        assertArrayEquals(siblingBytes, toBytes(captured.toBuilder().removeFields(5, 99).build()));
        assertSame(UnknownFields.EMPTY, captured.toBuilder().removeFields(5, 9).build());
    }

    @Test
    void builderMergeUnknownFieldsInvalidatesPresentMask() {
        UnknownFields u1 = UnknownFields.newBuilder()
            .mergeVarint(WireType.tag(1, WireType.VARINT), 11)
            .build();
        UnknownFields u2 = UnknownFields.newBuilder()
            .mergeVarint(WireType.tag(2, WireType.VARINT), 22)
            .build();
        byte[] u1Bytes = toBytes(u1);

        // Builder with field 1 -> merge(u2 with field 2) -> removeField(2) removes field 2
        UnknownFields.Builder b1 = UnknownFields.newBuilder()
            .mergeVarint(WireType.tag(1, WireType.VARINT), 11);
        b1.merge(u2);
        b1.removeField(2);
        assertArrayEquals(u1Bytes, toBytes(b1.build()));

        // Seeded builder with tightened presentMask -> merge(u2) -> removeField(2) removes field 2
        UnknownFields.Builder bTight = u1.toBuilder();
        bTight.removeField(99); // tightens presentMask to bit 1 only
        bTight.merge(u2);       // must reset presentMask
        bTight.removeField(2);
        assertArrayEquals(u1Bytes, toBytes(bTight.build()));

        // Empty builder -> merge(u1) -> removeField(1) yields EMPTY without mutating u1
        UnknownFields.Builder bEmpty = UnknownFields.newBuilder().merge(u1);
        bEmpty.removeField(1);
        assertTrue(bEmpty.isEmpty());
        assertSame(UnknownFields.EMPTY, bEmpty.build());
        assertArrayEquals(u1Bytes, toBytes(u1));
    }

    @Test
    void bitmaskBoundariesAndMaxFieldNumberNegativeSignedTags() {
        final int f64 = 64;
        final int f128 = 128;
        final int fMax = WireType.MAX_FIELD_NUMBER; // 536_870_911; signed tag is negative!
        assertTrue(WireType.tag(fMax, WireType.VARINT) < 0);
        assertTrue(WireType.tag(fMax, WireType.LEN) < 0);

        // Build via merge(ProtoReader) with VARINT on 64 & 128 and LEN on MAX_FIELD_NUMBER
        ProtoWriter raw = scratch();
        raw.writeInt32(f64, 640);
        raw.writeInt32(f128, -1280);
        raw.writeString(fMax, "max-field");
        byte[] allBytes = raw.toByteArray();

        ProtoReader reader = ProtoReader.of(allBytes);
        UnknownFields.Builder fromReader = UnknownFields.newBuilder();
        while (reader.readTag() != 0) {
            fromReader.merge(reader);
        }
        UnknownFields u = fromReader.build();
        assertArrayEquals(allBytes, toBytes(u));

        // Build via mergeVarint for 64, 128, and MAX_FIELD_NUMBER (negative signed tag + negative value)
        UnknownFields uVarints = UnknownFields.newBuilder()
            .mergeVarint(WireType.tag(f64, WireType.VARINT), 640)
            .mergeVarint(WireType.tag(f128, WireType.VARINT), -1280)
            .mergeVarint(WireType.tag(fMax, WireType.VARINT), -1)
            .build();
        ProtoWriter expectedVarints = scratch();
        expectedVarints.writeInt32(f64, 640);
        expectedVarints.writeInt32(f128, -1280);
        expectedVarints.writeInt32(fMax, -1);
        assertArrayEquals(expectedVarints.toByteArray(), toBytes(uVarints));

        // Verify removeField / removeFields across bit-0 collision (64 & 128) and bit-63 (MAX_FIELD_NUMBER)
        ProtoWriter expected128AndMax = scratch();
        expected128AndMax.writeInt32(f128, -1280);
        expected128AndMax.writeString(fMax, "max-field");
        assertArrayEquals(expected128AndMax.toByteArray(), toBytes(u.toBuilder().removeField(f64).build()));

        ProtoWriter expected64And128 = scratch();
        expected64And128.writeInt32(f64, 640);
        expected64And128.writeInt32(f128, -1280);
        assertArrayEquals(expected64And128.toByteArray(), toBytes(u.toBuilder().removeField(fMax).build()));

        ProtoWriter expected128Only = scratch();
        expected128Only.writeInt32(f128, -1280);
        assertArrayEquals(expected128Only.toByteArray(), toBytes(u.toBuilder().removeFields(f64, fMax).build()));
        assertSame(UnknownFields.EMPTY, u.toBuilder().removeFields(f64, f128, fMax).build());

        // Verify serializedSizeExcluding / writeToExcluding for 64, 128, MAX_FIELD_NUMBER
        assertExcluding(u, expected128AndMax.toByteArray(), f64);
        assertExcluding(u, expected64And128.toByteArray(), fMax);
        assertExcluding(u, expected128Only.toByteArray(), f64, fMax);
        assertExcludingPartial(u, expected128Only.toByteArray(), new int[]{f64, fMax, f128}, 2);
        assertExcluding(u, new byte[0], f64, f128, fMax);

        ProtoWriter expectedVarintsNoMax = scratch();
        expectedVarintsNoMax.writeInt32(f64, 640);
        expectedVarintsNoMax.writeInt32(f128, -1280);
        assertExcluding(uVarints, expectedVarintsNoMax.toByteArray(), fMax);
        assertArrayEquals(expectedVarintsNoMax.toByteArray(), toBytes(uVarints.toBuilder().removeField(fMax).build()));
    }

    @Test
    void protoReaderCaptureAndSubReaderEdgeCases() {
        byte[] padded = new byte[10];

        // subReader validates null and maxMessageSize, and inherits current nesting depth
        ProtoReader limited = ProtoReader.of(new byte[0], ProtoLimits.of(4, 1));
        assertThrows(NullPointerException.class, () -> limited.subReader(null));
        assertThrows(ProtoException.class, () -> limited.subReader(new byte[5]));
        assertEquals(4, limited.subReader(new byte[4]).maxMessageSize());
        assertEquals(1, limited.subReader(new byte[4]).maxDepth());

        // Valid leaf message at depth == 1 can create a subReader; skipping a nested group inside subReader exceeds maxDepth 1
        ProtoWriter groupW = scratch();
        writeGroupField(groupW);
        byte[] groupBytes = groupW.toByteArray();
        ProtoWriter outerBytes = scratch();
        outerBytes.writeBytes(1, new byte[0]);
        ProtoReader depthReader = ProtoReader.of(outerBytes.toByteArray(), 0, outerBytes.position(), ProtoLimits.of(1024, 1));
        assertEquals(WireType.tag(1, WireType.LEN), depthReader.readTag());
        depthReader.readMessage(new io.github.rawvoid.protovia.ProtoCodec<Object>() {
            @Override
            public Class<Object> type() {
                return Object.class;
            }

            @Override
            public int computeSize(Object value) {
                return 0;
            }

            @Override
            public void writeTo(ProtoWriter writer, Object value) {
            }

            @Override
            public Object readFrom(ProtoReader r) {
                ProtoReader sub = r.subReader(groupBytes);
                assertEquals(WireType.tag(5, WireType.START_GROUP), sub.readTag());
                assertThrows(ProtoException.class, sub::skipField);
                return null;
            }
        });

        // captureField() with lastTag == 0 and sink == null
        ProtoReader fresh = ProtoReader.of(padded);
        WireSpi.RawFieldSink noopSink = (t, b, o, l) -> fail("sink must not be invoked");
        assertThrows(ProtoException.class, () -> WireSpi.captureField(fresh, noopSink));
        assertThrows(NullPointerException.class, () -> WireSpi.captureField(fresh, null));

        // captureField() with START_GROUP captures exact group bytes
        ProtoReader groupReader = ProtoReader.of(groupBytes);
        assertEquals(WireType.tag(5, WireType.START_GROUP), groupReader.readTag());
        ProtoWriter capturedGroup = scratch();
        WireSpi.captureField(groupReader, (tag, buf, off, len) -> {
            capturedGroup.writeUInt32NoTag(tag);
            capturedGroup.writeRawBytes(buf, off, len);
        });
        assertArrayEquals(groupBytes, capturedGroup.toByteArray());
        assertEquals(0, groupReader.readTag());

        // captureField() and Builder.merge() on END_GROUP, wire type 6, and wire type 7
        UnknownFields existing = UnknownFields.newBuilder()
            .mergeVarint(WireType.tag(1, WireType.VARINT), 7)
            .build();
        int[] badTags = {
            WireType.tag(2, WireType.END_GROUP),
            WireType.tag(2, 6),
            WireType.tag(2, 7)
        };
        for (int badTag : badTags) {
            ProtoWriter badBuf = scratch();
            badBuf.writeUInt32NoTag(badTag);
            byte[] badBytes = badBuf.toByteArray();

            ProtoReader r2 = ProtoReader.of(badBytes);
            assertEquals(badTag, r2.readTag());
            assertThrows(ProtoException.class, () -> WireSpi.captureField(r2, noopSink));

            ProtoReader r3 = ProtoReader.of(badBytes);
            assertEquals(badTag, r3.readTag());
            UnknownFields.Builder seeded = existing.toBuilder();
            assertThrows(ProtoException.class, () -> seeded.merge(r3));
            // Validation failed before ensureBuffer(), so seeded base was never copied
            assertSame(existing, seeded.build());
        }
    }

    @Test
    void filteringNullWriterInvalidCountOnEmptyAndDuplicateExcludedFields() {
        UnknownFields all = buildAllWireTypesUnknownFields();

        // UnknownFieldsSupport rejects null fields/writer and external re-registration
        ProtoWriter scratch = scratch();
        assertThrows(NullPointerException.class,
            () -> UnknownFieldsSupport.serializedSizeExcluding(null, new int[]{1}, 1));
        assertThrows(NullPointerException.class,
            () -> UnknownFieldsSupport.writeToExcluding(null, scratch, new int[]{1}, 1));
        assertThrows(NullPointerException.class,
            () -> UnknownFieldsSupport.writeToExcluding(UnknownFields.EMPTY, null, new int[]{1}, 1));
        assertThrows(NullPointerException.class,
            () -> UnknownFieldsSupport.writeToExcluding(all, null, new int[]{1}, 1));
        assertThrows(IllegalStateException.class,
            () -> UnknownFieldsSupport.register(new UnknownFieldsSupport.Access() {
                @Override
                public int serializedSizeExcluding(UnknownFields fields, int[] excludedFieldNumbers, int count) {
                    return -999;
                }

                @Override
                public void writeToExcluding(
                    UnknownFields fields, ProtoWriter writer, int[] excludedFieldNumbers, int count) {
                    fail("fake accessor must never be registered");
                }
            }));
        assertEquals(all.serializedSize(), UnknownFieldsSupport.serializedSizeExcluding(all, null, 0));

        // Invalid count on EMPTY throws IllegalArgumentException for both size and write
        assertThrows(IllegalArgumentException.class,
            () -> UnknownFieldsSupport.serializedSizeExcluding(UnknownFields.EMPTY, new int[]{1}, -1));
        assertThrows(IllegalArgumentException.class,
            () -> UnknownFieldsSupport.serializedSizeExcluding(UnknownFields.EMPTY, new int[]{1}, 2));
        assertThrows(IllegalArgumentException.class,
            () -> UnknownFieldsSupport.serializedSizeExcluding(UnknownFields.EMPTY, null, 1));
        assertThrows(IllegalArgumentException.class,
            () -> UnknownFieldsSupport.writeToExcluding(UnknownFields.EMPTY, scratch, new int[]{1}, -1));
        assertThrows(IllegalArgumentException.class,
            () -> UnknownFieldsSupport.writeToExcluding(UnknownFields.EMPTY, scratch, new int[]{1}, 2));
        assertThrows(IllegalArgumentException.class,
            () -> UnknownFieldsSupport.writeToExcluding(UnknownFields.EMPTY, scratch, null, 1));

        // Duplicate excluded field numbers in removeFields, serializedSizeExcluding, and writeToExcluding
        ProtoWriter expectedWithout2 = scratch();
        writeFirstVarintField(expectedWithout2);
        writeLenField(expectedWithout2);
        writeI32Field(expectedWithout2);
        writeGroupField(expectedWithout2);
        writeSecondVarintField(expectedWithout2);
        writeCollidingField65(expectedWithout2);
        byte[] without2Bytes = expectedWithout2.toByteArray();

        assertArrayEquals(without2Bytes, toBytes(all.toBuilder().removeFields(2, 2).build()));
        assertExcluding(all, without2Bytes, 2, 2);
        assertExcludingPartial(all, without2Bytes, new int[]{2, 2, 3}, 2);
    }

    private static UnknownFields buildAllWireTypesUnknownFields() {
        ProtoWriter w = scratch();
        writeFirstVarintField(w);
        writeI64Field(w);
        writeLenField(w);
        writeI32Field(w);
        writeGroupField(w);
        writeSecondVarintField(w);
        writeCollidingField65(w);

        ProtoReader r = ProtoReader.of(w.toByteArray());
        UnknownFields.Builder b = UnknownFields.newBuilder();
        while (r.readTag() != 0) {
            b.merge(r);
        }
        return b.build();
    }

    private static void writeFirstVarintField(ProtoWriter w) {
        w.writeInt32(1, 42);
    }

    private static void writeI64Field(ProtoWriter w) {
        w.writeFixed64(2, 0x0102030405060708L);
    }

    private static void writeLenField(ProtoWriter w) {
        w.writeString(3, "hello-world");
    }

    private static void writeI32Field(ProtoWriter w) {
        w.writeFixed32(4, 0x12345678);
    }

    private static void writeGroupField(ProtoWriter w) {
        w.writeTag(5, WireType.START_GROUP);
        w.writeInt32(1, 999);
        w.writeFixed64(2, 0x1122334455667788L);
        w.writeTag(6, WireType.START_GROUP);
        w.writeString(3, "nested-group");
        w.writeTag(6, WireType.END_GROUP);
        w.writeTag(5, WireType.END_GROUP);
    }

    private static void writeSecondVarintField(ProtoWriter w) {
        w.writeInt32(1, -7);
    }

    private static void writeCollidingField65(ProtoWriter w) {
        w.writeInt32(65, 650);
    }

    private static void assertExcluding(UnknownFields u, byte[] expected, int... excluded) {
        int count = excluded == null ? 0 : excluded.length;
        int size = UnknownFieldsSupport.serializedSizeExcluding(u, excluded, count);
        assertEquals(expected.length, size);
        ProtoWriter out = ProtoWriter.of(size);
        UnknownFieldsSupport.writeToExcluding(u, out, excluded, count);
        assertArrayEquals(expected, out.finish());
    }

    private static void assertExcludingPartial(UnknownFields u, byte[] expected, int[] excluded, int count) {
        int size = UnknownFieldsSupport.serializedSizeExcluding(u, excluded, count);
        assertEquals(expected.length, size);
        ProtoWriter out = ProtoWriter.of(size);
        UnknownFieldsSupport.writeToExcluding(u, out, excluded, count);
        assertArrayEquals(expected, out.finish());
    }

    private static byte[] toBytes(UnknownFields u) {
        ProtoWriter out = ProtoWriter.of(u.serializedSize());
        u.writeTo(out);
        return out.finish();
    }

    private static ProtoWriter scratch() {
        return ProtoWriter.of(4096);
    }

    @Test
    void rawBufferGrowthAcrossAllWireTypesViaWireSpiCaptureField() {
        byte[] blob100 = new byte[100];
        byte[] blob1200 = new byte[1200];
        byte[] blob5000 = new byte[5000];
        byte[] blob12000 = new byte[12000];
        for (int i = 0; i < blob12000.length; i++) {
            byte v = (byte) (i * 31 + 7);
            if (i < blob100.length) {
                blob100[i] = v;
            }
            if (i < blob1200.length) {
                blob1200[i] = v;
            }
            if (i < blob5000.length) {
                blob5000[i] = v;
            }
            blob12000[i] = v;
        }

        ProtoWriter in = ProtoWriter.of(32 * 1024);
        in.writeInt32(1, -1);
        in.writeInt64(2, Long.MAX_VALUE);
        in.writeFixed32(3, 0xCAFEBABE);
        in.writeFixed64(4, 0x0102030405060708L);
        in.writeBytes(5, blob100);
        in.writeBytes(6, blob1200);
        in.writeTag(7, WireType.START_GROUP);
        in.writeInt32(10, 42);
        in.writeFixed32(11, 0x11223344);
        in.writeFixed64(12, 0x8877665544332211L);
        in.writeBytes(13, blob5000);
        in.writeTag(7, WireType.END_GROUP);
        in.writeBytes(8, blob12000);
        in.writeFixed32(9, 0xDEADBEEF);
        byte[] input = in.toByteArray();
        assertTrue(input.length > 18_000, "Expected multi-KB payload forcing repeated RawBuffer growth");

        // Capture directly through WireSpi.captureField to verify raw tags and slice boundaries.
        ProtoReader spiReader = ProtoReader.of(input);
        int[] capturedTags = new int[16];
        int[] capturedLengths = new int[16];
        int[] count = {0};
        while (spiReader.readTag() != 0) {
            int idx = count[0]++;
            WireSpi.captureField(spiReader, (tag, buf, off, len) -> {
                capturedTags[idx] = tag;
                capturedLengths[idx] = len;
                assertTrue(off >= 0 && len >= 0 && off + len <= buf.length);
            });
        }
        assertEquals(9, count[0]);
        assertEquals(WireType.tag(1, WireType.VARINT), capturedTags[0]);
        assertEquals(10, capturedLengths[0]);
        assertEquals(WireType.tag(3, WireType.I32), capturedTags[2]);
        assertEquals(4, capturedLengths[2]);
        assertEquals(WireType.tag(4, WireType.I64), capturedTags[3]);
        assertEquals(8, capturedLengths[3]);
        assertEquals(WireType.tag(7, WireType.START_GROUP), capturedTags[6]);
        assertTrue(capturedLengths[6] > 5000);

        // Capture via UnknownFields.Builder (which routes through WireSpi.captureField into private RawBuffer).
        ProtoReader reader = ProtoReader.of(input);
        UnknownFields.Builder builder = UnknownFields.newBuilder();
        while (reader.readTag() != 0) {
            builder.merge(reader);
        }
        UnknownFields captured = builder.build();
        assertEquals(input.length, captured.serializedSize());
        assertArrayEquals(input, toBytes(captured));
        assertArrayEquals(input, captured.toByteArray());

        assertThrows(NullPointerException.class,
            () -> WireSpi.captureField(null, (t, b, o, l) -> fail("must not invoke")));
        assertThrows(NullPointerException.class, () -> WireSpi.captureField(reader, null));
    }
}
