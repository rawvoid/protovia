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

import io.github.rawvoid.protovia.collect.BooleanArrayList;
import io.github.rawvoid.protovia.collect.DoubleArrayList;
import io.github.rawvoid.protovia.collect.FloatArrayList;
import io.github.rawvoid.protovia.collect.IntArrayList;
import io.github.rawvoid.protovia.collect.LongArrayList;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.UnaryOperator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests for monomorphic ensure helpers in {@link ProtoLists}.
 *
 * @author Rawvoid
 */
class ProtoListsTest {

    @Test
    void ensurePrimitiveListsUpgradeNullAndEmptyAndPreserveNonEmptyMutable() {
        verifyPrimitiveEnsure(ProtoLists::ensureIntList, IntArrayList.class, 1, 2);
        verifyPrimitiveEnsure(ProtoLists::ensureLongList, LongArrayList.class, 10L, 20L);
        verifyPrimitiveEnsure(ProtoLists::ensureFloatList, FloatArrayList.class, 1.5f, 2.5f);
        verifyPrimitiveEnsure(ProtoLists::ensureDoubleList, DoubleArrayList.class, 3.25d, 4.75d);
        verifyPrimitiveEnsure(ProtoLists::ensureBooleanList, BooleanArrayList.class, true, false);
    }

    @Test
    void ensureArrayListHandlesNullMutableAndImmutable() {
        List<String> fromNull = ProtoLists.ensureArrayList(null);
        assertInstanceOf(ArrayList.class, fromNull);
        fromNull.add("x");
        assertEquals(List.of("x"), fromNull);

        List<String> existingEmpty = new ArrayList<>();
        assertSame(existingEmpty, ProtoLists.ensureArrayList(existingEmpty));

        List<String> existing = new ArrayList<>(List.of("a", "b"));
        assertSame(existing, ProtoLists.ensureArrayList(existing));

        List<String> linked = new LinkedList<>(List.of("c"));
        assertSame(linked, ProtoLists.ensureArrayList(linked));

        List<String> fromEmptyOf = ProtoLists.ensureArrayList(List.of());
        assertInstanceOf(ArrayList.class, fromEmptyOf);
        fromEmptyOf.add("z");
        assertEquals(List.of("z"), fromEmptyOf);

        List<String> fromOf = ProtoLists.ensureArrayList(List.of("a", "b"));
        assertInstanceOf(ArrayList.class, fromOf);
        assertEquals(List.of("a", "b"), fromOf);
        fromOf.add("c");
        assertEquals(List.of("a", "b", "c"), fromOf);
    }

    @Test
    void ensureLinkedHashSetHandlesNullMutableAndImmutable() {
        Set<String> fromNull = ProtoLists.ensureLinkedHashSet(null);
        assertInstanceOf(LinkedHashSet.class, fromNull);
        fromNull.add("x");
        assertEquals(Set.of("x"), fromNull);

        Set<String> hashSet = new HashSet<>(Set.of("a"));
        assertSame(hashSet, ProtoLists.ensureLinkedHashSet(hashSet));

        Set<String> linkedHashSet = new LinkedHashSet<>(List.of("a", "b"));
        assertSame(linkedHashSet, ProtoLists.ensureLinkedHashSet(linkedHashSet));

        Set<String> treeSet = new TreeSet<>(Set.of("b", "a"));
        assertSame(treeSet, ProtoLists.ensureLinkedHashSet(treeSet));

        Set<String> fromEmptyOf = ProtoLists.ensureLinkedHashSet(Set.of());
        assertInstanceOf(LinkedHashSet.class, fromEmptyOf);
        fromEmptyOf.add("z");
        assertEquals(Set.of("z"), fromEmptyOf);

        Set<String> fromOf = ProtoLists.ensureLinkedHashSet(Set.of("a", "b"));
        assertInstanceOf(LinkedHashSet.class, fromOf);
        assertEquals(Set.of("a", "b"), fromOf);
        fromOf.add("c");
        assertEquals(Set.of("a", "b", "c"), fromOf);
    }

    @Test
    void ensureLinkedHashMapHandlesNullMutableAndImmutable() {
        Map<String, Integer> fromNull = ProtoLists.ensureLinkedHashMap(null);
        assertInstanceOf(LinkedHashMap.class, fromNull);
        fromNull.put("k", 1);
        assertEquals(Map.of("k", 1), fromNull);

        Map<String, Integer> hashMap = new HashMap<>(Map.of("a", 1));
        assertSame(hashMap, ProtoLists.ensureLinkedHashMap(hashMap));

        Map<String, Integer> linkedHashMap = new LinkedHashMap<>(Map.of("a", 1));
        assertSame(linkedHashMap, ProtoLists.ensureLinkedHashMap(linkedHashMap));

        Map<String, Integer> treeMap = new TreeMap<>(Map.of("b", 2, "a", 1));
        assertSame(treeMap, ProtoLists.ensureLinkedHashMap(treeMap));

        Map<String, Integer> fromEmptyOf = ProtoLists.ensureLinkedHashMap(Map.of());
        assertInstanceOf(LinkedHashMap.class, fromEmptyOf);
        fromEmptyOf.put("z", 9);
        assertEquals(Map.of("z", 9), fromEmptyOf);

        Map<String, Integer> fromOf = ProtoLists.ensureLinkedHashMap(Map.of("a", 1, "b", 2));
        assertInstanceOf(LinkedHashMap.class, fromOf);
        assertEquals(Map.of("a", 1, "b", 2), fromOf);
        fromOf.put("c", 3);
        assertEquals(Map.of("a", 1, "b", 2, "c", 3), fromOf);
    }

    @Test
    void packagePrivateMutabilityChecksClassifyStandardCollections() {
        assertTrue(ProtoLists.isMutableList(new ArrayList<>()));
        assertTrue(ProtoLists.isMutableList(new LinkedList<>()));
        assertTrue(ProtoLists.isMutableList(new IntArrayList()));
        assertTrue(ProtoLists.isMutableList(new LongArrayList()));
        assertTrue(ProtoLists.isMutableList(new FloatArrayList()));
        assertTrue(ProtoLists.isMutableList(new DoubleArrayList()));
        assertTrue(ProtoLists.isMutableList(new BooleanArrayList()));
        assertFalse(ProtoLists.isMutableList(List.of(1)));
        assertFalse(ProtoLists.isMutableList(Collections.unmodifiableList(new ArrayList<>())));

        assertTrue(ProtoLists.isMutableSet(new HashSet<>()));
        assertTrue(ProtoLists.isMutableSet(new LinkedHashSet<>()));
        assertTrue(ProtoLists.isMutableSet(new TreeSet<>()));
        assertFalse(ProtoLists.isMutableSet(Set.of("a")));

        assertTrue(ProtoLists.isMutableCollection(new ArrayList<>()));
        assertTrue(ProtoLists.isMutableCollection(new HashSet<>()));
        assertFalse(ProtoLists.isMutableCollection(List.of("a")));

        assertTrue(ProtoLists.isMutableMap(new HashMap<>()));
        assertTrue(ProtoLists.isMutableMap(new LinkedHashMap<>()));
        assertTrue(ProtoLists.isMutableMap(new TreeMap<>()));
        assertFalse(ProtoLists.isMutableMap(Map.of("a", 1)));
    }

    private static <E> void verifyPrimitiveEnsure(
        UnaryOperator<List<E>> ensure,
        Class<? extends List<E>> expectedPrimType,
        E first,
        E second) {
        // null -> fresh primitive list
        List<E> fromNull = ensure.apply(null);
        assertInstanceOf(expectedPrimType, fromNull);
        fromNull.add(first);
        assertEquals(List.of(first), fromNull);

        // existing primitive list (empty and non-empty) -> same instance
        assertSame(fromNull, ensure.apply(fromNull));
        List<E> emptyPrim = ensure.apply(null);
        assertSame(emptyPrim, ensure.apply(emptyPrim));

        // empty ArrayList / LinkedList / List.of() -> upgraded to primitive list
        List<E> emptyArray = new ArrayList<>();
        List<E> upgradedArray = ensure.apply(emptyArray);
        assertInstanceOf(expectedPrimType, upgradedArray);
        assertNotSame(emptyArray, upgradedArray);

        List<E> emptyLinked = new LinkedList<>();
        List<E> upgradedLinked = ensure.apply(emptyLinked);
        assertInstanceOf(expectedPrimType, upgradedLinked);
        assertNotSame(emptyLinked, upgradedLinked);

        List<E> upgradedEmptyOf = ensure.apply(List.of());
        assertInstanceOf(expectedPrimType, upgradedEmptyOf);

        // non-empty mutable ArrayList / LinkedList -> same instance preserved
        List<E> populatedArray = new ArrayList<>(List.of(first));
        assertSame(populatedArray, ensure.apply(populatedArray));
        assertEquals(List.of(first), populatedArray);

        List<E> populatedLinked = new LinkedList<>(List.of(first, second));
        assertSame(populatedLinked, ensure.apply(populatedLinked));
        assertEquals(List.of(first, second), populatedLinked);

        // non-empty immutable List.of(...) -> mutable primitive copy
        List<E> fromOf = ensure.apply(List.of(first, second));
        assertInstanceOf(expectedPrimType, fromOf);
        assertEquals(List.of(first, second), fromOf);
        fromOf.add(first);
        assertEquals(List.of(first, second, first), fromOf);
    }
}
