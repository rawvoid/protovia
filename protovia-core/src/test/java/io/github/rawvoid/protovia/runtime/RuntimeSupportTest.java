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

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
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
            "takeSizeOrNegative",
            "takeObjectOrNull",
            "hasCachedSize",
            "takeSize",
            "hasCachedObject",
            "takeObject"));

        for (String name : List.of(
            "io.github.rawvoid.protovia.wire.ZigZag",
            "io.github.rawvoid.protovia.wire.Utf8")) {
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
