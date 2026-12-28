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

package io.github.rawvoid.protovia.processor.gen.json;

import io.github.rawvoid.protovia.json.io.JsonReader;
import io.github.rawvoid.protovia.json.io.JsonSpi;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies compile-time {@link JsonSlots#fnv1a32(String)} hash parity with runtime
 * {@link JsonSpi#hashFieldName(String)} and {@link JsonSpi#hashFieldName(byte[])}.
 *
 * @author Rawvoid
 */
class JsonSlotsHashParityTest {

    @Test
    void fnv1a32MatchesRuntimeJsonReaderHashAcrossUtf8AndSurrogateCases() {
        List<String> samples = new ArrayList<>(List.of(
            "",
            "a",
            "Z",
            "0",
            "_",
            "snake_case_name",
            "camelCaseName",
            "PascalCaseName",
            "_123_abc_",
            "__0__",
            "field_99_part_2",
            "a".repeat(128),
            "very_long_field_name_".repeat(8) + "end",
            "café",
            "中文",
            "a😀b",
            "\uD800",
            "x\uDC00y",
            "\uD800\uD800",
            "prefix\uD83D"
        ));
        for (char c = 0x20; c <= 0x7E; c++) {
            samples.add(String.valueOf(c));
        }

        for (String name : samples) {
            int expectedFromString = JsonSpi.hashFieldName(name);
            int expectedFromUtf8 = JsonSpi.hashFieldName(name.getBytes(StandardCharsets.UTF_8));
            int actual = JsonSlots.fnv1a32(name);
            assertEquals(expectedFromUtf8, expectedFromString,
                () -> "runtime hash mismatch for " + describe(name));
            assertEquals(expectedFromString, actual,
                () -> "JsonSlots.fnv1a32 mismatch for " + describe(name));
        }
    }

    private static String describe(String value) {
        StringBuilder out = new StringBuilder(value.length() + 2).append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c < 0x20 || c > 0x7E) {
                out.append(String.format("\\u%04X", (int) c));
            } else {
                out.append(c);
            }
        }
        return out.append('"').toString();
    }
}
