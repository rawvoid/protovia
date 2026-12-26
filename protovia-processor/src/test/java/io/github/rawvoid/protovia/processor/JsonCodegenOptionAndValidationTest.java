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
import org.junit.jupiter.api.io.TempDir;

import javax.annotation.processing.Processor;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.StandardLocation;
import javax.tools.ToolProvider;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

import static com.google.testing.compile.CompilationSubject.assertThat;
import static com.google.testing.compile.Compiler.javac;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests {@code -Aprotovia.json} option modes, JSON field-name collision validation,
 * two-stage precompiled upstream {@code @ProtoMessage} validation, and GraalVM JSON
 * {@code reflect-config.json} metadata emission.
 *
 * @author Rawvoid
 */
class JsonCodegenOptionAndValidationTest {

    private static final String JSON_METADATA_ROOT =
        "META-INF/native-image/io.github.rawvoid.protovia.json/";

    @Test
    void autoAndDefaultEmitJsonCodecAndReflectConfigWhenProtoviaJsonPresent() {
        JavaFileObject src = simpleUserSource();

        for (List<String> options : List.of(List.<String>of(), List.of("-Aprotovia.json=auto"))) {
            Compilation compilation = javac()
                .withProcessors(new ProtoviaProcessor())
                .withOptions(options)
                .compile(src);

            assertThat(compilation).succeeded();
            assertThat(compilation).generatedSourceFile("demo.UserProtoCodec").isNotNull();
            assertThat(compilation).generatedSourceFile("demo.UserJsonCodec").isNotNull();
            String path = jsonMetadataPath("demo.UserJsonCodec");
            assertEquals(expectedJsonReflectConfig("demo.UserJsonCodec"), readClassOutput(compilation, path));
        }
    }

    @Test
    void autoAndDefaultSkipJsonCodecWhenProtoviaJsonStripped() {
        List<File> strippedClasspath = classpathWithoutProtoviaJson();
        JavaFileObject src = simpleUserSource();

        for (List<String> options : List.of(List.<String>of(), List.of("-Aprotovia.json=auto"))) {
            Compilation compilation = javac()
                .withClasspath(strippedClasspath)
                .withProcessors(new ProtoviaProcessor())
                .withOptions(options)
                .compile(src);

            assertThat(compilation).succeeded();
            assertThat(compilation).generatedSourceFile("demo.UserProtoCodec").isNotNull();
            assertTrue(compilation.generatedSourceFile("demo.UserJsonCodec").isEmpty());
            assertTrue(compilation.generatedFile(
                StandardLocation.CLASS_OUTPUT, jsonMetadataPath("demo.UserJsonCodec")).isEmpty());
        }
    }

    @Test
    void trueOptionEmitsWhenPresentAndFailsWhenProtoviaJsonStripped() {
        Compilation withJson = javac()
            .withProcessors(new ProtoviaProcessor())
            .withOptions("-Aprotovia.json=true")
            .compile(simpleUserSource());

        assertThat(withJson).succeeded();
        assertThat(withJson).generatedSourceFile("demo.UserJsonCodec").isNotNull();
        assertEquals(
            expectedJsonReflectConfig("demo.UserJsonCodec"),
            readClassOutput(withJson, jsonMetadataPath("demo.UserJsonCodec")));

        Compilation withoutJson = javac()
            .withClasspath(classpathWithoutProtoviaJson())
            .withProcessors(new ProtoviaProcessor())
            .withOptions("-Aprotovia.json=true")
            .compile(simpleUserSource());

        assertThat(withoutJson).failed();
        assertThat(withoutJson).hadErrorCount(1);
        assertThat(withoutJson).hadErrorContaining("protovia-json");
    }

    @Test
    void falseOptionSkipsJsonCodecEvenWhenProtoviaJsonPresent() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .withOptions("-Aprotovia.json=false")
            .compile(simpleUserSource());

        assertThat(compilation).succeeded();
        assertThat(compilation).generatedSourceFile("demo.UserProtoCodec").isNotNull();
        assertTrue(compilation.generatedSourceFile("demo.UserJsonCodec").isEmpty());
        assertTrue(compilation.generatedFile(
            StandardLocation.CLASS_OUTPUT, jsonMetadataPath("demo.UserJsonCodec")).isEmpty());
    }

    @Test
    void trimmedCaseInsensitiveTrueOptionEnablesJson() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .withOptions("-Aprotovia.json= TRUE ")
            .compile(simpleUserSource());

        assertThat(compilation).succeeded();
        assertThat(compilation).generatedSourceFile("demo.UserJsonCodec").isNotNull();
        assertEquals(
            expectedJsonReflectConfig("demo.UserJsonCodec"),
            readClassOutput(compilation, jsonMetadataPath("demo.UserJsonCodec")));
    }

    @Test
    void blankAndMixedCaseOptionsFollowAutoAndFalseModes() {
        JavaFileObject src = simpleUserSource();
        List<File> strippedClasspath = classpathWithoutProtoviaJson();

        for (String opt : List.of("-Aprotovia.json=", "-Aprotovia.json=   ", "-Aprotovia.json=AUTO")) {
            Compilation withJson = javac()
                .withProcessors(new ProtoviaProcessor())
                .withOptions(opt)
                .compile(src);

            assertThat(withJson).succeeded();
            assertThat(withJson).generatedSourceFile("demo.UserProtoCodec").isNotNull();
            assertThat(withJson).generatedSourceFile("demo.UserJsonCodec").isNotNull();
            assertEquals(
                expectedJsonReflectConfig("demo.UserJsonCodec"),
                readClassOutput(withJson, jsonMetadataPath("demo.UserJsonCodec")));

            Compilation withoutJson = javac()
                .withClasspath(strippedClasspath)
                .withProcessors(new ProtoviaProcessor())
                .withOptions(opt)
                .compile(src);

            assertThat(withoutJson).succeeded();
            assertThat(withoutJson).generatedSourceFile("demo.UserProtoCodec").isNotNull();
            assertTrue(withoutJson.generatedSourceFile("demo.UserJsonCodec").isEmpty());
            assertTrue(withoutJson.generatedFile(
                StandardLocation.CLASS_OUTPUT, jsonMetadataPath("demo.UserJsonCodec")).isEmpty());
        }

        Compilation mixedCaseFalse = javac()
            .withProcessors(new ProtoviaProcessor())
            .withOptions("-Aprotovia.json=False")
            .compile(src);

        assertThat(mixedCaseFalse).succeeded();
        assertThat(mixedCaseFalse).generatedSourceFile("demo.UserProtoCodec").isNotNull();
        assertTrue(mixedCaseFalse.generatedSourceFile("demo.UserJsonCodec").isEmpty());
        assertTrue(mixedCaseFalse.generatedFile(
            StandardLocation.CLASS_OUTPUT, jsonMetadataPath("demo.UserJsonCodec")).isEmpty());
    }

    @Test
    void invalidOptionFailsOnceEvenWithMultipleMessages() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .withOptions("-Aprotovia.json=maybe")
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
        assertThat(compilation).hadErrorContaining("invalid value for -Aprotovia.json: 'maybe'");
    }

    @Test
    void fooBarSnakeAndCamelCollideWhenJsonEnabledButSucceedWhenDisabled() {
        assertCollisionFailsJsonOnly(
            "fooBar",
            JavaFileObjects.forSourceString(
                "demo.Collision",
                """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                @ProtoMessage
                public class Collision {
                  @ProtoField(number = 1) public String foo_bar;
                  @ProtoField(number = 2) public String fooBar;
                }
                """));
    }

    @Test
    void doubleUnderscoreAndSingleUnderscoreCollideWhenJsonEnabledButSucceedWhenDisabled() {
        assertCollisionFailsJsonOnly(
            "fooBar",
            JavaFileObjects.forSourceString(
                "demo.Collision",
                """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                @ProtoMessage
                public class Collision {
                  @ProtoField(number = 1) public String foo__bar;
                  @ProtoField(number = 2) public String foo_bar;
                }
                """));
    }

    @Test
    void underscoreOnlyNamesCollideOnEmptyJsonNameWhenJsonEnabledButSucceedWhenDisabled() {
        assertCollisionFailsJsonOnly(
            "''",
            JavaFileObjects.forSourceString(
                "demo.Collision",
                """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                @ProtoMessage
                public class Collision {
                  @ProtoField(number = 1, name = "_") public String first;
                  @ProtoField(number = 2, name = "__") public String second;
                }
                """));
    }

    @Test
    void singleDoubleUnderscoreFieldDoesNotCollideWithItself() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .withOptions("-Aprotovia.json=true")
            .compile(JavaFileObjects.forSourceString(
                "demo.Single",
                """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                @ProtoMessage
                public class Single {
                  @ProtoField(number = 1, name = "__") public String value;
                }
                """));

        assertThat(compilation).succeeded();
        assertThat(compilation).generatedSourceFile("demo.SingleJsonCodec").isNotNull();
    }

    @Test
    void regularFieldAndOneofCaseCollideWhenJsonEnabledButSucceedWhenDisabled() {
        assertCollisionFailsJsonOnly(
            "fooBar",
            oneofChoiceSource(),
            oneofCaseASource(),
            oneofCaseBSource(),
            JavaFileObjects.forSourceString(
                "demo.Collision",
                """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.annotation.ProtoOneof;
                @ProtoMessage
                public class Collision {
                  @ProtoField(number = 1) public String fooBar;
                  @ProtoOneof({
                    @ProtoOneof.Case(number = 2, of = CaseA.class, name = "foo_bar")
                  })
                  public Choice choice;
                }
                """));
    }

    @Test
    void oneofCasesCollideWhenJsonEnabledButSucceedWhenDisabled() {
        assertCollisionFailsJsonOnly(
            "caseA",
            oneofChoiceSource(),
            oneofCaseASource(),
            oneofCaseBSource(),
            JavaFileObjects.forSourceString(
                "demo.Collision",
                """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.annotation.ProtoOneof;
                @ProtoMessage
                public class Collision {
                  @ProtoOneof({
                    @ProtoOneof.Case(number = 1, of = CaseA.class, name = "case_a"),
                    @ProtoOneof.Case(number = 2, of = CaseB.class, name = "caseA")
                  })
                  public Choice choice;
                }
                """));
    }

    @Test
    void oneofGroupNameIsNotClaimedInJson() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .withOptions("-Aprotovia.json=true")
            .compile(
                oneofChoiceSource(),
                oneofCaseASource(),
                oneofCaseBSource(),
                JavaFileObjects.forSourceString(
                    "demo.GroupName",
                    """
                    package demo;
                    import io.github.rawvoid.protovia.annotation.ProtoField;
                    import io.github.rawvoid.protovia.annotation.ProtoMessage;
                    import io.github.rawvoid.protovia.annotation.ProtoOneof;
                    @ProtoMessage
                    public class GroupName {
                      @ProtoField(number = 1) public String foo_bar;
                      @ProtoOneof(name = "fooBar", value = {
                        @ProtoOneof.Case(number = 2, of = CaseA.class, name = "alpha")
                      })
                      public Choice choice;
                    }
                    """));

        assertThat(compilation).succeeded();
        assertThat(compilation).generatedSourceFile("demo.GroupNameJsonCodec").isNotNull();
    }

    @Test
    void twoStagePrecompiledUpstreamMessagesValidateAndWireJsonCodecs(@TempDir Path dir) throws IOException {
        Path libSrc = dir.resolve("lib-src");
        Path appSrc = dir.resolve("app-src");
        Path libAddrFile = writeSource(libSrc, "lib/Addr.java", """
            package lib;
            import io.github.rawvoid.protovia.annotation.ProtoField;
            import io.github.rawvoid.protovia.annotation.ProtoMessage;
            @ProtoMessage
            public record Addr(@ProtoField(number = 1) String city) {}
            """);
        Path libOuterFile = writeSource(libSrc, "lib/Outer.java", """
            package lib;
            import io.github.rawvoid.protovia.annotation.ProtoField;
            import io.github.rawvoid.protovia.annotation.ProtoMessage;
            public class Outer {
              @ProtoMessage
              public record Inner(@ProtoField(number = 1) String code) {}
            }
            """);
        Path appWrapperFile = writeSource(appSrc, "app/Wrapper.java", """
            package app;
            import io.github.rawvoid.protovia.annotation.ProtoField;
            import io.github.rawvoid.protovia.annotation.ProtoMessage;
            import lib.Addr;
            import lib.Outer;
            @ProtoMessage
            public class Wrapper {
              @ProtoField(number = 1) public Addr addr;
              @ProtoField(number = 2) public Outer.Inner inner;
            }
            """);

        String baseClasspath = System.getProperty("java.class.path");

        // Stage 1 (JSON disabled)
        Path classesDir1 = dir.resolve("classes-disabled");
        Path sourcesDir1 = dir.resolve("sources-disabled");
        CompileResult stage1Disabled = compileWithSystemJavac(
            baseClasspath, classesDir1, sourcesDir1, List.of("-Aprotovia.json=false"),
            List.of(libAddrFile, libOuterFile));
        assertTrue(stage1Disabled.success(), () -> "stage 1 disabled failed: " + stage1Disabled.errors());
        assertFalse(Files.exists(classesDir1.resolve("lib/AddrJsonCodec.class")));
        assertFalse(Files.exists(classesDir1.resolve("lib/Outer$InnerJsonCodec.class")));

        // Stage 2 against stage 1 without JSON codecs -> fails cleanly
        Path appClassesDisabled = dir.resolve("app-classes-disabled");
        Path appSourcesDisabled = dir.resolve("app-sources-disabled");
        String cpDisabled = classesDir1 + File.pathSeparator + baseClasspath;
        CompileResult stage2Disabled = compileWithSystemJavac(
            cpDisabled, appClassesDisabled, appSourcesDisabled, List.of("-Aprotovia.json=true"),
            List.of(appWrapperFile));
        assertFalse(stage2Disabled.success(), "expected stage 2 to fail when upstream JSON codecs are missing");
        String errors = stage2Disabled.errors();
        assertTrue(errors.contains("AddrJsonCodec"), () -> "missing AddrJsonCodec in: " + errors);
        assertTrue(errors.contains("Outer$InnerJsonCodec"), () -> "missing Outer$InnerJsonCodec in: " + errors);
        assertTrue(errors.contains("-Aprotovia.json=false"), () -> "missing -Aprotovia.json=false hint in: " + errors);
        assertFalse(Files.exists(appSourcesDisabled.resolve("app/WrapperJsonCodec.java")));
        assertFalse(Files.exists(
            appClassesDisabled.resolve(jsonMetadataPath("app.WrapperJsonCodec"))));

        // Stage 1 (JSON enabled)
        Path classesDir2 = dir.resolve("classes-enabled");
        Path sourcesDir2 = dir.resolve("sources-enabled");
        CompileResult stage1Enabled = compileWithSystemJavac(
            baseClasspath, classesDir2, sourcesDir2, List.of("-Aprotovia.json=true"),
            List.of(libAddrFile, libOuterFile));
        assertTrue(stage1Enabled.success(), () -> "stage 1 enabled failed: " + stage1Enabled.errors());
        assertTrue(Files.exists(classesDir2.resolve("lib/AddrJsonCodec.class")));
        assertTrue(Files.exists(classesDir2.resolve("lib/Outer$InnerJsonCodec.class")));

        // Stage 2 against stage 1 with JSON codecs -> succeeds and wires Outer$InnerJsonCodec
        Path appClassesEnabled = dir.resolve("app-classes-enabled");
        Path appSourcesEnabled = dir.resolve("app-sources-enabled");
        String cpEnabled = classesDir2 + File.pathSeparator + baseClasspath;
        CompileResult stage2Enabled = compileWithSystemJavac(
            cpEnabled, appClassesEnabled, appSourcesEnabled, List.of("-Aprotovia.json=true"),
            List.of(appWrapperFile));
        assertTrue(stage2Enabled.success(), () -> "stage 2 enabled failed: " + stage2Enabled.errors());

        Path wrapperJsonCodec = appSourcesEnabled.resolve("app/WrapperJsonCodec.java");
        assertTrue(Files.exists(wrapperJsonCodec));
        String source = Files.readString(wrapperJsonCodec, StandardCharsets.UTF_8);
        assertTrue(source.contains("lib.AddrJsonCodec"), () -> "missing lib.AddrJsonCodec in:\n" + source);
        assertTrue(source.contains("lib.Outer$InnerJsonCodec"),
            () -> "missing lib.Outer$InnerJsonCodec in:\n" + source);
        assertTrue(Files.exists(appClassesEnabled.resolve(jsonMetadataPath("app.WrapperJsonCodec"))));
    }

    @Test
    void twoStagePrecompiledUpstreamMissingJsonCodecDetectedAcrossAllFieldShapes(@TempDir Path dir)
        throws IOException {
        Path libSrc = dir.resolve("lib-src");
        Path appSrc = dir.resolve("app-src");
        Path libAddrFile = writeSource(libSrc, "lib/Addr.java", """
            package lib;
            import io.github.rawvoid.protovia.annotation.ProtoField;
            import io.github.rawvoid.protovia.annotation.ProtoMessage;
            @ProtoMessage
            public record Addr(@ProtoField(number = 1) String city) {}
            """);
        List<Path> appSources = List.of(
            writeSource(appSrc, "app/ListHolder.java", """
                package app;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import java.util.List;
                import lib.Addr;
                @ProtoMessage
                public record ListHolder(@ProtoField(number = 1) List<Addr> addrs) {}
                """),
            writeSource(appSrc, "app/ArrayHolder.java", """
                package app;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import lib.Addr;
                @ProtoMessage
                public record ArrayHolder(@ProtoField(number = 1) Addr[] addrs) {}
                """),
            writeSource(appSrc, "app/MapHolder.java", """
                package app;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import java.util.Map;
                import lib.Addr;
                @ProtoMessage
                public record MapHolder(@ProtoField(number = 1) Map<String, Addr> addrs) {}
                """),
            writeSource(appSrc, "app/OptionalHolder.java", """
                package app;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import java.util.Optional;
                import lib.Addr;
                @ProtoMessage
                public record OptionalHolder(@ProtoField(number = 1) Optional<Addr> addr) {}
                """),
            writeSource(appSrc, "app/OneofSelfHolder.java", """
                package app;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.annotation.ProtoOneof;
                import lib.Addr;
                @ProtoMessage
                public class OneofSelfHolder {
                  @ProtoOneof({
                    @ProtoOneof.Case(number = 1, of = Addr.class)
                  })
                  public Object choice;
                }
                """),
            writeSource(appSrc, "app/WrappedAddr.java", """
                package app;
                import lib.Addr;
                public record WrappedAddr(Addr addr) {}
                """),
            writeSource(appSrc, "app/OneofWrapperHolder.java", """
                package app;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.annotation.ProtoOneof;
                @ProtoMessage
                public class OneofWrapperHolder {
                  @ProtoOneof({
                    @ProtoOneof.Case(number = 1, of = WrappedAddr.class)
                  })
                  public Object choice;
                }
                """),
            writeSource(appSrc, "app/DupHolder.java", """
                package app;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import java.util.List;
                import lib.Addr;
                @ProtoMessage
                public class DupHolder {
                  @ProtoField(number = 1) public Addr first;
                  @ProtoField(number = 2) public Addr second;
                  @ProtoField(number = 3) public List<Addr> more;
                }
                """));
        List<String> holders = List.of(
            "ListHolder",
            "ArrayHolder",
            "MapHolder",
            "OptionalHolder",
            "OneofSelfHolder",
            "OneofWrapperHolder",
            "DupHolder");

        String baseClasspath = System.getProperty("java.class.path");

        // Stage 1 (JSON disabled)
        Path classesDisabled = dir.resolve("classes-disabled");
        Path sourcesDisabled = dir.resolve("sources-disabled");
        CompileResult stage1Disabled = compileWithSystemJavac(
            baseClasspath, classesDisabled, sourcesDisabled, List.of("-Aprotovia.json=false"),
            List.of(libAddrFile));
        assertTrue(stage1Disabled.success(), () -> "stage 1 disabled failed: " + stage1Disabled.errors());
        assertFalse(Files.exists(classesDisabled.resolve("lib/AddrJsonCodec.class")));

        // Stage 2 against stage 1 without JSON codecs -> 1 error per holder (duplicate Addr deduplicated)
        Path appClassesDisabled = dir.resolve("app-classes-disabled");
        Path appSourcesDisabled = dir.resolve("app-sources-disabled");
        String cpDisabled = classesDisabled + File.pathSeparator + baseClasspath;
        CompileResult stage2Disabled = compileWithSystemJavac(
            cpDisabled, appClassesDisabled, appSourcesDisabled, List.of("-Aprotovia.json=true"), appSources);
        assertFalse(stage2Disabled.success(), "expected stage 2 to fail when upstream JSON codecs are missing");
        List<Diagnostic<? extends JavaFileObject>> errorDiags = stage2Disabled.errorDiagnostics();
        assertEquals(holders.size(), errorDiags.size(),
            () -> "expected exactly 1 error per holder (with DupHolder deduplicated), got:\n"
                + stage2Disabled.errors());
        for (String holder : holders) {
            List<Diagnostic<? extends JavaFileObject>> forHolder = errorDiags.stream()
                .filter(d -> d.getSource() != null && d.getSource().getName().endsWith(holder + ".java"))
                .toList();
            assertEquals(1, forHolder.size(),
                () -> "expected 1 error for " + holder + ", got:\n" + stage2Disabled.errors());
            String message = forHolder.getFirst().getMessage(Locale.ROOT);
            assertTrue(message.contains("AddrJsonCodec"), () -> "missing AddrJsonCodec in: " + message);
            assertTrue(message.contains("-Aprotovia.json=false"),
                () -> "missing -Aprotovia.json=false hint in: " + message);
            assertFalse(Files.exists(appSourcesDisabled.resolve("app/" + holder + "JsonCodec.java")));
            assertFalse(Files.exists(appClassesDisabled.resolve(jsonMetadataPath("app." + holder + "JsonCodec"))));
        }

        // Stage 1 (JSON enabled)
        Path classesEnabled = dir.resolve("classes-enabled");
        Path sourcesEnabled = dir.resolve("sources-enabled");
        CompileResult stage1Enabled = compileWithSystemJavac(
            baseClasspath, classesEnabled, sourcesEnabled, List.of("-Aprotovia.json=true"),
            List.of(libAddrFile));
        assertTrue(stage1Enabled.success(), () -> "stage 1 enabled failed: " + stage1Enabled.errors());
        assertTrue(Files.exists(classesEnabled.resolve("lib/AddrJsonCodec.class")));

        // Stage 2 against stage 1 with JSON codecs -> all holders succeed and wire lib.AddrJsonCodec
        Path appClassesEnabled = dir.resolve("app-classes-enabled");
        Path appSourcesEnabled = dir.resolve("app-sources-enabled");
        String cpEnabled = classesEnabled + File.pathSeparator + baseClasspath;
        CompileResult stage2Enabled = compileWithSystemJavac(
            cpEnabled, appClassesEnabled, appSourcesEnabled, List.of("-Aprotovia.json=true"), appSources);
        assertTrue(stage2Enabled.success(), () -> "stage 2 enabled failed: " + stage2Enabled.errors());
        for (String holder : holders) {
            Path jsonCodec = appSourcesEnabled.resolve("app/" + holder + "JsonCodec.java");
            assertTrue(Files.exists(jsonCodec), () -> "missing generated " + jsonCodec);
            String source = Files.readString(jsonCodec, StandardCharsets.UTF_8);
            assertTrue(source.contains("lib.AddrJsonCodec"),
                () -> "missing lib.AddrJsonCodec in " + holder + "JsonCodec:\n" + source);
            assertTrue(Files.exists(appClassesEnabled.resolve(jsonMetadataPath("app." + holder + "JsonCodec"))));
        }
    }

    @Test
    void multiRoundDeferredLombokMessageAndReferencingSiblingGenerateJsonCodecs() {
        // Run ProtoviaProcessor first so demo.Item (final field, Lombok @Value @Builder) defers in round 1
        // while demo.Order emits its codecs referencing demo.ItemJsonCodec (forcing round 2 after Lombok runs).
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor(), lombokProcessor())
            .withOptions("-Aprotovia.json=true")
            .compile(
                JavaFileObjects.forSourceString(
                    "demo.Item",
                    """
                    package demo;
                    import io.github.rawvoid.protovia.annotation.ProtoField;
                    import io.github.rawvoid.protovia.annotation.ProtoMessage;
                    import lombok.Builder;
                    import lombok.Value;
                    @Value
                    @Builder
                    @ProtoMessage
                    public class Item {
                      @ProtoField(number = 1)
                      final String sku;
                    }
                    """),
                JavaFileObjects.forSourceString(
                    "demo.Order",
                    """
                    package demo;
                    import io.github.rawvoid.protovia.annotation.ProtoField;
                    import io.github.rawvoid.protovia.annotation.ProtoMessage;
                    @ProtoMessage
                    public record Order(@ProtoField(number = 1) Item item) {}
                    """));

        assertThat(compilation).succeeded();
        assertThat(compilation).generatedSourceFile("demo.ItemProtoCodec").isNotNull();
        assertThat(compilation).generatedSourceFile("demo.ItemJsonCodec")
            .contentsAsUtf8String()
            .contains("Item.builder()");
        assertThat(compilation).generatedSourceFile("demo.OrderProtoCodec").isNotNull();
        assertThat(compilation).generatedSourceFile("demo.OrderJsonCodec")
            .contentsAsUtf8String()
            .contains("ItemJsonCodec");
        assertEquals(
            expectedJsonReflectConfig("demo.ItemJsonCodec"),
            readClassOutput(compilation, jsonMetadataPath("demo.ItemJsonCodec")));
        assertEquals(
            expectedJsonReflectConfig("demo.OrderJsonCodec"),
            readClassOutput(compilation, jsonMetadataPath("demo.OrderJsonCodec")));
    }

    @Test
    void enumConstantWithDollarOrNonAsciiFailsProtoIdentifierValidation() {
        Compilation dollar = javac()
            .withProcessors(new ProtoviaProcessor())
            .withOptions("-Aprotovia.json=true")
            .compile(JavaFileObjects.forSourceString(
                "demo.DollarEnum",
                """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoEnum;
                import io.github.rawvoid.protovia.annotation.ProtoEnumValue;
                @ProtoEnum
                public enum DollarEnum {
                  @ProtoEnumValue(0) UNKNOWN,
                  @ProtoEnumValue(1) FOO$BAR
                }
                """));

        assertThat(dollar).failed();
        assertThat(dollar).hadErrorContaining("is not a valid proto identifier");

        Compilation nonAscii = javac()
            .withProcessors(new ProtoviaProcessor())
            .withOptions("-Aprotovia.json=true")
            .compile(JavaFileObjects.forSourceString(
                "demo.NonAsciiEnum",
                """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoEnum;
                import io.github.rawvoid.protovia.annotation.ProtoEnumValue;
                @ProtoEnum
                public enum NonAsciiEnum {
                  @ProtoEnumValue(0) UNKNOWN,
                  @ProtoEnumValue(1) CAFÉ
                }
                """));

        assertThat(nonAscii).failed();
        assertThat(nonAscii).hadErrorContaining("is not a valid proto identifier");
    }

    @Test
    void emitsExactJsonReflectConfigForTopLevelNestedAndPackagePrivateMessagesOnly() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .withOptions("-Aprotovia.json=true")
            .compile(
                simpleUserSource(),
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
                    "demo.PkgPrivate",
                    """
                    package demo;
                    import io.github.rawvoid.protovia.annotation.ProtoField;
                    import io.github.rawvoid.protovia.annotation.ProtoMessage;
                    @ProtoMessage
                    class PkgPrivate {
                      @ProtoField(number = 1) String label;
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

        String userPath = jsonMetadataPath("demo.UserJsonCodec");
        String innerPath = jsonMetadataPath("demo.Outer$InnerJsonCodec");
        String pkgPrivatePath = jsonMetadataPath("demo.PkgPrivateJsonCodec");
        String enumPath = jsonMetadataPath("demo.StatusJsonCodec");

        assertEquals(expectedJsonReflectConfig("demo.UserJsonCodec"), readClassOutput(compilation, userPath));
        assertEquals(expectedJsonReflectConfig("demo.Outer$InnerJsonCodec"), readClassOutput(compilation, innerPath));
        assertEquals(expectedJsonReflectConfig("demo.PkgPrivateJsonCodec"), readClassOutput(compilation, pkgPrivatePath));
        assertTrue(compilation.generatedFile(StandardLocation.SOURCE_OUTPUT, userPath).isEmpty());
        assertTrue(compilation.generatedFile(StandardLocation.SOURCE_OUTPUT, innerPath).isEmpty());
        assertTrue(compilation.generatedFile(StandardLocation.SOURCE_OUTPUT, pkgPrivatePath).isEmpty());
        assertTrue(compilation.generatedFile(StandardLocation.CLASS_OUTPUT, enumPath).isEmpty());
    }

    @Test
    void nativeMetadataFalseSuppressesJsonReflectConfigWhileStillEmittingJsonCodec() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .withOptions("-Aprotovia.json=true", "-Aprotovia.nativeMetadata=false")
            .compile(simpleUserSource());

        assertThat(compilation).succeeded();
        assertThat(compilation).generatedSourceFile("demo.UserJsonCodec").isNotNull();
        assertTrue(compilation.generatedFile(
            StandardLocation.CLASS_OUTPUT, jsonMetadataPath("demo.UserJsonCodec")).isEmpty());
    }

    private static void assertCollisionFailsJsonOnly(String expectedFragment, JavaFileObject... sources) {
        Path tempRoot;
        try {
            tempRoot = Files.createTempDirectory("protovia-collision-test");
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
        try {
            Path srcRoot = tempRoot.resolve("src");
            Path classesDir = tempRoot.resolve("classes");
            Path genDir = tempRoot.resolve("gen");
            List<Path> files = new ArrayList<>();
            for (JavaFileObject source : sources) {
                String rel = source.getName();
                if (rel.startsWith("/")) {
                    rel = rel.substring(1);
                }
                files.add(writeSource(srcRoot, rel, source.getCharContent(false).toString()));
            }
            CompileResult withJson = compileWithSystemJavac(
                System.getProperty("java.class.path"),
                classesDir,
                genDir,
                List.of("-Aprotovia.json=true"),
                files);

            assertFalse(withJson.success(), "expected JSON collision failure");
            assertEquals(1, withJson.errorDiagnostics().size(), withJson.errors());
            String errors = withJson.errors();
            assertTrue(errors.contains("collides with"), errors);
            assertTrue(errors.contains(expectedFragment), errors);
            assertFalse(Files.exists(genDir.resolve("demo/CollisionJsonCodec.java")));
            assertFalse(Files.exists(classesDir.resolve(jsonMetadataPath("demo.CollisionJsonCodec"))));
        } catch (IOException e) {
            throw new RuntimeException(e);
        } finally {
            try (var stream = Files.walk(tempRoot)) {
                stream.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
            } catch (IOException ignored) {
                // best-effort temp dir cleanup
            }
        }

        Compilation withoutJson = javac()
            .withProcessors(new ProtoviaProcessor())
            .withOptions("-Aprotovia.json=false")
            .compile(sources);

        assertThat(withoutJson).succeeded();
    }

    private static JavaFileObject simpleUserSource() {
        return JavaFileObjects.forSourceString(
            "demo.User",
            """
            package demo;
            import io.github.rawvoid.protovia.annotation.ProtoField;
            import io.github.rawvoid.protovia.annotation.ProtoMessage;
            @ProtoMessage
            public class User {
              @ProtoField(number = 1) public String name;
            }
            """);
    }

    private static JavaFileObject oneofChoiceSource() {
        return JavaFileObjects.forSourceString(
            "demo.Choice",
            """
            package demo;
            public sealed interface Choice permits CaseA, CaseB {}
            """);
    }

    private static JavaFileObject oneofCaseASource() {
        return JavaFileObjects.forSourceString(
            "demo.CaseA",
            """
            package demo;
            public record CaseA(String value) implements Choice {}
            """);
    }

    private static JavaFileObject oneofCaseBSource() {
        return JavaFileObjects.forSourceString(
            "demo.CaseB",
            """
            package demo;
            public record CaseB(int value) implements Choice {}
            """);
    }

    private static List<File> classpathWithoutProtoviaJson() {
        String raw = System.getProperty("java.class.path");
        List<File> filtered = new ArrayList<>();
        int removed = 0;
        for (String entry : raw.split(File.pathSeparator)) {
            if (entry.isEmpty()) {
                continue;
            }
            File file = new File(entry);
            if (isProtoviaJsonEntry(file)) {
                removed++;
            } else {
                filtered.add(file);
            }
        }
        assertTrue(removed > 0, "expected protovia-json to be present on test classpath before stripping");
        assertFalse(filtered.isEmpty(), "stripped test classpath must not be empty");
        return filtered;
    }

    private static boolean isProtoviaJsonEntry(File file) {
        String path = file.getPath().replace('\\', '/');
        String name = file.getName();
        return path.startsWith("protovia-json/")
            || path.contains("/protovia-json/")
            || name.startsWith("protovia-json-")
            || name.equals("protovia-json");
    }

    private static String jsonMetadataPath(String codecFqcn) {
        return JSON_METADATA_ROOT + codecFqcn.replace('.', '/') + "/reflect-config.json";
    }

    private static String expectedJsonReflectConfig(String codecFqcn) {
        return """
            [
              {
                "condition": {
                  "typeReachable": "io.github.rawvoid.protovia.json.runtime.JsonCodecLookup"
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
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    private static Path writeSource(Path root, String relativePath, String content) throws IOException {
        Path file = root.resolve(relativePath);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content, StandardCharsets.UTF_8);
        return file;
    }

    private static CompileResult compileWithSystemJavac(
        String classpath,
        Path classesDir,
        Path sourcesDir,
        List<String> extraOptions,
        List<Path> sourceFiles) throws IOException {
        Files.createDirectories(classesDir);
        Files.createDirectories(sourcesDir);
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertNotNull(compiler, "system JavaCompiler is required");
        DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
        try (StandardJavaFileManager fileManager =
                 compiler.getStandardFileManager(diagnostics, Locale.ROOT, StandardCharsets.UTF_8)) {
            List<String> options = new ArrayList<>();
            options.add("-cp");
            options.add(classpath);
            options.add("-d");
            options.add(classesDir.toString());
            options.add("-s");
            options.add(sourcesDir.toString());
            options.add("-processor");
            options.add(ProtoviaProcessor.class.getName());
            options.addAll(extraOptions);
            Iterable<? extends JavaFileObject> units = fileManager.getJavaFileObjectsFromPaths(sourceFiles);
            boolean ok = Boolean.TRUE.equals(
                compiler.getTask(null, fileManager, diagnostics, options, null, units).call());
            return new CompileResult(ok, diagnostics.getDiagnostics());
        }
    }

    private static Processor lombokProcessor() {
        try {
            return (Processor) Class.forName("lombok.launch.AnnotationProcessorHider$AnnotationProcessor")
                .getDeclaredConstructor()
                .newInstance();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("failed to instantiate Lombok annotation processor", e);
        }
    }

    private record CompileResult(boolean success, List<Diagnostic<? extends JavaFileObject>> diagnostics) {
        List<Diagnostic<? extends JavaFileObject>> errorDiagnostics() {
            return diagnostics.stream()
                .filter(d -> d.getKind() == Diagnostic.Kind.ERROR)
                .toList();
        }

        String errors() {
            return errorDiagnostics().stream()
                .map(d -> d.getMessage(Locale.ROOT))
                .collect(Collectors.joining("\n"));
        }
    }
}
