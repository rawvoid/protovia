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

package io.github.rawvoid.protovia.processor;

import com.google.testing.compile.JavaFileObjects;

/**
 * Shared test-source helper fixtures for Protovia processor tests.
 *
 * @author Rawvoid
 */
final class ProcessorTestSupport {

    private ProcessorTestSupport() {
    }

    static javax.tools.JavaFileObject localDateAdapter() {
        return JavaFileObjects.forSourceLines(
            "demo.LocalDateEpochDay",
            "package demo;",
            "import io.github.rawvoid.protovia.ProtoType;",
            "import io.github.rawvoid.protovia.annotation.ProtoScalar;",
            "import io.github.rawvoid.protovia.codec.ProtoAdapter;",
            "import java.time.LocalDate;",
            "@ProtoScalar(ProtoType.INT32)",
            "public final class LocalDateEpochDay implements ProtoAdapter<LocalDate, Integer> {",
            "  public static final LocalDateEpochDay INSTANCE = new LocalDateEpochDay();",
            "  private LocalDateEpochDay() {}",
            "  public Integer toWire(LocalDate value) { return (int) value.toEpochDay(); }",
            "  public LocalDate fromWire(Integer wire) { return LocalDate.ofEpochDay(wire); }",
            "}");
    }

    static javax.tools.JavaFileObject uuidAdapter() {
        return JavaFileObjects.forSourceLines(
            "demo.UuidString",
            "package demo;",
            "import io.github.rawvoid.protovia.ProtoType;",
            "import io.github.rawvoid.protovia.annotation.ProtoScalar;",
            "import io.github.rawvoid.protovia.codec.ProtoAdapter;",
            "import java.util.UUID;",
            "@ProtoScalar(ProtoType.STRING)",
            "public final class UuidString implements ProtoAdapter<UUID, String> {",
            "  public static final UuidString INSTANCE = new UuidString();",
            "  public String toWire(UUID value) { return value.toString(); }",
            "  public UUID fromWire(String wire) { return UUID.fromString(wire); }",
            "}");
    }
}
