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

package io.github.rawvoid.protovia.itest;

import io.github.rawvoid.protovia.ProtoException;
import io.github.rawvoid.protovia.Protovia;
import io.github.rawvoid.protovia.UnknownFields;
import io.github.rawvoid.protovia.codec.ProtoCodec;
import io.github.rawvoid.protovia.collect.DoubleArrayList;
import io.github.rawvoid.protovia.collect.FloatArrayList;
import io.github.rawvoid.protovia.collect.IntArrayList;
import io.github.rawvoid.protovia.collect.LongArrayList;
import io.github.rawvoid.protovia.itest.model.Address;
import io.github.rawvoid.protovia.itest.model.Contact;
import io.github.rawvoid.protovia.itest.model.CountingBytesVal;
import io.github.rawvoid.protovia.itest.model.CountingBytesValAdapter;
import io.github.rawvoid.protovia.itest.model.CountingDeterministicMap;
import io.github.rawvoid.protovia.itest.model.CountingDeterministicNested;
import io.github.rawvoid.protovia.itest.model.CountingKey;
import io.github.rawvoid.protovia.itest.model.CountingKeyAdapter;
import io.github.rawvoid.protovia.itest.model.CountingSetterPojo;
import io.github.rawvoid.protovia.itest.model.CountingStringVal;
import io.github.rawvoid.protovia.itest.model.CountingStringValAdapter;
import io.github.rawvoid.protovia.itest.model.CountingU64Key;
import io.github.rawvoid.protovia.itest.model.CountingU64KeyAdapter;
import io.github.rawvoid.protovia.itest.model.FlatAllFeatures;
import io.github.rawvoid.protovia.itest.model.LinkedListModel;
import io.github.rawvoid.protovia.itest.model.MultiEnumOneofEnvelope;
import io.github.rawvoid.protovia.itest.model.PackedOptModel;
import io.github.rawvoid.protovia.itest.model.Picker;
import io.github.rawvoid.protovia.itest.model.SortedByField;
import io.github.rawvoid.protovia.itest.model.Status;
import io.github.rawvoid.protovia.itest.model.User;
import io.github.rawvoid.protovia.itest.model.Wave2AdaptedModel;
import io.github.rawvoid.protovia.itest.model.Wave3InterleavedOneofPojo;
import io.github.rawvoid.protovia.itest.model.Wave3InterleavedOneofPojoProtoCodec;
import io.github.rawvoid.protovia.itest.model.Wave3SpeculativePojo;
import io.github.rawvoid.protovia.itest.model.Wave3SpeculativePojoProtoCodec;
import io.github.rawvoid.protovia.itest.model.WideSplitPojo;
import io.github.rawvoid.protovia.itest.model.WideSplitRecord;
import io.github.rawvoid.protovia.itest.model.WideSplitPojoProtoCodec;
import io.github.rawvoid.protovia.itest.model.WideSplitRecordProtoCodec;
import io.github.rawvoid.protovia.itest.model.WktAndPackedFixedModel;
import io.github.rawvoid.protovia.itest.model.WktOneofOnly;
import io.github.rawvoid.protovia.itest.model.WktOneofWithCacheFields;
import io.github.rawvoid.protovia.wire.ProtoReader;
import io.github.rawvoid.protovia.wire.ProtoWriter;
import io.github.rawvoid.protovia.wire.SizeCache;
import io.github.rawvoid.protovia.wire.WireType;
import io.github.rawvoid.protovia.wkt.Int32Value;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Integration tests for Commit 10 codegen optimizations.
 *
 * @author Rawvoid
 */
class CodecOptimizationTest {

    @Test
    void packedFixedMisalignedLengthsThrowProtoException() {
        // 8-byte fixed fields: 1 (doubles), 2 (fixed64), 3 (sfixed64), 9 (double[]), 11 (fixed64 long[]), 14 (DoubleArrayList)
        for (int fieldNum : new int[]{1, 2, 3, 9, 11, 14}) {
            for (int badLen : new int[]{1, 7, 9, 15}) {
                byte[] wire = packedBytes(fieldNum, new byte[badLen]);
                assertThrows(ProtoException.class,
                    () -> Protovia.fromBytes(wire, PackedOptModel.class),
                    () -> "expected ProtoException for 8-byte field " + fieldNum + " with len " + badLen);
            }
            // Empty packed chunk (len = 0) is aligned and valid.
            PackedOptModel empty = Protovia.fromBytes(packedBytes(fieldNum, new byte[0]), PackedOptModel.class);
            assertTrue(empty.doubles.isEmpty());
        }

        // 4-byte fixed fields: 4 (floats), 5 (fixed32), 6 (sfixed32), 10 (float[]), 12 (fixed32 int[])
        for (int fieldNum : new int[]{4, 5, 6, 10, 12}) {
            for (int badLen : new int[]{1, 2, 3, 5, 7}) {
                byte[] wire = packedBytes(fieldNum, new byte[badLen]);
                assertThrows(ProtoException.class,
                    () -> Protovia.fromBytes(wire, PackedOptModel.class),
                    () -> "expected ProtoException for 4-byte field " + fieldNum + " with len " + badLen);
            }
            PackedOptModel empty = Protovia.fromBytes(packedBytes(fieldNum, new byte[0]), PackedOptModel.class);
            assertTrue(empty.floats.isEmpty());
        }
    }

    @Test
    void packedFixedPreallocatesExactCapacityAndVarintAvoidsAmplification() throws Exception {
        final int count = 100_000;

        // 100,000 packed doubles = 800,000 wire bytes -> exact backing array length 100,000 (NOT 800,000).
        ProtoWriter dblPayload = ProtoWriter.growing();
        for (int i = 0; i < count; i++) {
            dblPayload.writeDoubleNoTag(i * 0.5);
        }
        byte[] dblWire = packedBytes(1, dblPayload.toByteArray());
        PackedOptModel dblDecoded = Protovia.fromBytes(dblWire, PackedOptModel.class);
        assertEquals(count, dblDecoded.doubles.size());
        assertInstanceOf(DoubleArrayList.class, dblDecoded.doubles);
        assertEquals(count, backingArrayLength(dblDecoded.doubles));
        assertEquals(42.5, dblDecoded.doubles.get(85));

        // 100,000 packed floats = 400,000 wire bytes -> exact backing array length 100,000 (NOT 400,000).
        ProtoWriter fltPayload = ProtoWriter.growing();
        for (int i = 0; i < count; i++) {
            fltPayload.writeFloatNoTag(i * 0.25f);
        }
        byte[] fltWire = packedBytes(4, fltPayload.toByteArray());
        PackedOptModel fltDecoded = Protovia.fromBytes(fltWire, PackedOptModel.class);
        assertEquals(count, fltDecoded.floats.size());
        assertInstanceOf(FloatArrayList.class, fltDecoded.floats);
        assertEquals(count, backingArrayLength(fltDecoded.floats));

        // 100,000 packed 6-byte varint longs = 600,000 wire bytes -> exact SWAR countPackedVarints capacity 100,000.
        long sixByteValue = 1L << 38;
        ProtoWriter varintPayload = ProtoWriter.growing();
        for (int i = 0; i < count; i++) {
            varintPayload.writeUInt64NoTag(sixByteValue + i);
        }
        byte[] rawVarints = varintPayload.toByteArray();
        assertEquals(count * 6, rawVarints.length);
        byte[] varintWire = packedBytes(7, rawVarints);
        PackedOptModel varintDecoded = Protovia.fromBytes(varintWire, PackedOptModel.class);
        assertEquals(count, varintDecoded.varintLongs.size());
        assertInstanceOf(LongArrayList.class, varintDecoded.varintLongs);
        int capacity = backingArrayLength(varintDecoded.varintLongs);
        assertEquals(count, capacity, "expected exact SWAR backing capacity 100000, got " + capacity);
        assertEquals(sixByteValue + 1234, varintDecoded.varintLongs.get(1234));
    }

    @Test
    void deterministicMapCachesSortAndInvokesAdapterToWireExactlyOncePerEntry() {
        final int n = 50;

        // 1. Adapted String-key map -> String value
        CountingDeterministicMap msg = new CountingDeterministicMap();
        for (int i = n - 1; i >= 0; i--) {
            String key = String.format("k%03d", (i * 17) % n);
            msg.labels.put(new CountingKey(key), "v" + key);
        }
        CountingKeyAdapter.reset();
        byte[] bytes = Protovia.toBytes(msg);
        assertEquals(n, CountingKeyAdapter.toWireCalls(), "toWire must run exactly once per entry");

        // Verify wire order is strictly ascending.
        List<String> wireKeys = readStringMapKeys(bytes, 1);
        assertEquals(n, wireKeys.size());
        for (int i = 0; i < n; i++) {
            assertEquals(String.format("k%03d", i), wireKeys.get(i));
        }
        assertEquals(msg.labels, Protovia.fromBytes(bytes, CountingDeterministicMap.class).labels);

        // Direct writeTo without SizeCache writes identical bytes.
        ProtoCodec<CountingDeterministicMap> codec = Protovia.codec(CountingDeterministicMap.class);
        ProtoWriter direct = ProtoWriter.of(codec.computeSize(msg));
        codec.writeTo(direct, msg);
        assertArrayEquals(bytes, direct.finish());

        // 2. Adapted String-key map -> nested Address message value
        CountingDeterministicMap addrMsg = new CountingDeterministicMap();
        for (int i = n - 1; i >= 0; i--) {
            String key = String.format("a%03d", (i * 23) % n);
            addrMsg.addresses.put(new CountingKey(key), new Address("City-" + key, "Street-" + key));
        }
        CountingKeyAdapter.reset();
        byte[] addrBytes = Protovia.toBytes(addrMsg);
        assertEquals(n, CountingKeyAdapter.toWireCalls(), "toWire must run exactly once per entry for message map");
        assertEquals(addrMsg.addresses, Protovia.fromBytes(addrBytes, CountingDeterministicMap.class).addresses);

        ProtoWriter directAddr = ProtoWriter.of(codec.computeSize(addrMsg));
        codec.writeTo(directAddr, addrMsg);
        assertArrayEquals(addrBytes, directAddr.finish());

        // 3. Adapted UINT64-key map -> verifies unsigned wire order + 1x toWire
        CountingDeterministicMap u64Msg = new CountingDeterministicMap();
        u64Msg.unsignedEntries.put(new CountingU64Key(-1L), "max-u64");
        u64Msg.unsignedEntries.put(new CountingU64Key(Long.MIN_VALUE), "mid-high");
        u64Msg.unsignedEntries.put(new CountingU64Key(42L), "forty-two");
        u64Msg.unsignedEntries.put(new CountingU64Key(0L), "zero");
        u64Msg.unsignedEntries.put(new CountingU64Key(1L), "one");
        u64Msg.unsignedEntries.put(new CountingU64Key(Long.MAX_VALUE), "max-s64");
        CountingU64KeyAdapter.reset();
        byte[] u64Bytes = Protovia.toBytes(u64Msg);
        assertEquals(6, CountingU64KeyAdapter.toWireCalls());
        List<Long> u64WireKeys = readUInt64MapKeys(u64Bytes, 3);
        assertEquals(List.of(0L, 1L, 42L, Long.MAX_VALUE, Long.MIN_VALUE, -1L), u64WireKeys);
        assertEquals(u64Msg.unsignedEntries, Protovia.fromBytes(u64Bytes, CountingDeterministicMap.class).unsignedEntries);

        // 4. Nested deterministic maps inside deterministic outer map (SizeCache object pre-order alignment)
        CountingDeterministicMap nestedMsg = new CountingDeterministicMap();
        CountingDeterministicNested innerB = new CountingDeterministicNested();
        innerB.inner.put(new CountingKey("z"), 26);
        innerB.inner.put(new CountingKey("a"), 1);
        CountingDeterministicNested innerA = new CountingDeterministicNested();
        innerA.inner.put(new CountingKey("y"), 25);
        innerA.inner.put(new CountingKey("b"), 2);
        innerA.inner.put(new CountingKey("m"), 13);
        nestedMsg.nestedMaps.put("outer-b", innerB);
        nestedMsg.nestedMaps.put("outer-a", innerA);
        CountingKeyAdapter.reset();
        byte[] nestedBytes = Protovia.toBytes(nestedMsg);
        assertEquals(5, CountingKeyAdapter.toWireCalls());
        ProtoWriter directNested = ProtoWriter.of(codec.computeSize(nestedMsg));
        codec.writeTo(directNested, nestedMsg);
        assertArrayEquals(nestedBytes, directNested.finish());
        CountingDeterministicMap decodedNested = Protovia.fromBytes(nestedBytes, CountingDeterministicMap.class);
        assertEquals(innerA.inner, decodedNested.nestedMaps.get("outer-a").inner);
        assertEquals(innerB.inner, decodedNested.nestedMaps.get("outer-b").inner);
    }

    @Test
    void flatMessagesSkipSizeCacheAndRoundTripCleanly() throws Exception {
        assertFalse(codecNeedsSizeCache(Address.class));
        Address addr = new Address("Tokyo", "Shibuya");
        assertEquals(addr, Protovia.fromBytes(Protovia.toBytes(addr), Address.class));

        assertFalse(codecNeedsSizeCache(FlatAllFeatures.class));
        FlatAllFeatures flat = new FlatAllFeatures();
        flat.id = 77;
        flat.name = "flat";
        flat.data = new byte[]{1, 2, 3};
        flat.status = Status.ACTIVE;
        flat.tags = List.of("a", "b");
        flat.unpackedNums = List.of(10, 20, 30);
        flat.choice = new FlatAllFeatures.Text("hello");
        FlatAllFeatures back = Protovia.fromBytes(Protovia.toBytes(flat), FlatAllFeatures.class);
        assertEquals(77, back.id);
        assertEquals("flat", back.name);
        assertArrayEquals(new byte[]{1, 2, 3}, back.data);
        assertEquals(Status.ACTIVE, back.status);
        assertEquals(List.of("a", "b"), back.tags);
        assertEquals(List.of(10, 20, 30), back.unpackedNums);
        assertEquals(new FlatAllFeatures.Text("hello"), back.choice);

        flat.choice = new FlatAllFeatures.Empty();
        assertEquals(new FlatAllFeatures.Empty(),
            Protovia.fromBytes(Protovia.toBytes(flat), FlatAllFeatures.class).choice);

        // Structured messages must keep needsSizeCache() == true.
        assertTrue(codecNeedsSizeCache(User.class));
        assertTrue(codecNeedsSizeCache(Contact.class));
        assertTrue(codecNeedsSizeCache(SortedByField.class));
        assertTrue(codecNeedsSizeCache(PackedOptModel.class));
        assertTrue(codecNeedsSizeCache(CountingDeterministicMap.class));
    }

    private static boolean codecNeedsSizeCache(Class<?> entityType) throws Exception {
        Object codec = Protovia.codec(entityType);
        java.lang.reflect.Method m = io.github.rawvoid.protovia.codec.GeneratedProtoCodec.class
            .getDeclaredMethod("needsSizeCache");
        m.setAccessible(true);
        return (boolean) m.invoke(codec);
    }

    @Test
    void pojoDecodeCachesCollectionsAndInvokesSettersAtMostOnce() {
        ProtoWriter wire = ProtoWriter.growing();
        List<Integer> expectedInts = new ArrayList<>();
        List<String> expectedStrings = new ArrayList<>();
        Map<String, Integer> expectedScores = new LinkedHashMap<>();
        IntArrayList expectedConcrete = new IntArrayList();

        // 50 unpacked ints (field 1)
        for (int i = 0; i < 50; i++) {
            wire.writeInt32(1, i);
            expectedInts.add(i);
        }
        // Two packed chunks of 50 ints each (field 1)
        for (int chunk = 0; chunk < 2; chunk++) {
            ProtoWriter packed = ProtoWriter.growing();
            for (int i = 0; i < 50; i++) {
                int v = 100 + chunk * 50 + i;
                packed.writeInt32NoTag(v);
                expectedInts.add(v);
            }
            byte[] pBytes = packed.toByteArray();
            wire.writeTag(1, WireType.LEN);
            wire.writeBytesNoTag(pBytes);
        }
        // 50 more unpacked ints (field 1)
        for (int i = 200; i < 250; i++) {
            wire.writeInt32(1, i);
            expectedInts.add(i);
        }
        // 100 strings (field 2)
        for (int i = 0; i < 100; i++) {
            String s = "str-" + i;
            wire.writeString(2, s);
            expectedStrings.add(s);
        }
        // 50 map entries (field 3)
        for (int i = 0; i < 50; i++) {
            String k = "k" + i;
            ProtoWriter entry = ProtoWriter.growing();
            entry.writeString(1, k);
            entry.writeInt32(2, i * 10);
            wire.writeTag(3, WireType.LEN);
            wire.writeBytesNoTag(entry.toByteArray());
            expectedScores.put(k, i * 10);
        }
        // 50 unpacked + 50 packed concrete IntArrayList (field 4)
        for (int i = 0; i < 50; i++) {
            wire.writeInt32(4, i);
            expectedConcrete.addInt(i);
        }
        ProtoWriter concretePacked = ProtoWriter.growing();
        for (int i = 50; i < 100; i++) {
            concretePacked.writeInt32NoTag(i);
            expectedConcrete.addInt(i);
        }
        wire.writeTag(4, WireType.LEN);
        wire.writeBytesNoTag(concretePacked.toByteArray());

        CountingSetterPojo decoded = Protovia.fromBytes(wire.toByteArray(), CountingSetterPojo.class);
        assertEquals(1, decoded.intsSetCount());
        assertEquals(1, decoded.stringsSetCount());
        assertEquals(1, decoded.scoresSetCount());
        assertEquals(1, decoded.concreteIntsSetCount());
        assertInstanceOf(IntArrayList.class, decoded.getInts());
        assertEquals(expectedInts, decoded.getInts());
        assertEquals(expectedStrings, decoded.getStrings());
        assertEquals(expectedScores, decoded.getScores());
        assertEquals(expectedConcrete, decoded.getConcreteInts());

        // When all fields are absent on wire, zero setters are called.
        CountingSetterPojo absent = Protovia.fromBytes(new byte[0], CountingSetterPojo.class);
        assertEquals(0, absent.intsSetCount());
        assertEquals(0, absent.stringsSetCount());
        assertEquals(0, absent.scoresSetCount());
        assertEquals(0, absent.concreteIntsSetCount());
    }

    @Test
    void wideSplitPojoRoundTripAndUnknownEnumExclusion() {
        assertTrue(hasDeclaredMethod(WideSplitPojoProtoCodec.class, "_readChunk_0"),
            "WideSplitPojoProtoCodec must take the split read path");
        WideSplitPojo msg = new WideSplitPojo();
        msg.f1 = 101;
        msg.f2 = "hello";
        msg.f3 = Status.ACTIVE;
        msg.f4 = List.of(1, 2, 3);
        msg.f5 = new int[]{10, 20, 30};
        msg.f6 = new LinkedHashMap<>();
        msg.f6.put("b", 2);
        msg.f6.put("a", 1);
        msg.f7 = Optional.of("opt-val");
        msg.f8 = new Address("Paris", "Rue de Rivoli");
        msg.f9 = List.of(1.5, 2.5);
        msg.f10 = 999_999_999L;
        msg.f31 = true;
        msg.f50 = "mid";
        msg.f56 = Status.BANNED;
        msg.f57 = List.of("x", "y");
        msg.f58 = new int[]{7, 8};
        msg.f59 = Map.of("k", 42);
        msg.f60 = "tail";
        msg.f75 = 75_000_000_000L;
        msg.f85 = "chunk2-tail";

        byte[] encoded = Protovia.toBytes(msg);
        WideSplitPojo back = Protovia.fromBytes(encoded, WideSplitPojo.class);
        assertEquals(101, back.f1);
        assertEquals("hello", back.f2);
        assertEquals(Status.ACTIVE, back.f3);
        assertEquals(List.of(1, 2, 3), back.f4);
        assertArrayEquals(new int[]{10, 20, 30}, back.f5);
        assertEquals(Map.of("a", 1, "b", 2), back.f6);
        assertEquals(Optional.of("opt-val"), back.f7);
        assertEquals(new Address("Paris", "Rue de Rivoli"), back.f8);
        assertEquals(List.of(1.5, 2.5), back.f9);
        assertEquals(999_999_999L, back.f10);
        assertTrue(back.f31);
        assertEquals("mid", back.f50);
        assertEquals(Status.BANNED, back.f56);
        assertEquals(List.of("x", "y"), back.f57);
        assertArrayEquals(new int[]{7, 8}, back.f58);
        assertEquals(Map.of("k", 42), back.f59);
        assertEquals("tail", back.f60);
        assertEquals(75_000_000_000L, back.f75);
        assertEquals("chunk2-tail", back.f85);

        // Unknown fields + enum exclusion across split chunks.
        ProtoWriter wire = ProtoWriter.growing();
        wire.writeEnum(3, 99);    // unrecognized enum in chunk 0
        wire.writeEnum(56, 88);   // unrecognized enum in chunk 1
        wire.writeInt32(999, 777); // genuinely unknown field
        WideSplitPojo withUnknown = Protovia.fromBytes(wire.toByteArray(), WideSplitPojo.class);
        assertEquals(Status.UNRECOGNIZED, withUnknown.f3);
        assertEquals(Status.UNRECOGNIZED, withUnknown.f56);
        assertFalse(withUnknown.unknown.isEmpty());

        // Overwrite f3 to a known enum value while leaving stale unknown entry 3 in withUnknown.unknown.
        withUnknown.f3 = Status.ACTIVE;
        byte[] reencoded = Protovia.toBytes(withUnknown);
        WideSplitPojo afterUpdate = Protovia.fromBytes(reencoded, WideSplitPojo.class);
        assertEquals(Status.ACTIVE, afterUpdate.f3);
        assertEquals(Status.UNRECOGNIZED, afterUpdate.f56);
        assertFalse(afterUpdate.unknown.isEmpty());
        // Verify field 3 is no longer duplicated in unknown fields (only 56 and 999 remain).
        List<Integer> unknownNumbers = readAllFieldNumbers(unknownBytes(afterUpdate.unknown));
        assertFalse(unknownNumbers.contains(3));
        assertTrue(unknownNumbers.contains(56));
        assertTrue(unknownNumbers.contains(999));
    }

    @Test
    void wideSplitRecordRoundTripMergeAndUnknownEnumExclusion() {
        assertTrue(hasDeclaredMethod(WideSplitRecordProtoCodec.class, "_readChunk_0"),
            "WideSplitRecordProtoCodec must take the split read path");
        // First decode from wire containing fields across all chunks + unknown enum + unknown field.
        ProtoWriter wire1 = ProtoWriter.growing();
        wire1.writeInt32(1, 10);
        wire1.writeString(2, "first");
        wire1.writeEnum(3, 99);
        wire1.writeInt32(4, 1);
        wire1.writeInt32(5, 100);
        wire1.writeString(7, "opt1");
        wire1.writeMessage(8, Protovia.codec(Address.class), new Address("NYC", "5th Ave"));
        wire1.writeBool(31, true);
        wire1.writeString(50, "fifty");
        wire1.writeEnum(56, 1); // ACTIVE
        wire1.writeString(57, "tag1");
        wire1.writeInt32(58, 7);
        wire1.writeString(60, "end1");
        wire1.writeInt64(75, 75_000_000_000L);
        wire1.writeString(85, "rec-tail1");
        wire1.writeInt32(888, 12345);

        WideSplitRecord rec1 = Protovia.fromBytes(wire1.toByteArray(), WideSplitRecord.class);
        assertEquals(10, rec1.f1());
        assertEquals("first", rec1.f2());
        assertEquals(Status.UNRECOGNIZED, rec1.f3());
        assertEquals(List.of(1), rec1.f4());
        assertArrayEquals(new int[]{100}, rec1.f5());
        assertEquals(Optional.of("opt1"), rec1.f7());
        assertEquals(new Address("NYC", "5th Ave"), rec1.f8());
        assertTrue(rec1.f31());
        assertEquals("fifty", rec1.f50());
        assertEquals(Status.ACTIVE, rec1.f56());
        assertEquals(List.of("tag1"), rec1.f57());
        assertArrayEquals(new int[]{7}, rec1.f58());
        assertEquals("end1", rec1.f60());
        assertEquals(75_000_000_000L, rec1.f75());
        assertEquals("rec-tail1", rec1.f85());
        assertFalse(rec1.unknown().isEmpty());

        // Round-trip rec1 bytes and verify exact equality of fields.
        WideSplitRecord rt = Protovia.fromBytes(Protovia.toBytes(rec1), WideSplitRecord.class);
        assertEquals(rec1.f1(), rt.f1());
        assertEquals(rec1.f2(), rt.f2());
        assertEquals(Status.UNRECOGNIZED, rt.f3());
        assertArrayEquals(rec1.f5(), rt.f5());
        assertEquals(rec1.f60(), rt.f60());
        assertEquals(rec1.f75(), rt.f75());
        assertEquals(rec1.f85(), rt.f85());

        // Merge second wire payload into rec1: arrays & lists append, f3 becomes ACTIVE and removes stale unknown 3.
        ProtoWriter wire2 = ProtoWriter.growing();
        wire2.writeEnum(3, 1); // ACTIVE
        wire2.writeInt32(4, 2);
        wire2.writeInt32(5, 200);
        wire2.writeInt32(58, 8);
        wire2.writeString(60, "end2");
        wire2.writeString(85, "rec-tail2");

        WideSplitRecord merged = Protovia.mergeFrom(wire2.toByteArray(), rec1);
        assertEquals(10, merged.f1());
        assertEquals("first", merged.f2());
        assertEquals(Status.ACTIVE, merged.f3());
        assertEquals(List.of(1, 2), merged.f4());
        assertArrayEquals(new int[]{100, 200}, merged.f5());
        assertArrayEquals(new int[]{7, 8}, merged.f58());
        assertEquals("end2", merged.f60());
        assertEquals(75_000_000_000L, merged.f75());
        assertEquals("rec-tail2", merged.f85());
        List<Integer> mergedUnknownNums = readAllFieldNumbers(unknownBytes(merged.unknown()));
        assertFalse(mergedUnknownNums.contains(3));
        assertTrue(mergedUnknownNums.contains(888));
    }

    @Test
    void referenceWireAdaptedToWireRunsExactlyOnceAndWorksWithNoopSizeCache() throws Exception {
        assertTrue(codecNeedsSizeCache(Wave2AdaptedModel.class));

        Wave2AdaptedModel msg = new Wave2AdaptedModel();
        msg.s = new CountingStringVal("singular-str");
        msg.b = new CountingBytesVal(new byte[]{1, 2, 3, 4});
        msg.sList = List.of(new CountingStringVal("l1"), new CountingStringVal("l2"), new CountingStringVal(""));
        msg.sLinked = new LinkedList<>(List.of(new CountingStringVal("ll1"), new CountingStringVal("ll2")));
        msg.bList = List.of(new CountingBytesVal(new byte[]{9}), new CountingBytesVal(new byte[0]));
        msg.choice = new CountingStringVal("oneof-str");
        msg.entries = new LinkedHashMap<>();
        msg.entries.put(new CountingStringVal("k1"), new CountingBytesVal(new byte[]{10, 20}));
        msg.entries.put(new CountingStringVal("k2"), new CountingBytesVal(new byte[]{30}));

        // Expected: STRING = 1 (s) + 3 (sList) + 2 (sLinked) + 1 (choice) + 2 (map keys) = 9
        //           BYTES  = 1 (b) + 2 (bList) + 2 (map values) = 5
        CountingStringValAdapter.reset();
        CountingBytesValAdapter.reset();
        byte[] encoded = Protovia.toBytes(msg);
        assertEquals(9, CountingStringValAdapter.toWireCalls(), "STRING toWire must run exactly once per value");
        assertEquals(5, CountingBytesValAdapter.toWireCalls(), "BYTES toWire must run exactly once per value");

        Wave2AdaptedModel back = Protovia.fromBytes(encoded, Wave2AdaptedModel.class);
        assertEquals(msg.s, back.s);
        assertEquals(msg.b, back.b);
        assertEquals(msg.sList, back.sList);
        assertEquals(msg.sLinked, back.sLinked);
        assertEquals(msg.bList, back.bList);
        assertEquals(msg.choice, back.choice);
        assertEquals(msg.entries, back.entries);

        // Exercise BYTES oneof case + default empty singular values.
        Wave2AdaptedModel bytesChoice = new Wave2AdaptedModel();
        bytesChoice.s = new CountingStringVal("");
        bytesChoice.b = new CountingBytesVal(new byte[0]);
        bytesChoice.choice = new CountingBytesVal(new byte[]{7, 8, 9});
        CountingStringValAdapter.reset();
        CountingBytesValAdapter.reset();
        byte[] bytesChoiceWire = Protovia.toBytes(bytesChoice);
        assertEquals(1, CountingStringValAdapter.toWireCalls());
        assertEquals(2, CountingBytesValAdapter.toWireCalls());
        assertEquals(bytesChoice.choice, Protovia.fromBytes(bytesChoiceWire, Wave2AdaptedModel.class).choice);

        // Direct writeTo with SizeCache.NOOP must produce byte-identical wire output.
        ProtoCodec<Wave2AdaptedModel> codec = Protovia.codec(Wave2AdaptedModel.class);
        ProtoWriter noopWriter = ProtoWriter.of(codec.computeSize(msg), SizeCache.NOOP);
        CountingStringValAdapter.reset();
        CountingBytesValAdapter.reset();
        codec.writeTo(noopWriter, msg);
        byte[] directBytes = noopWriter.finish();
        assertArrayEquals(encoded, directBytes);
        // With SizeCache.NOOP, writeEntry_8 recomputes sizeOfEntry_8 for each of the 2 map entries.
        assertEquals(11, CountingStringValAdapter.toWireCalls());
        assertEquals(7, CountingBytesValAdapter.toWireCalls());
    }

    @Test
    void nonRandomAccessLinkedListRoundTripParity() {
        List<String> strs = List.of("alpha", "beta", "gamma");
        List<Address> addrs = List.of(new Address("Tokyo", "Shinjuku"), new Address("London", "Baker St"));
        List<Status> statuses = List.of(Status.ACTIVE, Status.BANNED);

        LinkedListModel withLinked = new LinkedListModel();
        withLinked.linkedStrings = new LinkedList<>(strs);
        withLinked.linkedAddresses = new LinkedList<>(addrs);
        withLinked.linkedStatuses = new LinkedList<>(statuses);
        withLinked.polyStrings = new LinkedList<>(strs);
        withLinked.polyAddresses = new LinkedList<>(addrs);

        LinkedListModel withArrayList = new LinkedListModel();
        withArrayList.linkedStrings = new LinkedList<>(strs);
        withArrayList.linkedAddresses = new LinkedList<>(addrs);
        withArrayList.linkedStatuses = new LinkedList<>(statuses);
        withArrayList.polyStrings = new ArrayList<>(strs);
        withArrayList.polyAddresses = new ArrayList<>(addrs);

        LinkedListModel withImmutable = new LinkedListModel();
        withImmutable.linkedStrings = new LinkedList<>(strs);
        withImmutable.linkedAddresses = new LinkedList<>(addrs);
        withImmutable.linkedStatuses = new LinkedList<>(statuses);
        withImmutable.polyStrings = List.of("alpha", "beta", "gamma");
        withImmutable.polyAddresses = List.of(new Address("Tokyo", "Shinjuku"), new Address("London", "Baker St"));

        byte[] bLinked = Protovia.toBytes(withLinked);
        byte[] bArray = Protovia.toBytes(withArrayList);
        byte[] bImm = Protovia.toBytes(withImmutable);
        assertArrayEquals(bLinked, bArray);
        assertArrayEquals(bLinked, bImm);

        LinkedListModel back = Protovia.fromBytes(bLinked, LinkedListModel.class);
        assertInstanceOf(LinkedList.class, back.linkedStrings);
        assertInstanceOf(LinkedList.class, back.linkedAddresses);
        assertInstanceOf(LinkedList.class, back.linkedStatuses);
        assertEquals(strs, back.linkedStrings);
        assertEquals(addrs, back.linkedAddresses);
        assertEquals(statuses, back.linkedStatuses);
        assertEquals(strs, back.polyStrings);
        assertEquals(addrs, back.polyAddresses);

        // Null element inside LinkedList rejects with ENCODE_ERROR.
        LinkedListModel bad = new LinkedListModel();
        bad.linkedAddresses = new LinkedList<>(Arrays.asList(new Address("A", "B"), null));
        ProtoException ex = assertThrows(ProtoException.class, () -> Protovia.toBytes(bad));
        assertEquals(ProtoException.Kind.ENCODE_ERROR, ex.kind());
    }

    @Test
    void lazyUnknownFieldsRoundTripMergeAndMultiEnumOneofClearing() {
        // 1. Clean round-trip with zero unknown fields.
        MultiEnumOneofEnvelope clean = new MultiEnumOneofEnvelope();
        clean.choice = new Picker.StatusPick(Status.ACTIVE);
        MultiEnumOneofEnvelope cleanBack = Protovia.fromBytes(Protovia.toBytes(clean), MultiEnumOneofEnvelope.class);
        assertEquals(clean.choice, cleanBack.choice);
        assertTrue(cleanBack.unknownFields.isEmpty());

        // 2. Decode unrecognized enum values across all 4 enum cases plus a genuinely unknown field 999:
        // each subsequent oneof enum case clears prior sibling enum unknowns (last case 13 wins).
        ProtoWriter unknownWire = ProtoWriter.growing();
        unknownWire.writeEnum(10, 99);
        unknownWire.writeEnum(11, 88);
        unknownWire.writeEnum(12, 77);
        unknownWire.writeEnum(13, 66);
        unknownWire.writeInt32(999, 42);
        MultiEnumOneofEnvelope decodedUnknown = Protovia.fromBytes(
            unknownWire.toByteArray(), MultiEnumOneofEnvelope.class);
        assertEquals(List.of(13, 999), readAllFieldNumbers(unknownBytes(decodedUnknown.unknownFields)));

        // Also seed an envelope carrying stale unknowns for ALL 4 enum cases (10, 11, 12, 13) + 999.
        MultiEnumOneofEnvelope withUnknown = new MultiEnumOneofEnvelope();
        withUnknown.unknownFields = UnknownFields.newBuilder()
            .mergeVarint(WireType.tag(10, WireType.VARINT), 99)
            .mergeVarint(WireType.tag(11, WireType.VARINT), 88)
            .mergeVarint(WireType.tag(12, WireType.VARINT), 77)
            .mergeVarint(WireType.tag(13, WireType.VARINT), 66)
            .mergeVarint(WireType.tag(999, WireType.VARINT), 42)
            .build();

        // 3. Merge empty wire payload (no unknown fields) preserves all existing unknown fields.
        MultiEnumOneofEnvelope afterEmptyMerge = Protovia.mergeFrom(new byte[0], withUnknown);
        assertEquals(List.of(10, 11, 12, 13, 999),
            readAllFieldNumbers(unknownBytes(afterEmptyMerge.unknownFields)));

        // 4. Merge known enum case 10 clears ALL oneof enum unknown fields (10, 11, 12, 13), keeps 999.
        ProtoWriter knownCase10 = ProtoWriter.growing();
        knownCase10.writeEnum(10, 1); // Status.ACTIVE
        MultiEnumOneofEnvelope afterKnown = Protovia.mergeFrom(knownCase10.toByteArray(), withUnknown);
        assertEquals(new Picker.StatusPick(Status.ACTIVE), afterKnown.choice);
        assertEquals(List.of(999), readAllFieldNumbers(unknownBytes(afterKnown.unknownFields)));

        // 5. Merge unrecognized enum for case 10 clears sibling enum unknowns (11, 12, 13), records 10, keeps 999.
        ProtoWriter unknownCase10 = ProtoWriter.growing();
        unknownCase10.writeEnum(10, 123);
        MultiEnumOneofEnvelope afterUnknown10 = Protovia.mergeFrom(unknownCase10.toByteArray(), withUnknown);
        List<Integer> remaining = readAllFieldNumbers(unknownBytes(afterUnknown10.unknownFields));
        assertFalse(remaining.contains(11));
        assertFalse(remaining.contains(12));
        assertFalse(remaining.contains(13));
        assertTrue(remaining.contains(10));
        assertTrue(remaining.contains(999));

        // 6. Merge non-enum case 16 clears all 4 enum unknown fields (10, 11, 12, 13) and preserves 999.
        ProtoWriter textCase = ProtoWriter.growing();
        textCase.writeString(16, "hello");
        MultiEnumOneofEnvelope afterText = Protovia.mergeFrom(textCase.toByteArray(), withUnknown);
        assertEquals("hello", afterText.choice);
        assertEquals(List.of(999), readAllFieldNumbers(unknownBytes(afterText.unknownFields)));
    }

    @Test
    void packedFixedWidthAndWktOnlyMessagesSkipSizeCacheAndRoundTrip() throws Exception {
        assertFalse(codecNeedsSizeCache(WktAndPackedFixedModel.class));

        WktAndPackedFixedModel msg = new WktAndPackedFixedModel();
        msg.at = Instant.ofEpochSecond(1_700_000_123L, 456_789);
        msg.wait = Duration.ofSeconds(90, 250_000_000);
        msg.count = new Int32Value(42);
        msg.doubleArr = new double[]{-0.0d, 1.25d, Math.PI, Double.NEGATIVE_INFINITY};
        msg.doubleList = new DoubleArrayList();
        msg.doubleList.addDouble(2.5d);
        msg.doubleList.addDouble(-7.75d);
        msg.floatArr = new float[]{0.5f, -0.0f, 3.5f};
        msg.boolArr = new boolean[]{true, false, true, true};

        byte[] encoded = Protovia.toBytes(msg);
        WktAndPackedFixedModel back = Protovia.fromBytes(encoded, WktAndPackedFixedModel.class);
        assertEquals(msg.at, back.at);
        assertEquals(msg.wait, back.wait);
        assertEquals(msg.count, back.count);
        assertEquals(msg.doubleArr.length, back.doubleArr.length);
        for (int i = 0; i < msg.doubleArr.length; i++) {
            assertEquals(Double.doubleToRawLongBits(msg.doubleArr[i]),
                Double.doubleToRawLongBits(back.doubleArr[i]));
        }
        assertEquals(msg.doubleList, back.doubleList);
        assertEquals(msg.floatArr.length, back.floatArr.length);
        for (int i = 0; i < msg.floatArr.length; i++) {
            assertEquals(Float.floatToRawIntBits(msg.floatArr[i]),
                Float.floatToRawIntBits(back.floatArr[i]));
        }
        assertArrayEquals(msg.boolArr, back.boolArr);

        // Ensure direct writeTo with SizeCache.NOOP matches encoded bytes identically.
        ProtoCodec<WktAndPackedFixedModel> codec = Protovia.codec(WktAndPackedFixedModel.class);
        ProtoWriter direct = ProtoWriter.of(codec.computeSize(msg), SizeCache.NOOP);
        codec.writeTo(direct, msg);
        assertArrayEquals(encoded, direct.finish());
    }

    @Test
    void directO1WktOneofKeepsSizeCacheParityAndSkipsCacheWhenAlone() throws Exception {
        assertTrue(codecNeedsSizeCache(WktOneofWithCacheFields.class));
        assertFalse(codecNeedsSizeCache(WktOneofOnly.class));

        ProtoCodec<WktOneofWithCacheFields> mixedCodec = Protovia.codec(WktOneofWithCacheFields.class);
        for (Object choice : List.of(
            Instant.ofEpochSecond(1_700_000_999L, 123_456),
            new Int32Value(77),
            new Int32Value(0))) {
            WktOneofWithCacheFields msg = new WktOneofWithCacheFields();
            msg.choice = choice;
            msg.address = new Address("Berlin", "Unter den Linden");
            msg.scores = new LinkedHashMap<>();
            msg.scores.put("a", 10);
            msg.scores.put("b", 20);
            msg.nums = List.of(1, 300, -5);

            byte[] encoded = Protovia.toBytes(msg);
            ProtoWriter direct = ProtoWriter.of(mixedCodec.computeSize(msg), SizeCache.NOOP);
            mixedCodec.writeTo(direct, msg);
            assertArrayEquals(encoded, direct.finish());

            WktOneofWithCacheFields back = Protovia.fromBytes(encoded, WktOneofWithCacheFields.class);
            assertEquals(choice, back.choice);
            assertEquals(msg.address, back.address);
            assertEquals(msg.scores, back.scores);
            assertEquals(msg.nums, back.nums);
        }

        // Direct O(1)-WKT-only oneof message needs no SizeCache and round-trips both cases cleanly.
        for (Object choice : List.of(
            Instant.ofEpochSecond(1_700_001_234L, 500),
            new Int32Value(0),
            new Int32Value(-42))) {
            WktOneofOnly only = new WktOneofOnly();
            only.choice = choice;
            byte[] encoded = Protovia.toBytes(only);
            WktOneofOnly back = Protovia.fromBytes(encoded, WktOneofOnly.class);
            assertEquals(choice, back.choice);
        }
    }

    @Test
    void wave3InterleavedOneofSpeculativeAndFallbackOrderings() {
        assertTrue(hasDeclaredMethod(Wave3InterleavedOneofPojoProtoCodec.class, "_mergeFallback"));

        // Canonical [1, 2, 5, 16]
        ProtoWriter w1 = ProtoWriter.growing();
        w1.writeString(1, "alpha");
        w1.writeString(2, "oneof-text");
        w1.writeInt32(5, 55);
        w1.writeString(16, "wide-16");
        Wave3InterleavedOneofPojo p1 = Protovia.fromBytes(w1.toByteArray(), Wave3InterleavedOneofPojo.class);
        assertEquals("alpha", p1.f1);
        assertEquals(new Wave3InterleavedOneofPojo.Text("oneof-text"), p1.choice);
        assertEquals(55, p1.f5);
        assertEquals("wide-16", p1.f16);
        assertTrue(p1.unknown.isEmpty());

        // Canonical [1, 5, 10, 16]
        ProtoWriter w2 = ProtoWriter.growing();
        w2.writeString(1, "beta");
        w2.writeInt32(5, 66);
        w2.writeInt32(10, 1010);
        w2.writeString(16, "wide-b");
        Wave3InterleavedOneofPojo p2 = Protovia.fromBytes(w2.toByteArray(), Wave3InterleavedOneofPojo.class);
        assertEquals("beta", p2.f1);
        assertEquals(new Wave3InterleavedOneofPojo.Num(1010), p2.choice);
        assertEquals(66, p2.f5);
        assertEquals("wide-b", p2.f16);

        // Duplicate oneof [2, 10] -> 10 wins
        ProtoWriter dup = ProtoWriter.growing();
        dup.writeString(2, "first");
        dup.writeInt32(10, 2020);
        assertEquals(new Wave3InterleavedOneofPojo.Num(2020),
            Protovia.fromBytes(dup.toByteArray(), Wave3InterleavedOneofPojo.class).choice);

        // Reversed oneof [10, 2] -> 2 wins
        ProtoWriter rev = ProtoWriter.growing();
        rev.writeInt32(10, 3030);
        rev.writeString(2, "second");
        assertEquals(new Wave3InterleavedOneofPojo.Text("second"),
            Protovia.fromBytes(rev.toByteArray(), Wave3InterleavedOneofPojo.class).choice);

        // Triple oneof [2, 10, 2] -> final 2 wins
        ProtoWriter tri = ProtoWriter.growing();
        tri.writeString(2, "one");
        tri.writeInt32(10, 4040);
        tri.writeString(2, "three");
        assertEquals(new Wave3InterleavedOneofPojo.Text("three"),
            Protovia.fromBytes(tri.toByteArray(), Wave3InterleavedOneofPojo.class).choice);

        // Unknown fields interleaved [99, 1, 100, 10, 16] preserved in wire order
        ProtoWriter unk = ProtoWriter.growing();
        unk.writeInt32(99, 111);
        unk.writeString(1, "gamma");
        unk.writeString(100, "mid");
        unk.writeInt32(10, 5050);
        unk.writeString(16, "tail");
        Wave3InterleavedOneofPojo pu = Protovia.fromBytes(unk.toByteArray(), Wave3InterleavedOneofPojo.class);
        assertEquals("gamma", pu.f1);
        assertEquals(new Wave3InterleavedOneofPojo.Num(5050), pu.choice);
        assertEquals("tail", pu.f16);
        assertEquals(List.of(99, 100), readAllFieldNumbers(unknownBytes(pu.unknown)));
        ProtoReader ur = ProtoReader.of(unknownBytes(pu.unknown));
        assertEquals(WireType.tag(99, WireType.VARINT), ur.readTag());
        assertEquals(111, ur.readInt32());
        assertEquals(WireType.tag(100, WireType.LEN), ur.readTag());
        assertEquals("mid", ur.readString());
        assertEquals(0, ur.readTag());
    }

    @Test
    void wave3SplitRepeatedAndPackedUnpackedMixing() {
        assertTrue(hasDeclaredMethod(Wave3SpeculativePojoProtoCodec.class, "_mergeFallback"));

        // Split unpacked repeated [tags:"a", bio:"x", tags:"b"] -> ["a", "b"]
        ProtoWriter splitUnpacked = ProtoWriter.growing();
        splitUnpacked.writeString(3, "a");
        splitUnpacked.writeString(4, "x");
        splitUnpacked.writeString(3, "b");
        Wave3SpeculativePojo pUnpacked = Protovia.fromBytes(splitUnpacked.toByteArray(), Wave3SpeculativePojo.class);
        assertEquals(List.of("a", "b"), pUnpacked.tags);
        assertEquals("x", pUnpacked.bio);

        // Consecutive packed chunks [ranks_packed:[1,2], ranks_packed:[3,4]] -> [1,2,3,4]
        ProtoWriter consecPacked = ProtoWriter.growing();
        writePackedInts(consecPacked, 5, 1, 2);
        writePackedInts(consecPacked, 5, 3, 4);
        assertEquals(List.of(1, 2, 3, 4),
            Protovia.fromBytes(consecPacked.toByteArray(), Wave3SpeculativePojo.class).ranks);

        // Split packed chunks [ranks_packed:[1,2], bio:"x", ranks_packed:[3,4]] -> [1,2,3,4]
        ProtoWriter splitPacked = ProtoWriter.growing();
        writePackedInts(splitPacked, 5, 1, 2);
        splitPacked.writeString(4, "x");
        writePackedInts(splitPacked, 5, 3, 4);
        Wave3SpeculativePojo pSplitPacked = Protovia.fromBytes(splitPacked.toByteArray(), Wave3SpeculativePojo.class);
        assertEquals(List.of(1, 2, 3, 4), pSplitPacked.ranks);
        assertEquals("x", pSplitPacked.bio);

        // Unpacked wire elements for packed-by-default field [ranks:10, ranks:20] -> [10, 20]
        ProtoWriter unpackedForPacked = ProtoWriter.growing();
        unpackedForPacked.writeInt32(5, 10);
        unpackedForPacked.writeInt32(5, 20);
        assertEquals(List.of(10, 20),
            Protovia.fromBytes(unpackedForPacked.toByteArray(), Wave3SpeculativePojo.class).ranks);

        // Mixed unpacked + packed [ranks:10, ranks_packed:[20,30], ranks:40] -> [10, 20, 30, 40]
        ProtoWriter mixed = ProtoWriter.growing();
        mixed.writeInt32(5, 10);
        writePackedInts(mixed, 5, 20, 30);
        mixed.writeInt32(5, 40);
        assertEquals(List.of(10, 20, 30, 40),
            Protovia.fromBytes(mixed.toByteArray(), Wave3SpeculativePojo.class).ranks);

        // 2-byte packed tag split + unpacked mixing on field 17
        ProtoWriter wide = ProtoWriter.growing();
        writePackedLongs(wide, 17, 100L, 200L);
        wide.writeInt64(17, 300L);
        writePackedLongs(wide, 17, 400L);
        assertEquals(List.of(100L, 200L, 300L, 400L),
            Protovia.fromBytes(wide.toByteArray(), Wave3SpeculativePojo.class).wideMetrics);
    }

    @Test
    void wave3MapEntryFallbacksAndMessageMerging() {
        ProtoWriter wire = ProtoWriter.growing();
        // Reversed [value, key]
        writeMapEntry(wire, 6, e -> {
            e.writeInt32(2, 42);
            e.writeString(1, "rev");
        });
        // Omitted key -> ""
        writeMapEntry(wire, 6, e -> e.writeInt32(2, 7));
        // Omitted value -> 0
        writeMapEntry(wire, 6, e -> e.writeString(1, "noval"));
        // Duplicate key/value within entry (last-wins)
        writeMapEntry(wire, 6, e -> {
            e.writeString(1, "a");
            e.writeString(1, "b");
            e.writeInt32(2, 1);
            e.writeInt32(2, 2);
        });
        // Unknown fields inside map entry
        writeMapEntry(wire, 6, e -> {
            e.writeInt32(99, 777);
            e.writeInt32(2, 5);
            e.writeString(100, "skip");
            e.writeString(1, "unk");
        });
        // Split map entries across another field
        wire.writeString(4, "between");
        writeMapEntry(wire, 6, e -> {
            e.writeString(1, "after");
            e.writeInt32(2, 9);
        });

        // Message-valued map entries (field 7)
        ProtoCodec<Address> addrCodec = Protovia.codec(Address.class);
        // Reversed [value, key]
        writeMapEntry(wire, 7, e -> {
            e.writeMessage(2, addrCodec, new Address("Tokyo", "Shibuya"));
            e.writeString(1, "home");
        });
        // Duplicate value tags (must merge!)
        writeMapEntry(wire, 7, e -> {
            e.writeString(1, "dup");
            e.writeMessage(2, addrCodec, new Address("OldCity", null));
            e.writeMessage(2, addrCodec, new Address(null, "NewStreet"));
        });
        // Reversed + duplicate value tags (must merge!)
        writeMapEntry(wire, 7, e -> {
            e.writeMessage(2, addrCodec, new Address("First", null));
            e.writeString(1, "revdup");
            e.writeMessage(2, addrCodec, new Address(null, "Second"));
        });
        // Empty map entry for message map (both key & value omitted)
        writeMapEntry(wire, 7, e -> { });

        Wave3SpeculativePojo decoded = Protovia.fromBytes(wire.toByteArray(), Wave3SpeculativePojo.class);
        assertEquals("between", decoded.bio);
        Map<String, Integer> expectedScores = new LinkedHashMap<>();
        expectedScores.put("rev", 42);
        expectedScores.put("", 7);
        expectedScores.put("noval", 0);
        expectedScores.put("b", 2);
        expectedScores.put("unk", 5);
        expectedScores.put("after", 9);
        assertEquals(expectedScores, decoded.scores);
        assertEquals(new Address("Tokyo", "Shibuya"), decoded.places.get("home"));
        assertEquals(new Address("OldCity", "NewStreet"), decoded.places.get("dup"));
        assertEquals(new Address("First", "Second"), decoded.places.get("revdup"));
        assertEquals(new Address(null, null), decoded.places.get(""));
    }

    @Test
    void wave3OverlongVarintTagFallsBackCleanly() {
        // 0x8A 0x00 is overlong varint encoding of tag 10 (field 1 string LEN).
        // 0x80 0x81 0x00 is overlong varint encoding of tag 128 (field 16 varint).
        byte[] wire = new byte[]{
            (byte) 0x8A, 0x00, 0x05, 'h', 'e', 'l', 'l', 'o',
            (byte) 0x80, (byte) 0x81, 0x00, 0x2A
        };
        Wave3SpeculativePojo decoded = Protovia.fromBytes(wire, Wave3SpeculativePojo.class);
        assertEquals("hello", decoded.title);
        assertEquals(42L, decoded.wideId);
        assertTrue(decoded.unknown.isEmpty());
    }

    @Test
    void wave3MergeIntoImmutableCollectionsCanonicalAndReversed() {
        // Canonical wire order merge into immutable List.of / Map.of
        Wave3SpeculativePojo canonicalTarget = new Wave3SpeculativePojo();
        canonicalTarget.tags = List.of("old");
        canonicalTarget.ranks = List.of(1);
        canonicalTarget.scores = Map.of("old", 1);

        ProtoWriter canonicalWire = ProtoWriter.growing();
        canonicalWire.writeString(3, "new");
        writePackedInts(canonicalWire, 5, 2, 3);
        writeMapEntry(canonicalWire, 6, e -> {
            e.writeString(1, "new");
            e.writeInt32(2, 2);
        });
        Protovia.mergeFrom(canonicalWire.toByteArray(), canonicalTarget);
        assertEquals(List.of("old", "new"), canonicalTarget.tags);
        assertEquals(List.of(1, 2, 3), canonicalTarget.ranks);
        assertEquals(Map.of("old", 1, "new", 2), canonicalTarget.scores);

        // Reversed wire order merge into immutable List.of / Map.of
        Wave3SpeculativePojo reversedTarget = new Wave3SpeculativePojo();
        reversedTarget.tags = List.of("old");
        reversedTarget.ranks = List.of(1);
        reversedTarget.scores = Map.of("old", 1);

        ProtoWriter reversedWire = ProtoWriter.growing();
        writeMapEntry(reversedWire, 6, e -> {
            e.writeString(1, "new");
            e.writeInt32(2, 2);
        });
        writePackedInts(reversedWire, 5, 2, 3);
        reversedWire.writeString(3, "new");
        reversedWire.writeString(1, "rev-title");
        Protovia.mergeFrom(reversedWire.toByteArray(), reversedTarget);
        assertEquals("rev-title", reversedTarget.title);
        assertEquals(List.of("old", "new"), reversedTarget.tags);
        assertEquals(List.of(1, 2, 3), reversedTarget.ranks);
        assertEquals(Map.of("old", 1, "new", 2), reversedTarget.scores);
    }

    @Test
    void wave3FullOutOfOrderAndReversedDecode() {
        ProtoCodec<Address> addrCodec = Protovia.codec(Address.class);
        ProtoWriter rev = ProtoWriter.growing();
        rev.writeString(200, "unk-first");
        writePackedLongs(rev, 17, 17L, 18L);
        rev.writeInt64(16, 1600L);
        rev.writeMessage(8, addrCodec, new Address("Osaka", "Namba"));
        writeMapEntry(rev, 7, e -> {
            e.writeMessage(2, addrCodec, new Address("Kyoto", "Gion"));
            e.writeString(1, "visit");
        });
        writeMapEntry(rev, 6, e -> {
            e.writeInt32(2, 100);
            e.writeString(1, "pts");
        });
        writePackedInts(rev, 5, 5, 6);
        rev.writeString(4, "bio-rev");
        rev.writeString(3, "t2");
        rev.writeString(3, "t1");
        rev.writeInt32(2, 22);
        rev.writeString(1, "title-rev");
        rev.writeInt32(99, 999);

        Wave3SpeculativePojo decoded = Protovia.fromBytes(rev.toByteArray(), Wave3SpeculativePojo.class);
        assertEquals("title-rev", decoded.title);
        assertEquals(22, decoded.count);
        assertEquals(List.of("t2", "t1"), decoded.tags);
        assertEquals("bio-rev", decoded.bio);
        assertEquals(List.of(5, 6), decoded.ranks);
        assertEquals(Map.of("pts", 100), decoded.scores);
        assertEquals(Map.of("visit", new Address("Kyoto", "Gion")), decoded.places);
        assertEquals(new Address("Osaka", "Namba"), decoded.primary);
        assertEquals(1600L, decoded.wideId);
        assertEquals(List.of(17L, 18L), decoded.wideMetrics);
        assertEquals(List.of(200, 99), readAllFieldNumbers(unknownBytes(decoded.unknown)));

        // Merging a reversed update into an existing nested message merges fields cleanly.
        ProtoWriter patch = ProtoWriter.growing();
        patch.writeMessage(8, addrCodec, new Address(null, "Umeda"));
        patch.writeString(1, "title-merged");
        Protovia.mergeFrom(patch.toByteArray(), decoded);
        assertEquals("title-merged", decoded.title);
        assertEquals(new Address("Osaka", "Umeda"), decoded.primary);
    }

    private static void writePackedInts(ProtoWriter out, int fieldNumber, int... values) {
        ProtoWriter payload = ProtoWriter.growing();
        for (int v : values) {
            payload.writeInt32NoTag(v);
        }
        out.writeTag(fieldNumber, WireType.LEN);
        out.writeBytesNoTag(payload.toByteArray());
    }

    private static void writePackedLongs(ProtoWriter out, int fieldNumber, long... values) {
        ProtoWriter payload = ProtoWriter.growing();
        for (long v : values) {
            payload.writeUInt64NoTag(v);
        }
        out.writeTag(fieldNumber, WireType.LEN);
        out.writeBytesNoTag(payload.toByteArray());
    }

    private static void writeMapEntry(ProtoWriter out, int fieldNumber, java.util.function.Consumer<ProtoWriter> body) {
        ProtoWriter entry = ProtoWriter.growing();
        body.accept(entry);
        out.writeTag(fieldNumber, WireType.LEN);
        out.writeBytesNoTag(entry.toByteArray());
    }

    private static boolean hasDeclaredMethod(Class<?> type, String name) {
        return Arrays.stream(type.getDeclaredMethods()).anyMatch(m -> m.getName().equals(name));
    }

    private static byte[] unknownBytes(UnknownFields unknown) {
        ProtoWriter out = ProtoWriter.of(unknown.serializedSize());
        unknown.writeTo(out);
        return out.finish();
    }

    private static byte[] packedBytes(int fieldNumber, byte[] payload) {
        ProtoWriter out = ProtoWriter.growing();
        out.writeTag(fieldNumber, WireType.LEN);
        out.writeBytesNoTag(payload);
        return out.toByteArray();
    }

    private static int backingArrayLength(Object primitiveList) throws Exception {
        Field values = primitiveList.getClass().getDeclaredField("values");
        values.setAccessible(true);
        return Array.getLength(values.get(primitiveList));
    }

    private static List<String> readStringMapKeys(byte[] wire, int fieldNumber) {
        List<String> keys = new ArrayList<>();
        ProtoReader r = ProtoReader.of(wire);
        int tag;
        while ((tag = r.readTag()) != 0) {
            if (WireType.fieldNumber(tag) == fieldNumber) {
                int old = r.pushLengthDelimited();
                String key = "";
                int innerTag;
                while ((innerTag = r.readTag()) != 0) {
                    if (WireType.fieldNumber(innerTag) == 1) {
                        key = r.readString();
                    } else {
                        r.skipField();
                    }
                }
                r.popLimit(old);
                keys.add(key);
            } else {
                r.skipField();
            }
        }
        return keys;
    }

    private static List<Long> readUInt64MapKeys(byte[] wire, int fieldNumber) {
        List<Long> keys = new ArrayList<>();
        ProtoReader r = ProtoReader.of(wire);
        int tag;
        while ((tag = r.readTag()) != 0) {
            if (WireType.fieldNumber(tag) == fieldNumber) {
                int old = r.pushLengthDelimited();
                long key = 0L;
                int innerTag;
                while ((innerTag = r.readTag()) != 0) {
                    if (WireType.fieldNumber(innerTag) == 1) {
                        key = r.readUInt64();
                    } else {
                        r.skipField();
                    }
                }
                r.popLimit(old);
                keys.add(key);
            } else {
                r.skipField();
            }
        }
        return keys;
    }

    private static List<Integer> readAllFieldNumbers(byte[] wire) {
        List<Integer> nums = new ArrayList<>();
        ProtoReader r = ProtoReader.of(wire);
        int tag;
        while ((tag = r.readTag()) != 0) {
            nums.add(WireType.fieldNumber(tag));
            r.skipField();
        }
        return nums;
    }
}
