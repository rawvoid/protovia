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

import io.github.rawvoid.protovia.UnknownFields;
import io.github.rawvoid.protovia.wire.ProtoWriter;

import java.lang.invoke.MethodHandles;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Runtime SPI bridge exposing filtered {@link UnknownFields} sizing and writing to generated
 * codecs without polluting the public API of {@link UnknownFields}.
 *
 * @implNote Generated-code runtime SPI; not a stable user API. Generated codecs and
 *     {@code protovia-core} must come from matching versions.
 * @author Rawvoid
 */
public final class UnknownFieldsSupport {

    private static final AtomicReference<Access> BOOTSTRAP = new AtomicReference<>();

    private UnknownFieldsSupport() {
    }

    /**
     * One-time bootstrap hook implemented solely by {@link UnknownFields}'s static initializer.
     *
     * @implNote Internal bootstrap hook; external callers cannot replace the registered accessor.
     */
    public interface Access {
        int serializedSizeExcluding(UnknownFields fields, int[] excludedFieldNumbers, int count);

        void writeToExcluding(UnknownFields fields, ProtoWriter writer, int[] excludedFieldNumbers, int count);
    }

    /**
     * Registers the {@link UnknownFields} accessor once. Calling this externally before or after
     * {@link UnknownFields} initialization always fails with {@link IllegalStateException}.
     *
     * @param impl accessor implementation
     * @implNote Internal bootstrap hook; called solely from {@link UnknownFields}'s static initializer.
     */
    public static void register(Access impl) {
        Objects.requireNonNull(impl, "impl");
        ensureUnknownFieldsInitialized();
        if (!BOOTSTRAP.compareAndSet(null, impl)) {
            throw new IllegalStateException("UnknownFieldsSupport already initialized");
        }
    }

    /**
     * Returns the serialized byte length of {@code fields} excluding any field whose number
     * appears in {@code excludedFieldNumbers[0 .. count)}.
     *
     * @param fields               captured unknown fields
     * @param excludedFieldNumbers array containing field numbers to exclude
     * @param count                number of active entries in {@code excludedFieldNumbers}
     * @return filtered byte length
     */
    public static int serializedSizeExcluding(UnknownFields fields, int[] excludedFieldNumbers, int count) {
        Objects.requireNonNull(fields, "fields");
        return Holder.ACCESS.serializedSizeExcluding(fields, excludedFieldNumbers, count);
    }

    /**
     * Writes all captured entries in {@code fields} except those whose field number appears in
     * {@code excludedFieldNumbers[0 .. count)}.
     *
     * @param fields               captured unknown fields
     * @param writer               destination writer
     * @param excludedFieldNumbers array containing field numbers to exclude
     * @param count                number of active entries in {@code excludedFieldNumbers}
     */
    public static void writeToExcluding(
        UnknownFields fields, ProtoWriter writer, int[] excludedFieldNumbers, int count) {
        Objects.requireNonNull(fields, "fields");
        Objects.requireNonNull(writer, "writer");
        Holder.ACCESS.writeToExcluding(fields, writer, excludedFieldNumbers, count);
    }

    private static void ensureUnknownFieldsInitialized() {
        try {
            MethodHandles.lookup().ensureInitialized(UnknownFields.class);
        } catch (IllegalAccessException e) {
            throw new AssertionError(e);
        }
    }

    private static final class Holder {
        static final Access ACCESS = init();

        private static Access init() {
            ensureUnknownFieldsInitialized();
            Access access = BOOTSTRAP.get();
            if (access == null) {
                throw new IllegalStateException("UnknownFieldsSupport not initialized");
            }
            return access;
        }
    }
}
