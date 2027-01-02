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

import io.github.rawvoid.protovia.runtime.GeneratedProtoCodec;
import io.github.rawvoid.protovia.support.BrokenCodecTarget;
import io.github.rawvoid.protovia.support.MismatchedTypeTarget;
import io.github.rawvoid.protovia.support.MissingInstanceTarget;
import io.github.rawvoid.protovia.support.NonStaticInstanceTarget;
import io.github.rawvoid.protovia.support.User;
import io.github.rawvoid.protovia.support.UserProtoCodec;
import io.github.rawvoid.protovia.wire.CodedSize;
import io.github.rawvoid.protovia.wire.ProtoReader;
import io.github.rawvoid.protovia.wire.ProtoWriter;
import io.github.rawvoid.protovia.wire.SizeCache;
import io.github.rawvoid.protovia.wkt.AnyProtoCodec;
import io.github.rawvoid.protovia.wkt.DurationProtoCodec;
import io.github.rawvoid.protovia.wkt.Int32Value;
import io.github.rawvoid.protovia.wkt.TimestampProtoCodec;
import io.github.rawvoid.protovia.wkt.WrapperProtoCodecs;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/**
 * @author Rawvoid
 */
class ProtoviaTest {

    @BeforeEach
    void register() {
        CodecLookup.clear();
        // UserProtoCodec is auto-discovered by CodecLookup; User.Address has no top-level *ProtoCodec class.
        Protovia.register(User.Address.class, UserProtoCodec.AddressProtoCodec.INSTANCE);
    }

    @Test
    void roundTrip() {
        User user = sample();
        byte[] bytes = Protovia.toBytes(user);
        User back = Protovia.fromBytes(bytes, User.class);
        assertEquals(user, back);
        assertEquals(bytes.length, Protovia.computeSize(user));
    }

    @Test
    void emptyMessageIsEmptyBytes() {
        User user = new User();
        user.setTags(null);
        user.setScores(null);
        byte[] bytes = Protovia.toBytes(user);
        assertEquals(0, bytes.length);
        User back = Protovia.fromBytes(bytes, User.class);
        assertNull(back.getName());
        assertEquals(0, back.getAge());
    }

    @Test
    void optionalZeroIsWritten() {
        User user = new User();
        user.setTags(null);
        user.setScores(null);
        user.setLevel(0);
        byte[] bytes = Protovia.toBytes(user);
        assertArrayEquals(new byte[]{0x30, 0x00}, bytes);
        User back = Protovia.fromBytes(bytes, User.class);
        assertEquals(0, back.getLevel());
    }

    @Test
    void defaultAgeIsOmitted() {
        User user = new User();
        user.setName("a");
        user.setAge(0);
        user.setTags(null);
        user.setScores(null);
        byte[] bytes = Protovia.toBytes(user);
        assertArrayEquals(new byte[]{0x0A, 0x01, 'a'}, bytes);
    }

    @Test
    void streamRoundTrip() throws IOException {
        User user = sample();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Protovia.write(out, user);
        User back = Protovia.read(new ByteArrayInputStream(out.toByteArray()), User.class);
        assertEquals(user, back);
    }

    @Test
    void readAtIntegerMaxMessageSizeReadsTheStream() throws IOException {
        User user = new User();
        user.setName("n");
        user.setTags(null);
        user.setScores(null);
        byte[] payload = {0x0A, 0x01, 'n'};
        ProtoCodec<User> unbounded = UserProtoCodec.INSTANCE.withLimits(
            Integer.MAX_VALUE, ProtoLimits.DEFAULT_MAX_DEPTH);
        User back = unbounded.read(new ByteArrayInputStream(payload));
        assertEquals("n", back.getName());
    }

    @Test
    void packUnpackUserAndInstant() {
        User user = sample();
        ProtoAny packed = Protovia.pack(user);
        assertEquals("type.googleapis.com/io.github.rawvoid.protovia.support.User", packed.typeUrl());
        assertTrue(packed.is(UserProtoCodec.INSTANCE));
        assertTrue(packed.is(Protovia.codec(User.class)));
        assertEquals(user, Protovia.unpack(packed, User.class));
        assertEquals(user, packed.unpack(UserProtoCodec.INSTANCE));

        Instant at = Instant.parse("2020-01-02T03:04:05.006Z");
        ProtoAny time = Protovia.pack(at);
        assertEquals("type.googleapis.com/google.protobuf.Timestamp", time.typeUrl());
        assertEquals(at, Protovia.unpack(time, Instant.class));
        assertThrows(ProtoException.class, () -> Protovia.unpack(time, Int32Value.class));

        assertThrows(NullPointerException.class, () -> ProtoAny.typeUrl(null, "demo.User"));
        assertThrows(NullPointerException.class, () -> ProtoAny.typeUrl("type.googleapis.com", null));
        assertThrows(NullPointerException.class, () -> packed.unpack(null));
    }

    @Test
    void protoAnyIsStringEdgeCases() {
        ProtoAny normal = new ProtoAny("type.googleapis.com/example.v1.User", new byte[0]);
        assertTrue(normal.is("example.v1.User"));
        assertFalse(normal.is((String) null));
        assertFalse(normal.is(""));
        assertFalse(normal.is("User"));
        assertFalse(normal.is("example.v1.Use"));
        assertFalse(normal.is("xexample.v1.User"));
        assertFalse(normal.is("example.v1.UseR"));

        ProtoAny multiSlash = new ProtoAny("https://host.example/ns/example.v1.User", new byte[0]);
        assertTrue(multiSlash.is("example.v1.User"));
        assertFalse(multiSlash.is("ns/example.v1.User"));

        ProtoAny noSlash = new ProtoAny("example.v1.User", new byte[0]);
        assertTrue(noSlash.is(""));
        assertFalse(noSlash.is("example.v1.User"));
        assertFalse(noSlash.is((String) null));

        ProtoAny trailingSlash = new ProtoAny("type.googleapis.com/", new byte[0]);
        assertTrue(trailingSlash.is(""));
        assertFalse(trailingSlash.is("User"));

        ProtoAny empty = new ProtoAny("", new byte[0]);
        assertTrue(empty.is(""));
        assertFalse(empty.is("a"));
        assertFalse(empty.is((String) null));
    }

    @Test
    void nullAndMissingCodecChecks() {
        assertThrows(NullPointerException.class, () -> Protovia.toBytes(null));
        assertThrows(NullPointerException.class, () -> Protovia.fromBytes(null, String.class));
        assertThrows(NullPointerException.class, () -> Protovia.fromBytes(new byte[0], null));
        assertThrows(NullPointerException.class, () -> Protovia.fromByteBuffer(null, String.class));
        assertThrows(NullPointerException.class, () -> Protovia.read(null, String.class));
        assertThrows(NullPointerException.class, () -> Protovia.read(new ByteArrayInputStream(new byte[0]), null));
        assertThrows(NullPointerException.class, () -> Protovia.write(null, "x"));
        assertThrows(NullPointerException.class, () -> Protovia.write(new ByteArrayOutputStream(), null));
        assertThrows(NullPointerException.class, () -> Protovia.readDelimited(null, String.class));
        assertThrows(NullPointerException.class, () -> Protovia.readDelimited(new ByteArrayInputStream(new byte[0]), null));
        assertThrows(NullPointerException.class, () -> Protovia.writeDelimited(null, "x"));
        assertThrows(NullPointerException.class, () -> Protovia.writeDelimited(new ByteArrayOutputStream(), null));
        assertThrows(NullPointerException.class, () -> Protovia.pack(null));
        assertThrows(NullPointerException.class, () -> Protovia.pack("x", null));
        assertThrows(NullPointerException.class, () -> Protovia.unpack(null, String.class));
        assertThrows(NullPointerException.class, () -> Protovia.unpack(new ProtoAny("", new byte[0]), null));
        assertThrows(ProtoException.class, () -> Protovia.toBytes("not-a-message"));
    }

    @Test
    void skipUnknownFieldOnRead() {
        User user = new User();
        user.setName("n");
        user.setTags(null);
        user.setScores(null);
        byte[] known = Protovia.toBytes(user);
        byte[] extra = new byte[known.length + 3];
        System.arraycopy(known, 0, extra, 0, known.length);
        extra[known.length] = 0x7A; // field 15, LEN
        extra[known.length + 1] = 0x01;
        extra[known.length + 2] = 'x';
        User back = Protovia.fromBytes(extra, User.class);
        assertEquals("n", back.getName());
    }

    @Test
    void sliceFromBytes() {
        User user = sample();
        byte[] full = Protovia.toBytes(user);
        byte[] padded = new byte[full.length + 10];
        System.arraycopy(full, 0, padded, 4, full.length);
        User back = Protovia.fromBytes(padded, 4, full.length, User.class);
        assertEquals(user, back);
    }

    @Test
    void protoLimitsValidationWrappingUnwrappingAndForwarding() throws IOException {
        assertEquals(64 * 1024 * 1024, ProtoLimits.DEFAULT_MAX_MESSAGE_SIZE);
        assertEquals(100, ProtoLimits.DEFAULT_MAX_DEPTH);
        assertSame(ProtoLimits.DEFAULT,
            ProtoLimits.of(ProtoLimits.DEFAULT_MAX_MESSAGE_SIZE, ProtoLimits.DEFAULT_MAX_DEPTH));
        assertThrows(IllegalArgumentException.class, () -> ProtoLimits.of(0, 10));
        assertThrows(IllegalArgumentException.class, () -> ProtoLimits.of(-1, 10));
        assertThrows(IllegalArgumentException.class, () -> ProtoLimits.of(10, 0));
        assertThrows(IllegalArgumentException.class, () -> ProtoLimits.of(10, -5));
        assertThrows(IllegalArgumentException.class, () -> ProtoLimits.DEFAULT.withMaxMessageSize(0));
        assertThrows(IllegalArgumentException.class, () -> ProtoLimits.DEFAULT.withMaxMessageSize(-1));
        assertThrows(IllegalArgumentException.class, () -> ProtoLimits.DEFAULT.withMaxMessageSize(Integer.MIN_VALUE));
        assertThrows(IllegalArgumentException.class, () -> ProtoLimits.DEFAULT.withMaxDepth(0));
        assertThrows(IllegalArgumentException.class, () -> ProtoLimits.DEFAULT.withMaxDepth(-1));
        assertThrows(IllegalArgumentException.class, () -> ProtoLimits.DEFAULT.withMaxDepth(Integer.MIN_VALUE));
        assertThrows(IllegalArgumentException.class, () -> UserProtoCodec.INSTANCE.withLimits(0, 10));
        assertThrows(IllegalArgumentException.class, () -> UserProtoCodec.INSTANCE.withLimits(10, 0));
        assertThrows(NullPointerException.class, () -> UserProtoCodec.INSTANCE.withLimits(null));

        // ProtoLimits withers, identity fast paths, equality, hashCode, and toString
        assertSame(ProtoLimits.DEFAULT, ProtoLimits.DEFAULT.withMaxMessageSize(ProtoLimits.DEFAULT_MAX_MESSAGE_SIZE));
        assertSame(ProtoLimits.DEFAULT, ProtoLimits.DEFAULT.withMaxDepth(ProtoLimits.DEFAULT_MAX_DEPTH));
        ProtoLimits customSize = ProtoLimits.DEFAULT.withMaxMessageSize(1024);
        assertEquals(1024, customSize.maxMessageSize());
        assertEquals(ProtoLimits.DEFAULT_MAX_DEPTH, customSize.maxDepth());
        ProtoLimits customBoth = customSize.withMaxDepth(16);
        assertSame(customBoth, customBoth.withMaxMessageSize(1024));
        assertSame(customBoth, customBoth.withMaxDepth(16));
        assertEquals(ProtoLimits.of(1024, 16), customBoth);
        assertEquals(ProtoLimits.of(1024, 16).hashCode(), customBoth.hashCode());
        assertNotEquals(ProtoLimits.of(1025, 16), customBoth);
        assertNotEquals(ProtoLimits.of(1024, 17), customBoth);
        assertNotEquals(null, customBoth);
        assertNotEquals("not-limits", customBoth);
        assertEquals("ProtoLimits{maxMessageSize=1024, maxDepth=16}", customBoth.toString());
        assertSame(ProtoLimits.DEFAULT,
            customBoth.withMaxMessageSize(ProtoLimits.DEFAULT_MAX_MESSAGE_SIZE).withMaxDepth(ProtoLimits.DEFAULT_MAX_DEPTH));

        // Same limits returns this; changing back to default unwraps to original delegate
        assertSame(UserProtoCodec.INSTANCE, UserProtoCodec.INSTANCE.withLimits(ProtoLimits.DEFAULT));
        ProtoLimits small = ProtoLimits.of(4, 100);
        ProtoCodec<User> strictUser = UserProtoCodec.INSTANCE.withLimits(small);
        assertNotSame(UserProtoCodec.INSTANCE, strictUser);
        assertEquals(small, strictUser.limits());
        assertTrue(strictUser.toString().startsWith("BoundedProtoCodec{delegate="));
        assertTrue(strictUser.toString().contains(small.toString()));
        assertSame(strictUser, strictUser.withLimits(small));
        assertSame(strictUser, strictUser.withLimits(4, 100));
        assertSame(UserProtoCodec.INSTANCE, strictUser.withLimits(ProtoLimits.DEFAULT));

        // Re-wrapping produces a flat wrapper that forwards all metadata & optimization hooks
        ProtoCodec<User> rebounded = strictUser.withLimits(1024, 2);
        assertEquals(ProtoLimits.of(1024, 2), rebounded.limits());
        assertSame(User.class, rebounded.type());
        assertEquals(UserProtoCodec.INSTANCE.protoFullName(), rebounded.protoFullName());
        assertSame(UserProtoCodec.INSTANCE, rebounded.withLimits(ProtoLimits.DEFAULT));

        // Custom codec with non-default own limits via protected ProtoCodec(ProtoLimits) unwraps cleanly
        ProtoLimits customDefault = ProtoLimits.of(32, 8);
        ProtoCodec<Node> nonDefaultBase = new ProtoCodec<>(customDefault) {
            @Override
            public Class<Node> type() {
                return Node.class;
            }

            @Override
            public int computeSize(Node value) {
                return 0;
            }

            @Override
            public void writeTo(ProtoWriter writer, Node value) {
            }

            @Override
            public Node readFrom(ProtoReader reader) {
                return new Node(null);
            }
        };
        assertSame(nonDefaultBase, nonDefaultBase.withLimits(customDefault));
        ProtoCodec<Node> wrappedDefault = nonDefaultBase.withLimits(ProtoLimits.DEFAULT);
        assertEquals(ProtoLimits.DEFAULT, wrappedDefault.limits());
        assertSame(nonDefaultBase, wrappedDefault.withLimits(customDefault));

        // Size limit: 7-byte payload rejected when maxMessageSize=4, allowed at default
        User user = new User();
        user.setName("hello");
        user.setTags(null);
        user.setScores(null);
        byte[] userBytes = UserProtoCodec.INSTANCE.toBytes(user);
        assertTrue(userBytes.length > 4);

        assertEquals(ProtoException.Kind.LIMIT_EXCEEDED,
            assertThrows(ProtoException.class, () -> strictUser.toBytes(user)).kind());
        assertEquals(ProtoException.Kind.LIMIT_EXCEEDED,
            assertThrows(ProtoException.class, () -> strictUser.fromBytes(userBytes)).kind());
        assertEquals(ProtoException.Kind.LIMIT_EXCEEDED,
            assertThrows(ProtoException.class, () -> strictUser.fromByteBuffer(ByteBuffer.wrap(userBytes))).kind());
        assertEquals(ProtoException.Kind.LIMIT_EXCEEDED,
            assertThrows(ProtoException.class, () -> strictUser.read(new ByteArrayInputStream(userBytes))).kind());
        assertEquals(ProtoException.Kind.LIMIT_EXCEEDED,
            assertThrows(ProtoException.class, () -> strictUser.pack(user)).kind());
        assertEquals("hello", UserProtoCodec.INSTANCE.fromBytes(userBytes).getName());

        // Depth limit: 3 levels of nesting exceeds maxDepth=2
        Node depth2 = new Node(new Node(null));
        Node depth3 = new Node(new Node(new Node(null)));
        Node depth4 = new Node(new Node(new Node(new Node(null))));
        byte[] depth2Bytes = NodeCodec.INSTANCE.toBytes(depth2);
        byte[] depth3Bytes = NodeCodec.INSTANCE.toBytes(depth3);
        byte[] depth4Bytes = NodeCodec.INSTANCE.toBytes(depth4);

        ProtoCodec<Node> shallowNode = NodeCodec.INSTANCE.withLimits(1024, 2);
        assertEquals(depth2, shallowNode.fromBytes(depth2Bytes));
        assertEquals(depth3, shallowNode.fromBytes(depth3Bytes));
        assertEquals(ProtoException.Kind.LIMIT_EXCEEDED,
            assertThrows(ProtoException.class, () -> shallowNode.fromBytes(depth4Bytes)).kind());
        assertEquals(depth4, NodeCodec.INSTANCE.fromBytes(depth4Bytes));

        // Protected constructor rejects null limits immediately
        assertThrows(NullPointerException.class, () -> new ProtoCodec<Node>(null) {
            @Override
            public Class<Node> type() {
                return Node.class;
            }

            @Override
            public int computeSize(Node value) {
                return 0;
            }

            @Override
            public void writeTo(ProtoWriter writer, Node value) {
            }

            @Override
            public Node readFrom(ProtoReader reader) {
                return new Node(null);
            }
        });
    }

    @Test
    void protoLimitsDefaultSizeDepthCache() {
        for (int d = 1; d <= ProtoLimits.DEFAULT_MAX_DEPTH; d++) {
            ProtoLimits first = ProtoLimits.of(ProtoLimits.DEFAULT_MAX_MESSAGE_SIZE, d);
            ProtoLimits second = ProtoLimits.of(ProtoLimits.DEFAULT_MAX_MESSAGE_SIZE, d);
            assertSame(first, second);
            assertEquals(ProtoLimits.DEFAULT_MAX_MESSAGE_SIZE, first.maxMessageSize());
            assertEquals(d, first.maxDepth());
            assertSame(first, ProtoLimits.DEFAULT.withMaxDepth(d));
            assertSame(first, ProtoLimits.of(1024, d).withMaxMessageSize(ProtoLimits.DEFAULT_MAX_MESSAGE_SIZE));
            if (d == ProtoLimits.DEFAULT_MAX_DEPTH) {
                assertSame(ProtoLimits.DEFAULT, first);
            } else {
                assertNotSame(ProtoLimits.DEFAULT, first);
            }
        }

        // Invalid boundaries still throw IllegalArgumentException
        assertThrows(IllegalArgumentException.class,
            () -> ProtoLimits.of(ProtoLimits.DEFAULT_MAX_MESSAGE_SIZE, 0));
        assertThrows(IllegalArgumentException.class,
            () -> ProtoLimits.of(ProtoLimits.DEFAULT_MAX_MESSAGE_SIZE, -1));
        assertThrows(IllegalArgumentException.class,
            () -> ProtoLimits.of(ProtoLimits.DEFAULT_MAX_MESSAGE_SIZE, Integer.MIN_VALUE));
        assertThrows(IllegalArgumentException.class,
            () -> ProtoLimits.of(0, ProtoLimits.DEFAULT_MAX_DEPTH));
        assertThrows(IllegalArgumentException.class,
            () -> ProtoLimits.of(-1, 1));
        assertThrows(IllegalArgumentException.class,
            () -> ProtoLimits.of(Integer.MIN_VALUE, 1));

        // Depths above DEFAULT_MAX_DEPTH with default maxMessageSize still create equal instances
        ProtoLimits aboveDefault = ProtoLimits.of(
            ProtoLimits.DEFAULT_MAX_MESSAGE_SIZE, ProtoLimits.DEFAULT_MAX_DEPTH + 1);
        assertEquals(ProtoLimits.DEFAULT_MAX_MESSAGE_SIZE, aboveDefault.maxMessageSize());
        assertEquals(ProtoLimits.DEFAULT_MAX_DEPTH + 1, aboveDefault.maxDepth());
        assertEquals(aboveDefault,
            ProtoLimits.of(ProtoLimits.DEFAULT_MAX_MESSAGE_SIZE, ProtoLimits.DEFAULT_MAX_DEPTH + 1));

        // Non-default maxMessageSize behavior is unchanged
        ProtoLimits customA = ProtoLimits.of(1024, 16);
        ProtoLimits customB = ProtoLimits.of(1024, 16);
        assertEquals(1024, customA.maxMessageSize());
        assertEquals(16, customA.maxDepth());
        assertEquals(customA, customB);
        assertNotSame(customA, customB);

        ProtoLimits nearDefault = ProtoLimits.of(
            ProtoLimits.DEFAULT_MAX_MESSAGE_SIZE - 1, ProtoLimits.DEFAULT_MAX_DEPTH);
        assertEquals(ProtoLimits.DEFAULT_MAX_MESSAGE_SIZE - 1, nearDefault.maxMessageSize());
        assertEquals(ProtoLimits.DEFAULT_MAX_DEPTH, nearDefault.maxDepth());
        assertNotSame(ProtoLimits.DEFAULT, nearDefault);
    }

    @Test
    void boundedProtoCodecForwardsProtoFullNameSizeCacheAndUnpack() {
        class CustomMeta {
            final int v;

            CustomMeta(int v) {
                this.v = v;
            }
        }
        AtomicReference<SizeCache> seenCache = new AtomicReference<>();
        GeneratedProtoCodec<CustomMeta> base = new GeneratedProtoCodec<>() {
            @Override
            public Class<CustomMeta> type() {
                return CustomMeta.class;
            }

            @Override
            public String protoFullName() {
                return "acme.v2.CustomMeta";
            }

            @Override
            public int computeSize(CustomMeta value) {
                return value.v == 0 ? 0 : CodedSize.int32(1, value.v);
            }

            @Override
            public int computeSize(CustomMeta value, SizeCache cache) {
                seenCache.set(cache);
                return computeSize(value);
            }

            @Override
            public void writeTo(ProtoWriter writer, CustomMeta value) {
                if (value.v != 0) {
                    writer.writeInt32(1, value.v);
                }
            }

            @Override
            public CustomMeta readFrom(ProtoReader reader) {
                int v = 0;
                int tag;
                while ((tag = reader.readTag()) != 0) {
                    if (tag == 8) {
                        v = reader.readInt32();
                    } else {
                        reader.skipField();
                    }
                }
                return new CustomMeta(v);
            }
        };

        ProtoCodec<CustomMeta> bounded = base.withLimits(32, 8);
        ProtoAny packed = bounded.pack(new CustomMeta(12));
        assertNull(seenCache.get());
        assertEquals("type.googleapis.com/acme.v2.CustomMeta", packed.typeUrl());
        assertTrue(packed.is(bounded));
        assertEquals(packed.value().length, bounded.computeSize(new CustomMeta(12)));
        assertEquals(12, bounded.unpack(packed).v);
        assertEquals(12, packed.unpack(bounded).v);

        ByteBuffer ro = packed.asReadOnlyByteBuffer();
        assertTrue(ro.isReadOnly());
        assertFalse(ro.hasArray());
        assertEquals(packed.value().length, ro.remaining());
        byte[] roBytes = new byte[ro.remaining()];
        ro.get(roBytes);
        assertArrayEquals(packed.value(), roBytes);

        ProtoAny emptyAny = new ProtoAny("type.googleapis.com/empty", null);
        ByteBuffer emptyRo = emptyAny.asReadOnlyByteBuffer();
        assertTrue(emptyRo.isReadOnly());
        assertFalse(emptyRo.hasArray());
        assertEquals(0, emptyRo.remaining());

        // Successful mergeFrom through BoundedProtoCodec forwards to delegate.mergeFrom
        MergeDoc baseDoc = new MergeDoc("a", 1, new ArrayList<>(), new MergeDoc.Meta("m", "n"));
        byte[] patchDocBytes = MergeDocCodec.INSTANCE.toBytes(
            new MergeDoc("b", 0, List.of("x"), new MergeDoc.Meta("", "p")));
        ProtoCodec<MergeDoc> boundedDoc = MergeDocCodec.INSTANCE.withLimits(1024, 16);
        MergeDoc mergedDoc = boundedDoc.mergeFrom(patchDocBytes, baseDoc);
        assertSame(baseDoc, mergedDoc);
        assertEquals("b", mergedDoc.title);
        assertEquals(1, mergedDoc.count);
        assertEquals(List.of("x"), mergedDoc.tags);
        assertEquals("m", mergedDoc.meta.author);
        assertEquals("p", mergedDoc.meta.status);

        ProtoCodec<CustomMeta> tooSmall = base.withLimits(1, 8);
        assertThrows(ProtoException.class, () -> tooSmall.unpack(packed));
        assertThrows(ProtoException.class, () -> packed.unpack(tooSmall));
    }

    @Test
    void protoAnyUnpackEnforcesLimits() {
        User user = sample();
        ProtoAny packedUser = UserProtoCodec.INSTANCE.pack(user);
        assertTrue(packedUser.value().length > 4);

        Node deep = new Node(new Node(new Node(new Node(null))));
        ProtoAny packedDeep = NodeCodec.INSTANCE.pack(deep);

        ProtoCodec<User> tinyUser = UserProtoCodec.INSTANCE.withLimits(4, 100);
        ProtoCodec<Node> shallowNode = NodeCodec.INSTANCE.withLimits(1024, 2);

        assertThrows(ProtoException.class, () -> tinyUser.unpack(packedUser));
        assertThrows(ProtoException.class, () -> packedUser.unpack(tinyUser));
        assertThrows(ProtoException.class, () -> shallowNode.unpack(packedDeep));
        assertThrows(ProtoException.class, () -> packedDeep.unpack(shallowNode));

        assertEquals(user, UserProtoCodec.INSTANCE.unpack(packedUser));
        assertEquals(deep, NodeCodec.INSTANCE.unpack(packedDeep));
        assertThrows(NullPointerException.class, () -> packedUser.is((ProtoCodec<?>) null));
    }

    @Test
    void defaultMergeFromThrowsUnsupportedOperationException() {
        ProtoCodec<Node> noMerge = NodeCodec.INSTANCE;
        assertThrows(UnsupportedOperationException.class,
            () -> noMerge.mergeFrom(ProtoReader.of(new byte[0]), new Node(null)));
        assertThrows(UnsupportedOperationException.class,
            () -> noMerge.mergeFrom(new byte[0], new Node(null)));
    }

    @Test
    void defaultProtoFullNameUsesPackageName() {
        ProtoCodec<Node> nodeCodec = NodeCodec.INSTANCE;
        assertEquals("io.github.rawvoid.protovia.Node", nodeCodec.protoFullName());
        assertEquals("io.github.rawvoid.protovia.support.User", UserProtoCodec.INSTANCE.protoFullName());
    }

    @Test
    void mergeFromFullAndSlice() {
        Protovia.register(MergeDoc.class, MergeDocCodec.INSTANCE);
        Protovia.register(MergeDoc.Meta.class, MergeMetaCodec.INSTANCE);

        MergeDoc base = new MergeDoc(
            "initial",
            10,
            new ArrayList<>(List.of("a", "b")),
            new MergeDoc.Meta("alice", "draft"));

        MergeDoc patch = new MergeDoc(
            "updated",
            0,
            List.of("c"),
            new MergeDoc.Meta("", "published"));

        byte[] patchBytes = Protovia.toBytes(patch);
        MergeDoc merged = Protovia.mergeFrom(patchBytes, base);
        assertEquals("updated", merged.title);
        assertEquals(10, merged.count);
        assertEquals(List.of("a", "b", "c"), merged.tags);
        assertEquals("alice", merged.meta.author);
        assertEquals("published", merged.meta.status);

        MergeDoc patch2 = new MergeDoc(
            "",
            42,
            List.of("d"),
            new MergeDoc.Meta("bob", ""));
        byte[] sliceRaw = Protovia.toBytes(patch2);
        byte[] padded = new byte[sliceRaw.length + 8];
        System.arraycopy(sliceRaw, 0, padded, 3, sliceRaw.length);

        MergeDoc merged2 = Protovia.mergeFrom(padded, 3, sliceRaw.length, merged);
        assertEquals("updated", merged2.title);
        assertEquals(42, merged2.count);
        assertEquals(List.of("a", "b", "c", "d"), merged2.tags);
        assertEquals("bob", merged2.meta.author);
        assertEquals("published", merged2.meta.status);

        ProtoCodec<MergeDoc> tiny = MergeDocCodec.INSTANCE.withLimits(2, 10);
        assertThrows(ProtoException.class, () -> tiny.mergeFrom(patchBytes, base));
        assertThrows(NullPointerException.class, () -> Protovia.mergeFrom(patchBytes, null));
        assertThrows(NullPointerException.class, () -> Protovia.mergeFrom((byte[]) null, base));
        assertThrows(NullPointerException.class, () -> Protovia.mergeFrom((ByteBuffer) null, base));
        assertThrows(NullPointerException.class, () -> Protovia.mergeFrom((InputStream) null, base));
    }

    @Test
    void mergeFromByteBufferAndInputStream() throws IOException {
        Protovia.register(MergeDoc.class, MergeDocCodec.INSTANCE);
        Protovia.register(MergeDoc.Meta.class, MergeMetaCodec.INSTANCE);
        MergeDoc base = new MergeDoc(
            "initial",
            1,
            new ArrayList<>(List.of("a")),
            new MergeDoc.Meta("alice", "draft"));
        MergeDoc patch = new MergeDoc(
            "updated",
            0,
            List.of("b"),
            new MergeDoc.Meta("", "published"));
        byte[] patchBytes = Protovia.toBytes(patch);

        // Heap ByteBuffer with non-zero arrayOffset and position
        byte[] padded = new byte[patchBytes.length + 12];
        System.arraycopy(patchBytes, 0, padded, 5, patchBytes.length);
        ByteBuffer slicedHeap = ByteBuffer.wrap(padded, 3, patchBytes.length + 5).slice();
        slicedHeap.position(2).limit(2 + patchBytes.length);
        MergeDoc heapMerged = Protovia.mergeFrom(slicedHeap, base);
        assertEquals(2, slicedHeap.position());
        assertEquals(2 + patchBytes.length, slicedHeap.limit());
        assertEquals("updated", heapMerged.title);
        assertEquals(1, heapMerged.count);
        assertEquals(List.of("a", "b"), heapMerged.tags);
        assertEquals("alice", heapMerged.meta.author);
        assertEquals("published", heapMerged.meta.status);

        // Direct ByteBuffer via codec directly
        ByteBuffer direct = ByteBuffer.allocateDirect(patchBytes.length + 6);
        direct.position(2);
        direct.put(patchBytes);
        direct.flip().position(2);
        MergeDoc directBase = new MergeDoc("old", 9, new ArrayList<>(), new MergeDoc.Meta("a", "b"));
        MergeDoc directMerged = MergeDocCodec.INSTANCE.mergeFrom(direct, directBase);
        assertEquals(2, direct.position());
        assertEquals(2 + patchBytes.length, direct.limit());
        assertEquals("updated", directMerged.title);
        assertEquals(9, directMerged.count);
        assertEquals(List.of("b"), directMerged.tags);

        // Read-only ByteBuffer + empty ByteBuffer + oversized ByteBuffer
        ByteBuffer readOnly = direct.asReadOnlyBuffer();
        MergeDoc roBase = new MergeDoc("ro", 3, new ArrayList<>(), new MergeDoc.Meta("x", "y"));
        MergeDoc roMerged = Protovia.mergeFrom(readOnly, roBase);
        assertEquals(2, readOnly.position());
        assertEquals("updated", roMerged.title);

        ByteBuffer emptyDirect = ByteBuffer.allocateDirect(0);
        assertEquals(3, Protovia.mergeFrom(emptyDirect, roBase).count);

        ProtoCodec<MergeDoc> tiny = MergeDocCodec.INSTANCE.withLimits(2, 10);
        assertThrows(ProtoException.class, () -> tiny.mergeFrom(direct, roBase));

        // Null checks happen before buffer copy or stream consumption
        assertThrows(NullPointerException.class, () -> Protovia.mergeFrom(direct, null));
        assertThrows(NullPointerException.class, () -> MergeDocCodec.INSTANCE.mergeFrom(direct, null));
        assertThrows(NullPointerException.class, () -> MergeDocCodec.INSTANCE.mergeFrom((ByteBuffer) null, roBase));

        ByteArrayInputStream unconsumed = new ByteArrayInputStream(patchBytes);
        assertThrows(NullPointerException.class, () -> Protovia.mergeFrom(unconsumed, null));
        assertEquals(patchBytes.length, unconsumed.available());
        assertThrows(NullPointerException.class, () -> MergeDocCodec.INSTANCE.mergeFrom(unconsumed, null));
        assertEquals(patchBytes.length, unconsumed.available());
        assertThrows(NullPointerException.class, () -> MergeDocCodec.INSTANCE.mergeFrom((InputStream) null, roBase));

        // InputStream normal merge (Protovia and codec), oversized, and IOException propagation
        MergeDoc streamBase = new MergeDoc("s", 5, new ArrayList<>(List.of("x")), new MergeDoc.Meta("m", "n"));
        MergeDoc streamMerged = Protovia.mergeFrom(new ByteArrayInputStream(patchBytes), streamBase);
        assertEquals("updated", streamMerged.title);
        assertEquals(5, streamMerged.count);
        assertEquals(List.of("x", "b"), streamMerged.tags);
        assertEquals("m", streamMerged.meta.author);
        assertEquals("published", streamMerged.meta.status);

        MergeDoc streamCodecBase = new MergeDoc("s", 7, new ArrayList<>(), new MergeDoc.Meta("m", "n"));
        MergeDoc streamCodecMerged = MergeDocCodec.INSTANCE.mergeFrom(
            new ByteArrayInputStream(patchBytes), streamCodecBase);
        assertEquals("updated", streamCodecMerged.title);
        assertEquals(7, streamCodecMerged.count);

        assertThrows(ProtoException.class,
            () -> tiny.mergeFrom(new ByteArrayInputStream(patchBytes), streamCodecBase));

        InputStream failingIn = new InputStream() {
            @Override
            public int read() throws IOException {
                throw new IOException("read-boom");
            }
        };
        IOException io = assertThrows(IOException.class, () -> Protovia.mergeFrom(failingIn, streamCodecBase));
        assertEquals("read-boom", io.getMessage());
    }

    @Test
    void streamOperationsPropagateIOExceptionDirectly() {
        User user = sample();
        InputStream failingIn = new InputStream() {
            @Override
            public int read() throws IOException {
                throw new IOException("in-fail");
            }
        };
        OutputStream failingOut = new OutputStream() {
            @Override
            public void write(int b) throws IOException {
                throw new IOException("out-fail");
            }
        };
        OutputStream failingEmptyOut = new OutputStream() {
            @Override
            public void write(int b) throws IOException {
                throw new IOException("empty-out-fail");
            }

            @Override
            public void write(byte[] b, int off, int len) throws IOException {
                throw new IOException("empty-out-fail");
            }
        };

        assertEquals("in-fail", assertThrows(IOException.class, () -> Protovia.read(failingIn, User.class)).getMessage());
        assertEquals("in-fail", assertThrows(IOException.class, () -> Protovia.readDelimited(failingIn, User.class)).getMessage());
        assertEquals("out-fail", assertThrows(IOException.class, () -> Protovia.write(failingOut, user)).getMessage());
        assertEquals("out-fail", assertThrows(IOException.class, () -> Protovia.writeDelimited(failingOut, user)).getMessage());
        // Empty message still invokes OutputStream.write(byte[])
        assertEquals("empty-out-fail", assertThrows(IOException.class,
            () -> UserProtoCodec.INSTANCE.write(failingEmptyOut, new User())).getMessage());
    }

    @Test
    void byteBufferRoundTripAndZeroMutation() {
        User user = sample();
        byte[] raw = Protovia.toBytes(user);
        ByteBuffer encoded = ByteBuffer.wrap(raw);

        // 1. Plain heap ByteBuffer
        int heapPos = encoded.position();
        int heapLim = encoded.limit();
        assertEquals(user, Protovia.fromByteBuffer(encoded, User.class));
        assertEquals(heapPos, encoded.position());
        assertEquals(heapLim, encoded.limit());

        // 2. Sliced heap ByteBuffer with non-zero arrayOffset AND non-zero position
        byte[] padded = new byte[raw.length + 12];
        System.arraycopy(raw, 0, padded, 5, raw.length);
        ByteBuffer slicedHeap = ByteBuffer.wrap(padded, 3, raw.length + 5).slice();
        assertEquals(3, slicedHeap.arrayOffset());
        slicedHeap.position(2).limit(2 + raw.length);
        assertEquals(user, Protovia.fromByteBuffer(slicedHeap, User.class));
        assertEquals(2, slicedHeap.position());
        assertEquals(2 + raw.length, slicedHeap.limit());

        // 3. Direct ByteBuffer with non-zero position & limit
        ByteBuffer direct = ByteBuffer.allocateDirect(raw.length + 10);
        direct.position(3);
        direct.put(raw);
        direct.limit(3 + raw.length).position(3);
        assertFalse(direct.hasArray());
        assertEquals(user, Protovia.fromByteBuffer(direct, User.class));
        assertEquals(3, direct.position());
        assertEquals(3 + raw.length, direct.limit());

        // 4. Read-only ByteBuffer with non-zero position & limit
        ByteBuffer readOnly = ByteBuffer.wrap(padded).asReadOnlyBuffer();
        readOnly.position(5).limit(5 + raw.length);
        assertFalse(readOnly.hasArray());
        assertEquals(user, Protovia.fromByteBuffer(readOnly, User.class));
        assertEquals(5, readOnly.position());
        assertEquals(5 + raw.length, readOnly.limit());

        // 5. Empty direct buffer
        ByteBuffer emptyDirect = ByteBuffer.allocateDirect(0);
        User emptyBack = Protovia.fromByteBuffer(emptyDirect, User.class);
        assertNull(emptyBack.getName());
        assertEquals(0, emptyBack.getAge());

        // 6. Oversized direct buffer rejected before allocation, leaving position/limit untouched
        ProtoCodec<User> tiny = UserProtoCodec.INSTANCE.withLimits(4, 10);
        assertThrows(ProtoException.class, () -> tiny.fromByteBuffer(direct));
        assertEquals(3, direct.position());
        assertEquals(3 + raw.length, direct.limit());
        assertThrows(ProtoException.class, () -> tiny.fromByteBuffer(slicedHeap));
        assertEquals(2, slicedHeap.position());
        assertEquals(2 + raw.length, slicedHeap.limit());
    }

    @Test
    void delimitedStreamRoundTripAndErrors() throws IOException {
        User u1 = sample();
        User u2 = new User();
        u2.setName("x".repeat(200));
        u2.setAge(7);
        User empty = new User();

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Protovia.writeDelimited(out, u1);
        Protovia.writeDelimited(out, empty);
        Protovia.writeDelimited(out, u2);

        ByteArrayInputStream rawIn = new ByteArrayInputStream(out.toByteArray());
        FilterInputStream trickleIn = new FilterInputStream(rawIn) {
            @Override
            public int read(byte[] b, int off, int len) throws IOException {
                return super.read(b, off, Math.min(1, len));
            }
        };
        assertEquals(u1, Protovia.readDelimited(trickleIn, User.class));
        User emptyRead = Protovia.readDelimited(trickleIn, User.class);
        assertNotNull(emptyRead);
        assertNull(emptyRead.getName());
        assertEquals(0, emptyRead.getAge());
        assertEquals(u2, Protovia.readDelimited(trickleIn, User.class));
        assertNull(Protovia.readDelimited(trickleIn, User.class));

        // Standalone empty message is a single 0x00 byte
        ByteArrayOutputStream emptyOut = new ByteArrayOutputStream();
        Protovia.writeDelimited(emptyOut, empty);
        assertArrayEquals(new byte[]{0x00}, emptyOut.toByteArray());
        ByteArrayInputStream emptyIn = new ByteArrayInputStream(emptyOut.toByteArray());
        assertNotNull(Protovia.readDelimited(emptyIn, User.class));
        assertNull(Protovia.readDelimited(emptyIn, User.class));

        // Truncated / malformed / negative / truncated-body headers throw ProtoException
        assertThrows(ProtoException.class, () ->
            Protovia.readDelimited(new ByteArrayInputStream(new byte[]{(byte) 0x80}), User.class));
        byte[] tenCont = new byte[10];
        Arrays.fill(tenCont, (byte) 0x80);
        assertThrows(ProtoException.class, () ->
            Protovia.readDelimited(new ByteArrayInputStream(tenCont), User.class));
        byte[] negOne = {
            (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF,
            (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, 0x01
        };
        assertThrows(ProtoException.class, () ->
            Protovia.readDelimited(new ByteArrayInputStream(negOne), User.class));
        byte[] minInt = {(byte) 0x80, (byte) 0x80, (byte) 0x80, (byte) 0x80, 0x08};
        assertThrows(ProtoException.class, () ->
            Protovia.readDelimited(new ByteArrayInputStream(minInt), User.class));
        assertThrows(ProtoException.class, () ->
            Protovia.readDelimited(new ByteArrayInputStream(new byte[]{10, 0x0A, 0x01, 'a'}), User.class));

        // Length > maxMessageSize rejected BEFORE allocating; writeDelimited writes nothing on overflow
        byte[] hugeHeader = {(byte) 0x80, (byte) 0x80, (byte) 0x80, (byte) 0x80, 0x04};
        ProtoCodec<User> limited = UserProtoCodec.INSTANCE.withLimits(16, 10);
        assertThrows(ProtoException.class, () ->
            limited.readDelimited(new ByteArrayInputStream(hugeHeader)));
        ByteArrayOutputStream blocked = new ByteArrayOutputStream();
        assertThrows(ProtoException.class, () -> limited.writeDelimited(blocked, u2));
        assertEquals(0, blocked.size());

        // Exact maxMessageSize succeeds, maxMessageSize + 1 throws ProtoException
        byte[] u1Bytes = UserProtoCodec.INSTANCE.toBytes(u1);
        ByteArrayOutputStream u1Delimited = new ByteArrayOutputStream();
        UserProtoCodec.INSTANCE.writeDelimited(u1Delimited, u1);
        ProtoCodec<User> exactLimit = UserProtoCodec.INSTANCE.withLimits(u1Bytes.length, 16);
        assertEquals(u1, exactLimit.readDelimited(new ByteArrayInputStream(u1Delimited.toByteArray())));
        ProtoCodec<User> oneShort = UserProtoCodec.INSTANCE.withLimits(u1Bytes.length - 1, 16);
        assertThrows(ProtoException.class,
            () -> oneShort.readDelimited(new ByteArrayInputStream(u1Delimited.toByteArray())));

        // Counting OutputStream verification: empty = 1 write of single 0 byte; >=128B = exactly 1 write;
        // exceeding maxMessageSize = 0 writes.
        class CountingOutputStream extends OutputStream {
            final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            final AtomicInteger writeCalls = new AtomicInteger();

            @Override
            public void write(int b) {
                writeCalls.incrementAndGet();
                bytes.write(b);
            }

            @Override
            public void write(byte[] b) throws IOException {
                writeCalls.incrementAndGet();
                bytes.write(b);
            }

            @Override
            public void write(byte[] b, int off, int len) {
                writeCalls.incrementAndGet();
                bytes.write(b, off, len);
            }
        }

        CountingOutputStream emptyCount = new CountingOutputStream();
        Protovia.writeDelimited(emptyCount, empty);
        assertEquals(1, emptyCount.writeCalls.get());
        assertArrayEquals(new byte[]{0x00}, emptyCount.bytes.toByteArray());

        CountingOutputStream largeCount = new CountingOutputStream();
        assertTrue(Protovia.computeSize(u2) >= 128);
        Protovia.writeDelimited(largeCount, u2);
        assertEquals(1, largeCount.writeCalls.get());
        assertEquals(u2, Protovia.readDelimited(new ByteArrayInputStream(largeCount.bytes.toByteArray()), User.class));

        CountingOutputStream rejectedCount = new CountingOutputStream();
        assertEquals(ProtoException.Kind.LIMIT_EXCEEDED,
            assertThrows(ProtoException.class, () -> limited.writeDelimited(rejectedCount, u2)).kind());
        assertEquals(0, rejectedCount.writeCalls.get());
        assertEquals(0, rejectedCount.bytes.size());
    }

    @Test
    void codecLookupRejectsOverridesAndHandlesBrokenCodecsAndConcurrency() throws Exception {
        class TempType {}
        ProtoCodec<TempType> tempCodec = new ProtoCodec<>() {
            @Override
            public Class<TempType> type() {
                return TempType.class;
            }

            @Override
            public int computeSize(TempType value) {
                return 0;
            }

            @Override
            public void writeTo(ProtoWriter writer, TempType value) {
            }

            @Override
            public TempType readFrom(ProtoReader reader) {
                return new TempType();
            }
        };

        // Failed lookup caches NONE sentinel without preventing later fallback registration
        assertThrows(ProtoException.class, () -> CodecLookup.get(TempType.class));
        assertFalse(CodecLookup.unregister(TempType.class));
        CodecLookup.register(TempType.class, tempCodec);
        assertSame(tempCodec, CodecLookup.get(TempType.class));
        assertTrue(Protovia.unregister(TempType.class));
        assertFalse(Protovia.unregister(TempType.class));
        assertThrows(ProtoException.class, () -> CodecLookup.get(TempType.class));
        assertThrows(NullPointerException.class, () -> Protovia.unregister(null));

        // Mismatched or null codec.type() is rejected
        @SuppressWarnings({"unchecked", "rawtypes"})
        ProtoCodec<User> mismatched = (ProtoCodec) UserProtoCodec.AddressProtoCodec.INSTANCE;
        assertThrows(IllegalArgumentException.class, () -> Protovia.register(User.class, mismatched));
        ProtoCodec<TempType> nullTypeCodec = new ProtoCodec<>() {
            @Override
            public Class<TempType> type() {
                return null;
            }

            @Override
            public int computeSize(TempType value) {
                return 0;
            }

            @Override
            public void writeTo(ProtoWriter writer, TempType value) {
            }

            @Override
            public TempType readFrom(ProtoReader reader) {
                return new TempType();
            }
        };
        assertThrows(NullPointerException.class, () -> Protovia.register(TempType.class, nullTypeCodec));

        // Overriding generated or built-in codecs is strictly rejected
        assertSame(UserProtoCodec.INSTANCE, CodecLookup.get(User.class));
        assertThrows(IllegalArgumentException.class, () -> Protovia.register(User.class, UserProtoCodec.INSTANCE));
        assertThrows(IllegalArgumentException.class, () -> Protovia.register(Instant.class, TimestampProtoCodec.INSTANCE));
        assertThrows(IllegalArgumentException.class, () -> Protovia.register(Duration.class, DurationProtoCodec.INSTANCE));
        assertThrows(IllegalArgumentException.class, () -> Protovia.register(ProtoAny.class, AnyProtoCodec.INSTANCE));
        assertThrows(IllegalArgumentException.class, () -> Protovia.register(Int32Value.class, WrapperProtoCodecs.INT32));

        // Broken *ProtoCodec class (non-ProtoCodec INSTANCE) throws ProtoException, never cached as NONE
        ProtoException broken = assertThrows(ProtoException.class, () -> CodecLookup.get(BrokenCodecTarget.class));
        assertTrue(broken.getMessage().contains("INSTANCE is not a ProtoCodec"));
        ProtoException brokenAgain = assertThrows(ProtoException.class, () -> CodecLookup.get(BrokenCodecTarget.class));
        assertTrue(brokenAgain.getMessage().contains("INSTANCE is not a ProtoCodec"));

        // ReflectiveOperationException (missing public INSTANCE field) throws ProtoException, never cached as NONE
        ProtoException missingInstance = assertThrows(ProtoException.class, () -> CodecLookup.get(MissingInstanceTarget.class));
        assertInstanceOf(NoSuchFieldException.class, missingInstance.getCause());
        ProtoException missingAgain = assertThrows(ProtoException.class, () -> CodecLookup.get(MissingInstanceTarget.class));
        assertInstanceOf(NoSuchFieldException.class, missingAgain.getCause());

        // Non-static INSTANCE field throws ProtoException instead of raw NullPointerException, never cached as NONE
        ProtoException nonStatic = assertThrows(ProtoException.class, () -> CodecLookup.get(NonStaticInstanceTarget.class));
        assertTrue(nonStatic.getMessage().contains("INSTANCE must be static"));
        ProtoException nonStaticAgain = assertThrows(ProtoException.class, () -> CodecLookup.get(NonStaticInstanceTarget.class));
        assertTrue(nonStaticAgain.getMessage().contains("INSTANCE must be static"));

        // Mismatched codec.type() on discovered *ProtoCodec throws ProtoException, never cached as NONE
        ProtoException mismatchedType = assertThrows(ProtoException.class, () -> CodecLookup.get(MismatchedTypeTarget.class));
        assertTrue(mismatchedType.getMessage().contains("expected " + MismatchedTypeTarget.class.getName()));
        ProtoException mismatchedAgain = assertThrows(ProtoException.class, () -> CodecLookup.get(MismatchedTypeTarget.class));
        assertTrue(mismatchedAgain.getMessage().contains("expected " + MismatchedTypeTarget.class.getName()));

        CodecLookup.register(TempType.class, tempCodec);
        assertSame(tempCodec, CodecLookup.get(TempType.class));
        CodecLookup.clear();
        assertThrows(ProtoException.class, () -> CodecLookup.get(TempType.class));
        assertSame(UserProtoCodec.INSTANCE, CodecLookup.get(User.class));
        assertSame(TimestampProtoCodec.INSTANCE, CodecLookup.get(Instant.class));
        assertSame(DurationProtoCodec.INSTANCE, CodecLookup.get(Duration.class));
        assertSame(AnyProtoCodec.INSTANCE, CodecLookup.get(ProtoAny.class));
        assertSame(WrapperProtoCodecs.INT32, CodecLookup.get(Int32Value.class));

        int readerCount = 4;
        ExecutorService pool = Executors.newFixedThreadPool(readerCount + 1);
        CountDownLatch start = new CountDownLatch(1);
        AtomicBoolean running = new AtomicBoolean(true);
        try {
            List<Future<?>> readers = new ArrayList<>();
            for (int i = 0; i < readerCount; i++) {
                readers.add(pool.submit(() -> {
                    start.await();
                    while (running.get()) {
                        assertSame(UserProtoCodec.INSTANCE, CodecLookup.get(User.class));
                        assertSame(TimestampProtoCodec.INSTANCE, CodecLookup.get(Instant.class));
                        assertSame(DurationProtoCodec.INSTANCE, CodecLookup.get(Duration.class));
                        assertSame(AnyProtoCodec.INSTANCE, CodecLookup.get(ProtoAny.class));
                        assertSame(WrapperProtoCodecs.INT32, CodecLookup.get(Int32Value.class));
                    }
                    return null;
                }));
            }
            Future<?> mutator = pool.submit(() -> {
                start.await();
                for (int i = 0; i < 500; i++) {
                    CodecLookup.register(TempType.class, tempCodec);
                    CodecLookup.clear();
                }
                running.set(false);
                return null;
            });
            start.countDown();
            mutator.get(10, TimeUnit.SECONDS);
            for (Future<?> reader : readers) {
                reader.get(10, TimeUnit.SECONDS);
            }
        } finally {
            running.set(false);
            pool.shutdownNow();
            pool.awaitTermination(5, TimeUnit.SECONDS);
            Protovia.register(User.Address.class, UserProtoCodec.AddressProtoCodec.INSTANCE);
        }
    }

    @Test
    void generatedSizeCacheDispatchAndZeroSizeFastPath() {
        assertFalse(GeneratedProtoCodec.class.isInstance(TimestampProtoCodec.INSTANCE));
        assertFalse(GeneratedProtoCodec.class.isInstance(DurationProtoCodec.INSTANCE));
        assertFalse(GeneratedProtoCodec.class.isInstance(AnyProtoCodec.INSTANCE));
        assertFalse(WrapperProtoCodecs.INT32 instanceof GeneratedProtoCodec<?>);
        assertFalse(WrapperProtoCodecs.STRING instanceof GeneratedProtoCodec<?>);
        assertFalse(WrapperProtoCodecs.BYTES instanceof GeneratedProtoCodec<?>);

        class FlatValue {
            final int v;

            FlatValue(int v) {
                this.v = v;
            }
        }

        AtomicReference<SizeCache> seenCache = new AtomicReference<>();
        AtomicInteger writeCalls = new AtomicInteger();
        GeneratedProtoCodec<FlatValue> flatSpy = new GeneratedProtoCodec<>() {
            @Override
            public Class<FlatValue> type() {
                return FlatValue.class;
            }

            @Override
            public int computeSize(FlatValue value) {
                return value.v == 0 ? 0 : CodedSize.int32(1, value.v);
            }

            @Override
            public int computeSize(FlatValue value, SizeCache cache) {
                seenCache.set(cache);
                return computeSize(value);
            }

            @Override
            public void writeTo(ProtoWriter writer, FlatValue value) {
                writeCalls.incrementAndGet();
                if (value.v != 0) {
                    writer.writeInt32(1, value.v);
                }
            }

            @Override
            public FlatValue readFrom(ProtoReader reader) {
                int v = 0;
                int tag;
                while ((tag = reader.readTag()) != 0) {
                    if (tag == 8) {
                        v = reader.readInt32();
                    } else {
                        reader.skipField();
                    }
                }
                return new FlatValue(v);
            }
        };

        Protovia.register(FlatValue.class, flatSpy);

        byte[] emptyBytes = Protovia.toBytes(new FlatValue(0));
        assertEquals(0, emptyBytes.length);
        assertNull(seenCache.get());
        assertEquals(0, writeCalls.get());

        byte[] nonEmpty = Protovia.toBytes(new FlatValue(5));
        assertArrayEquals(new byte[]{0x08, 0x05}, nonEmpty);
        assertNull(seenCache.get());
        assertEquals(1, writeCalls.get());

        seenCache.set(null);
        ProtoAny packed = Protovia.pack(new FlatValue(5));
        assertNull(seenCache.get());
        assertArrayEquals(new byte[]{0x08, 0x05}, packed.value());
        assertEquals(5, Protovia.unpack(packed, FlatValue.class).v);

        // Structured GeneratedProtoCodec with needsSizeCache() == true receives a real SizeCache,
        // even when invoked through a BoundedProtoCodec wrapper.
        AtomicReference<SizeCache> structuredCache = new AtomicReference<>();
        GeneratedProtoCodec<FlatValue> structuredSpy = new GeneratedProtoCodec<>() {
            @Override
            public Class<FlatValue> type() {
                return FlatValue.class;
            }

            @Override
            public boolean needsSizeCache() {
                return true;
            }

            @Override
            public int computeSize(FlatValue value) {
                return computeSize(value, SizeCache.NOOP);
            }

            @Override
            public int computeSize(FlatValue value, SizeCache cache) {
                structuredCache.set(cache);
                return value.v == 0 ? 0 : CodedSize.int32(1, value.v);
            }

            @Override
            public void writeTo(ProtoWriter writer, FlatValue value) {
                if (value.v != 0) {
                    writer.writeInt32(1, value.v);
                }
            }

            @Override
            public FlatValue readFrom(ProtoReader reader) {
                return new FlatValue(0);
            }
        };
        assertArrayEquals(new byte[]{0x08, 0x07}, structuredSpy.withLimits(128, 8).toBytes(new FlatValue(7)));
        assertNotNull(structuredCache.get());
        assertNotSame(SizeCache.NOOP, structuredCache.get());
    }

    @Test
    void directProtoCodecOperationsBypassCodecLookupAndEnforceLimits() throws IOException {
        class DirectItem {
            String name;
            int count;

            DirectItem(String name, int count) {
                this.name = name;
                this.count = count;
            }

            @Override
            public boolean equals(Object obj) {
                return obj instanceof DirectItem other
                    && Objects.equals(name, other.name)
                    && count == other.count;
            }

            @Override
            public int hashCode() {
                return Objects.hash(name, count);
            }
        }

        ProtoCodec<DirectItem> codec = new ProtoCodec<>() {
            @Override
            public Class<DirectItem> type() {
                return DirectItem.class;
            }

            @Override
            public String protoFullName() {
                return "demo.DirectItem";
            }

            @Override
            public int computeSize(DirectItem value) {
                int size = 0;
                if (value.name != null && !value.name.isEmpty()) {
                    size += CodedSize.string(1, value.name);
                }
                if (value.count != 0) {
                    size += CodedSize.int32(2, value.count);
                }
                return size;
            }

            @Override
            public void writeTo(ProtoWriter writer, DirectItem value) {
                if (value.name != null && !value.name.isEmpty()) {
                    writer.writeString(1, value.name);
                }
                if (value.count != 0) {
                    writer.writeInt32(2, value.count);
                }
            }

            @Override
            public DirectItem readFrom(ProtoReader reader) {
                return mergeFrom(reader, new DirectItem("", 0));
            }

            @Override
            public DirectItem mergeFrom(ProtoReader reader, DirectItem existing) {
                DirectItem target = existing != null ? existing : new DirectItem("", 0);
                int tag;
                while ((tag = reader.readTag()) != 0) {
                    switch (tag) {
                        case 10 -> target.name = reader.readString();
                        case 16 -> target.count = reader.readInt32();
                        default -> reader.skipField();
                    }
                }
                return target;
            }
        };

        assertThrows(ProtoException.class, () -> CodecLookup.get(DirectItem.class));

        DirectItem item = new DirectItem("alpha", 42);
        byte[] bytes = codec.toBytes(item);
        assertEquals(bytes.length, codec.computeSize(item));
        assertEquals(item, codec.fromBytes(bytes));

        byte[] padded = new byte[bytes.length + 6];
        System.arraycopy(bytes, 0, padded, 2, bytes.length);
        assertEquals(item, codec.fromBytes(padded, 2, bytes.length));

        ByteBuffer heap = ByteBuffer.wrap(bytes);
        assertEquals(item, codec.fromByteBuffer(heap));
        assertEquals(0, heap.position());
        assertEquals(bytes.length, heap.limit());

        ByteBuffer direct = ByteBuffer.allocateDirect(bytes.length + 4);
        direct.position(2);
        direct.put(bytes);
        direct.limit(2 + bytes.length).position(2);
        assertEquals(item, codec.fromByteBuffer(direct));
        assertEquals(2, direct.position());
        assertEquals(2 + bytes.length, direct.limit());

        assertEquals(new DirectItem("", 0), codec.fromByteBuffer(ByteBuffer.allocateDirect(0)));

        DirectItem base = new DirectItem("alpha", 1);
        byte[] countPatch = codec.toBytes(new DirectItem("", 99));
        DirectItem merged = codec.mergeFrom(countPatch, base);
        assertSame(base, merged);
        assertEquals(new DirectItem("alpha", 99), merged);

        byte[] namePatch = codec.toBytes(new DirectItem("beta", 0));
        byte[] paddedPatch = new byte[namePatch.length + 4];
        System.arraycopy(namePatch, 0, paddedPatch, 1, namePatch.length);
        assertEquals(new DirectItem("beta", 99), codec.mergeFrom(paddedPatch, 1, namePatch.length, merged));

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        codec.write(out, item);
        assertEquals(item, codec.read(new ByteArrayInputStream(out.toByteArray())));

        ByteArrayOutputStream delimited = new ByteArrayOutputStream();
        codec.writeDelimited(delimited, item);
        codec.writeDelimited(delimited, new DirectItem("", 0));
        ByteArrayInputStream delimitedIn = new ByteArrayInputStream(delimited.toByteArray());
        assertEquals(item, codec.readDelimited(delimitedIn));
        assertEquals(new DirectItem("", 0), codec.readDelimited(delimitedIn));
        assertNull(codec.readDelimited(delimitedIn));

        ProtoAny packed = codec.pack(item);
        assertEquals("type.googleapis.com/demo.DirectItem", packed.typeUrl());
        assertTrue(packed.is(codec));
        assertFalse(packed.is(UserProtoCodec.INSTANCE));
        assertEquals(item, codec.unpack(packed));
        assertEquals(item, packed.unpack(codec));

        ProtoAny customPacked = codec.pack(item, "type.example.com");
        assertEquals("type.example.com/demo.DirectItem", customPacked.typeUrl());
        assertEquals(item, codec.unpack(customPacked));

        ProtoAny trailingSlashPacked = codec.pack(item, "type.example.com/");
        assertEquals("type.example.com/demo.DirectItem", trailingSlashPacked.typeUrl());
        assertEquals(item, codec.unpack(trailingSlashPacked));

        // Direct ProtoCodec null-argument checks
        assertThrows(NullPointerException.class, () -> codec.toBytes(null));
        assertThrows(NullPointerException.class, () -> codec.fromBytes(null));
        assertThrows(NullPointerException.class, () -> codec.fromBytes(null, 0, 0));
        assertThrows(NullPointerException.class, () -> codec.fromByteBuffer(null));
        assertThrows(NullPointerException.class, () -> codec.mergeFrom((byte[]) null, base));
        assertThrows(NullPointerException.class, () -> codec.mergeFrom(bytes, null));
        assertThrows(NullPointerException.class, () -> codec.mergeFrom((byte[]) null, 0, 0, base));
        assertThrows(NullPointerException.class, () -> codec.mergeFrom(bytes, 0, 0, null));
        assertThrows(NullPointerException.class, () -> codec.mergeFrom((ByteBuffer) null, base));
        assertThrows(NullPointerException.class, () -> codec.mergeFrom(heap, null));
        assertThrows(NullPointerException.class, () -> codec.mergeFrom((InputStream) null, base));
        assertThrows(NullPointerException.class, () -> codec.mergeFrom(new ByteArrayInputStream(bytes), null));
        assertThrows(NullPointerException.class, () -> codec.write(null, item));
        assertThrows(NullPointerException.class, () -> codec.write(out, null));
        assertThrows(NullPointerException.class, () -> codec.read(null));
        assertThrows(NullPointerException.class, () -> codec.writeDelimited(null, item));
        assertThrows(NullPointerException.class, () -> codec.writeDelimited(out, null));
        assertThrows(NullPointerException.class, () -> codec.readDelimited(null));
        assertThrows(NullPointerException.class, () -> codec.pack(null));
        assertThrows(NullPointerException.class, () -> codec.pack(item, null));
        assertThrows(NullPointerException.class, () -> codec.unpack(null));

        // Negative computed size fails fast with ProtoException(ENCODE_ERROR)
        ProtoCodec<DirectItem> negativeSize = new ProtoCodec<>() {
            @Override
            public Class<DirectItem> type() {
                return DirectItem.class;
            }

            @Override
            public int computeSize(DirectItem value) {
                return -1;
            }

            @Override
            public void writeTo(ProtoWriter writer, DirectItem value) {
            }

            @Override
            public DirectItem readFrom(ProtoReader reader) {
                return new DirectItem("", 0);
            }
        };
        ProtoException negEx = assertThrows(ProtoException.class, () -> negativeSize.toBytes(item));
        assertEquals(ProtoException.Kind.ENCODE_ERROR, negEx.kind());
        assertTrue(negEx.getMessage().contains("negative computed size (possible overflow)"));

        // Protovia honors limits() configured on a registered fallback codec
        Protovia.register(DirectItem.class, codec.withLimits(4, 16));
        try {
            assertEquals(ProtoException.Kind.LIMIT_EXCEEDED,
                assertThrows(ProtoException.class, () -> Protovia.toBytes(item)).kind());
            assertEquals(ProtoException.Kind.LIMIT_EXCEEDED,
                assertThrows(ProtoException.class, () -> Protovia.fromBytes(bytes, DirectItem.class)).kind());
        } finally {
            Protovia.unregister(DirectItem.class);
        }

        assertTrue(bytes.length > 4);
        ProtoCodec<DirectItem> tiny = codec.withLimits(4, 2);
        assertEquals(ProtoException.Kind.LIMIT_EXCEEDED,
            assertThrows(ProtoException.class, () -> tiny.toBytes(item)).kind());
        assertEquals(ProtoException.Kind.LIMIT_EXCEEDED,
            assertThrows(ProtoException.class, () -> tiny.fromBytes(bytes)).kind());
        assertEquals(ProtoException.Kind.LIMIT_EXCEEDED,
            assertThrows(ProtoException.class, () -> tiny.fromByteBuffer(direct)).kind());
        assertEquals(ProtoException.Kind.LIMIT_EXCEEDED,
            assertThrows(ProtoException.class, () -> tiny.mergeFrom(bytes, new DirectItem("", 0))).kind());
        assertEquals(ProtoException.Kind.LIMIT_EXCEEDED,
            assertThrows(ProtoException.class, () -> tiny.write(new ByteArrayOutputStream(), item)).kind());
        assertEquals(ProtoException.Kind.LIMIT_EXCEEDED,
            assertThrows(ProtoException.class, () -> tiny.read(new ByteArrayInputStream(bytes))).kind());
        assertEquals(ProtoException.Kind.LIMIT_EXCEEDED,
            assertThrows(ProtoException.class, () -> tiny.writeDelimited(new ByteArrayOutputStream(), item)).kind());
        assertEquals(ProtoException.Kind.LIMIT_EXCEEDED,
            assertThrows(ProtoException.class,
                () -> tiny.readDelimited(new ByteArrayInputStream(delimited.toByteArray()))).kind());
        assertEquals(ProtoException.Kind.LIMIT_EXCEEDED,
            assertThrows(ProtoException.class, () -> tiny.pack(item)).kind());
        assertEquals(ProtoException.Kind.LIMIT_EXCEEDED,
            assertThrows(ProtoException.class, () -> tiny.unpack(packed)).kind());
    }

    @Test
    void protoExceptionKindsAndNullKindValidation() {
        assertEquals(ProtoException.Kind.OTHER, new ProtoException("legacy").kind());
        assertEquals(ProtoException.Kind.OTHER, new ProtoException("legacy", new RuntimeException()).kind());
        assertThrows(NullPointerException.class, () -> new ProtoException((ProtoException.Kind) null, "msg"));
        assertThrows(NullPointerException.class,
            () -> new ProtoException(null, "msg", new RuntimeException()));

        // DECODE_ERROR
        assertEquals(ProtoException.Kind.DECODE_ERROR, ProtoException.decodeError("bad").kind());
        assertEquals(ProtoException.Kind.DECODE_ERROR,
            assertThrows(ProtoException.class, () -> ProtoReader.of(new byte[]{0}).readTag()).kind());
        assertEquals(ProtoException.Kind.DECODE_ERROR,
            assertThrows(ProtoException.class,
                () -> ProtoReader.of(new byte[]{-1, -1, -1, -1, -1, -1, -1, -1, -1, -1}).readRawVarint64()).kind());
        assertEquals(ProtoException.Kind.DECODE_ERROR,
            assertThrows(ProtoException.class, () -> ProtoReader.of(new byte[]{-1}).readRawVarint32()).kind());
        assertEquals(ProtoException.Kind.DECODE_ERROR,
            assertThrows(ProtoException.class, () -> ProtoReader.of(new byte[]{1, 2}).readRawLittleEndian32()).kind());
        assertEquals(ProtoException.Kind.DECODE_ERROR,
            assertThrows(ProtoException.class, () -> ProtoReader.of(new byte[0]).pushLimit(-1)).kind());
        assertEquals(ProtoException.Kind.DECODE_ERROR,
            assertThrows(ProtoException.class, () -> ProtoReader.of(new byte[0]).pushLimit(4)).kind());
        assertEquals(ProtoException.Kind.DECODE_ERROR,
            assertThrows(ProtoException.class,
                () -> io.github.rawvoid.protovia.adapter.UuidStringAdapter.INSTANCE.fromWire("not-a-uuid")).kind());
        ProtoWriter badTs = ProtoWriter.of(CodedSize.int32(2, 1_000_000_000));
        badTs.writeInt32(2, 1_000_000_000);
        assertEquals(ProtoException.Kind.DECODE_ERROR,
            assertThrows(ProtoException.class,
                () -> TimestampProtoCodec.INSTANCE.readFrom(ProtoReader.of(badTs.finish()))).kind());

        // ENCODE_ERROR
        assertEquals(ProtoException.Kind.ENCODE_ERROR,
            assertThrows(ProtoException.class,
                () -> io.github.rawvoid.protovia.adapter.LocalDateEpochDayAdapter.INSTANCE.toWire(
                    java.time.LocalDate.MAX)).kind());
        ProtoWriter mismatch = ProtoWriter.of(4);
        assertEquals(ProtoException.Kind.ENCODE_ERROR,
            assertThrows(ProtoException.class, mismatch::finish).kind());

        // TYPE_MISMATCH
        ProtoAny wrongAny = new ProtoAny("type.googleapis.com/other.Msg", new byte[0]);
        assertEquals(ProtoException.Kind.TYPE_MISMATCH,
            assertThrows(ProtoException.class, () -> UserProtoCodec.INSTANCE.unpack(wrongAny)).kind());

        // CODEC_NOT_FOUND
        class Unregistered {
        }
        assertEquals(ProtoException.Kind.CODEC_NOT_FOUND,
            assertThrows(ProtoException.class, () -> Protovia.codec(Unregistered.class)).kind());

        // LIMIT_EXCEEDED
        ProtoCodec<User> tiny = UserProtoCodec.INSTANCE.withLimits(1, 1);
        User u = new User();
        u.setName("abcd");
        assertEquals(ProtoException.Kind.LIMIT_EXCEEDED,
            assertThrows(ProtoException.class, () -> tiny.toBytes(u)).kind());
    }

    private static final class Node {
        final Node child;

        Node(Node child) {
            this.child = child;
        }

        @Override
        public boolean equals(Object obj) {
            return obj instanceof Node other && Objects.equals(child, other.child);
        }

        @Override
        public int hashCode() {
            return Objects.hashCode(child);
        }
    }

    private static final class NodeCodec extends ProtoCodec<Node> {
        static final NodeCodec INSTANCE = new NodeCodec();

        @Override
        public Class<Node> type() {
            return Node.class;
        }

        @Override
        public int computeSize(Node value) {
            return value.child == null ? 0 : CodedSize.message(1, this, value.child);
        }

        @Override
        public void writeTo(ProtoWriter writer, Node value) {
            if (value.child != null) {
                writer.writeMessage(1, this, value.child);
            }
        }

        @Override
        public Node readFrom(ProtoReader reader) {
            Node child = null;
            int tag;
            while ((tag = reader.readTag()) != 0) {
                if (tag == 10) {
                    child = reader.readMessage(this);
                } else {
                    reader.skipField();
                }
            }
            return new Node(child);
        }
    }

    private static final class MergeDoc {
        String title;
        int count;
        List<String> tags;
        Meta meta;

        MergeDoc(String title, int count, List<String> tags, Meta meta) {
            this.title = title;
            this.count = count;
            this.tags = tags;
            this.meta = meta;
        }

        static final class Meta {
            String author;
            String status;

            Meta(String author, String status) {
                this.author = author;
                this.status = status;
            }
        }
    }

    private static final class MergeDocCodec extends ProtoCodec<MergeDoc> {
        static final MergeDocCodec INSTANCE = new MergeDocCodec();

        @Override
        public Class<MergeDoc> type() {
            return MergeDoc.class;
        }

        @Override
        public int computeSize(MergeDoc value) {
            int size = 0;
            if (value.title != null && !value.title.isEmpty()) {
                size += CodedSize.string(1, value.title);
            }
            if (value.count != 0) {
                size += CodedSize.int32(2, value.count);
            }
            if (value.tags != null) {
                for (String t : value.tags) {
                    size += CodedSize.string(3, t);
                }
            }
            if (value.meta != null) {
                size += CodedSize.message(4, MergeMetaCodec.INSTANCE, value.meta);
            }
            return size;
        }

        @Override
        public void writeTo(ProtoWriter writer, MergeDoc value) {
            if (value.title != null && !value.title.isEmpty()) {
                writer.writeString(1, value.title);
            }
            if (value.count != 0) {
                writer.writeInt32(2, value.count);
            }
            if (value.tags != null) {
                for (String t : value.tags) {
                    writer.writeString(3, t);
                }
            }
            if (value.meta != null) {
                writer.writeMessage(4, MergeMetaCodec.INSTANCE, value.meta);
            }
        }

        @Override
        public MergeDoc readFrom(ProtoReader reader) {
            return mergeFrom(reader, new MergeDoc("", 0, new ArrayList<>(), null));
        }

        @Override
        public MergeDoc mergeFrom(ProtoReader reader, MergeDoc existing) {
            MergeDoc target = existing != null ? existing : new MergeDoc("", 0, new ArrayList<>(), null);
            int tag;
            while ((tag = reader.readTag()) != 0) {
                switch (tag) {
                    case 10 -> target.title = reader.readString();
                    case 16 -> target.count = reader.readInt32();
                    case 26 -> {
                        if (target.tags == null) {
                            target.tags = new ArrayList<>();
                        }
                        target.tags.add(reader.readString());
                    }
                    case 34 -> target.meta = reader.readMessage(MergeMetaCodec.INSTANCE, target.meta);
                    default -> reader.skipField();
                }
            }
            return target;
        }
    }

    private static final class MergeMetaCodec extends ProtoCodec<MergeDoc.Meta> {
        static final MergeMetaCodec INSTANCE = new MergeMetaCodec();

        @Override
        public Class<MergeDoc.Meta> type() {
            return MergeDoc.Meta.class;
        }

        @Override
        public int computeSize(MergeDoc.Meta value) {
            int size = 0;
            if (value.author != null && !value.author.isEmpty()) {
                size += CodedSize.string(1, value.author);
            }
            if (value.status != null && !value.status.isEmpty()) {
                size += CodedSize.string(2, value.status);
            }
            return size;
        }

        @Override
        public void writeTo(ProtoWriter writer, MergeDoc.Meta value) {
            if (value.author != null && !value.author.isEmpty()) {
                writer.writeString(1, value.author);
            }
            if (value.status != null && !value.status.isEmpty()) {
                writer.writeString(2, value.status);
            }
        }

        @Override
        public MergeDoc.Meta readFrom(ProtoReader reader) {
            return mergeFrom(reader, new MergeDoc.Meta("", ""));
        }

        @Override
        public MergeDoc.Meta mergeFrom(ProtoReader reader, MergeDoc.Meta existing) {
            MergeDoc.Meta target = existing != null ? existing : new MergeDoc.Meta("", "");
            int tag;
            while ((tag = reader.readTag()) != 0) {
                switch (tag) {
                    case 10 -> target.author = reader.readString();
                    case 18 -> target.status = reader.readString();
                    default -> reader.skipField();
                }
            }
            return target;
        }
    }

    private static User sample() {
        User user = new User();
        user.setName("Ada");
        user.setAge(36);
        user.setTags(List.of("dev", "java"));
        User.Address address = new User.Address();
        address.setCity("Paris");
        address.setStreet("Rue");
        user.setAddress(address);
        user.setScores(Map.of("math", 99, "eng", 70));
        user.setLevel(0);
        return user;
    }
}
