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

import com.google.protobuf.DescriptorProtos;
import com.google.protobuf.Descriptors;
import com.google.protobuf.DynamicMessage;
import io.github.rawvoid.protovia.ProtoCodec;
import io.github.rawvoid.protovia.Protovia;
import io.github.rawvoid.protovia.UnknownFields;
import io.github.rawvoid.protovia.itest.model.Address;
import io.github.rawvoid.protovia.itest.model.FactoryUser;
import io.github.rawvoid.protovia.itest.model.ImmutableUser;
import io.github.rawvoid.protovia.itest.model.ImmutableUserProtoCodec;
import io.github.rawvoid.protovia.itest.model.SpeculativeBuilder;
import io.github.rawvoid.protovia.itest.model.SpeculativeBuilderProtoCodec;
import io.github.rawvoid.protovia.itest.model.SpeculativeCreatorFactory;
import io.github.rawvoid.protovia.itest.model.SpeculativeCreatorFactoryProtoCodec;
import io.github.rawvoid.protovia.itest.model.SpeculativeRecord;
import io.github.rawvoid.protovia.itest.model.SpeculativeRecordProtoCodec;
import io.github.rawvoid.protovia.itest.model.Status;
import io.github.rawvoid.protovia.itest.model.ValueUser;
import io.github.rawvoid.protovia.itest.model.Wide37Record;
import io.github.rawvoid.protovia.itest.model.Wide37RecordProtoCodec;
import io.github.rawvoid.protovia.itest.model.WideSplitRecord;
import io.github.rawvoid.protovia.itest.model.WideSplitRecordProtoCodec;
import io.github.rawvoid.protovia.wire.ProtoReader;
import io.github.rawvoid.protovia.wire.ProtoWriter;
import io.github.rawvoid.protovia.wire.WireType;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * End-to-end runtime and protobuf-java interoperability tests for speculative ordered tag
 * matching on immutable Wire codecs ({@code record}, {@code @ProtoCreator} constructor &amp; static
 * factory, and {@code @ProtoBuilder}).
 *
 * @author Rawvoid
 */
class SpeculativeImmutableRoundTripTest {

    @Test
    void recordCanonicalReversedSparseAndTransientComponent() {
        Map<String, Status> statuses = new LinkedHashMap<>();
        statuses.put("a", Status.ACTIVE);
        statuses.put("b", Status.BANNED);
        Map<String, Address> places = new LinkedHashMap<>();
        places.put("home", new Address("Paris", "Rue"));
        places.put("work", new Address("Tokyo", "Ginza"));

        SpeculativeRecord sample = new SpeculativeRecord(
            "order-1",
            new SpeculativeRecord.SelfPayload("L", "R"),
            new Address("London", "Baker"),
            Optional.of(new Address("Berlin", "Mitte")),
            List.of(10, 20, 30),
            List.of(1, 2),
            List.of("t1", "t2", "t3"),
            statuses,
            places,
            UnknownFields.EMPTY,
            "ephemeral-note");

        // 1. Canonical ascending wire bytes (hits speculative prefix end-to-end).
        byte[] canonical = Protovia.toBytes(sample);
        SpeculativeRecord fromCanonical = Protovia.fromBytes(canonical, SpeculativeRecord.class);
        assertEquals("order-1", fromCanonical.title());
        assertEquals(new SpeculativeRecord.SelfPayload("L", "R"), fromCanonical.choice());
        assertEquals(new Address("London", "Baker"), fromCanonical.primary());
        assertEquals(Optional.of(new Address("Berlin", "Mitte")), fromCanonical.backup());
        assertEquals(List.of(10, 20, 30), fromCanonical.packedNums());
        assertEquals(List.of(1, 2), fromCanonical.unpackedNums());
        assertEquals(List.of("t1", "t2", "t3"), fromCanonical.tags());
        assertEquals(statuses, fromCanonical.statuses());
        assertEquals(places, fromCanonical.places());
        assertTrue(fromCanonical.unknown().isEmpty());
        assertNull(fromCanonical.transientNote());

        // 2. Full top-level reverse order (hits fallback loop).
        byte[] reversed = reverseTopLevelFields(canonical);
        SpeculativeRecord fromReversed = Protovia.fromBytes(reversed, SpeculativeRecord.class);
        assertEquals(fromCanonical, fromReversed);

        // 3. mergeFrom(reader, null) delegates to readFrom and matches identically.
        SpeculativeRecord fromNullMerge = SpeculativeRecordProtoCodec.INSTANCE.mergeFrom(
            ProtoReader.of(canonical), null);
        assertEquals(fromCanonical, fromNullMerge);

        // 4. Sparse / empty payload.
        SpeculativeRecord empty = Protovia.fromBytes(new byte[0], SpeculativeRecord.class);
        assertNull(empty.title());
        assertNull(empty.choice());
        assertNull(empty.primary());
        assertEquals(Optional.empty(), empty.backup());
        assertTrue(empty.packedNums().isEmpty());
        assertTrue(empty.unpackedNums().isEmpty());
        assertTrue(empty.tags().isEmpty());
        assertTrue(empty.statuses().isEmpty());
        assertTrue(empty.places().isEmpty());
        assertTrue(empty.unknown().isEmpty());
        assertNull(empty.transientNote());
    }

    @Test
    void singularAndOptionalNestedMessagesMergeAcrossPrefixAndFallback() {
        ProtoCodec<Address> addrCodec = Protovia.codec(Address.class);

        // 1. Both field 5 (primary) and field 8 (Optional<Address>) first match in the speculative
        //    prefix (fresh readFrom), then repeat in the fallback loop (mergeFrom): [1, 5#1, 8#1, 5#2, 8#2].
        ProtoWriter w1 = ProtoWriter.of(256);
        w1.writeString(1, "prefix-then-fallback");
        w1.writeMessage(5, addrCodec, new Address("Paris", null));
        w1.writeMessage(8, addrCodec, new Address("Tokyo", null));
        w1.writeMessage(5, addrCodec, new Address(null, "Champs-Elysees"));
        w1.writeMessage(8, addrCodec, new Address(null, "Shibuya"));

        SpeculativeRecord r1 = Protovia.fromBytes(w1.toByteArray(), SpeculativeRecord.class);
        assertEquals("prefix-then-fallback", r1.title());
        assertEquals(new Address("Paris", "Champs-Elysees"), r1.primary());
        assertEquals(Optional.of(new Address("Tokyo", "Shibuya")), r1.backup());

        // 2. Multiple occurrences ENTIRELY inside fallback loop (triggered by leading high field 16).
        ProtoWriter w2 = ProtoWriter.of(256);
        w2.writeString(16, "trigger-fallback");
        w2.writeMessage(5, addrCodec, new Address("London", null));
        w2.writeMessage(5, addrCodec, new Address(null, "Fleet St"));
        w2.writeMessage(8, addrCodec, new Address("Rome", null));
        w2.writeMessage(8, addrCodec, new Address(null, "Via Veneto"));

        SpeculativeRecord r2 = Protovia.fromBytes(w2.toByteArray(), SpeculativeRecord.class);
        assertEquals(List.of("trigger-fallback"), r2.tags());
        assertEquals(new Address("London", "Fleet St"), r2.primary());
        assertEquals(Optional.of(new Address("Rome", "Via Veneto")), r2.backup());
    }

    @Test
    void interleavedOneofMergeSwitchAndUnknownEnumClearing() {
        ProtoCodec<SpeculativeRecord.SelfPayload> selfCodec = Protovia.codec(SpeculativeRecord.SelfPayload.class);
        ProtoCodec<Address> addrCodec = Protovia.codec(Address.class);

        // 1. Same oneof self-message case repeated across prefix + fallback -> merges both halves.
        ProtoWriter selfMerge = ProtoWriter.of(256);
        selfMerge.writeString(1, "self-merge");
        selfMerge.writeMessage(6, selfCodec, new SpeculativeRecord.SelfPayload("left-only", null));
        selfMerge.writeMessage(6, selfCodec, new SpeculativeRecord.SelfPayload(null, "right-only"));
        SpeculativeRecord rSelf = Protovia.fromBytes(selfMerge.toByteArray(), SpeculativeRecord.class);
        assertEquals(new SpeculativeRecord.SelfPayload("left-only", "right-only"), rSelf.choice());

        // 2. Same oneof wrapped-message case repeated across prefix + fallback -> merges both halves.
        ProtoWriter wrappedMerge = ProtoWriter.of(256);
        wrappedMerge.writeMessage(10, addrCodec, new Address("Madrid", null));
        wrappedMerge.writeMessage(10, addrCodec, new Address(null, "Gran Via"));
        SpeculativeRecord rWrapped = Protovia.fromBytes(wrappedMerge.toByteArray(), SpeculativeRecord.class);
        assertEquals(new SpeculativeRecord.WrappedAddress(new Address("Madrid", "Gran Via")), rWrapped.choice());

        // 3. Different oneof case switch in ascending order (6 -> 10) -> later case replaces earlier.
        ProtoWriter switchAsc = ProtoWriter.of(256);
        switchAsc.writeMessage(6, selfCodec, new SpeculativeRecord.SelfPayload("old", "val"));
        switchAsc.writeMessage(10, addrCodec, new Address("Oslo", "Karl Johan"));
        SpeculativeRecord rSwitchAsc = Protovia.fromBytes(switchAsc.toByteArray(), SpeculativeRecord.class);
        assertEquals(new SpeculativeRecord.WrappedAddress(new Address("Oslo", "Karl Johan")), rSwitchAsc.choice());

        // 4. Different oneof case switch in descending order (10 -> 6, second in fallback) -> later case replaces earlier.
        ProtoWriter switchDesc = ProtoWriter.of(256);
        switchDesc.writeMessage(10, addrCodec, new Address("Oslo", "Karl Johan"));
        switchDesc.writeMessage(6, selfCodec, new SpeculativeRecord.SelfPayload("new", "val"));
        SpeculativeRecord rSwitchDesc = Protovia.fromBytes(switchDesc.toByteArray(), SpeculativeRecord.class);
        assertEquals(new SpeculativeRecord.SelfPayload("new", "val"), rSwitchDesc.choice());

        // 5. CRITICAL: Preceding unknown enum case (field 2 = 999) cleared by subsequent self-message case (field 6)
        //    BOTH inside the speculative prefix (freshMessage = true), while keeping genuinely unknown field 777!
        ProtoWriter clearSelf = ProtoWriter.of(256);
        clearSelf.writeEnum(2, 999);
        clearSelf.writeMessage(6, selfCodec, new SpeculativeRecord.SelfPayload("ok", "yes"));
        clearSelf.writeInt32(777, 42);
        SpeculativeRecord rClearSelf = Protovia.fromBytes(clearSelf.toByteArray(), SpeculativeRecord.class);
        assertEquals(new SpeculativeRecord.SelfPayload("ok", "yes"), rClearSelf.choice());
        assertEquals(List.of(777), readAllFieldNumbers(rClearSelf.unknown().toByteArray()));

        // 6. Same clearing check for wrapped-message case (field 10) in speculative prefix with no other unknowns.
        ProtoWriter clearWrapped = ProtoWriter.of(256);
        clearWrapped.writeEnum(2, 888);
        clearWrapped.writeMessage(10, addrCodec, new Address("Vienna", "Ring"));
        SpeculativeRecord rClearWrapped = Protovia.fromBytes(clearWrapped.toByteArray(), SpeculativeRecord.class);
        assertEquals(new SpeculativeRecord.WrappedAddress(new Address("Vienna", "Ring")), rClearWrapped.choice());
        assertTrue(rClearWrapped.unknown().isEmpty());

        // 7. Same clearing check for scalar oneof case (NotePick, field 11) in speculative prefix,
        //    clearing preceding unknown enum case (field 2 = 777) while preserving unrelated unknown 666.
        ProtoWriter clearScalar = ProtoWriter.of(256);
        clearScalar.writeEnum(2, 777);
        clearScalar.writeString(11, "scalar-override");
        clearScalar.writeInt32(666, 99);
        SpeculativeRecord rClearScalar = Protovia.fromBytes(clearScalar.toByteArray(), SpeculativeRecord.class);
        assertEquals(new SpeculativeRecord.NotePick("scalar-override"), rClearScalar.choice());
        assertEquals(List.of(666), readAllFieldNumbers(rClearScalar.unknown().toByteArray()));
    }

    @Test
    void repeatedAdjacentMixedPackedUnpackedAndConsecutivePackedBlocks() {
        // 1. Canonical speculative prefix: single packed block (12) + adjacent unpacked 1-byte tags (13)
        //    + adjacent 2-byte tags (16) all consumed inside the speculative prefix do/while loops.
        ProtoWriter wPrefix = ProtoWriter.of(256);
        writePackedInt32(wPrefix, 12, 10, 20);
        wPrefix.writeInt32(13, 7);
        wPrefix.writeInt32(13, 8);
        wPrefix.writeString(16, "a");
        wPrefix.writeString(16, "b");
        wPrefix.writeString(16, "c");

        SpeculativeRecord recPrefix = Protovia.fromBytes(wPrefix.toByteArray(), SpeculativeRecord.class);
        assertEquals(List.of(10, 20), recPrefix.packedNums());
        assertEquals(List.of(7, 8), recPrefix.unpackedNums());
        assertEquals(List.of("a", "b", "c"), recPrefix.tags());

        // 2. Consecutive packed blocks (first hits prefix, second + trailing elements hit fallback)
        //    and packed chunk delivered to a field declared unpacked (field 13).
        ProtoWriter w = ProtoWriter.of(512);
        writePackedInt32(w, 12, 10, 20);
        writePackedInt32(w, 12, 30, 40);
        w.writeInt32(12, 50);
        writePackedInt32(w, 13, 7, 8);
        w.writeInt32(13, 9);
        w.writeString(16, "a");
        w.writeString(16, "b");
        w.writeString(16, "c");

        SpeculativeRecord rec = Protovia.fromBytes(w.toByteArray(), SpeculativeRecord.class);
        assertEquals(List.of(10, 20, 30, 40, 50), rec.packedNums());
        assertEquals(List.of(7, 8, 9), rec.unpackedNums());
        assertEquals(List.of("a", "b", "c"), rec.tags());

        // 3. Unpacked before packed for packed field 12 (misses prefix packed tag, both handled in fallback).
        ProtoWriter w2 = ProtoWriter.of(256);
        w2.writeInt32(12, 1);
        writePackedInt32(w2, 12, 2, 3);
        w2.writeString(16, "x");
        w2.writeString(1, "out-of-order-title");
        w2.writeString(16, "y");

        SpeculativeRecord rec2 = Protovia.fromBytes(w2.toByteArray(), SpeculativeRecord.class);
        assertEquals("out-of-order-title", rec2.title());
        assertEquals(List.of(1, 2, 3), rec2.packedNums());
        assertEquals(List.of("x", "y"), rec2.tags());
    }

    @Test
    void enumMapAndRegularUnknownFieldsPreservedInPrefixAndFallback() {
        ProtoWriter w = ProtoWriter.of(512);
        w.writeString(1, "maps-and-unknown");
        writeEnumMapEntry(w, 17, "ok", 1);      // Status.ACTIVE
        writeEnumMapEntry(w, 17, "future", 99); // unknown enum value -> captured in UnknownFields
        writeEnumMapEntry(w, 17, "ban", 2);     // Status.BANNED
        w.writeInt32(999, 12345);               // regular unknown field

        // Canonical order (map entries in speculative prefix, unknown 999 in fallback).
        byte[] canonical = w.toByteArray();
        SpeculativeRecord r1 = Protovia.fromBytes(canonical, SpeculativeRecord.class);
        assertEquals(Map.of("ok", Status.ACTIVE, "ban", Status.BANNED), r1.statuses());
        assertEquals(List.of(17, 999), readAllFieldNumbers(r1.unknown().toByteArray()));

        // Reversed order (map entries and unknown 999 all in fallback).
        byte[] reversed = reverseTopLevelFields(canonical);
        SpeculativeRecord r2 = Protovia.fromBytes(reversed, SpeculativeRecord.class);
        assertEquals(Map.of("ok", Status.ACTIVE, "ban", Status.BANNED), r2.statuses());
        assertEquals(List.of(999, 17), readAllFieldNumbers(r2.unknown().toByteArray()));

        // Re-encoding preserves the captured unknown map entry and unknown field 999.
        SpeculativeRecord roundTrip = Protovia.fromBytes(Protovia.toBytes(r1), SpeculativeRecord.class);
        assertEquals(r1.statuses(), roundTrip.statuses());
        assertEquals(r1.unknown(), roundTrip.unknown());
    }

    @Test
    void mergeFromPreservesExistingCollectionsAndTransientFieldsWithoutMutation() {
        List<Integer> origPacked = new ArrayList<>(List.of(1, 2));
        List<String> origTags = new ArrayList<>(List.of("orig"));
        Map<String, Status> origStatuses = new LinkedHashMap<>();
        origStatuses.put("k1", Status.ACTIVE);

        SpeculativeRecord existing = new SpeculativeRecord(
            "old",
            new SpeculativeRecord.SelfPayload("L1", null),
            new Address("Paris", null),
            Optional.of(new Address("Tokyo", null)),
            origPacked,
            List.of(5),
            origTags,
            origStatuses,
            Map.of("p1", new Address("NYC", "5th")),
            UnknownFields.builder().mergeVarint(WireType.tag(500, WireType.VARINT), 7).build(),
            "keep-transient");

        ProtoWriter incoming = ProtoWriter.of(256);
        incoming.writeMessage(5, Protovia.codec(Address.class), new Address(null, "Rue"));
        incoming.writeMessage(6, Protovia.codec(SpeculativeRecord.SelfPayload.class),
            new SpeculativeRecord.SelfPayload(null, "R2"));
        incoming.writeMessage(8, Protovia.codec(Address.class), new Address(null, "Ginza"));
        writePackedInt32(incoming, 12, 3, 4);
        incoming.writeString(16, "added");
        writeEnumMapEntry(incoming, 17, "k2", 2);

        SpeculativeRecord merged = SpeculativeRecordProtoCodec.INSTANCE.mergeFrom(
            ProtoReader.of(incoming.toByteArray()), existing);

        assertNotSame(existing, merged);
        assertEquals("old", merged.title());
        assertEquals(new Address("Paris", "Rue"), merged.primary());
        assertEquals(new SpeculativeRecord.SelfPayload("L1", "R2"), merged.choice());
        assertEquals(Optional.of(new Address("Tokyo", "Ginza")), merged.backup());
        assertEquals(List.of(1, 2, 3, 4), merged.packedNums());
        assertEquals(List.of("orig", "added"), merged.tags());
        assertEquals(Map.of("k1", Status.ACTIVE, "k2", Status.BANNED), merged.statuses());
        assertEquals(List.of(500), readAllFieldNumbers(merged.unknown().toByteArray()));
        assertEquals("keep-transient", merged.transientNote());

        // Original collections on existing must NOT be mutated!
        assertEquals(List.of(1, 2), origPacked);
        assertEquals(List.of("orig"), origTags);
        assertEquals(Map.of("k1", Status.ACTIVE), origStatuses);
    }

    @Test
    void creatorConstructorFactoryAndBuilderSpeculativeAndMergeBehavior() {
        ProtoCodec<Address> addrCodec = Protovia.codec(Address.class);

        // 1. @ProtoCreator static factory: canonical, out-of-order, message merge across prefix+fallback, unknown, mergeFrom.
        ProtoWriter fw = ProtoWriter.of(256);
        fw.writeString(1, "factory-user");
        fw.writeMessage(2, addrCodec, new Address("Paris", null));
        fw.writeString(16, "t1");
        fw.writeString(16, "t2");
        fw.writeMessage(2, addrCodec, new Address(null, "Rivoli"));
        fw.writeInt32(888, 9);

        SpeculativeCreatorFactory fDecoded = Protovia.fromBytes(fw.toByteArray(), SpeculativeCreatorFactory.class);
        assertEquals("factory-user", fDecoded.getName());
        assertEquals(new Address("Paris", "Rivoli"), fDecoded.getAddress());
        assertEquals(List.of("t1", "t2"), fDecoded.getTags());
        assertEquals(List.of(888), readAllFieldNumbers(fDecoded.getUnknown().toByteArray()));

        List<String> origFactoryTags = new ArrayList<>(List.of("base"));
        SpeculativeCreatorFactory fExisting = SpeculativeCreatorFactory.create(
            "base-name", new Address("London", null), origFactoryTags, UnknownFields.EMPTY);
        ProtoWriter fDelta = ProtoWriter.of(128);
        fDelta.writeMessage(2, addrCodec, new Address(null, "Baker"));
        fDelta.writeString(16, "extra");
        SpeculativeCreatorFactory fMerged = SpeculativeCreatorFactoryProtoCodec.INSTANCE.mergeFrom(
            ProtoReader.of(fDelta.toByteArray()), fExisting);
        assertEquals(new Address("London", "Baker"), fMerged.getAddress());
        assertEquals(List.of("base", "extra"), fMerged.getTags());
        assertEquals(List.of("base"), origFactoryTags);

        // 2. @ProtoBuilder: canonical, reversed, message merge across prefix+fallback, packed repeated, unknown, mergeFrom.
        ProtoWriter bw = ProtoWriter.of(256);
        bw.writeString(1, "builder-user");
        bw.writeMessage(2, addrCodec, new Address("Tokyo", null));
        writePackedInt32(bw, 16, 10, 20);
        bw.writeMessage(2, addrCodec, new Address(null, "Shinjuku"));
        bw.writeInt32(777, 5);

        SpeculativeBuilder bDecoded = Protovia.fromBytes(bw.toByteArray(), SpeculativeBuilder.class);
        assertEquals("builder-user", bDecoded.getName());
        assertEquals(new Address("Tokyo", "Shinjuku"), bDecoded.getAddress());
        assertEquals(List.of(10, 20), bDecoded.getScores());
        assertEquals(List.of(777), readAllFieldNumbers(bDecoded.getUnknown().toByteArray()));

        SpeculativeBuilder bReversed = Protovia.fromBytes(
            reverseTopLevelFields(bw.toByteArray()), SpeculativeBuilder.class);
        assertEquals("builder-user", bReversed.getName());
        assertEquals(new Address("Tokyo", "Shinjuku"), bReversed.getAddress());
        assertEquals(List.of(10, 20), bReversed.getScores());

        List<Integer> origScores = new ArrayList<>(List.of(1));
        SpeculativeBuilder bExisting = SpeculativeBuilder.builder()
            .name("b0").address(new Address("Rome", null)).scores(origScores).unknown(UnknownFields.EMPTY).build();
        ProtoWriter bDelta = ProtoWriter.of(128);
        writePackedInt32(bDelta, 16, 2, 3);
        SpeculativeBuilder bMerged = SpeculativeBuilderProtoCodec.INSTANCE.mergeFrom(
            ProtoReader.of(bDelta.toByteArray()), bExisting);
        assertEquals(List.of(1, 2, 3), bMerged.getScores());
        assertEquals(List.of(1), origScores);

        // 3. Existing constructor/factory/builder models (ImmutableUser, FactoryUser, ValueUser) in reversed order.
        ImmutableUser iu = new ImmutableUser("Ada", 36, new Address("Paris", "Rue"), List.of("a", "b"));
        byte[] iuBytes = Protovia.toBytes(iu);
        assertEquals(iu, Protovia.fromBytes(reverseTopLevelFields(iuBytes), ImmutableUser.class));
        assertEquals(iu, ImmutableUserProtoCodec.INSTANCE.mergeFrom(ProtoReader.of(iuBytes), null));

        FactoryUser fu = FactoryUser.of("Grace", 85);
        assertEquals(fu, Protovia.fromBytes(reverseTopLevelFields(Protovia.toBytes(fu)), FactoryUser.class));

        ValueUser vu = ValueUser.builder().name("Alan").age(41).build();
        assertEquals(vu, Protovia.fromBytes(reverseTopLevelFields(Protovia.toBytes(vu)), ValueUser.class));
    }

    @Test
    void wide37RecordSkipsSpeculationAndWideSplitRecordKeepsReadState() throws Exception {
        // 1. Wide37Record (totalUnits = 37 > 36) round-trips in canonical & reversed order and has no matchTag1/matchTag2.
        Wide37Record w37 = new Wide37Record(
            1, 2, 3, 4, 5, 6, 7, 8, 9, 10,
            11, 12, 13, 14, 15, 16, 17, 18, 19, 20,
            21, 22, 23, 24, 25, 26, 27, 28, 29, 30,
            31, 32, 33, 34, 35, 36, "thirty-seven");
        byte[] bytes = Protovia.toBytes(w37);
        assertEquals(w37, Protovia.fromBytes(bytes, Wide37Record.class));
        assertEquals(w37, Protovia.fromBytes(reverseTopLevelFields(bytes), Wide37Record.class));

        String wide37ClassBytes = readClassBytesAsLatin1(Wide37RecordProtoCodec.class);
        assertFalse(wide37ClassBytes.contains("matchTag1"), "Wide37RecordProtoCodec must not call matchTag1");
        assertFalse(wide37ClassBytes.contains("matchTag2"), "Wide37RecordProtoCodec must not call matchTag2");

        String specRecClassBytes = readClassBytesAsLatin1(SpeculativeRecordProtoCodec.class);
        assertTrue(specRecClassBytes.contains("matchTag1"), "SpeculativeRecordProtoCodec must call matchTag1");
        assertTrue(specRecClassBytes.contains("matchTag2"), "SpeculativeRecordProtoCodec must call matchTag2");

        // 2. WideSplitRecord (> 80 fields) still uses _ReadState + _readChunk_0 and skips message-level speculation
        //    (its map entry helpers legitimately use matchTag1, while message fields 16..85 would need matchTag2).
        String wideSplitClassBytes = readClassBytesAsLatin1(WideSplitRecordProtoCodec.class);
        assertFalse(wideSplitClassBytes.contains("matchTag2"), "WideSplitRecordProtoCodec must not call matchTag2");
        boolean hasReadState = false;
        for (Class<?> nested : WideSplitRecordProtoCodec.class.getDeclaredClasses()) {
            if ("_ReadState".equals(nested.getSimpleName())) {
                hasReadState = true;
                break;
            }
        }
        assertTrue(hasReadState, "WideSplitRecordProtoCodec must retain _ReadState");
        boolean hasReadChunk0 = false;
        for (var method : WideSplitRecordProtoCodec.class.getDeclaredMethods()) {
            if ("_readChunk_0".equals(method.getName())) {
                hasReadChunk0 = true;
                break;
            }
        }
        assertTrue(hasReadChunk0, "WideSplitRecordProtoCodec must retain _readChunk_0");

        ProtoWriter splitWire = ProtoWriter.of(128);
        splitWire.writeInt32(1, 7);
        splitWire.writeString(85, "tail");
        WideSplitRecord splitRec = Protovia.fromBytes(splitWire.toByteArray(), WideSplitRecord.class);
        assertEquals(7, splitRec.f1());
        assertEquals("tail", splitRec.f85());
    }

    @Test
    void protobufJavaDynamicMessageBidirectionalInterop() throws Exception {
        Descriptors.FileDescriptor fd = buildSpeculativeRecordFileDescriptor();
        Descriptors.Descriptor recDesc = fd.findMessageTypeByName("SpeculativeRecord");
        Descriptors.Descriptor addrDesc = fd.findMessageTypeByName("Address");
        Descriptors.Descriptor selfDesc = fd.findMessageTypeByName("SelfPayload");
        Descriptors.Descriptor statusEntryDesc = recDesc.findNestedTypeByName("StatusesEntry");
        Descriptors.Descriptor placeEntryDesc = recDesc.findNestedTypeByName("PlacesEntry");
        Descriptors.EnumDescriptor statusEnum = fd.findEnumTypeByName("Status");

        // Build official DynamicMessage.
        DynamicMessage official = DynamicMessage.newBuilder(recDesc)
            .setField(recDesc.findFieldByName("title"), "interop-title")
            .setField(recDesc.findFieldByName("primary"),
                DynamicMessage.newBuilder(addrDesc)
                    .setField(addrDesc.findFieldByName("city"), "Zurich")
                    .setField(addrDesc.findFieldByName("street"), "Bahnhofstrasse")
                    .build())
            .setField(recDesc.findFieldByName("self_payload"),
                DynamicMessage.newBuilder(selfDesc)
                    .setField(selfDesc.findFieldByName("left"), "L-val")
                    .setField(selfDesc.findFieldByName("right"), "R-val")
                    .build())
            .setField(recDesc.findFieldByName("backup"),
                DynamicMessage.newBuilder(addrDesc)
                    .setField(addrDesc.findFieldByName("city"), "Geneva")
                    .setField(addrDesc.findFieldByName("street"), "Rhone")
                    .build())
            .setField(recDesc.findFieldByName("packed_nums"), List.of(10, 20, 30))
            .setField(recDesc.findFieldByName("unpacked_nums"), List.of(1, 2))
            .setField(recDesc.findFieldByName("tags"), List.of("alpha", "beta"))
            .addRepeatedField(recDesc.findFieldByName("statuses"),
                DynamicMessage.newBuilder(statusEntryDesc)
                    .setField(statusEntryDesc.findFieldByName("key"), "svc")
                    .setField(statusEntryDesc.findFieldByName("value"), statusEnum.findValueByNumber(1))
                    .build())
            .addRepeatedField(recDesc.findFieldByName("places"),
                DynamicMessage.newBuilder(placeEntryDesc)
                    .setField(placeEntryDesc.findFieldByName("key"), "hq")
                    .setField(placeEntryDesc.findFieldByName("value"),
                        DynamicMessage.newBuilder(addrDesc)
                            .setField(addrDesc.findFieldByName("city"), "Basel")
                            .setField(addrDesc.findFieldByName("street"), "Rhein")
                            .build())
                    .build())
            .build();

        byte[] officialBytes = official.toByteArray();

        // Official -> Protovia (canonical speculative path) -> Official
        SpeculativeRecord decoded = Protovia.fromBytes(officialBytes, SpeculativeRecord.class);
        assertEquals("interop-title", decoded.title());
        assertEquals(new Address("Zurich", "Bahnhofstrasse"), decoded.primary());
        assertEquals(new SpeculativeRecord.SelfPayload("L-val", "R-val"), decoded.choice());
        assertEquals(Optional.of(new Address("Geneva", "Rhone")), decoded.backup());
        assertEquals(List.of(10, 20, 30), decoded.packedNums());
        assertEquals(List.of(1, 2), decoded.unpackedNums());
        assertEquals(List.of("alpha", "beta"), decoded.tags());
        assertEquals(Map.of("svc", Status.ACTIVE), decoded.statuses());
        assertEquals(Map.of("hq", new Address("Basel", "Rhein")), decoded.places());

        byte[] protoviaBytes = Protovia.toBytes(decoded);
        DynamicMessage roundTripped = DynamicMessage.parseFrom(recDesc, protoviaBytes);
        assertEquals(official, roundTripped);

        // Official reversed -> Protovia (fallback path) -> Protovia -> Official
        SpeculativeRecord fromReversed = Protovia.fromBytes(
            reverseTopLevelFields(officialBytes), SpeculativeRecord.class);
        assertEquals(decoded, fromReversed);
        assertArrayEquals(protoviaBytes, Protovia.toBytes(fromReversed));
    }

    private static void writePackedInt32(ProtoWriter out, int fieldNumber, int... values) {
        ProtoWriter inner = ProtoWriter.of(64);
        for (int v : values) {
            inner.writeInt32NoTag(v);
        }
        out.writeTag(fieldNumber, WireType.LEN);
        out.writeBytesNoTag(inner.toByteArray());
    }

    private static void writeEnumMapEntry(ProtoWriter out, int fieldNumber, String key, int enumVal) {
        ProtoWriter entry = ProtoWriter.of(64);
        entry.writeString(1, key);
        entry.writeEnum(2, enumVal);
        out.writeTag(fieldNumber, WireType.LEN);
        out.writeBytesNoTag(entry.toByteArray());
    }

    private static byte[] reverseTopLevelFields(byte[] canonicalWireBytes) {
        ProtoReader reader = ProtoReader.of(canonicalWireBytes);
        Map<Integer, UnknownFields.Builder> byField = new LinkedHashMap<>();
        int tag;
        while ((tag = reader.readTag()) != 0) {
            byField.computeIfAbsent(WireType.fieldNumber(tag), ignored -> UnknownFields.builder()).merge(reader);
        }
        List<UnknownFields.Builder> groups = new ArrayList<>(byField.values());
        UnknownFields.Builder out = UnknownFields.builder();
        for (int i = groups.size() - 1; i >= 0; i--) {
            out.merge(groups.get(i).build());
        }
        return out.build().toByteArray();
    }

    private static List<Integer> readAllFieldNumbers(byte[] raw) {
        ProtoReader r = ProtoReader.of(raw);
        List<Integer> nums = new ArrayList<>();
        int tag;
        while ((tag = r.readTag()) != 0) {
            nums.add(WireType.fieldNumber(tag));
            r.skipField();
        }
        return nums;
    }

    private static String readClassBytesAsLatin1(Class<?> clazz) throws Exception {
        String res = clazz.getName().replace('.', '/') + ".class";
        try (InputStream in = clazz.getClassLoader().getResourceAsStream(res)) {
            assertTrue(in != null, "missing class resource: " + res);
            return new String(in.readAllBytes(), StandardCharsets.ISO_8859_1);
        }
    }

    private static Descriptors.FileDescriptor buildSpeculativeRecordFileDescriptor() throws Exception {
        DescriptorProtos.EnumDescriptorProto statusEnum = DescriptorProtos.EnumDescriptorProto.newBuilder()
            .setName("Status")
            .addValue(DescriptorProtos.EnumValueDescriptorProto.newBuilder().setName("UNKNOWN").setNumber(0))
            .addValue(DescriptorProtos.EnumValueDescriptorProto.newBuilder().setName("ACTIVE").setNumber(1))
            .addValue(DescriptorProtos.EnumValueDescriptorProto.newBuilder().setName("BANNED").setNumber(2))
            .build();

        DescriptorProtos.DescriptorProto addressMsg = DescriptorProtos.DescriptorProto.newBuilder()
            .setName("Address")
            .addField(field("city", 1, DescriptorProtos.FieldDescriptorProto.Type.TYPE_STRING,
                DescriptorProtos.FieldDescriptorProto.Label.LABEL_OPTIONAL))
            .addField(field("street", 2, DescriptorProtos.FieldDescriptorProto.Type.TYPE_STRING,
                DescriptorProtos.FieldDescriptorProto.Label.LABEL_OPTIONAL))
            .build();

        DescriptorProtos.DescriptorProto selfPayloadMsg = DescriptorProtos.DescriptorProto.newBuilder()
            .setName("SelfPayload")
            .addField(field("left", 1, DescriptorProtos.FieldDescriptorProto.Type.TYPE_STRING,
                DescriptorProtos.FieldDescriptorProto.Label.LABEL_OPTIONAL))
            .addField(field("right", 2, DescriptorProtos.FieldDescriptorProto.Type.TYPE_STRING,
                DescriptorProtos.FieldDescriptorProto.Label.LABEL_OPTIONAL))
            .build();

        DescriptorProtos.DescriptorProto statusesEntry = DescriptorProtos.DescriptorProto.newBuilder()
            .setName("StatusesEntry")
            .setOptions(DescriptorProtos.MessageOptions.newBuilder().setMapEntry(true))
            .addField(field("key", 1, DescriptorProtos.FieldDescriptorProto.Type.TYPE_STRING,
                DescriptorProtos.FieldDescriptorProto.Label.LABEL_OPTIONAL))
            .addField(DescriptorProtos.FieldDescriptorProto.newBuilder()
                .setName("value")
                .setNumber(2)
                .setType(DescriptorProtos.FieldDescriptorProto.Type.TYPE_ENUM)
                .setTypeName(".interop.Status")
                .setLabel(DescriptorProtos.FieldDescriptorProto.Label.LABEL_OPTIONAL))
            .build();

        DescriptorProtos.DescriptorProto placesEntry = DescriptorProtos.DescriptorProto.newBuilder()
            .setName("PlacesEntry")
            .setOptions(DescriptorProtos.MessageOptions.newBuilder().setMapEntry(true))
            .addField(field("key", 1, DescriptorProtos.FieldDescriptorProto.Type.TYPE_STRING,
                DescriptorProtos.FieldDescriptorProto.Label.LABEL_OPTIONAL))
            .addField(DescriptorProtos.FieldDescriptorProto.newBuilder()
                .setName("value")
                .setNumber(2)
                .setType(DescriptorProtos.FieldDescriptorProto.Type.TYPE_MESSAGE)
                .setTypeName(".interop.Address")
                .setLabel(DescriptorProtos.FieldDescriptorProto.Label.LABEL_OPTIONAL))
            .build();

        DescriptorProtos.DescriptorProto recMsg = DescriptorProtos.DescriptorProto.newBuilder()
            .setName("SpeculativeRecord")
            .addOneofDecl(DescriptorProtos.OneofDescriptorProto.newBuilder().setName("choice"))
            .addField(field("title", 1, DescriptorProtos.FieldDescriptorProto.Type.TYPE_STRING,
                DescriptorProtos.FieldDescriptorProto.Label.LABEL_OPTIONAL))
            .addField(DescriptorProtos.FieldDescriptorProto.newBuilder()
                .setName("enum_pick")
                .setNumber(2)
                .setType(DescriptorProtos.FieldDescriptorProto.Type.TYPE_ENUM)
                .setTypeName(".interop.Status")
                .setLabel(DescriptorProtos.FieldDescriptorProto.Label.LABEL_OPTIONAL)
                .setOneofIndex(0))
            .addField(DescriptorProtos.FieldDescriptorProto.newBuilder()
                .setName("primary")
                .setNumber(5)
                .setType(DescriptorProtos.FieldDescriptorProto.Type.TYPE_MESSAGE)
                .setTypeName(".interop.Address")
                .setLabel(DescriptorProtos.FieldDescriptorProto.Label.LABEL_OPTIONAL))
            .addField(DescriptorProtos.FieldDescriptorProto.newBuilder()
                .setName("self_payload")
                .setNumber(6)
                .setType(DescriptorProtos.FieldDescriptorProto.Type.TYPE_MESSAGE)
                .setTypeName(".interop.SelfPayload")
                .setLabel(DescriptorProtos.FieldDescriptorProto.Label.LABEL_OPTIONAL)
                .setOneofIndex(0))
            .addField(DescriptorProtos.FieldDescriptorProto.newBuilder()
                .setName("backup")
                .setNumber(8)
                .setType(DescriptorProtos.FieldDescriptorProto.Type.TYPE_MESSAGE)
                .setTypeName(".interop.Address")
                .setLabel(DescriptorProtos.FieldDescriptorProto.Label.LABEL_OPTIONAL))
            .addField(DescriptorProtos.FieldDescriptorProto.newBuilder()
                .setName("wrapped_address")
                .setNumber(10)
                .setType(DescriptorProtos.FieldDescriptorProto.Type.TYPE_MESSAGE)
                .setTypeName(".interop.Address")
                .setLabel(DescriptorProtos.FieldDescriptorProto.Label.LABEL_OPTIONAL)
                .setOneofIndex(0))
            .addField(DescriptorProtos.FieldDescriptorProto.newBuilder()
                .setName("note_pick")
                .setNumber(11)
                .setType(DescriptorProtos.FieldDescriptorProto.Type.TYPE_STRING)
                .setLabel(DescriptorProtos.FieldDescriptorProto.Label.LABEL_OPTIONAL)
                .setOneofIndex(0))
            .addField(field("packed_nums", 12, DescriptorProtos.FieldDescriptorProto.Type.TYPE_INT32,
                DescriptorProtos.FieldDescriptorProto.Label.LABEL_REPEATED))
            .addField(DescriptorProtos.FieldDescriptorProto.newBuilder()
                .setName("unpacked_nums")
                .setNumber(13)
                .setType(DescriptorProtos.FieldDescriptorProto.Type.TYPE_INT32)
                .setLabel(DescriptorProtos.FieldDescriptorProto.Label.LABEL_REPEATED)
                .setOptions(DescriptorProtos.FieldOptions.newBuilder().setPacked(false)))
            .addField(field("tags", 16, DescriptorProtos.FieldDescriptorProto.Type.TYPE_STRING,
                DescriptorProtos.FieldDescriptorProto.Label.LABEL_REPEATED))
            .addField(DescriptorProtos.FieldDescriptorProto.newBuilder()
                .setName("statuses")
                .setNumber(17)
                .setType(DescriptorProtos.FieldDescriptorProto.Type.TYPE_MESSAGE)
                .setTypeName(".interop.SpeculativeRecord.StatusesEntry")
                .setLabel(DescriptorProtos.FieldDescriptorProto.Label.LABEL_REPEATED))
            .addField(DescriptorProtos.FieldDescriptorProto.newBuilder()
                .setName("places")
                .setNumber(18)
                .setType(DescriptorProtos.FieldDescriptorProto.Type.TYPE_MESSAGE)
                .setTypeName(".interop.SpeculativeRecord.PlacesEntry")
                .setLabel(DescriptorProtos.FieldDescriptorProto.Label.LABEL_REPEATED))
            .addNestedType(statusesEntry)
            .addNestedType(placesEntry)
            .build();

        DescriptorProtos.FileDescriptorProto fileProto = DescriptorProtos.FileDescriptorProto.newBuilder()
            .setName("speculative_record.proto")
            .setPackage("interop")
            .setSyntax("proto3")
            .addEnumType(statusEnum)
            .addMessageType(addressMsg)
            .addMessageType(selfPayloadMsg)
            .addMessageType(recMsg)
            .build();
        return Descriptors.FileDescriptor.buildFrom(fileProto, new Descriptors.FileDescriptor[0]);
    }

    private static DescriptorProtos.FieldDescriptorProto.Builder field(
        String name,
        int number,
        DescriptorProtos.FieldDescriptorProto.Type type,
        DescriptorProtos.FieldDescriptorProto.Label label) {
        return DescriptorProtos.FieldDescriptorProto.newBuilder()
            .setName(name)
            .setNumber(number)
            .setType(type)
            .setLabel(label);
    }
}
