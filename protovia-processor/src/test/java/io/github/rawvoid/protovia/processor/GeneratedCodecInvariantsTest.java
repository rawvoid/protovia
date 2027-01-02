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
import io.github.rawvoid.protovia.ProtoCodec;
import io.github.rawvoid.protovia.json.JsonCodec;
import org.junit.jupiter.api.Test;

import javax.tools.JavaFileObject;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.google.testing.compile.CompilationSubject.assertThat;
import static com.google.testing.compile.Compiler.javac;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Aesthetic and symmetry invariant tests across generated {@code *ProtoCodec} and
 * {@code *JsonCodec} source files.
 *
 * @author Rawvoid
 */
class GeneratedCodecInvariantsTest {

    private static final Pattern PRIVATE_METHOD = Pattern.compile(
        "(?m)^\\s*private\\s+(?:static\\s+)?(?:final\\s+)?(?:<[^>]+>\\s+)?[\\w.<>\\[\\], ?]+?\\s+"
            + "([a-zA-Z_$][a-zA-Z0-9_$]*)\\s*\\(");

    @Test
    void generatedWireAndJsonCodecsSatisfyNamingSpiAndNullSafetyInvariants() throws Exception {
        Compilation compilation = javac()
            .withOptions("--release", "21", "-Xlint:unchecked", "-Werror")
            .withProcessors(new ProtoviaProcessor())
            .compile(
                ProcessorTestSupport.uuidAdapter(),
                statusEnumSource(),
                choiceSources()[0],
                choiceSources()[1],
                choiceSources()[2],
                choiceSources()[3],
                nestedSource(),
                richPojoSource(),
                richRecordSource(),
                mediumWidePojoSource(),
                widePojoSource(),
                wideRecordSource());
        assertThat(compilation).succeededWithoutWarnings();

        List<String> models = List.of("Nested", "RichPojo", "RichRecord", "MediumWidePojo", "WidePojo", "WideRecord");
        for (String model : models) {
            String protoSrc = generated(compilation, "demo." + model + "ProtoCodec");
            String jsonSrc = generated(compilation, "demo." + model + "JsonCodec");

            assertAllPrivateMethodsUnderscorePrefixed(
                "demo." + model + "ProtoCodec", protoSrc, !"Nested".equals(model));
            assertNoOverloadedOrUnusedPrivateHelpers("demo." + model + "ProtoCodec", protoSrc);
            assertAllPrivateMethodsUnderscorePrefixed("demo." + model + "JsonCodec", jsonSrc, true);
            assertNoOverloadedOrUnusedPrivateHelpers("demo." + model + "JsonCodec", jsonSrc);

            assertTrue(protoSrc.contains("public static final ProtoCodec<" + model + "> INSTANCE ="),
                model + "ProtoCodec.INSTANCE must be declared as ProtoCodec<" + model + ">");
            assertTrue(jsonSrc.contains("public static final JsonCodec<" + model + "> INSTANCE ="),
                model + "JsonCodec.INSTANCE must be declared as JsonCodec<" + model + ">");

            assertFalse(jsonSrc.contains("private static byte[] _ascii"),
                model + "JsonCodec must delegate ASCII encoding to JsonRuntime.ascii");
            assertFalse(jsonSrc.contains("private static byte[] _utf8"),
                model + "JsonCodec must delegate UTF-8 encoding to JsonRuntime.utf8");
            assertFalse(jsonSrc.contains("private static int _compareUtf8"),
                model + "JsonCodec must delegate UTF-8 comparison to JsonRuntime.UTF8_COMPARATOR");
            assertFalse(jsonSrc.contains("JsonSpi.ascii"),
                model + "JsonCodec must use JsonRuntime.ascii, not JsonSpi.ascii");
            assertFalse(jsonSrc.contains("JsonSpi.utf8"),
                model + "JsonCodec must use JsonRuntime.utf8, not JsonSpi.utf8");
            assertFalse(jsonSrc.contains("JsonSpi.UTF8_COMPARATOR"),
                model + "JsonCodec must use JsonRuntime.UTF8_COMPARATOR, not JsonSpi.UTF8_COMPARATOR");
            assertFalse(jsonSrc.contains("_JsonReadState"),
                model + "JsonCodec must use _ReadState, not _JsonReadState");
            assertFalse(jsonSrc.contains("Objects.requireNonNull"),
                model + "JsonCodec must not emit Objects.requireNonNull inside generated codec");
        }

        for (String mappedModel : List.of("RichPojo", "RichRecord", "MediumWidePojo", "WidePojo", "WideRecord")) {
            String jsonSrc = generated(compilation, "demo." + mappedModel + "JsonCodec");
            assertTrue(jsonSrc.contains("JsonRuntime.UTF8_COMPARATOR"),
                mappedModel + "JsonCodec must use JsonRuntime.UTF8_COMPARATOR for string-keyed maps");
        }

        String mediumWideJsonSrc = generated(compilation, "demo.MediumWidePojoJsonCodec");
        assertTrue(mediumWideJsonSrc.contains("_readFallbackUtf8("),
            "MediumWidePojoJsonCodec must emit _readFallbackUtf8");
        assertTrue(mediumWideJsonSrc.contains("_readFallbackStr("),
            "MediumWidePojoJsonCodec must emit _readFallbackStr");
        assertTrue(mediumWideJsonSrc.contains("_readSlotUtf8("),
            "MediumWidePojoJsonCodec (>24 slots, <=80 units) must emit _readSlotUtf8");
        assertTrue(mediumWideJsonSrc.contains("_readSlotStr("),
            "MediumWidePojoJsonCodec (>24 slots, <=80 units) must emit _readSlotStr");
        assertFalse(mediumWideJsonSrc.contains("_readChunk_0"),
            "MediumWidePojoJsonCodec must not emit _readChunk_0");

        assertTrue(generated(compilation, "demo.WideRecordProtoCodec").contains("class _ReadState"));
        assertTrue(generated(compilation, "demo.WideRecordJsonCodec").contains("class _ReadState"));
        assertFalse(generated(compilation, "demo.WideRecordJsonCodec").contains("_JsonReadState"));

        // Verify the private-method regex detects unprefixed private helpers.
        assertFalse(hasOnlyUnderscorePrefixedPrivateMethods("    private static int badHelper(int x) { return x; }"));
        assertFalse(hasOnlyUnderscorePrefixedPrivateMethods("    private void anotherBad() {}"));
        assertTrue(hasOnlyUnderscorePrefixedPrivateMethods(
            "    private RichPojoProtoCodec() {}\n    private static int _ok() { return 0; }"));

        // Verify public JsonCodec null-check contract still throws NPE via JsonCodecOperations
        // and declared INSTANCE field types are ProtoCodec / JsonCodec (narrowed public contract).
        ClassLoader loader = generatedClassLoader(compilation);
        assertEquals(ProtoCodec.class, loader.loadClass("demo.RichPojoProtoCodec").getField("INSTANCE").getType());
        assertEquals(JsonCodec.class, loader.loadClass("demo.RichPojoJsonCodec").getField("INSTANCE").getType());
        @SuppressWarnings("unchecked")
        JsonCodec<Object> richJsonCodec = (JsonCodec<Object>) loader
            .loadClass("demo.RichPojoJsonCodec").getField("INSTANCE").get(null);
        assertThrows(NullPointerException.class, () -> richJsonCodec.toJson(null));
        assertThrows(NullPointerException.class, () -> richJsonCodec.fromJson(null));
    }

    private static void assertAllPrivateMethodsUnderscorePrefixed(
        String codecName, String source, boolean expectAtLeastOne) {
        Matcher matcher = PRIVATE_METHOD.matcher(source);
        int count = 0;
        while (matcher.find()) {
            String methodName = matcher.group(1);
            assertTrue(methodName.startsWith("_"),
                codecName + " has unprefixed private helper method: " + methodName);
            count++;
        }
        if (expectAtLeastOne) {
            assertTrue(count > 0, codecName + " expected at least one private helper method");
        }
    }

    private static void assertNoOverloadedOrUnusedPrivateHelpers(String codecName, String source) {
        Matcher matcher = PRIVATE_METHOD.matcher(source);
        Set<String> declared = new HashSet<>();
        while (matcher.find()) {
            String methodName = matcher.group(1);
            assertTrue(declared.add(methodName),
                codecName + " declares overloaded private helper method: " + methodName);
            Matcher refs = Pattern.compile("\\b" + Pattern.quote(methodName) + "\\s*\\(").matcher(source);
            int occurrences = 0;
            while (refs.find()) {
                occurrences++;
            }
            assertTrue(occurrences >= 2,
                codecName + " declares unused private helper method: " + methodName);
        }
    }

    private static boolean hasOnlyUnderscorePrefixedPrivateMethods(String source) {
        Matcher matcher = PRIVATE_METHOD.matcher(source);
        while (matcher.find()) {
            if (!matcher.group(1).startsWith("_")) {
                return false;
            }
        }
        return true;
    }

    private static JavaFileObject statusEnumSource() {
        return JavaFileObjects.forSourceString("demo.Status", """
            package demo;
            import io.github.rawvoid.protovia.annotation.ProtoEnum;
            import io.github.rawvoid.protovia.annotation.ProtoEnumValue;
            import io.github.rawvoid.protovia.annotation.ProtoUnrecognized;
            @ProtoEnum
            public enum Status {
              @ProtoEnumValue(0) UNKNOWN,
              @ProtoEnumValue(1) ACTIVE,
              @ProtoUnrecognized UNRECOGNIZED
            }
            """);
    }

    private static JavaFileObject[] choiceSources() {
        return new JavaFileObject[]{
            JavaFileObjects.forSourceString("demo.Choice", """
                package demo;
                public sealed interface Choice permits EmptyCase, TextCase, StatusCase {}
                """),
            JavaFileObjects.forSourceString("demo.EmptyCase", """
                package demo;
                public record EmptyCase() implements Choice {}
                """),
            JavaFileObjects.forSourceString("demo.TextCase", """
                package demo;
                public record TextCase(String text) implements Choice {}
                """),
            JavaFileObjects.forSourceString("demo.StatusCase", """
                package demo;
                public record StatusCase(Status status) implements Choice {}
                """)
        };
    }

    private static JavaFileObject nestedSource() {
        return JavaFileObjects.forSourceString("demo.Nested", """
            package demo;
            import io.github.rawvoid.protovia.annotation.ProtoField;
            import io.github.rawvoid.protovia.annotation.ProtoMessage;
            @ProtoMessage
            public class Nested {
              @ProtoField(number = 1) public String label;
            }
            """);
    }

    private static JavaFileObject richPojoSource() {
        return JavaFileObjects.forSourceString("demo.RichPojo", """
            package demo;
            import io.github.rawvoid.protovia.UnknownFields;
            import io.github.rawvoid.protovia.annotation.ProtoDeterministic;
            import io.github.rawvoid.protovia.annotation.ProtoField;
            import io.github.rawvoid.protovia.annotation.ProtoMessage;
            import io.github.rawvoid.protovia.annotation.ProtoOneof;
            import io.github.rawvoid.protovia.annotation.ProtoUnknown;
            import io.github.rawvoid.protovia.annotation.ProtoUseAdapters;
            import java.util.List;
            import java.util.Map;
            import java.util.UUID;
            @ProtoMessage
            @ProtoUseAdapters(UuidString.class)
            public class RichPojo {
              @ProtoField(number = 1) public int id;
              @ProtoField(number = 2) public String name;
              @ProtoField(number = 3) public Status status;
              @ProtoField(number = 4) public UUID uuid;
              @ProtoField(number = 5) public Nested nested;
              @ProtoField(number = 6) public List<String> tags;
              @ProtoField(number = 7) public List<Integer> nums;
              @ProtoField(number = 8) public int[] arr;
              @ProtoField(number = 9) public Map<String, Integer> scores;
              @ProtoField(number = 10) @ProtoDeterministic public Map<String, String> detMap;
              @ProtoOneof({
                @ProtoOneof.Case(number = 11, of = EmptyCase.class),
                @ProtoOneof.Case(number = 12, of = TextCase.class),
                @ProtoOneof.Case(number = 13, of = StatusCase.class)
              })
              public Choice choice;
              @ProtoUnknown public UnknownFields unknown;
            }
            """);
    }

    private static JavaFileObject richRecordSource() {
        return JavaFileObjects.forSourceString("demo.RichRecord", """
            package demo;
            import io.github.rawvoid.protovia.UnknownFields;
            import io.github.rawvoid.protovia.annotation.ProtoField;
            import io.github.rawvoid.protovia.annotation.ProtoMessage;
            import io.github.rawvoid.protovia.annotation.ProtoUnknown;
            import java.util.List;
            import java.util.Map;
            @ProtoMessage
            public record RichRecord(
                @ProtoField(number = 1) int id,
                @ProtoField(number = 2) Status status,
                @ProtoField(number = 3) List<String> tags,
                @ProtoField(number = 4) List<Integer> nums,
                @ProtoField(number = 5) Map<String, Integer> scores,
                @ProtoUnknown UnknownFields unknown) {}
            """);
    }

    private static JavaFileObject mediumWidePojoSource() {
        StringBuilder sb = new StringBuilder();
        sb.append("package demo;\n");
        sb.append("import io.github.rawvoid.protovia.UnknownFields;\n");
        sb.append("import io.github.rawvoid.protovia.annotation.ProtoField;\n");
        sb.append("import io.github.rawvoid.protovia.annotation.ProtoMessage;\n");
        sb.append("import io.github.rawvoid.protovia.annotation.ProtoOneof;\n");
        sb.append("import io.github.rawvoid.protovia.annotation.ProtoUnknown;\n");
        sb.append("import java.util.List;\n");
        sb.append("import java.util.Map;\n");
        sb.append("@ProtoMessage\npublic class MediumWidePojo {\n");
        sb.append("  @ProtoField(number = 1) public Map<String, Integer> scores;\n");
        sb.append("  @ProtoField(number = 2) public Status status;\n");
        sb.append("  @ProtoField(number = 3) public List<String> tags;\n");
        sb.append("  @ProtoField(number = 4) public List<Integer> nums;\n");
        sb.append("  @ProtoOneof({\n");
        sb.append("    @ProtoOneof.Case(number = 5, of = EmptyCase.class),\n");
        sb.append("    @ProtoOneof.Case(number = 6, of = TextCase.class),\n");
        sb.append("    @ProtoOneof.Case(number = 7, of = StatusCase.class)\n");
        sb.append("  })\n");
        sb.append("  public Choice choice;\n");
        for (int i = 8; i <= 30; i++) {
            sb.append("  @ProtoField(number = ").append(i).append(") public int f").append(i).append(";\n");
        }
        sb.append("  @ProtoUnknown public UnknownFields unknown;\n");
        sb.append("}\n");
        return JavaFileObjects.forSourceString("demo.MediumWidePojo", sb.toString());
    }

    private static JavaFileObject widePojoSource() {
        StringBuilder sb = new StringBuilder();
        sb.append("package demo;\n");
        sb.append("import io.github.rawvoid.protovia.UnknownFields;\n");
        sb.append("import io.github.rawvoid.protovia.annotation.ProtoField;\n");
        sb.append("import io.github.rawvoid.protovia.annotation.ProtoMessage;\n");
        sb.append("import io.github.rawvoid.protovia.annotation.ProtoUnknown;\n");
        sb.append("import java.util.List;\n");
        sb.append("import java.util.Map;\n");
        sb.append("@ProtoMessage\npublic class WidePojo {\n");
        sb.append("  @ProtoField(number = 1) public Map<String, Integer> scores;\n");
        sb.append("  @ProtoField(number = 2) public Status status;\n");
        sb.append("  @ProtoField(number = 3) public List<Integer> nums;\n");
        sb.append("  @ProtoField(number = 4) public int[] arr;\n");
        for (int i = 5; i <= 90; i++) {
            sb.append("  @ProtoField(number = ").append(i).append(") public int f").append(i).append(";\n");
        }
        sb.append("  @ProtoUnknown public UnknownFields unknown;\n");
        sb.append("}\n");
        return JavaFileObjects.forSourceString("demo.WidePojo", sb.toString());
    }

    private static JavaFileObject wideRecordSource() {
        StringBuilder sb = new StringBuilder();
        sb.append("package demo;\n");
        sb.append("import io.github.rawvoid.protovia.UnknownFields;\n");
        sb.append("import io.github.rawvoid.protovia.annotation.ProtoField;\n");
        sb.append("import io.github.rawvoid.protovia.annotation.ProtoMessage;\n");
        sb.append("import io.github.rawvoid.protovia.annotation.ProtoUnknown;\n");
        sb.append("import java.util.List;\n");
        sb.append("import java.util.Map;\n");
        sb.append("@ProtoMessage\npublic record WideRecord(\n");
        sb.append("    @ProtoField(number = 1) Map<String, Integer> scores,\n");
        sb.append("    @ProtoField(number = 2) Status status,\n");
        sb.append("    @ProtoField(number = 3) List<Integer> nums,\n");
        sb.append("    @ProtoField(number = 4) int[] arr,\n");
        for (int i = 5; i <= 90; i++) {
            sb.append("    @ProtoField(number = ").append(i).append(") int f").append(i).append(",\n");
        }
        sb.append("    @ProtoUnknown UnknownFields unknown) {}\n");
        return JavaFileObjects.forSourceString("demo.WideRecord", sb.toString());
    }

    private static String generated(Compilation compilation, String fqcn) throws IOException {
        return compilation.generatedSourceFile(fqcn)
            .orElseThrow(() -> new AssertionError("missing generated source " + fqcn))
            .getCharContent(false)
            .toString();
    }

    private static ClassLoader generatedClassLoader(Compilation compilation) throws IOException {
        Map<String, byte[]> classes = new LinkedHashMap<>();
        for (JavaFileObject file : compilation.generatedFiles()) {
            if (file.getKind() != JavaFileObject.Kind.CLASS) {
                continue;
            }
            String path = file.toUri().getPath();
            int marker = path.indexOf("/CLASS_OUTPUT/");
            String relative = marker >= 0 ? path.substring(marker + "/CLASS_OUTPUT/".length()) : path;
            if (relative.startsWith("/")) {
                relative = relative.substring(1);
            }
            String binaryName = relative.substring(0, relative.length() - ".class".length()).replace('/', '.');
            try (InputStream in = file.openInputStream()) {
                classes.put(binaryName, in.readAllBytes());
            }
        }
        return new ClassLoader(GeneratedCodecInvariantsTest.class.getClassLoader()) {
            @Override
            protected Class<?> findClass(String name) throws ClassNotFoundException {
                byte[] bytes = classes.get(name);
                if (bytes != null) {
                    return defineClass(name, bytes, 0, bytes.length);
                }
                return super.findClass(name);
            }
        };
    }
}
