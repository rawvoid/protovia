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
import io.github.rawvoid.protovia.ProtoLimits;
import io.github.rawvoid.protovia.Protovia;
import io.github.rawvoid.protovia.itest.model.Address;
import io.github.rawvoid.protovia.itest.model.MapDefaultsEnvelope;
import io.github.rawvoid.protovia.itest.model.MutableMapValuePojo;
import io.github.rawvoid.protovia.itest.model.SelfMapNode;
import io.github.rawvoid.protovia.itest.model.SelfMapNodeProtoCodec;
import io.github.rawvoid.protovia.itest.model.WideSplitPojo;
import io.github.rawvoid.protovia.itest.model.WideSplitRecord;
import io.github.rawvoid.protovia.wire.ProtoReader;
import io.github.rawvoid.protovia.wire.ProtoWriter;
import io.github.rawvoid.protovia.wire.WireType;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Runtime tests for missing message map values (reusing exhausted {@link ProtoReader} before
 * {@code popLimit}), lazy {@code byte[]}/{@code ByteBuffer}/{@code BYTES}-adapter map defaults,
 * and unboxed primitive scalar map locals.
 *
 * @author Rawvoid
 */
class MapEntryDefaultsTest {

    @Test
    void missingMessageValuesCreateFreshInstancesAndPreserveOuterStream() {
        ProtoWriter wire = ProtoWriter.growing();
        // Field 1: pojos — key-only, empty 0-length entry, key+unknown tag 3, and present value entry.
        writeLenEntry(wire, 1, entryWithKeyOnly("a"));
        writeLenEntry(wire, 1, new byte[0]);
        ProtoWriter withUnknown = ProtoWriter.growing();
        withUnknown.writeString(1, "unk");
        withUnknown.writeInt32(3, 777);
        writeLenEntry(wire, 1, withUnknown.toByteArray());
        MutableMapValuePojo presentPojo = new MutableMapValuePojo();
        presentPojo.label = "present";
        ProtoWriter presentEntry = ProtoWriter.growing();
        presentEntry.writeString(1, "p");
        writeLenField(presentEntry, 2, Protovia.toBytes(presentPojo));
        writeLenEntry(wire, 1, presentEntry.toByteArray());

        // Field 2: records (Address).
        writeLenEntry(wire, 2, entryWithKeyOnly("addr"));
        // Field 3: wide split POJO.
        writeLenEntry(wire, 3, entryWithKeyOnly("wp"));
        // Field 4: wide split Record.
        writeLenEntry(wire, 4, entryWithKeyOnly("wr"));
        // Fields 5-9: WKTs (Instant, Duration, ProtoAny, Int32Value, BytesValue).
        writeLenEntry(wire, 5, entryWithKeyOnly("ts"));
        writeLenEntry(wire, 6, entryWithKeyOnly("dur"));
        writeLenEntry(wire, 7, entryWithKeyOnly("any"));
        writeLenEntry(wire, 8, entryWithKeyOnly("i32"));
        writeLenEntry(wire, 9, entryWithKeyOnly("b"));
        // Field 10: adapted key (UUID) + missing message value.
        UUID id = UUID.fromString("12345678-1234-5678-1234-567812345678");
        writeLenEntry(wire, 10, entryWithKeyOnly(id.toString()));
        // Field 17: trailing outer field proving reader pos/currentLimit stayed intact.
        wire.writeString(17, "after-maps");

        MapDefaultsEnvelope decoded = Protovia.fromBytes(wire.toByteArray(), MapDefaultsEnvelope.class);
        assertEquals("after-maps", decoded.trailer);

        assertEquals(4, decoded.pojos.size());
        MutableMapValuePojo a = decoded.pojos.get("a");
        MutableMapValuePojo emptyKey = decoded.pojos.get("");
        MutableMapValuePojo unk = decoded.pojos.get("unk");
        MutableMapValuePojo p = decoded.pojos.get("p");
        assertNotNull(a);
        assertNotNull(emptyKey);
        assertNotNull(unk);
        assertNotNull(p);
        assertNotSame(a, emptyKey);
        assertNotSame(a, unk);
        assertNull(a.label);
        assertTrue(a.tags.isEmpty());
        assertTrue(a.counts.isEmpty());
        assertEquals("present", p.label);
        // Mutating one default POJO instance must not affect another.
        a.label = "mutated";
        a.tags.add("x");
        a.counts.put("c", 1);
        assertNull(emptyKey.label);
        assertTrue(emptyKey.tags.isEmpty());
        assertTrue(emptyKey.counts.isEmpty());

        assertEquals(new Address(null, null), decoded.records.get("addr"));

        WideSplitPojo wp = decoded.widePojos.get("wp");
        assertNotNull(wp);
        assertNotNull(wp.f4);
        assertTrue(wp.f4.isEmpty());
        assertNotNull(wp.f6);
        assertTrue(wp.f6.isEmpty());

        WideSplitRecord wr = decoded.wideRecords.get("wr");
        assertNotNull(wr);
        assertNotNull(wr.f4());
        assertTrue(wr.f4().isEmpty());
        assertNotNull(wr.f6());
        assertTrue(wr.f6().isEmpty());

        assertEquals(Instant.EPOCH, decoded.instants.get("ts"));
        assertEquals(Duration.ZERO, decoded.durations.get("dur"));
        assertEquals("", decoded.anys.get("any").typeUrl());
        assertEquals(0, decoded.anys.get("any").value().length);
        assertEquals(0, decoded.int32Wrappers.get("i32").value());
        assertEquals(0, decoded.bytesWrappers.get("b").value().length);

        MutableMapValuePojo adaptedVal = decoded.adaptedKeyPojos.get(id);
        assertNotNull(adaptedVal);
        assertTrue(adaptedVal.tags.isEmpty());
        assertTrue(adaptedVal.counts.isEmpty());
    }

    @Test
    void selfReferentialMapMissingValueSucceedsAtMaxDepth() {
        // Two-level tree with maxDepth = 1:
        // - root (depth 0) contains a PRESENT child "mid" (readMessage increments depth to 1 == maxDepth)
        // - "mid" (depth 1) contains a key-only entry "leaf" (missing tag 2) -> reused reader succeeds at depth 1
        ProtoWriter mid = ProtoWriter.growing();
        writeLenEntry(mid, 1, entryWithKeyOnly("leaf"));
        mid.writeInt32(2, 7);

        ProtoWriter rootEntry = ProtoWriter.growing();
        rootEntry.writeString(1, "mid");
        writeLenField(rootEntry, 2, mid.toByteArray());

        ProtoWriter rootWire = ProtoWriter.growing();
        writeLenEntry(rootWire, 1, rootEntry.toByteArray());
        rootWire.writeInt32(2, 42);
        byte[] bytes = rootWire.toByteArray();

        ProtoReader reader = ProtoReader.of(bytes, ProtoLimits.of(ProtoLimits.DEFAULT_MAX_MESSAGE_SIZE, 1));
        SelfMapNode root = SelfMapNodeProtoCodec.INSTANCE.readFrom(reader);
        assertEquals(42, root.tail);
        SelfMapNode midNode = root.children.get("mid");
        assertNotNull(midNode);
        assertNotSame(root, midNode);
        assertEquals(7, midNode.tail);
        SelfMapNode leaf = midNode.children.get("leaf");
        assertNotNull(leaf);
        assertNotSame(midNode, leaf);
        assertTrue(leaf.children.isEmpty());
        assertEquals(0, leaf.tail);

        // Companion proof that depth == maxDepth (1) was genuinely hit:
        // a PRESENT 0-length tag 2 inside "mid" calls readMessage and must throw "exceeds max depth 1".
        ProtoWriter badMid = ProtoWriter.growing();
        writeLenEntry(badMid, 1, entryWithKeyAndBytes("leaf", new byte[0]));
        ProtoWriter badRootEntry = ProtoWriter.growing();
        badRootEntry.writeString(1, "mid");
        writeLenField(badRootEntry, 2, badMid.toByteArray());
        ProtoWriter badRootWire = ProtoWriter.growing();
        writeLenEntry(badRootWire, 1, badRootEntry.toByteArray());
        byte[] badBytes = badRootWire.toByteArray();

        ProtoException ex = assertThrows(
            ProtoException.class,
            () -> SelfMapNodeProtoCodec.INSTANCE.readFrom(
                ProtoReader.of(badBytes, ProtoLimits.of(ProtoLimits.DEFAULT_MAX_MESSAGE_SIZE, 1))));
        assertTrue(ex.getMessage().contains("exceeds max depth 1"), ex.getMessage());
    }

    @Test
    void lazyBytesByteBufferAndAdaptedBytesMapValuesPreserveDefaultsAndLastWins() {
        ProtoWriter wire = ProtoWriter.growing();
        // Field 11: Map<String, byte[]>
        writeLenEntry(wire, 11, entryWithKeyOnly("missing"));
        writeLenEntry(wire, 11, entryWithKeyAndBytes("explicitEmpty", new byte[0]));
        writeLenEntry(wire, 11, entryWithKeyAndBytes("nonEmpty", new byte[]{1, 2, 3}));
        ProtoWriter dupBytes1 = ProtoWriter.growing();
        dupBytes1.writeString(1, "nonEmptyThenEmpty");
        writeLenField(dupBytes1, 2, new byte[]{9});
        writeLenField(dupBytes1, 2, new byte[0]);
        writeLenEntry(wire, 11, dupBytes1.toByteArray());
        ProtoWriter dupBytes2 = ProtoWriter.growing();
        dupBytes2.writeString(1, "emptyThenNonEmpty");
        writeLenField(dupBytes2, 2, new byte[0]);
        writeLenField(dupBytes2, 2, new byte[]{7, 8});
        writeLenEntry(wire, 11, dupBytes2.toByteArray());

        // Field 12: Map<String, ByteBuffer>
        writeLenEntry(wire, 12, entryWithKeyOnly("m1"));
        writeLenEntry(wire, 12, entryWithKeyOnly("m2"));
        writeLenEntry(wire, 12, entryWithKeyAndBytes("explicitEmpty", new byte[0]));
        writeLenEntry(wire, 12, entryWithKeyAndBytes("nonEmpty", new byte[]{4, 5}));
        ProtoWriter dupBuf = ProtoWriter.growing();
        dupBuf.writeString(1, "nonEmptyThenEmpty");
        writeLenField(dupBuf, 2, new byte[]{9});
        writeLenField(dupBuf, 2, new byte[0]);
        writeLenEntry(wire, 12, dupBuf.toByteArray());

        // Field 13: Map<UUID, String> (UUID string key + EmptySafeBytesAdapter value)
        UUID uMissing = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID uExplicitEmpty = UUID.fromString("00000000-0000-0000-0000-000000000002");
        UUID uValue = UUID.fromString("00000000-0000-0000-0000-000000000003");
        writeLenEntry(wire, 13, entryWithKeyOnly(uMissing.toString()));
        writeLenEntry(wire, 13, entryWithKeyAndBytes(uExplicitEmpty.toString(), new byte[0]));
        writeLenEntry(wire, 13, entryWithKeyAndBytes(uValue.toString(), "ok".getBytes(StandardCharsets.UTF_8)));

        wire.writeString(17, "done");

        MapDefaultsEnvelope decoded = Protovia.fromBytes(wire.toByteArray(), MapDefaultsEnvelope.class);
        assertEquals("done", decoded.trailer);

        assertArrayEquals(new byte[0], decoded.rawBytes.get("missing"));
        assertArrayEquals(new byte[0], decoded.rawBytes.get("explicitEmpty"));
        assertArrayEquals(new byte[]{1, 2, 3}, decoded.rawBytes.get("nonEmpty"));
        assertArrayEquals(new byte[0], decoded.rawBytes.get("nonEmptyThenEmpty"));
        assertArrayEquals(new byte[]{7, 8}, decoded.rawBytes.get("emptyThenNonEmpty"));

        ByteBuffer m1 = decoded.buffers.get("m1");
        ByteBuffer m2 = decoded.buffers.get("m2");
        assertNotNull(m1);
        assertNotNull(m2);
        assertNotSame(m1, m2);
        assertEquals(0, m1.remaining());
        assertEquals(0, m2.remaining());
        assertArrayEquals(new byte[0], remainingBytes(decoded.buffers.get("explicitEmpty")));
        assertArrayEquals(new byte[]{4, 5}, remainingBytes(decoded.buffers.get("nonEmpty")));
        assertArrayEquals(new byte[0], remainingBytes(decoded.buffers.get("nonEmptyThenEmpty")));

        assertEquals("", decoded.adaptedKeyAndBytesVal.get(uMissing));
        assertEquals("", decoded.adaptedKeyAndBytesVal.get(uExplicitEmpty));
        assertEquals("ok", decoded.adaptedKeyAndBytesVal.get(uValue));
    }

    @Test
    void unboxedScalarMapsPreserveDefaultsDuplicatesSpecialFloatsAndLargeKeys() {
        MapDefaultsEnvelope env = new MapDefaultsEnvelope();
        env.intFloat = new LinkedHashMap<>();
        env.intFloat.put(0, 0F);
        env.intFloat.put(100_000, -0.0F);
        env.intFloat.put(-100_000, Float.NaN);
        env.longDouble = new LinkedHashMap<>();
        env.longDouble.put(0L, 0D);
        env.longDouble.put(Long.MIN_VALUE, -0.0D);
        env.longDouble.put(Long.MAX_VALUE, Double.NaN);
        env.boolLong = new LinkedHashMap<>();
        env.boolLong.put(false, 0L);
        env.boolLong.put(true, -9876543210123L);
        env.trailer = "scalars";

        byte[] encoded = Protovia.toBytes(env);
        MapDefaultsEnvelope back = Protovia.fromBytes(encoded, MapDefaultsEnvelope.class);
        assertEquals("scalars", back.trailer);
        assertEquals(Float.floatToRawIntBits(0F), Float.floatToRawIntBits(back.intFloat.get(0)));
        assertEquals(Float.floatToRawIntBits(-0.0F), Float.floatToRawIntBits(back.intFloat.get(100_000)));
        assertTrue(Float.isNaN(back.intFloat.get(-100_000)));
        assertEquals(Double.doubleToRawLongBits(0D), Double.doubleToRawLongBits(back.longDouble.get(0L)));
        assertEquals(Double.doubleToRawLongBits(-0.0D), Double.doubleToRawLongBits(back.longDouble.get(Long.MIN_VALUE)));
        assertTrue(Double.isNaN(back.longDouble.get(Long.MAX_VALUE)));
        assertEquals(Map.of(false, 0L, true, -9876543210123L), back.boolLong);

        // Hand-crafted entries with missing key/value and duplicate tags (last-wins).
        ProtoWriter wire = ProtoWriter.growing();
        writeLenEntry(wire, 14, new byte[0]); // missing int key (0) and float val (0F)
        ProtoWriter dupFloat = ProtoWriter.growing();
        dupFloat.writeInt32(1, 5);
        dupFloat.writeInt32(1, 100_000);
        dupFloat.writeFloat(2, 1.5F);
        dupFloat.writeFloat(2, -0.0F);
        writeLenEntry(wire, 14, dupFloat.toByteArray());
        wire.writeString(17, "after-scalars");

        MapDefaultsEnvelope crafted = Protovia.fromBytes(wire.toByteArray(), MapDefaultsEnvelope.class);
        assertEquals("after-scalars", crafted.trailer);
        assertEquals(Float.floatToRawIntBits(0F), Float.floatToRawIntBits(crafted.intFloat.get(0)));
        assertEquals(Float.floatToRawIntBits(-0.0F), Float.floatToRawIntBits(crafted.intFloat.get(100_000)));
        assertEquals(2, crafted.intFloat.size());
    }

    private static byte[] entryWithKeyOnly(String key) {
        ProtoWriter entry = ProtoWriter.growing();
        entry.writeString(1, key);
        return entry.toByteArray();
    }

    private static byte[] entryWithKeyAndBytes(String key, byte[] val) {
        ProtoWriter entry = ProtoWriter.growing();
        entry.writeString(1, key);
        writeLenField(entry, 2, val);
        return entry.toByteArray();
    }

    private static void writeLenEntry(ProtoWriter out, int fieldNumber, byte[] entryBytes) {
        writeLenField(out, fieldNumber, entryBytes);
    }

    private static void writeLenField(ProtoWriter out, int fieldNumber, byte[] payload) {
        out.writeUInt32NoTag(WireType.tag(fieldNumber, WireType.LEN));
        out.writeUInt32NoTag(payload.length);
        if (payload.length > 0) {
            out.writeRawBytes(payload, 0, payload.length);
        }
    }

    private static byte[] remainingBytes(ByteBuffer buffer) {
        ByteBuffer dup = buffer.duplicate();
        byte[] out = new byte[dup.remaining()];
        dup.get(out);
        return out;
    }
}
