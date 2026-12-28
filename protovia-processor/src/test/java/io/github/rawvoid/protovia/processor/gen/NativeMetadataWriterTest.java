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

package io.github.rawvoid.protovia.processor.gen;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Modifier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * Verifies {@link NativeMetadataWriter}'s string condition class names stay in sync with the
 * actual package-private runtime lookup classes.
 *
 * @author Rawvoid
 */
class NativeMetadataWriterTest {

    @Test
    void conditionTypesMatchActualPackagePrivateLookupClasses() throws Exception {
        assertEquals("io.github.rawvoid.protovia.CodecLookup", NativeMetadataWriter.CONDITION_TYPE);
        assertEquals("io.github.rawvoid.protovia.json.JsonCodecLookup", NativeMetadataWriter.JSON_CONDITION_TYPE);

        for (String name : new String[]{
            NativeMetadataWriter.CONDITION_TYPE,
            NativeMetadataWriter.JSON_CONDITION_TYPE
        }) {
            Class<?> lookup = Class.forName(name);
            assertEquals(name, lookup.getName());
            int mods = lookup.getModifiers();
            assertFalse(Modifier.isPublic(mods), name + " must be package-private");
            assertFalse(Modifier.isProtected(mods), name + " must be package-private");
            assertFalse(Modifier.isPrivate(mods), name + " must be package-private");
        }
    }
}
