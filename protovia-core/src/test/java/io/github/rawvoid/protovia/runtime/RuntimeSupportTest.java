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

package io.github.rawvoid.protovia.runtime;

import io.github.rawvoid.protovia.ProtoCodec;
import io.github.rawvoid.protovia.ProtoLimits;
import io.github.rawvoid.protovia.collect.BooleanArrayList;
import io.github.rawvoid.protovia.collect.CollectSpi;
import io.github.rawvoid.protovia.collect.DoubleArrayList;
import io.github.rawvoid.protovia.collect.FloatArrayList;
import io.github.rawvoid.protovia.collect.IntArrayList;
import io.github.rawvoid.protovia.collect.LongArrayList;
import io.github.rawvoid.protovia.support.User;
import io.github.rawvoid.protovia.support.UserProtoCodec;
import io.github.rawvoid.protovia.wire.ProtoReader;
import io.github.rawvoid.protovia.wire.ProtoWriter;
import org.junit.jupiter.api.Test;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests for core API/SPI encapsulation boundaries and package-cycle removal.
 *
 * @author Rawvoid
 */
class RuntimeSupportTest {

    @Test
    void protoCodecWithLimitsUnwrapsAndLimitsConstructorIsPackagePrivate() throws Exception {
        ProtoCodec<User> base = UserProtoCodec.INSTANCE;
        ProtoCodec<User> bounded = base.withLimits(ProtoLimits.of(1024, 16));
        ProtoCodec<User> doublyBounded = bounded.withLimits(512, 8);

        assertSame(base, bounded.withLimits(ProtoLimits.DEFAULT));
        assertSame(base, doublyBounded.withLimits(ProtoLimits.DEFAULT));

        Constructor<ProtoCodec> ctor = ProtoCodec.class.getDeclaredConstructor(ProtoLimits.class);
        assertPackagePrivate(ctor.getModifiers(), "ProtoCodec(ProtoLimits)");

        Class<?> lookupClass = Class.forName("io.github.rawvoid.protovia.CodecLookup");
        assertPackagePrivate(lookupClass.getModifiers(), "CodecLookup");
        for (Method method : lookupClass.getDeclaredMethods()) {
            assertFalse(Modifier.isPublic(method.getModifiers()),
                "CodecLookup must not declare public method " + method.getName());
        }
    }

    @Test
    void wireApiAndSpiEncapsulationBoundaries() throws Exception {
        Set<String> forbiddenListMethods = Set.of(
            "rawArray", "setSizeAfterAppend", "ensureCapacityForAppend");
        List<Class<?>> primitiveLists = List.of(
            IntArrayList.class,
            LongArrayList.class,
            FloatArrayList.class,
            DoubleArrayList.class,
            BooleanArrayList.class);
        for (Class<?> listType : primitiveLists) {
            assertNoPublicMethods(listType, forbiddenListMethods);
        }

        for (Method method : CollectSpi.class.getDeclaredMethods()) {
            assertTrue(Modifier.isStatic(method.getModifiers()),
                "CollectSpi methods must be static: " + method.getName());
        }
        assertTrue(CollectSpi.class.getConstructors().length == 0);

        assertNoPublicMethods(ProtoReader.class, Set.of(
            "matchTag1", "matchTag2", "enterMessage", "exitMessage", "abortMessage", "captureFieldTo"));
        assertNoPublicMethods(ProtoWriter.class, Set.of(
            "growing",
            "writeRawShort",
            "writeTag1Int32",
            "writeTag1UInt32",
            "writeTag1SInt32",
            "writeTag1Int64",
            "writeTag1SInt64",
            "writeTag1Fixed32",
            "writeTag1Float",
            "writeTag1Fixed64",
            "writeTag1Double",
            "writeTag2BoolTrue",
            "writeTag2Int32",
            "writeTag2Fixed64",
            "writeTag2Double",
            "takeSizeOrNegative",
            "takeObjectOrNull",
            "hasCachedSize",
            "takeSize",
            "hasCachedObject",
            "takeObject"));

        for (String name : List.of(
            "io.github.rawvoid.protovia.wire.ZigZag",
            "io.github.rawvoid.protovia.wire.Utf8",
            "io.github.rawvoid.protovia.wire.WireVarHandles")) {
            int mods = Class.forName(name).getModifiers();
            assertPackagePrivate(mods, name);
        }

        Set<String> mutabilityHelpers = Set.of(
            "isMutableList", "isMutableSet", "isMutableCollection", "isMutableMap");
        int foundHelpers = 0;
        for (Method method : ProtoLists.class.getDeclaredMethods()) {
            if (mutabilityHelpers.contains(method.getName())) {
                assertPackagePrivate(method.getModifiers(), method.toString());
                foundHelpers++;
            }
        }
        assertTrue(foundHelpers == mutabilityHelpers.size(),
            "Expected all " + mutabilityHelpers.size() + " ProtoLists mutability helpers, found " + foundHelpers);
    }

    @Test
    void utf8AndWireVarHandlesMaintainAcyclicLeafBoundaries() throws Exception {
        Class<?> varHandlesClass = Class.forName("io.github.rawvoid.protovia.wire.WireVarHandles");
        for (String ref : referencedClassNames(varHandlesClass)) {
            assertFalse(ref.startsWith("io/github/rawvoid/protovia/")
                    && !ref.equals("io/github/rawvoid/protovia/wire/WireVarHandles"),
                "WireVarHandles must stay a zero-out-degree leaf class, found reference to " + ref);
        }

        Class<?> utf8Class = Class.forName("io.github.rawvoid.protovia.wire.Utf8");
        Set<String> forbiddenUtf8Refs = Set.of(
            "io/github/rawvoid/protovia/wire/ProtoWriter",
            "io/github/rawvoid/protovia/wire/ProtoReader",
            "io/github/rawvoid/protovia/wire/CodedSize",
            "io/github/rawvoid/protovia/wire/WireSpi");
        for (String ref : referencedClassNames(utf8Class)) {
            assertFalse(forbiddenUtf8Refs.contains(ref),
                "Utf8 must not introduce wire cycles by referencing " + ref);
        }
    }

    private static Set<String> referencedClassNames(Class<?> cls) throws IOException {
        String resource = cls.getName().replace('.', '/') + ".class";
        try (InputStream raw = cls.getClassLoader().getResourceAsStream(resource)) {
            assertNotNull(raw, "missing classfile " + resource);
            DataInputStream in = new DataInputStream(raw);
            assertEquals(0xCAFEBABE, in.readInt());
            in.readUnsignedShort(); // minor
            in.readUnsignedShort(); // major
            int cpCount = in.readUnsignedShort();
            Map<Integer, String> utf8 = new HashMap<>();
            List<Integer> classNameIndices = new ArrayList<>();
            for (int i = 1; i < cpCount; i++) {
                int tag = in.readUnsignedByte();
                switch (tag) {
                    case 1 -> utf8.put(i, in.readUTF());
                    case 3, 4 -> in.readInt();
                    case 5, 6 -> {
                        in.readLong();
                        i++;
                    }
                    case 7 -> classNameIndices.add(in.readUnsignedShort());
                    case 8, 16, 19, 20 -> in.readUnsignedShort();
                    case 9, 10, 11, 12, 17, 18 -> {
                        in.readUnsignedShort();
                        in.readUnsignedShort();
                    }
                    case 15 -> {
                        in.readUnsignedByte();
                        in.readUnsignedShort();
                    }
                    default -> throw new IOException("unsupported constant pool tag: " + tag);
                }
            }
            Set<String> names = new LinkedHashSet<>();
            for (int idx : classNameIndices) {
                String name = utf8.get(idx);
                if (name != null) {
                    names.add(name);
                }
            }
            return names;
        }
    }

    private static void assertPackagePrivate(int mods, String label) {
        assertFalse(Modifier.isPublic(mods), label + " must not be public");
        assertFalse(Modifier.isProtected(mods), label + " must not be protected");
        assertFalse(Modifier.isPrivate(mods), label + " must not be private");
    }

    private static void assertNoPublicMethods(Class<?> type, Set<String> forbiddenNames) {
        for (Method method : type.getMethods()) {
            assertFalse(forbiddenNames.contains(method.getName()),
                type.getSimpleName() + " must not expose public method " + method.getName());
        }
    }
}
