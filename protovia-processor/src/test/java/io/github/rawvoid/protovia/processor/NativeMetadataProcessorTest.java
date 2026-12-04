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

import com.google.testing.compile.Compilation;
import com.google.testing.compile.JavaFileObjects;
import org.junit.jupiter.api.Test;

import javax.tools.JavaFileObject;
import javax.tools.StandardLocation;

import static com.google.testing.compile.CompilationSubject.assertThat;
import static com.google.testing.compile.Compiler.javac;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests GraalVM Native Image {@code reflect-config.json} generation and {@code -Aprotovia.nativeMetadata}.
 *
 * @author Rawvoid
 */
class NativeMetadataProcessorTest {

    @Test
    void emitsPerTypeReflectConfigForTopLevelNestedAndPackagePrivateMessages() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                JavaFileObjects.forSourceString(
                    "demo.User",
                    """
                    package demo;
                    import io.github.rawvoid.protovia.annotation.ProtoField;
                    import io.github.rawvoid.protovia.annotation.ProtoMessage;
                    @ProtoMessage
                    public class User {
                      @ProtoField(number = 1) public String name;
                    }
                    """),
                JavaFileObjects.forSourceString(
                    "demo.Outer",
                    """
                    package demo;
                    import io.github.rawvoid.protovia.annotation.ProtoField;
                    import io.github.rawvoid.protovia.annotation.ProtoMessage;
                    public class Outer {
                      @ProtoMessage
                      static record Inner(@ProtoField(number = 1) int id) {}
                    }
                    """),
                JavaFileObjects.forSourceString(
                    "demo.Status",
                    """
                    package demo;
                    import io.github.rawvoid.protovia.annotation.ProtoEnum;
                    import io.github.rawvoid.protovia.annotation.ProtoEnumValue;
                    @ProtoEnum
                    public enum Status {
                      @ProtoEnumValue(0) UNKNOWN,
                      @ProtoEnumValue(1) ACTIVE
                    }
                    """));

        assertThat(compilation).succeeded();

        String userPath = "META-INF/native-image/io.github.rawvoid.protovia/demo/UserProtoCodec/reflect-config.json";
        String innerPath = "META-INF/native-image/io.github.rawvoid.protovia/demo/Outer$InnerProtoCodec/reflect-config.json";
        String enumPath = "META-INF/native-image/io.github.rawvoid.protovia/demo/StatusProtoCodec/reflect-config.json";

        assertEquals(expectedJson("demo.UserProtoCodec"), readClassOutput(compilation, userPath));
        assertEquals(expectedJson("demo.Outer$InnerProtoCodec"), readClassOutput(compilation, innerPath));
        assertTrue(compilation.generatedFile(StandardLocation.SOURCE_OUTPUT, userPath).isEmpty());
        assertTrue(compilation.generatedFile(StandardLocation.CLASS_OUTPUT, enumPath).isEmpty());
    }

    @Test
    void nativeMetadataOptionFalseDisablesEmission() {
        JavaFileObject src = JavaFileObjects.forSourceString(
            "demo.City",
            """
            package demo;
            import io.github.rawvoid.protovia.annotation.ProtoField;
            import io.github.rawvoid.protovia.annotation.ProtoMessage;
            @ProtoMessage
            public record City(@ProtoField(number = 1) String name) {}
            """);

        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .withOptions("-Aprotovia.nativeMetadata= false ")
            .compile(src);

        assertThat(compilation).succeeded();
        assertThat(compilation).generatedSourceFile("demo.CityProtoCodec").isNotNull();
        String path = "META-INF/native-image/io.github.rawvoid.protovia/demo/CityProtoCodec/reflect-config.json";
        assertTrue(compilation.generatedFile(StandardLocation.CLASS_OUTPUT, path).isEmpty());
    }

    @Test
    void nativeMetadataOptionTrueExplicitlyEnablesEmission() {
        JavaFileObject src = JavaFileObjects.forSourceString(
            "demo.City",
            """
            package demo;
            import io.github.rawvoid.protovia.annotation.ProtoField;
            import io.github.rawvoid.protovia.annotation.ProtoMessage;
            @ProtoMessage
            public record City(@ProtoField(number = 1) String name) {}
            """);

        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .withOptions("-Aprotovia.nativeMetadata=TRUE")
            .compile(src);

        assertThat(compilation).succeeded();
        String path = "META-INF/native-image/io.github.rawvoid.protovia/demo/CityProtoCodec/reflect-config.json";
        assertEquals(expectedJson("demo.CityProtoCodec"), readClassOutput(compilation, path));
    }

    @Test
    void invalidNativeMetadataOptionFailsOnce() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .withOptions("-Aprotovia.nativeMetadata=yes")
            .compile(
                JavaFileObjects.forSourceString(
                    "demo.A",
                    """
                    package demo;
                    import io.github.rawvoid.protovia.annotation.ProtoField;
                    import io.github.rawvoid.protovia.annotation.ProtoMessage;
                    @ProtoMessage
                    public record A(@ProtoField(number = 1) int x) {}
                    """),
                JavaFileObjects.forSourceString(
                    "demo.B",
                    """
                    package demo;
                    import io.github.rawvoid.protovia.annotation.ProtoField;
                    import io.github.rawvoid.protovia.annotation.ProtoMessage;
                    @ProtoMessage
                    public record B(@ProtoField(number = 1) int y) {}
                    """));

        assertThat(compilation).failed();
        assertThat(compilation).hadErrorCount(1);
        assertThat(compilation).hadErrorContaining("invalid value for -Aprotovia.nativeMetadata: 'yes'");
    }

    private static String expectedJson(String codecFqcn) {
        return """
            [
              {
                "condition": {
                  "typeReachable": "io.github.rawvoid.protovia.runtime.CodecLookup"
                },
                "name": "%s",
                "fields": [
                  {
                    "name": "INSTANCE"
                  }
                ]
              }
            ]
            """.formatted(codecFqcn);
    }

    private static String readClassOutput(Compilation compilation, String path) {
        try {
            return compilation.generatedFile(StandardLocation.CLASS_OUTPUT, path)
                .orElseThrow(() -> new AssertionError("missing CLASS_OUTPUT resource: " + path))
                .getCharContent(false)
                .toString();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
