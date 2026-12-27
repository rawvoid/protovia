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

import io.github.rawvoid.protovia.ProtoException;

import java.util.Arrays;
import java.util.Comparator;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

/**
 * Map write helpers used by generated codecs.
 *
 * @implNote
 * <p>Generated-code runtime SPI; not a stable user API. Generated codecs and {@code protovia-core}
 * must come from matching versions.
 *
 * @author Rawvoid
 */
public final class ProtoMaps {

    private static final Map.Entry<?, ?>[] EMPTY_ENTRIES = new Map.Entry<?, ?>[0];
    private static final KeyedEntry<?, ?>[] EMPTY_KEYED_ENTRIES = new KeyedEntry<?, ?>[0];
    private static final int MAX_ARRAY_SIZE = Integer.MAX_VALUE - 8;

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static final Comparator<Map.Entry<?, ?>> NATURAL_ENTRY_KEY_COMPARATOR =
        (a, b) -> ((Comparable) a.getKey()).compareTo(b.getKey());

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static final Comparator<KeyedEntry<?, ?>> NATURAL_KEYED_ENTRY_COMPARATOR =
        (a, b) -> ((Comparable) a.wireKey()).compareTo(b.wireKey());

    private ProtoMaps() {
    }

    /**
     * Pre-adapted map entry pairing a converted wire key with its original value.
     *
     * @param <W> wire key type
     * @param <V> map value type
     */
    public record KeyedEntry<W, V>(W wireKey, V value) {
    }

    /**
     * Snapshot array of {@code map}'s entries ordered by {@code byKey}.
     * Rejects {@code null} keys with {@link ProtoException} prior to sorting.
     *
     * @param map   non-null map
     * @param byKey non-null key comparator (wire key order)
     * @return sorted array of map entries
     */
    @SuppressWarnings("unchecked")
    public static <K, V> Map.Entry<K, V>[] sortedEntriesArray(Map<K, V> map, Comparator<? super K> byKey) {
        Objects.requireNonNull(map, "map");
        Objects.requireNonNull(byKey, "byKey");
        Map.Entry<K, V>[] entries = (Map.Entry<K, V>[]) map.entrySet().toArray(EMPTY_ENTRIES);
        for (Map.Entry<K, V> entry : entries) {
            if (entry == null || entry.getKey() == null) {
                throw ProtoException.encodeError("map key cannot be null");
            }
        }
        if (entries.length >= 2) {
            if (byKey == Comparator.naturalOrder()) {
                Arrays.sort(entries, (Comparator) NATURAL_ENTRY_KEY_COMPARATOR);
            } else {
                Arrays.sort(entries, new EntryKeyComparator<>(byKey));
            }
        }
        return entries;
    }

    /**
     * Converts each map key once via {@code toWire} (Schwartzian transform) and returns the entries
     * ordered by {@code byWireKey}. Rejects {@code null} keys, {@code null} values, and {@code null}
     * adapted keys with {@link ProtoException}.
     *
     * @param map       non-null map
     * @param toWire    non-null key adapter function (invoked once per entry)
     * @param byWireKey non-null wire key comparator
     * @return sorted array of {@link KeyedEntry} instances
     */
    @SuppressWarnings("unchecked")
    public static <K, W, V> KeyedEntry<W, V>[] sortedAdaptedEntries(
        Map<K, V> map, Function<? super K, ? extends W> toWire, Comparator<? super W> byWireKey) {
        Objects.requireNonNull(map, "map");
        Objects.requireNonNull(toWire, "toWire");
        Objects.requireNonNull(byWireKey, "byWireKey");
        int initialSize = map.size();
        KeyedEntry<W, V>[] entries = initialSize == 0
            ? (KeyedEntry<W, V>[]) EMPTY_KEYED_ENTRIES
            : (KeyedEntry<W, V>[]) new KeyedEntry<?, ?>[initialSize];
        int count = 0;
        for (Map.Entry<K, V> entry : map.entrySet()) {
            if (entry == null) {
                throw ProtoException.encodeError("map entry cannot contain null");
            }
            K key = entry.getKey();
            V value = entry.getValue();
            if (key == null || value == null) {
                throw ProtoException.encodeError("map entry cannot contain null");
            }
            W wireKey = toWire.apply(key);
            if (wireKey == null) {
                throw ProtoException.encodeError("adapted map key cannot be null");
            }
            if (count == entries.length) {
                int nextLen = entries.length == 0
                    ? 4
                    : (entries.length > (MAX_ARRAY_SIZE >>> 1) ? MAX_ARRAY_SIZE : entries.length << 1);
                if (count >= nextLen) {
                    throw ProtoException.encodeError("map too large to sort");
                }
                entries = Arrays.copyOf(entries, nextLen);
            }
            entries[count++] = new KeyedEntry<>(wireKey, value);
        }
        if (count == 0) {
            return (KeyedEntry<W, V>[]) EMPTY_KEYED_ENTRIES;
        }
        if (count != entries.length) {
            entries = Arrays.copyOf(entries, count);
        }
        if (entries.length >= 2) {
            if (byWireKey == Comparator.naturalOrder()) {
                Arrays.sort(entries, (Comparator) NATURAL_KEYED_ENTRY_COMPARATOR);
            } else {
                Arrays.sort(entries, new KeyedEntryComparator<>(byWireKey));
            }
        }
        return entries;
    }

    private record EntryKeyComparator<K>(Comparator<? super K> byKey) implements Comparator<Map.Entry<K, ?>> {
        @Override
        public int compare(Map.Entry<K, ?> a, Map.Entry<K, ?> b) {
            return byKey.compare(a.getKey(), b.getKey());
        }
    }

    private record KeyedEntryComparator<W>(Comparator<? super W> byWireKey) implements Comparator<KeyedEntry<W, ?>> {
        @Override
        public int compare(KeyedEntry<W, ?> a, KeyedEntry<W, ?> b) {
            return byWireKey.compare(a.wireKey(), b.wireKey());
        }
    }
}
