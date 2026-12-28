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
import io.github.rawvoid.protovia.collect.DoubleArrayList;
import io.github.rawvoid.protovia.collect.FloatArrayList;
import io.github.rawvoid.protovia.collect.IntArrayList;
import io.github.rawvoid.protovia.collect.LongArrayList;
import io.github.rawvoid.protovia.collect.PrimitiveListAccess;
import io.github.rawvoid.protovia.support.User;
import io.github.rawvoid.protovia.support.UserProtoCodec;
import io.github.rawvoid.protovia.wire.PackedWire;
import io.github.rawvoid.protovia.wire.ProtoReader;
import io.github.rawvoid.protovia.wire.ProtoWriter;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests for {@link CodecSupport} and core API/SPI encapsulation boundaries.
 *
 * @author Rawvoid
 */
class RuntimeSupportTest {

    @Test
    void codecSupportUnwrapsBoundedCodecAndRejectsNullAndReRegistration() {
        ProtoCodec<User> base = UserProtoCodec.INSTANCE;
        ProtoCodec<User> bounded = base.withLimits(ProtoLimits.of(1024, 16));
        ProtoCodec<User> doublyBounded = bounded.withLimits(512, 8);

        assertSame(base, CodecSupport.unwrap(base));
        assertSame(base, CodecSupport.unwrap(bounded));
        assertSame(base, CodecSupport.unwrap(doublyBounded));
        assertThrows(NullPointerException.class, () -> CodecSupport.unwrap(null));

        assertThrows(IllegalStateException.class, () -> CodecSupport.register(new CodecSupport.Access() {
            @Override
            public <T> ProtoCodec<T> unwrap(ProtoCodec<T> codec) {
                return codec;
            }
        }));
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

        assertThrows(NullPointerException.class, () -> PrimitiveListAccess.create(null));
        assertEquals(0, PackedWire.AccessToken.class.getConstructors().length);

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
            assertFalse(Modifier.isPublic(mods), name + " must not be public");
            assertFalse(Modifier.isProtected(mods), name + " must not be protected");
            assertFalse(Modifier.isPrivate(mods), name + " must not be private");
        }

        Set<String> mutabilityHelpers = Set.of(
            "isMutableList", "isMutableSet", "isMutableCollection", "isMutableMap");
        int foundHelpers = 0;
        for (Method method : ProtoLists.class.getDeclaredMethods()) {
            if (mutabilityHelpers.contains(method.getName())) {
                int mods = method.getModifiers();
                assertFalse(Modifier.isPublic(mods), method + " must not be public");
                assertFalse(Modifier.isProtected(mods), method + " must not be protected");
                assertFalse(Modifier.isPrivate(mods), method + " must not be private");
                foundHelpers++;
            }
        }
        assertTrue(foundHelpers == mutabilityHelpers.size(),
            "Expected all " + mutabilityHelpers.size() + " ProtoLists mutability helpers, found " + foundHelpers);
    }

    private static void assertNoPublicMethods(Class<?> type, Set<String> forbiddenNames) {
        for (Method method : type.getMethods()) {
            assertFalse(forbiddenNames.contains(method.getName()),
                type.getSimpleName() + " must not expose public method " + method.getName());
        }
    }
}
