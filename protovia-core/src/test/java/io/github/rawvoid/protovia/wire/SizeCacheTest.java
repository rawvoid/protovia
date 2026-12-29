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

import io.github.rawvoid.protovia.runtime.GeneratedProtoCodec;
import io.github.rawvoid.protovia.ProtoCodec;
import io.github.rawvoid.protovia.ProtoException;
import io.github.rawvoid.protovia.wkt.TimestampProtoCodec;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

/**
 * @author Rawvoid
 */
class SizeCacheTest {

    @Test
    void reserveBeforeRecurseMatchesWriteOrder() {
        SizeCache cache = new SizeCache();
        int parentSlot = cache.reserve();
        int childSlot = cache.reserve();
        cache.set(childSlot, 3);
        cache.set(parentSlot, 5);
        cache.push(7);

        assertEquals(5, cache.takeOrNegative());
        assertEquals(3, cache.takeOrNegative());
        assertEquals(7, cache.takeOrNegative());
        assertEquals(-1, cache.takeOrNegative());
    }

    @Test
    void noopDiscardsWritesAndReturnsSentinels() throws Exception {
        Field slotsField = SizeCache.class.getDeclaredField("slots");
        slotsField.setAccessible(true);
        Field objectsField = SizeCache.class.getDeclaredField("objects");
        objectsField.setAccessible(true);
        SizeCache fresh = new SizeCache();
        Object emptyInts = slotsField.get(fresh);
        Object emptyObjects = objectsField.get(fresh);

        assertEquals(-1, SizeCache.NOOP.takeOrNegative());
        SizeCache.NOOP.push(4);
        assertEquals(-1, SizeCache.NOOP.takeOrNegative());

        assertNull(SizeCache.NOOP.takeObjectOrNull());
        SizeCache.NOOP.pushObject("ignored");
        assertNull(SizeCache.NOOP.takeObjectOrNull());

        assertEquals(-1, SizeCache.NOOP.reserve());
        SizeCache.NOOP.set(-1, 99);
        assertEquals(-1, SizeCache.NOOP.takeOrNegative());

        assertSame(emptyInts, slotsField.get(SizeCache.NOOP));
        assertSame(emptyObjects, objectsField.get(SizeCache.NOOP));
        assertEquals(0, ((int[]) slotsField.get(SizeCache.NOOP)).length);
        assertEquals(0, ((Object[]) objectsField.get(SizeCache.NOOP)).length);
    }

    @Test
    void slotsAndObjectsGrowAcross8To16To32To64To128() throws Exception {
        Field slotsField = SizeCache.class.getDeclaredField("slots");
        slotsField.setAccessible(true);
        Field objectsField = SizeCache.class.getDeclaredField("objects");
        objectsField.setAccessible(true);

        SizeCache cache = new SizeCache();
        for (int i = 0; i < 70; i++) {
            int slot = cache.reserve();
            cache.set(slot, i * 3 + 1);
            cache.pushObject("item-" + i);

            int expectedCap = i < 8 ? 8 : i < 16 ? 16 : i < 32 ? 32 : i < 64 ? 64 : 128;
            assertEquals(expectedCap, ((int[]) slotsField.get(cache)).length, "slots i=" + i);
            assertEquals(expectedCap, ((Object[]) objectsField.get(cache)).length, "objects i=" + i);
        }
        for (int i = 0; i < 70; i++) {
            assertEquals(i * 3 + 1, cache.takeOrNegative());
            assertEquals("item-" + i, cache.takeObjectOrNull());
        }
        Object[] objs = (Object[]) objectsField.get(cache);
        for (int i = 0; i < 70; i++) {
            assertNull(objs[i]);
        }
        assertEquals(-1, cache.takeOrNegative());
        assertNull(cache.takeObjectOrNull());
    }

    @Test
    void lazyAllocationSharesEmptySingletonsUntilUsed() throws Exception {
        Field slotsField = SizeCache.class.getDeclaredField("slots");
        slotsField.setAccessible(true);
        Field objectsField = SizeCache.class.getDeclaredField("objects");
        objectsField.setAccessible(true);

        SizeCache unused1 = new SizeCache();
        SizeCache unused2 = new SizeCache();
        assertEquals(0, ((int[]) slotsField.get(unused1)).length);
        assertEquals(0, ((Object[]) objectsField.get(unused1)).length);
        assertSame(slotsField.get(unused1), slotsField.get(unused2));
        assertSame(objectsField.get(unused1), objectsField.get(unused2));
        assertEquals(-1, unused1.takeOrNegative());
        assertNull(unused1.takeObjectOrNull());

        SizeCache sizesOnly = new SizeCache();
        sizesOnly.push(42);
        assertEquals(8, ((int[]) slotsField.get(sizesOnly)).length);
        assertEquals(0, ((Object[]) objectsField.get(sizesOnly)).length);
        assertEquals(42, sizesOnly.takeOrNegative());

        SizeCache objectsOnly = new SizeCache();
        objectsOnly.pushObject("hello");
        assertEquals(0, ((int[]) slotsField.get(objectsOnly)).length);
        assertEquals(8, ((Object[]) objectsField.get(objectsOnly)).length);
        assertEquals("hello", objectsOnly.takeObjectOrNull());
    }

    @Test
    void objectCacheFifoGrowthAndWireSpiForwarding() {
        SizeCache cache = new SizeCache();
        for (int i = 0; i < 20; i++) {
            cache.push(i * 10);
            cache.pushObject("obj-" + i);
        }
        cache.pushObject(null);

        ProtoWriter writer = WireSpi.newExactWriter(0, cache);
        for (int i = 0; i < 20; i++) {
            assertEquals(i * 10, WireSpi.takeSizeOrNegative(writer));
            String value = WireSpi.takeObjectOrNull(writer);
            assertEquals("obj-" + i, value);
        }
        assertNull(WireSpi.takeObjectOrNull(writer));
        assertEquals(-1, WireSpi.takeSizeOrNegative(writer));
        assertNull(WireSpi.takeObjectOrNull(writer));

        ProtoWriter noopWriter = ProtoWriter.of(0);
        assertEquals(-1, WireSpi.takeSizeOrNegative(noopWriter));
        assertNull(WireSpi.takeObjectOrNull(noopWriter));

        ProtoWriter nullCacheWriter = WireSpi.newExactWriter(0, null);
        assertEquals(-1, WireSpi.takeSizeOrNegative(nullCacheWriter));
        assertNull(WireSpi.takeObjectOrNull(nullCacheWriter));
    }

    @Test
    void nestedMessageComputeSizeRunsOnce() {
        CountingCodec child = new CountingCodec();
        ParentCodec parent = new ParentCodec(child);
        Nested inner = new Nested(150);
        Nested root = new Nested(1);
        root.child = inner;

        SizeCache cache = new SizeCache();
        int size = parent.computeSize(root, cache);
        ProtoWriter writer = WireSpi.newExactWriter(size, cache);
        parent.writeTo(writer, root);
        writer.finish();

        assertEquals(1, child.sizeCalls);
        assertEquals(size, writer.capacity());
    }

    @Test
    void handwrittenWriteMessageDoesNotStealSiblingSlot() {
        HandwrittenNested handwritten = new HandwrittenNested();
        Nested grand = new Nested(9);
        Nested mid = new Nested(3);
        mid.child = grand;

        SizeCache cache = new SizeCache();
        int slot = cache.reserve();
        cache.set(slot, handwritten.computeSize(mid));
        cache.push(99);

        ProtoWriter writer = WireSpi.newExactWriter(64, cache);
        writer.writeMessage(1, handwritten, mid);
        assertEquals(handwritten.computeSize(mid), WireSpi.takeSizeOrNegative(writer));
        assertEquals(99, WireSpi.takeSizeOrNegative(writer));
    }

    @Test
    void writeMessageIsolatesWktAndCacheReadingChildFromOuterSizeCache() {
        // Trace A: WKT child written via writer.writeMessage must not steal outer sibling slots.
        Instant ts = Instant.ofEpochSecond(1_700_000_000L, 123);
        int tsFieldSize = CodedSize.message(1, TimestampProtoCodec.INSTANCE, ts);
        SizeCache cacheA = new SizeCache();
        cacheA.push(50);
        cacheA.pushObject("outer-map");

        ProtoWriter writerA = WireSpi.newExactWriter(tsFieldSize, cacheA);
        writerA.writeMessage(1, TimestampProtoCodec.INSTANCE, ts);
        assertEquals(50, WireSpi.takeSizeOrNegative(writerA));
        assertEquals("outer-map", WireSpi.takeObjectOrNull(writerA));
        ProtoReader readerA = ProtoReader.of(writerA.finish());
        assertEquals(WireType.tag(1, WireType.LEN), readerA.readTag());
        assertEquals(ts, readerA.readMessage(TimestampProtoCodec.INSTANCE));
        assertEquals(0, readerA.readTag());

        // Trace B: Structured child codec that reads SizeCache in writeTo must see SizeCache.NOOP
        // inside writer.writeMessage and leave outer sibling slots/objects untouched.
        Nested inner = new Nested(42);
        Nested mid = new Nested(7);
        mid.child = inner;
        CacheReadingStructuredCodec structuredChild = new CacheReadingStructuredCodec();
        int structuredFieldSize = CodedSize.message(1, structuredChild, mid);
        SizeCache cacheB = new SizeCache();
        cacheB.push(50);
        cacheB.pushObject("outer-sorted-entries");

        ProtoWriter writerB = WireSpi.newExactWriter(structuredFieldSize, cacheB);
        writerB.writeMessage(1, structuredChild, mid);
        assertFalse(structuredChild.sawCachedSize);
        assertFalse(structuredChild.sawCachedObject);
        assertEquals(50, WireSpi.takeSizeOrNegative(writerB));
        assertEquals("outer-sorted-entries", WireSpi.takeObjectOrNull(writerB));

        ProtoReader readerB = ProtoReader.of(writerB.finish());
        assertEquals(WireType.tag(1, WireType.LEN), readerB.readTag());
        Nested decoded = readerB.readMessage(structuredChild);
        assertEquals(7, decoded.a);
        assertNotNull(decoded.child);
        assertEquals(42, decoded.child.a);
        assertEquals(0, readerB.readTag());

        // Restore outer SizeCache even if child writeTo throws.
        SizeCache cacheC = new SizeCache();
        cacheC.push(77);
        ProtoWriter writerC = WireSpi.newExactWriter(16, cacheC);
        ProtoCodec<Nested> throwingChild = new ProtoCodec<>() {
            @Override
            public Class<Nested> type() {
                return Nested.class;
            }

            @Override
            public int computeSize(Nested value) {
                return 0;
            }

            @Override
            public void writeTo(ProtoWriter writer, Nested value) {
                throw new IllegalStateException("boom");
            }

            @Override
            public Nested readFrom(ProtoReader reader) {
                throw new UnsupportedOperationException();
            }
        };
        assertThrows(IllegalStateException.class, () -> writerC.writeMessage(1, throwingChild, inner));
        assertEquals(77, WireSpi.takeSizeOrNegative(writerC));

        // Reject negative computed size before writing and preserve outer SizeCache.
        SizeCache cacheD = new SizeCache();
        cacheD.push(88);
        ProtoWriter writerD = WireSpi.newExactWriter(16, cacheD);
        ProtoCodec<Nested> negativeSizeChild = new ProtoCodec<>() {
            @Override
            public Class<Nested> type() {
                return Nested.class;
            }

            @Override
            public int computeSize(Nested value) {
                return -1;
            }

            @Override
            public void writeTo(ProtoWriter writer, Nested value) {
                fail("writeTo must not run when computeSize is negative");
            }

            @Override
            public Nested readFrom(ProtoReader reader) {
                throw new UnsupportedOperationException();
            }
        };
        ProtoException negEx = assertThrows(
            ProtoException.class, () -> writerD.writeMessage(1, negativeSizeChild, inner));
        assertEquals(ProtoException.Kind.ENCODE_ERROR, negEx.kind());
        assertTrue(negEx.getMessage().contains("negative computed size (possible overflow)"));
        assertEquals(88, WireSpi.takeSizeOrNegative(writerD));
    }

    @Test
    void takeOrNegativeAndTakeObjectOrNullFollowFifoAndClearSlots() throws Exception {
        Field objectsField = SizeCache.class.getDeclaredField("objects");
        objectsField.setAccessible(true);

        // Empty cache returns -1 and null without allocating non-empty backing arrays.
        SizeCache empty = new SizeCache();
        assertEquals(-1, empty.takeOrNegative());
        assertNull(empty.takeObjectOrNull());
        assertEquals(0, ((Object[]) objectsField.get(empty)).length);

        // NOOP discards writes and returns -1 and null.
        SizeCache.NOOP.push(123);
        SizeCache.NOOP.pushObject("discarded");
        assertEquals(-1, SizeCache.NOOP.takeOrNegative());
        assertNull(SizeCache.NOOP.takeObjectOrNull());

        // FIFO across resize boundary (>8 elements), incl. cached 0 (distinct from miss -1) and explicit null,
        // clearing each object slot on take.
        SizeCache cache = new SizeCache();
        for (int i = 0; i < 12; i++) {
            cache.push(i == 0 ? 0 : i * 5 + 1);
            cache.pushObject(i == 4 ? null : "v-" + i);
        }
        ProtoWriter writer = WireSpi.newExactWriter(0, cache);
        for (int i = 0; i < 12; i++) {
            int expectedSize = i == 0 ? 0 : i * 5 + 1;
            assertEquals(expectedSize, WireSpi.takeSizeOrNegative(writer));
            String expected = i == 4 ? null : "v-" + i;
            assertEquals(expected, WireSpi.takeObjectOrNull(writer));
        }
        Object[] objs = (Object[]) objectsField.get(cache);
        for (int i = 0; i < 12; i++) {
            assertNull(objs[i], "slot " + i + " must be cleared after takeObjectOrNull");
        }
        assertEquals(-1, WireSpi.takeSizeOrNegative(writer));
        assertNull(WireSpi.takeObjectOrNull(writer));
    }

    @Test
    void ensureAdditionalIgnoresNonPositiveAndNoopAndPreservesEmptySingleton() throws Exception {
        Field slotsField = SizeCache.class.getDeclaredField("slots");
        slotsField.setAccessible(true);

        SizeCache fresh = new SizeCache();
        Object emptyInts = slotsField.get(fresh);

        fresh.ensureAdditional(0);
        fresh.ensureAdditional(-1);
        fresh.ensureAdditional(Integer.MIN_VALUE);
        assertSame(emptyInts, slotsField.get(fresh));
        assertEquals(0, ((int[]) slotsField.get(fresh)).length);

        SizeCache.NOOP.ensureAdditional(1);
        SizeCache.NOOP.ensureAdditional(64);
        SizeCache.NOOP.ensureAdditional(Integer.MAX_VALUE);
        assertSame(emptyInts, slotsField.get(SizeCache.NOOP));
        assertEquals(-1, SizeCache.NOOP.takeOrNegative());
    }

    @Test
    void ensureAdditionalGrowsToPowerOfTwoAndSkipsAllocationWhenCapacitySufficient() throws Exception {
        Field slotsField = SizeCache.class.getDeclaredField("slots");
        slotsField.setAccessible(true);

        int[][] cases = {
            {1, 8},
            {7, 8},
            {8, 8},
            {9, 16},
            {15, 16},
            {16, 16},
            {17, 32}
        };
        for (int[] c : cases) {
            SizeCache cache = new SizeCache();
            cache.ensureAdditional(c[0]);
            int[] backing = (int[]) slotsField.get(cache);
            assertEquals(c[1], backing.length, "needed=" + c[0]);

            // Sufficient remaining capacity must not reallocate.
            cache.ensureAdditional(c[0]);
            cache.ensureAdditional(c[1]);
            assertSame(backing, slotsField.get(cache), "unexpected reallocation for needed=" + c[0]);
        }

        // Growth from non-empty state preserves existing slots and skips redundant resize.
        SizeCache cache = new SizeCache();
        for (int i = 0; i < 6; i++) {
            cache.push(100 + i);
        }
        int[] cap8 = (int[]) slotsField.get(cache);
        assertEquals(8, cap8.length);
        cache.ensureAdditional(2); // 6 + 2 = 8 <= 8 -> no growth
        assertSame(cap8, slotsField.get(cache));

        cache.ensureAdditional(3); // 6 + 3 = 9 -> grows to 16
        int[] cap16 = (int[]) slotsField.get(cache);
        assertEquals(16, cap16.length);
        cache.ensureAdditional(10); // 6 + 10 = 16 <= 16 -> no growth
        assertSame(cap16, slotsField.get(cache));

        cache.ensureAdditional(11); // 6 + 11 = 17 -> grows to 32
        int[] cap32 = (int[]) slotsField.get(cache);
        assertEquals(32, cap32.length);
        for (int i = 0; i < 11; i++) {
            int slot = cache.reserve();
            cache.set(slot, 200 + i);
        }
        assertSame(cap32, slotsField.get(cache));

        for (int i = 0; i < 6; i++) {
            assertEquals(100 + i, cache.takeOrNegative());
        }
        for (int i = 0; i < 11; i++) {
            assertEquals(200 + i, cache.takeOrNegative());
        }
        assertEquals(-1, cache.takeOrNegative());
    }

    @Test
    void nextCapacityCoversAllPowerOfTwoClampingAndOverflowBoundaries() throws Exception {
        final int maxArraySize = Integer.MAX_VALUE - 8;

        assertEquals(8, SizeCache.nextCapacity(0, 1));
        assertEquals(8, SizeCache.nextCapacity(0, 7));
        assertEquals(8, SizeCache.nextCapacity(0, 8));
        assertEquals(16, SizeCache.nextCapacity(0, 9));
        assertEquals(16, SizeCache.nextCapacity(0, 15));
        assertEquals(16, SizeCache.nextCapacity(0, 16));
        assertEquals(32, SizeCache.nextCapacity(0, 17));
        assertEquals(8, SizeCache.nextCapacity(5, 3));
        assertEquals(16, SizeCache.nextCapacity(5, 4));
        assertEquals(16, SizeCache.nextCapacity(10, 6));
        assertEquals(32, SizeCache.nextCapacity(10, 7));

        assertEquals(1 << 30, SizeCache.nextCapacity(0, 1 << 30));
        assertEquals(1 << 30, SizeCache.nextCapacity(1, (1 << 30) - 1));
        assertEquals(maxArraySize, SizeCache.nextCapacity(0, (1 << 30) + 1));
        assertEquals(maxArraySize, SizeCache.nextCapacity(1 << 30, 1));
        assertEquals(maxArraySize, SizeCache.nextCapacity(0, maxArraySize));
        assertEquals(maxArraySize, SizeCache.nextCapacity(100, maxArraySize - 100));

        for (int[] overflow : new int[][]{
            {0, maxArraySize + 1},
            {1, maxArraySize},
            {maxArraySize, 1},
            {1, Integer.MAX_VALUE},
            {100, maxArraySize - 99}
        }) {
            IllegalStateException ex = assertThrows(
                IllegalStateException.class,
                () -> SizeCache.nextCapacity(overflow[0], overflow[1]),
                () -> "expected overflow for pos=" + overflow[0] + ", add=" + overflow[1]);
            assertEquals("SizeCache capacity overflow", ex.getMessage());
        }

        // ensureAdditional rejects overflow before mutating EMPTY_INTS.
        Field slotsField = SizeCache.class.getDeclaredField("slots");
        slotsField.setAccessible(true);
        SizeCache cache = new SizeCache();
        Object emptyInts = slotsField.get(cache);
        IllegalStateException ex = assertThrows(
            IllegalStateException.class, () -> cache.ensureAdditional(Integer.MAX_VALUE));
        assertEquals("SizeCache capacity overflow", ex.getMessage());
        assertSame(emptyInts, slotsField.get(cache));
    }

    static final class Nested {
        final int a;
        Nested child;

        Nested(int a) {
            this.a = a;
        }
    }

    static final class CountingCodec extends GeneratedProtoCodec<Nested> {
        int sizeCalls;

        @Override
        public boolean needsSizeCache() {
            return true;
        }

        @Override
        public Class<Nested> type() {
            return Nested.class;
        }

        @Override
        public int computeSize(Nested value) {
            return computeSize(value, SizeCache.NOOP);
        }

        @Override
        public int computeSize(Nested value, SizeCache cache) {
            sizeCalls++;
            int size = 0;
            if (value.a != 0) {
                size += CodedSize.int32(1, value.a);
            }
            return size;
        }

        @Override
        public void writeTo(ProtoWriter writer, Nested value) {
            if (value.a != 0) {
                writer.writeInt32(1, value.a);
            }
        }

        @Override
        public Nested readFrom(ProtoReader reader) {
            throw new UnsupportedOperationException();
        }
    }

    static final class HandwrittenNested extends ProtoCodec<Nested> {
        @Override
        public Class<Nested> type() {
            return Nested.class;
        }

        @Override
        public int computeSize(Nested value) {
            int size = 0;
            if (value.a != 0) {
                size += CodedSize.int32(1, value.a);
            }
            if (value.child != null) {
                size += CodedSize.message(2, this, value.child);
            }
            return size;
        }

        @Override
        public void writeTo(ProtoWriter writer, Nested value) {
            if (value.a != 0) {
                writer.writeInt32(1, value.a);
            }
            if (value.child != null) {
                writer.writeMessage(2, this, value.child);
            }
        }

        @Override
        public Nested readFrom(ProtoReader reader) {
            throw new UnsupportedOperationException();
        }
    }

    static final class ParentCodec extends GeneratedProtoCodec<Nested> {
        private final CountingCodec child;

        ParentCodec(CountingCodec child) {
            this.child = child;
        }

        @Override
        public boolean needsSizeCache() {
            return true;
        }

        @Override
        public Class<Nested> type() {
            return Nested.class;
        }

        @Override
        public int computeSize(Nested value) {
            return computeSize(value, SizeCache.NOOP);
        }

        @Override
        public int computeSize(Nested value, SizeCache cache) {
            int size = 0;
            if (value.a != 0) {
                size += CodedSize.int32(1, value.a);
            }
            if (value.child != null) {
                int slot = cache.reserve();
                int childSize = child.computeSize(value.child, cache);
                cache.set(slot, childSize);
                size += CodedSize.message(2, childSize);
            }
            return size;
        }

        @Override
        public void writeTo(ProtoWriter writer, Nested value) {
            if (value.a != 0) {
                writer.writeInt32(1, value.a);
            }
            if (value.child != null) {
                writer.writeTag(2, WireType.LEN);
                int childSize = WireSpi.takeSizeOrNegative(writer);
                if (childSize < 0) {
                    childSize = child.computeSize(value.child);
                }
                writer.writeUInt32NoTag(childSize);
                child.writeTo(writer, value.child);
            }
        }

        @Override
        public Nested readFrom(ProtoReader reader) {
            throw new UnsupportedOperationException();
        }
    }

    static final class CacheReadingStructuredCodec extends GeneratedProtoCodec<Nested> {
        boolean sawCachedSize;
        boolean sawCachedObject;

        @Override
        public boolean needsSizeCache() {
            return true;
        }

        @Override
        public Class<Nested> type() {
            return Nested.class;
        }

        @Override
        public int computeSize(Nested value) {
            return computeSize(value, SizeCache.NOOP);
        }

        @Override
        public int computeSize(Nested value, SizeCache cache) {
            int size = 0;
            if (value.a != 0) {
                size += CodedSize.int32(1, value.a);
            }
            if (value.child != null) {
                int slot = cache.reserve();
                int childSize = computeSize(value.child, cache);
                cache.set(slot, childSize);
                size += CodedSize.message(2, childSize);
            }
            return size;
        }

        @Override
        public void writeTo(ProtoWriter writer, Nested value) {
            int cached = WireSpi.takeSizeOrNegative(writer);
            if (cached >= 0) {
                sawCachedSize = true;
            }
            if (WireSpi.takeObjectOrNull(writer) != null) {
                sawCachedObject = true;
            }
            if (value.a != 0) {
                writer.writeInt32(1, value.a);
            }
            if (value.child != null) {
                writer.writeTag(2, WireType.LEN);
                int childSize = WireSpi.takeSizeOrNegative(writer);
                if (childSize < 0) {
                    childSize = computeSize(value.child);
                }
                writer.writeUInt32NoTag(childSize);
                writeTo(writer, value.child);
            }
        }

        @Override
        public Nested readFrom(ProtoReader reader) {
            int a = 0;
            Nested child = null;
            int tag;
            while ((tag = reader.readTag()) != 0) {
                switch (tag) {
                    case 8 -> a = reader.readInt32();
                    case 18 -> child = reader.readMessage(this, child);
                    default -> reader.skipField();
                }
            }
            Nested n = new Nested(a);
            n.child = child;
            return n;
        }
    }
}
