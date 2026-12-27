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
import io.github.rawvoid.protovia.codec.GeneratedProtoCodec;
import io.github.rawvoid.protovia.codec.ProtoCodec;
import io.github.rawvoid.protovia.wkt.TimestampCodec;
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

        assertTrue(cache.hasNext());
        assertEquals(5, cache.take());
        assertEquals(3, cache.take());
        assertEquals(7, cache.take());
        assertFalse(cache.hasNext());
    }

    @Test
    void noopDiscardsWritesAndThrowsOnTake() {
        assertFalse(SizeCache.NOOP.hasNext());
        SizeCache.NOOP.push(4);
        assertFalse(SizeCache.NOOP.hasNext());
        assertThrows(IllegalStateException.class, SizeCache.NOOP::take);

        assertFalse(SizeCache.NOOP.hasNextObject());
        SizeCache.NOOP.pushObject("ignored");
        assertFalse(SizeCache.NOOP.hasNextObject());
        assertThrows(IllegalStateException.class, SizeCache.NOOP::takeObject);

        assertEquals(-1, SizeCache.NOOP.reserve());
        SizeCache.NOOP.set(-1, 99);
        assertFalse(SizeCache.NOOP.hasNext());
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
            assertTrue(cache.hasNext());
            assertEquals(i * 3 + 1, cache.take());
            assertTrue(cache.hasNextObject());
            assertEquals("item-" + i, cache.takeObject());
        }
        Object[] objs = (Object[]) objectsField.get(cache);
        for (int i = 0; i < 70; i++) {
            assertNull(objs[i]);
        }
        assertFalse(cache.hasNext());
        assertFalse(cache.hasNextObject());
    }

    @Test
    void lazyAllocationDefersBackingArraysUntilUsed() throws Exception {
        Field slotsField = SizeCache.class.getDeclaredField("slots");
        slotsField.setAccessible(true);
        Field objectsField = SizeCache.class.getDeclaredField("objects");
        objectsField.setAccessible(true);

        SizeCache unused = new SizeCache();
        assertNull(slotsField.get(unused));
        assertNull(objectsField.get(unused));
        assertFalse(unused.hasNext());
        assertFalse(unused.hasNextObject());
        assertThrows(IllegalStateException.class, unused::take);
        assertThrows(IllegalStateException.class, unused::takeObject);

        SizeCache sizesOnly = new SizeCache();
        sizesOnly.push(42);
        assertNotNull(slotsField.get(sizesOnly));
        assertNull(objectsField.get(sizesOnly));
        assertEquals(42, sizesOnly.take());

        SizeCache objectsOnly = new SizeCache();
        objectsOnly.pushObject("hello");
        assertNull(slotsField.get(objectsOnly));
        assertNotNull(objectsField.get(objectsOnly));
        assertEquals("hello", objectsOnly.takeObject());
    }

    @Test
    void objectCacheFifoGrowthAndProtoWriterForwarding() {
        SizeCache cache = new SizeCache();
        for (int i = 0; i < 20; i++) {
            cache.push(i * 10);
            cache.pushObject("obj-" + i);
        }
        cache.pushObject(null);

        ProtoWriter writer = ProtoWriter.of(0, cache);
        for (int i = 0; i < 20; i++) {
            assertTrue(writer.hasCachedSize());
            assertEquals(i * 10, writer.takeSize());
            assertTrue(writer.hasCachedObject());
            String value = writer.takeObject();
            assertEquals("obj-" + i, value);
        }
        assertTrue(writer.hasCachedObject());
        assertNull(writer.takeObject());
        assertFalse(writer.hasCachedSize());
        assertFalse(writer.hasCachedObject());
        assertThrows(IllegalStateException.class, writer::takeObject);

        // ProtoWriter with SizeCache.NOOP or null SizeCache
        ProtoWriter noopWriter = ProtoWriter.of(0);
        assertFalse(noopWriter.hasCachedObject());
        assertThrows(IllegalStateException.class, noopWriter::takeObject);

        ProtoWriter nullCacheWriter = ProtoWriter.of(0, null);
        assertFalse(nullCacheWriter.hasCachedSize());
        assertFalse(nullCacheWriter.hasCachedObject());
        assertThrows(IllegalStateException.class, nullCacheWriter::takeSize);
        assertThrows(IllegalStateException.class, nullCacheWriter::takeObject);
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
        ProtoWriter writer = ProtoWriter.of(size, cache);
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

        ProtoWriter writer = ProtoWriter.of(64, cache);
        writer.writeMessage(1, handwritten, mid);
        assertEquals(handwritten.computeSize(mid), writer.takeSize());
        assertEquals(99, writer.takeSize());
    }

    @Test
    void writeMessageIsolatesWktAndCacheReadingChildFromOuterSizeCache() {
        // Trace A: WKT child written via writer.writeMessage must not steal outer sibling slots.
        Instant ts = Instant.ofEpochSecond(1_700_000_000L, 123);
        int tsFieldSize = CodedSize.message(1, TimestampCodec.INSTANCE, ts);
        SizeCache cacheA = new SizeCache();
        cacheA.push(50);
        cacheA.pushObject("outer-map");

        ProtoWriter writerA = ProtoWriter.of(tsFieldSize, cacheA);
        writerA.writeMessage(1, TimestampCodec.INSTANCE, ts);
        assertTrue(writerA.hasCachedSize());
        assertEquals(50, writerA.takeSize());
        assertTrue(writerA.hasCachedObject());
        assertEquals("outer-map", writerA.takeObject());
        ProtoReader readerA = ProtoReader.of(writerA.finish());
        assertEquals(WireType.tag(1, WireType.LEN), readerA.readTag());
        assertEquals(ts, readerA.readMessage(TimestampCodec.INSTANCE));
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

        ProtoWriter writerB = ProtoWriter.of(structuredFieldSize, cacheB);
        writerB.writeMessage(1, structuredChild, mid);
        assertFalse(structuredChild.sawCachedSize);
        assertFalse(structuredChild.sawCachedObject);
        assertTrue(writerB.hasCachedSize());
        assertEquals(50, writerB.takeSize());
        assertTrue(writerB.hasCachedObject());
        assertEquals("outer-sorted-entries", writerB.takeObject());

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
        ProtoWriter writerC = ProtoWriter.of(16, cacheC);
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
        assertTrue(writerC.hasCachedSize());
        assertEquals(77, writerC.takeSize());

        // Reject negative computed size before writing and preserve outer SizeCache.
        SizeCache cacheD = new SizeCache();
        cacheD.push(88);
        ProtoWriter writerD = ProtoWriter.of(16, cacheD);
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
        ProtoException negEx = assertThrows(ProtoException.class, () -> writerD.writeMessage(1, negativeSizeChild, inner));
        assertEquals(ProtoException.Kind.ENCODE_ERROR, negEx.kind());
        assertTrue(negEx.getMessage().contains("negative computed size (possible overflow)"));
        assertTrue(writerD.hasCachedSize());
        assertEquals(88, writerD.takeSize());
    }

    @Test
    void takeOrNegativeAndTakeObjectOrNullFollowFifoAndClearSlots() throws Exception {
        Field objectsField = SizeCache.class.getDeclaredField("objects");
        objectsField.setAccessible(true);

        // Empty cache returns -1 and null without allocating backing arrays.
        SizeCache empty = new SizeCache();
        assertEquals(-1, empty.takeOrNegative());
        assertNull(empty.takeObjectOrNull());
        assertNull(objectsField.get(empty));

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
        ProtoWriter writer = ProtoWriter.of(0, cache);
        for (int i = 0; i < 12; i++) {
            int expectedSize = i == 0 ? 0 : i * 5 + 1;
            assertEquals(expectedSize, writer.takeSizeOrNegative());
            String expected = i == 4 ? null : "v-" + i;
            assertEquals(expected, writer.takeObjectOrNull());
        }
        Object[] objs = (Object[]) objectsField.get(cache);
        for (int i = 0; i < 12; i++) {
            assertNull(objs[i], "slot " + i + " must be cleared after takeObjectOrNull");
        }
        assertEquals(-1, writer.takeSizeOrNegative());
        assertNull(writer.takeObjectOrNull());

        // NOOP and null-cache ProtoWriter forwarding.
        ProtoWriter noopWriter = ProtoWriter.of(0);
        assertEquals(-1, noopWriter.takeSizeOrNegative());
        assertNull(noopWriter.takeObjectOrNull());

        ProtoWriter nullCacheWriter = ProtoWriter.of(0, null);
        assertEquals(-1, nullCacheWriter.takeSizeOrNegative());
        assertNull(nullCacheWriter.takeObjectOrNull());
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
        protected boolean needsSizeCache() {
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
        protected boolean needsSizeCache() {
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
                int childSize = writer.hasCachedSize() ? writer.takeSize() : child.computeSize(value.child);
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
        protected boolean needsSizeCache() {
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
            if (writer.hasCachedSize()) {
                sawCachedSize = true;
            }
            if (writer.hasCachedObject()) {
                sawCachedObject = true;
            }
            if (value.a != 0) {
                writer.writeInt32(1, value.a);
            }
            if (value.child != null) {
                writer.writeTag(2, WireType.LEN);
                int childSize = writer.hasCachedSize() ? writer.takeSize() : computeSize(value.child);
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
