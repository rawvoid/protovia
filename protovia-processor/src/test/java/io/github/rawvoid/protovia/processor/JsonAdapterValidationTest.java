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
import io.github.rawvoid.protovia.processor.gen.json.JsonBindingResolver;
import io.github.rawvoid.protovia.processor.model.MessageModel;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.annotation.processing.AbstractProcessor;
import javax.annotation.processing.RoundEnvironment;
import javax.lang.model.SourceVersion;
import javax.lang.model.element.Element;
import javax.lang.model.element.TypeElement;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

import static com.google.testing.compile.CompilationSubject.assertThat;
import static com.google.testing.compile.Compiler.javac;
import static io.github.rawvoid.protovia.processor.ProcessorTestSupport.localDateAdapter;
import static io.github.rawvoid.protovia.processor.ProcessorTestSupport.uuidAdapter;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Compile-time validation tests for {@code JsonAdapter}, {@code JsonStringAdapter},
 * {@code @JsonField}, {@code @JsonUseAdapters}, record/POJO/interface placement rules,
 * custom JSON field names and collisions, {@code -Aprotovia.json=false} bypass, and
 * two-stage upstream {@code XxxJsonCodec} checks.
 *
 * @author Rawvoid
 */
class JsonAdapterValidationTest {

    private static final String JSON_METADATA_ROOT =
        "META-INF/native-image/io.github.rawvoid.protovia.json/";

    // ---- 1. Adapter class validation rules ----

    @Test
    void nonPublicAdapterRejected() {
        assertSingleErrorNoJsonCodec(
            "demo.MsgJsonCodec",
            "must be a public top-level or public static nested class",
            localDateAdapter(),
            JavaFileObjects.forSourceString(
                "demo.NonPublicAdapter",
                """
                package demo;
                import io.github.rawvoid.protovia.json.JsonStringAdapter;
                import java.time.LocalDate;
                final class NonPublicAdapter implements JsonStringAdapter<LocalDate> {
                  public static final NonPublicAdapter INSTANCE = new NonPublicAdapter();
                  public String toJsonString(LocalDate value) { return value.toString(); }
                  public LocalDate fromJsonString(String value) { return LocalDate.parse(value); }
                }
                """),
            localDateMsg("@JsonField(adapter = NonPublicAdapter.class)"));
    }

    @Test
    void abstractAndInterfaceAdaptersRejected() {
        assertSingleErrorNoJsonCodec(
            "demo.MsgJsonCodec",
            "must be a concrete class",
            localDateAdapter(),
            JavaFileObjects.forSourceString(
                "demo.AbsAdapter",
                """
                package demo;
                import io.github.rawvoid.protovia.json.JsonStringAdapter;
                import java.time.LocalDate;
                public abstract class AbsAdapter implements JsonStringAdapter<LocalDate> {
                  public static final AbsAdapter INSTANCE = null;
                }
                """),
            localDateMsg("@JsonField(adapter = AbsAdapter.class)"));

        assertSingleErrorNoJsonCodec(
            "demo.MsgJsonCodec",
            "must be a concrete class",
            localDateAdapter(),
            JavaFileObjects.forSourceString(
                "demo.IfaceAdapter",
                """
                package demo;
                import io.github.rawvoid.protovia.json.JsonStringAdapter;
                import java.time.LocalDate;
                public interface IfaceAdapter extends JsonStringAdapter<LocalDate> {
                  IfaceAdapter INSTANCE = null;
                }
                """),
            localDateMsg("@JsonField(adapter = IfaceAdapter.class)"));
    }

    @Test
    void genericAdapterRejected() {
        assertFailedNoJsonCodec(
            "demo.MsgJsonCodec",
            true,
            List.of("incompatible types", "demo.Bad"),
            localDateAdapter(),
            JavaFileObjects.forSourceString(
                "demo.Bad",
                """
                package demo;
                import io.github.rawvoid.protovia.json.JsonStringAdapter;
                import java.time.LocalDate;
                public final class Bad<U> implements JsonStringAdapter<LocalDate> {
                  public static final Bad<?> INSTANCE = new Bad<>();
                  public String toJsonString(LocalDate value) { return value.toString(); }
                  public LocalDate fromJsonString(String value) { return LocalDate.parse(value); }
                }
                """),
            localDateMsg("@JsonField(adapter = Bad.class)"));
    }

    @Test
    void invalidInstanceFieldAdaptersRejected() {
        record Case(String name, String fieldDecl) {
        }
        List<Case> cases = List.of(
            new Case("MissingInstance", ""),
            new Case("NonStaticInstance", "public final NonStaticInstance INSTANCE = null;"),
            new Case("NonFinalInstance", "public static NonFinalInstance INSTANCE = new NonFinalInstance();"),
            new Case("WrongTypeInstance", "public static final String INSTANCE = \"nope\";"),
            new Case("NonPublicInstance", "static final NonPublicInstance INSTANCE = new NonPublicInstance();"));

        for (Case c : cases) {
            assertSingleErrorNoJsonCodec(
                "demo.MsgJsonCodec",
                "must declare a public static final INSTANCE field assignable to " + c.name(),
                localDateAdapter(),
                JavaFileObjects.forSourceString(
                    "demo." + c.name(),
                    """
                    package demo;
                    import io.github.rawvoid.protovia.json.JsonStringAdapter;
                    import java.time.LocalDate;
                    public final class %s implements JsonStringAdapter<LocalDate> {
                      %s
                      public String toJsonString(LocalDate value) { return value.toString(); }
                      public LocalDate fromJsonString(String value) { return LocalDate.parse(value); }
                    }
                    """.formatted(c.name(), c.fieldDecl())),
                localDateMsg("@JsonField(adapter = " + c.name() + ".class)"));
        }
    }

    @Test
    void nonPublicInstanceSubtypeAdapterRejected() {
        assertSingleErrorNoJsonCodec(
            "demo.MsgJsonCodec",
            "JSON adapter MyAdapter INSTANCE field type Impl must be a public top-level or public static nested class",
            localDateAdapter(),
            JavaFileObjects.forSourceString(
                "demo.MyAdapter",
                """
                package demo;
                import io.github.rawvoid.protovia.json.JsonStringAdapter;
                import java.time.LocalDate;
                public class MyAdapter implements JsonStringAdapter<LocalDate> {
                  static final class Impl extends MyAdapter {}
                  public static final Impl INSTANCE = new Impl();
                  public String toJsonString(LocalDate value) { return value.toString(); }
                  public LocalDate fromJsonString(String value) { return LocalDate.parse(value); }
                }
                """),
            localDateMsg("@JsonField(adapter = MyAdapter.class)"));
    }

    @Test
    void rawAndParameterizedInstanceSubtypeAdapters() {
        assertSingleErrorNoJsonCodec(
            "demo.MsgJsonCodec",
            "JSON adapter RawSubAdapter INSTANCE field type cannot be a raw generic type: Sub",
            localDateAdapter(),
            JavaFileObjects.forSourceString(
                "demo.RawSubAdapter",
                """
                package demo;
                import io.github.rawvoid.protovia.json.JsonStringAdapter;
                import java.time.LocalDate;
                public class RawSubAdapter implements JsonStringAdapter<LocalDate> {
                  public static final class Sub<X> extends RawSubAdapter {}
                  public static final Sub INSTANCE = new Sub();
                  public String toJsonString(LocalDate value) { return value.toString(); }
                  public LocalDate fromJsonString(String value) { return LocalDate.parse(value); }
                }
                """),
            localDateMsg("@JsonField(adapter = RawSubAdapter.class)"));

        Compilation accepted = compileJson(
            localDateAdapter(),
            JavaFileObjects.forSourceString(
                "demo.ParamSubAdapter",
                """
                package demo;
                import io.github.rawvoid.protovia.json.JsonStringAdapter;
                import java.time.LocalDate;
                public class ParamSubAdapter implements JsonStringAdapter<LocalDate> {
                  public static final class Sub<X> extends ParamSubAdapter {}
                  public static final Sub<String> INSTANCE = new Sub<>();
                  public String toJsonString(LocalDate value) { return value.toString(); }
                  public LocalDate fromJsonString(String value) { return LocalDate.parse(value); }
                }
                """),
            localDateMsg("@JsonField(adapter = ParamSubAdapter.class)"));

        assertThat(accepted).succeeded();
        assertThat(accepted).generatedSourceFile("demo.MsgJsonCodec")
            .contentsAsUtf8String()
            .contains("ParamSubAdapter.INSTANCE");
    }

    @Test
    void publicAdapterInsidePackagePrivateEnclosingClassRejected() {
        assertSingleErrorNoJsonCodec(
            "demo.MsgJsonCodec",
            "must be a public top-level or public static nested class",
            localDateAdapter(),
            JavaFileObjects.forSourceString(
                "demo.PkgOuter",
                """
                package demo;
                import io.github.rawvoid.protovia.json.JsonStringAdapter;
                import java.time.LocalDate;
                class PkgOuter {
                  public static final class InnerAdapter implements JsonStringAdapter<LocalDate> {
                    public static final InnerAdapter INSTANCE = new InnerAdapter();
                    public String toJsonString(LocalDate value) { return value.toString(); }
                    public LocalDate fromJsonString(String value) { return LocalDate.parse(value); }
                  }
                }
                """),
            localDateMsg("@JsonField(adapter = PkgOuter.InnerAdapter.class)"));
    }

    @Test
    void enumAndRecordAdaptersRejected() {
        assertSingleErrorNoJsonCodec(
            "demo.MsgJsonCodec",
            "JSON adapter EnumAdapter must be a concrete class",
            localDateAdapter(),
            JavaFileObjects.forSourceString(
                "demo.EnumAdapter",
                """
                package demo;
                import io.github.rawvoid.protovia.json.JsonStringAdapter;
                import java.time.LocalDate;
                public enum EnumAdapter implements JsonStringAdapter<LocalDate> {
                  INSTANCE;
                  public String toJsonString(LocalDate value) { return value.toString(); }
                  public LocalDate fromJsonString(String value) { return LocalDate.parse(value); }
                }
                """),
            localDateMsg("@JsonField(adapter = EnumAdapter.class)"));

        assertSingleErrorNoJsonCodec(
            "demo.MsgJsonCodec",
            "JSON adapter RecordAdapter must be a concrete class",
            localDateAdapter(),
            JavaFileObjects.forSourceString(
                "demo.RecordAdapter",
                """
                package demo;
                import io.github.rawvoid.protovia.json.JsonStringAdapter;
                import java.time.LocalDate;
                public record RecordAdapter() implements JsonStringAdapter<LocalDate> {
                  public static final RecordAdapter INSTANCE = new RecordAdapter();
                  public String toJsonString(LocalDate value) { return value.toString(); }
                  public LocalDate fromJsonString(String value) { return LocalDate.parse(value); }
                }
                """),
            localDateMsg("@JsonField(adapter = RecordAdapter.class)"));
    }

    @Test
    void inheritedInstanceFieldAdapterRejected() {
        assertSingleErrorNoJsonCodec(
            "demo.MsgJsonCodec",
            "JSON adapter SubAdapter must declare a public static final INSTANCE field assignable to SubAdapter",
            localDateAdapter(),
            JavaFileObjects.forSourceString(
                "demo.BaseAdapter",
                """
                package demo;
                import io.github.rawvoid.protovia.json.JsonStringAdapter;
                import java.time.LocalDate;
                public class BaseAdapter implements JsonStringAdapter<LocalDate> {
                  public static final SubAdapter INSTANCE = new SubAdapter();
                  public String toJsonString(LocalDate value) { return value.toString(); }
                  public LocalDate fromJsonString(String value) { return LocalDate.parse(value); }
                }
                """),
            JavaFileObjects.forSourceString(
                "demo.SubAdapter",
                """
                package demo;
                public final class SubAdapter extends BaseAdapter {}
                """),
            localDateMsg("@JsonField(adapter = SubAdapter.class)"));
    }

    @Test
    void unnamedPackageAdapterRejected() {
        // JLS 7.4.2 forbids named packages from referencing unnamed-package types, and
        // SchemaParser rejects unnamed-package @ProtoMessage before JsonBindingResolver runs.
        // Invoke JsonBindingResolver directly on an unnamed-package holder to verify the guard.
        Compilation compilation = javac()
            .withProcessors(new UnnamedAdapterCheckProcessor())
            .withOptions("-Aprotovia.json=true")
            .compile(
                JavaFileObjects.forSourceString(
                    "UnnamedAdapter",
                    """
                    import io.github.rawvoid.protovia.json.JsonStringAdapter;
                    public final class UnnamedAdapter implements JsonStringAdapter<String> {
                      public static final UnnamedAdapter INSTANCE = new UnnamedAdapter();
                      public String toJsonString(String value) { return value; }
                      public String fromJsonString(String value) { return value; }
                    }
                    """),
                JavaFileObjects.forSourceString(
                    "UnnamedHolder",
                    """
                    import io.github.rawvoid.protovia.json.annotation.JsonUseAdapters;
                    @JsonUseAdapters(UnnamedAdapter.class)
                    public class UnnamedHolder {}
                    """));

        assertThat(compilation).failed();
        assertThat(compilation).hadErrorCount(1);
        assertThat(compilation).hadErrorContaining("cannot be in the unnamed package");
    }

    @Test
    void nonStaticInnerAdapterRejected() {
        assertSingleErrorNoJsonCodec(
            "demo.MsgJsonCodec",
            "must be a public top-level or public static nested class",
            JavaFileObjects.forSourceString(
                "demo.Outer",
                """
                package demo;
                import io.github.rawvoid.protovia.json.JsonStringAdapter;
                public class Outer {
                  public final class InnerAdapter implements JsonStringAdapter<String> {
                    public static final InnerAdapter INSTANCE = null;
                    public String toJsonString(String value) { return value; }
                    public String fromJsonString(String value) { return value; }
                  }
                }
                """),
            JavaFileObjects.forSourceString(
                "demo.Msg",
                """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.json.annotation.JsonField;
                @ProtoMessage
                public class Msg {
                  @ProtoField(number = 1)
                  @JsonField(adapter = Outer.InnerAdapter.class)
                  public String value;
                }
                """));
    }

    @Test
    void rawAndParameterizedTargetAdaptersRejected() {
        JavaFileObject box = JavaFileObjects.forSourceString(
            "demo.Box",
            """
            package demo;
            public class Box<E> {
              public E value;
            }
            """);

        assertSingleErrorNoJsonCodec(
            "demo.MsgJsonCodec",
            "cannot be a raw generic type: Box",
            box,
            jsonObjectAdapterSource("RawBoxAdapter", "Box"),
            useAdaptersMsg("RawBoxAdapter.class"));

        assertSingleErrorNoJsonCodec(
            "demo.MsgJsonCodec",
            "cannot be parameterized",
            box,
            jsonObjectAdapterSource("ParamBoxAdapter", "Box<String>"),
            useAdaptersMsg("ParamBoxAdapter.class"));
    }

    @Test
    void nestedParameterizedTargetAdapterRejected() {
        assertSingleErrorNoJsonCodec(
            "demo.MsgJsonCodec",
            "cannot be parameterized or raw generic",
            JavaFileObjects.forSourceString(
                "demo.Outer",
                """
                package demo;
                public class Outer<T> {
                  public class Inner {}
                }
                """),
            jsonObjectAdapterSource("NestedParamAdapter", "Outer<String>.Inner"),
            useAdaptersMsg("NestedParamAdapter.class"));
    }

    @Test
    void useAdaptersUnsetAndUnresolvableRejected() {
        assertSingleErrorNoJsonCodec(
            "demo.MsgJsonCodec",
            "must be a concrete class implementing JsonAdapter, not Unset",
            JavaFileObjects.forSourceString(
                "demo.Msg",
                """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.json.JsonAdapter;
                import io.github.rawvoid.protovia.json.annotation.JsonUseAdapters;
                @ProtoMessage
                @JsonUseAdapters(JsonAdapter.Unset.class)
                public class Msg {
                  @ProtoField(number = 1)
                  public String name;
                }
                """));

        assertFailedNoJsonCodec(
            "demo.MsgJsonCodec",
            false,
            List.of("JSON adapter <error> cannot be resolved", "DoesNotExist"),
            useAdaptersMsg("DoesNotExist.class"));
    }

    @Test
    void containerTargetAdaptersRejected() {
        JavaFileObject stringList = JavaFileObjects.forSourceString(
            "demo.StringList",
            """
            package demo;
            import java.util.ArrayList;
            public class StringList extends ArrayList<String> {}
            """);
        JavaFileObject stringSet = JavaFileObjects.forSourceString(
            "demo.StringSet",
            """
            package demo;
            import java.util.HashSet;
            public class StringSet extends HashSet<String> {}
            """);
        JavaFileObject stringMap = JavaFileObjects.forSourceString(
            "demo.StringMap",
            """
            package demo;
            import java.util.HashMap;
            public class StringMap extends HashMap<String, String> {}
            """);

        for (String[] pair : new String[][]{
            {"StringListAdapter", "StringList", "cannot target container type StringList"},
            {"StringSetAdapter", "StringSet", "cannot target container type StringSet"},
            {"StringMapAdapter", "StringMap", "cannot target container type StringMap"},
            {"RawListAdapter", "java.util.List", "cannot be a raw generic type: List"},
            {"ParamListAdapter", "java.util.List<String>", "cannot be parameterized"},
            {"RawSetAdapter", "java.util.Set", "cannot be a raw generic type: Set"},
            {"ParamMapAdapter", "java.util.Map<String, String>", "cannot be parameterized"},
            {"RawOptionalAdapter", "java.util.Optional", "cannot be a raw generic type: Optional"},
            {"ParamOptionalAdapter", "java.util.Optional<String>", "cannot be parameterized"}
        }) {
            assertSingleErrorNoJsonCodec(
                "demo.MsgJsonCodec",
                pair[2],
                stringList,
                stringSet,
                stringMap,
                jsonObjectAdapterSource(pair[0], pair[1]),
                useAdaptersMsg(pair[0] + ".class"));
        }
    }

    @Test
    void nonByteArrayTargetAdaptersRejected() {
        for (String[] pair : new String[][]{
            {"IntArrayAdapter", "int[]", "array target type int[] is not supported; only byte[] is allowed"},
            {"StringArrayAdapter", "String[]", "array target type String[] is not supported; only byte[] is allowed"},
            {"Byte2DArrayAdapter", "byte[][]", "array target type byte[][] is not supported; only byte[] is allowed"}
        }) {
            assertSingleErrorNoJsonCodec(
                "demo.MsgJsonCodec",
                pair[2],
                jsonObjectAdapterSource(pair[0], pair[1]),
                useAdaptersMsg(pair[0] + ".class"));
        }
    }

    @Test
    void voidTargetAdapterRejected() {
        assertSingleErrorNoJsonCodec(
            "demo.MsgJsonCodec",
            "target type cannot be Void",
            jsonObjectAdapterSource("VoidAdapter", "Void"),
            useAdaptersMsg("VoidAdapter.class"));
    }

    @Test
    void wrongSentinelAdaptersRejected() {
        assertFailedNoJsonCodec(
            "demo.MsgJsonCodec",
            false,
            List.of("Unset"),
            JavaFileObjects.forSourceString(
                "demo.Msg",
                """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.json.JsonAdapter;
                import io.github.rawvoid.protovia.json.annotation.JsonField;
                import java.util.Map;
                @ProtoMessage
                public class Msg {
                  @ProtoField(number = 1)
                  @JsonField(keyAdapter = JsonAdapter.Unset.class)
                  public Map<String, String> entries;
                }
                """));

        assertSingleErrorNoJsonCodec(
            "demo.MsgJsonCodec",
            "must be a concrete class implementing JsonAdapter, not Unset",
            JavaFileObjects.forSourceString(
                "demo.Msg",
                """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.json.JsonStringAdapter;
                import io.github.rawvoid.protovia.json.annotation.JsonField;
                @ProtoMessage
                public class Msg {
                  @ProtoField(number = 1)
                  @JsonField(adapter = JsonStringAdapter.Unset.class)
                  public String value;
                }
                """));

        assertSingleErrorNoJsonCodec(
            "demo.MsgJsonCodec",
            "must be a concrete class implementing JsonAdapter, not Unset",
            JavaFileObjects.forSourceString(
                "demo.Msg",
                """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.json.JsonStringAdapter;
                import io.github.rawvoid.protovia.json.annotation.JsonField;
                import java.util.Map;
                @ProtoMessage
                public class Msg {
                  @ProtoField(number = 1)
                  @JsonField(valueAdapter = JsonStringAdapter.Unset.class)
                  public Map<String, String> entries;
                }
                """));
    }

    @Test
    void unresolvableAdapterDoesNotFallThroughToUseAdapters() {
        assertFailedNoJsonCodec(
            "demo.MsgJsonCodec",
            false,
            List.of("@JsonField.adapter", "cannot be resolved", "DoesNotExist"),
            localDateAdapter(),
            localDateJsonAdapter("LocalDateIso"),
            JavaFileObjects.forSourceString(
                "demo.Msg",
                """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.json.annotation.JsonField;
                import io.github.rawvoid.protovia.json.annotation.JsonUseAdapters;
                import java.time.LocalDate;
                @ProtoMessage
                @JsonUseAdapters(LocalDateIso.class)
                public class Msg {
                  @ProtoField(number = 1, adapter = LocalDateEpochDay.class)
                  @JsonField(adapter = DoesNotExist.class)
                  public LocalDate date;
                }
                """));
    }

    @Test
    void wrongTargetTypeAdapterRejected() {
        assertSingleErrorNoJsonCodec(
            "demo.MsgJsonCodec",
            "JSON adapter LocalDateIso handles LocalDate, not String",
            localDateJsonAdapter("LocalDateIso"),
            JavaFileObjects.forSourceString(
                "demo.Msg",
                """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.json.annotation.JsonField;
                @ProtoMessage
                public class Msg {
                  @ProtoField(number = 1)
                  @JsonField(adapter = LocalDateIso.class)
                  public String value;
                }
                """));
    }

    // ---- 2. Record placement rules (including JDK-8267996) ----

    @Test
    void recordComponentWithProtoFieldAndJsonFieldSucceeds() {
        Compilation compilation = compileJson(
            JavaFileObjects.forSourceString(
                "demo.RecComp",
                """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.json.annotation.JsonField;
                @ProtoMessage
                public record RecComp(
                    @ProtoField(number = 1) @JsonField(name = "user_name") String name) {}
                """));

        assertThat(compilation).succeeded();
        assertThat(compilation)
            .generatedSourceFile("demo.RecCompJsonCodec")
            .contentsAsUtf8String()
            .contains("user_name");
    }

    @Test
    void explicitRecordAccessorWithProtoFieldAndJsonFieldSucceeds() {
        Compilation compilation = compileJson(
            JavaFileObjects.forSourceString(
                "demo.RecAccessor",
                """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.json.annotation.JsonField;
                @ProtoMessage
                public record RecAccessor(String name) {
                  @ProtoField(number = 1)
                  @JsonField(name = "user_name")
                  public String name() { return name; }
                }
                """));

        assertThat(compilation).succeeded();
        assertThat(compilation)
            .generatedSourceFile("demo.RecAccessorJsonCodec")
            .contentsAsUtf8String()
            .contains("user_name");
    }

    @Test
    void duplicateJsonFieldOnRecordComponentAndExplicitAccessorFails() {
        // Identical annotations + @Override on explicit accessor exercises the JDK-8267996 branch.
        assertSingleErrorNoJsonCodec(
            "demo.RecDupJsonCodec",
            "duplicate @JsonField on record component and accessor 'name'",
            JavaFileObjects.forSourceString(
                "demo.Named",
                """
                package demo;
                public interface Named {
                  String name();
                }
                """),
            JavaFileObjects.forSourceString(
                "demo.RecDup",
                """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.json.annotation.JsonField;
                @ProtoMessage
                public record RecDup(
                    @ProtoField(number = 1) @JsonField(name = "user_name") String name) implements Named {
                  @Override
                  @ProtoField(number = 1)
                  @JsonField(name = "user_name")
                  public String name() { return name; }
                }
                """));

        assertSingleErrorNoJsonCodec(
            "demo.RecDupJsonCodec",
            "duplicate @JsonField on record component and accessor 'name'",
            JavaFileObjects.forSourceString(
                "demo.RecDup",
                """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.json.annotation.JsonField;
                @ProtoMessage
                public record RecDup(
                    @ProtoField(number = 1) @JsonField(name = "comp_name") String name) {
                  @JsonField(name = "acc_name")
                  public String name() { return name; }
                }
                """));
    }

    @Test
    void recordWithPropagatedAnnotationsCompilesCleanly() {
        Compilation compilation = compileJson(
            JavaFileObjects.forSourceString(
                "demo.NotNull",
                """
                package demo;
                import java.lang.annotation.ElementType;
                import java.lang.annotation.Target;
                @Target({ElementType.FIELD, ElementType.METHOD, ElementType.PARAMETER})
                public @interface NotNull {}
                """),
            JavaFileObjects.forSourceString(
                "demo.MethodTag",
                """
                package demo;
                import java.lang.annotation.ElementType;
                import java.lang.annotation.Target;
                @Target(ElementType.METHOD)
                public @interface MethodTag {}
                """),
            JavaFileObjects.forSourceString(
                "demo.RecAnns",
                """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.json.annotation.JsonField;
                @ProtoMessage
                public record RecAnns(
                    @Deprecated @NotNull @MethodTag @ProtoField(number = 1) @JsonField(name = "first") String first,
                    @Deprecated(since = "1.0", forRemoval = true) @NotNull @MethodTag @ProtoField(number = 2) @JsonField(name = "second") String second) {}
                """));

        assertThat(compilation).succeeded();
        assertThat(compilation).generatedSourceFile("demo.RecAnnsJsonCodec")
            .contentsAsUtf8String()
            .contains("first");
        assertThat(compilation).generatedSourceFile("demo.RecAnnsJsonCodec")
            .contentsAsUtf8String()
            .contains("second");
    }

    @Test
    void duplicateJsonFieldOnExplicitRecordAccessorWithDifferingProtoFieldOrDeprecatedOnlyOnAccessorFails() {
        assertSingleErrorNoJsonCodec(
            "demo.RecDiffProtoJsonCodec",
            "duplicate @JsonField on record component and accessor 'name'",
            JavaFileObjects.forSourceString(
                "demo.RecDiffProto",
                """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.json.annotation.JsonField;
                @ProtoMessage
                public record RecDiffProto(
                    @ProtoField(number = 1, name = "a") @JsonField(name = "x") String name) {
                  @ProtoField(number = 1, name = "b")
                  @JsonField(name = "x")
                  public String name() { return name; }
                }
                """));

        assertSingleErrorNoJsonCodec(
            "demo.RecDeprecatedAccJsonCodec",
            "duplicate @JsonField on record component and accessor 'name'",
            JavaFileObjects.forSourceString(
                "demo.RecDeprecatedAcc",
                """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.json.annotation.JsonField;
                @ProtoMessage
                public record RecDeprecatedAcc(
                    @ProtoField(number = 1) @JsonField(name = "x") String name) {
                  @Deprecated
                  @ProtoField(number = 1)
                  @JsonField(name = "x")
                  public String name() { return name; }
                }
                """));
    }

    @Test
    void jsonFieldOnRecordComponentWithOneofOrUnknownFails() {
        assertSingleErrorNoJsonCodec(
            "demo.RecOneofJsonCodec",
            "@JsonField requires @ProtoField on the same member",
            oneofChoiceSource(),
            oneofCaseASource(),
            oneofCaseBSource(),
            JavaFileObjects.forSourceString(
                "demo.RecOneof",
                """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.annotation.ProtoOneof;
                import io.github.rawvoid.protovia.json.annotation.JsonField;
                @ProtoMessage
                public record RecOneof(
                    @ProtoOneof({
                      @ProtoOneof.Case(number = 1, of = CaseA.class),
                      @ProtoOneof.Case(number = 2, of = CaseB.class)
                    })
                    @JsonField(name = "c")
                    Choice choice) {}
                """));

        assertSingleErrorNoJsonCodec(
            "demo.RecUnknownJsonCodec",
            "@JsonField requires @ProtoField on the same member",
            JavaFileObjects.forSourceString(
                "demo.RecUnknown",
                """
                package demo;
                import io.github.rawvoid.protovia.UnknownFields;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.annotation.ProtoUnknown;
                import io.github.rawvoid.protovia.json.annotation.JsonField;
                @ProtoMessage
                public record RecUnknown(
                    @ProtoField(number = 1) String name,
                    @ProtoUnknown @JsonField(name = "u") UnknownFields unknown) {}
                """));
    }

    @Test
    void orphanJsonFieldOnRecordMembersFails() {
        assertFailedNoJsonCodec(
            "demo.RecJsonCodec",
            false,
            List.of("@JsonField requires @ProtoField on the same member"),
            JavaFileObjects.forSourceString(
                "demo.Rec",
                """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.json.annotation.JsonField;
                @ProtoMessage
                public record Rec(
                    @ProtoField(number = 1) int id,
                    @JsonField(name = "x") String extra) {}
                """));

        assertSingleErrorNoJsonCodec(
            "demo.RecJsonCodec",
            "@JsonField requires @ProtoField on the same member",
            JavaFileObjects.forSourceString(
                "demo.Rec",
                """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.json.annotation.JsonField;
                @ProtoMessage
                public record Rec(@ProtoField(number = 1) int id) {
                  @JsonField(name = "s")
                  public static final String TAG = "v1";
                }
                """));

        assertSingleErrorNoJsonCodec(
            "demo.RecJsonCodec",
            "@JsonField requires @ProtoField on the same member",
            JavaFileObjects.forSourceString(
                "demo.Rec",
                """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.json.annotation.JsonField;
                @ProtoMessage
                public record Rec(@ProtoField(number = 1) int id) {
                  @JsonField(name = "h")
                  public String helper() { return ""; }
                }
                """));
    }

    // ---- 3. POJO / mixin / interface placement rules ----

    @Test
    void orphanJsonFieldOnPojoFieldAndGetterFails() {
        assertSingleErrorNoJsonCodec(
            "demo.PojoJsonCodec",
            "@JsonField requires @ProtoField on the same member",
            JavaFileObjects.forSourceString(
                "demo.Pojo",
                """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.json.annotation.JsonField;
                @ProtoMessage
                public class Pojo {
                  @ProtoField(number = 1) public int id;
                  @JsonField(name = "x") public String extra;
                }
                """));

        assertSingleErrorNoJsonCodec(
            "demo.PojoJsonCodec",
            "@JsonField requires @ProtoField on the same member",
            JavaFileObjects.forSourceString(
                "demo.Pojo",
                """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.json.annotation.JsonField;
                @ProtoMessage
                public class Pojo {
                  @ProtoField(number = 1) public int id;
                  @JsonField(name = "x") public String getExtra() { return ""; }
                }
                """));
    }

    @Test
    void jsonFieldOnOneofAndUnknownFails() {
        assertSingleErrorNoJsonCodec(
            "demo.MsgJsonCodec",
            "@JsonField requires @ProtoField on the same member",
            oneofChoiceSource(),
            oneofCaseASource(),
            oneofCaseBSource(),
            JavaFileObjects.forSourceString(
                "demo.Msg",
                """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.annotation.ProtoOneof;
                import io.github.rawvoid.protovia.json.annotation.JsonField;
                @ProtoMessage
                public class Msg {
                  @ProtoOneof({
                    @ProtoOneof.Case(number = 1, of = CaseA.class),
                    @ProtoOneof.Case(number = 2, of = CaseB.class)
                  })
                  @JsonField(name = "c")
                  public Choice choice;
                }
                """));

        assertSingleErrorNoJsonCodec(
            "demo.MsgJsonCodec",
            "@JsonField requires @ProtoField on the same member",
            JavaFileObjects.forSourceString(
                "demo.Msg",
                """
                package demo;
                import io.github.rawvoid.protovia.UnknownFields;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.annotation.ProtoUnknown;
                import io.github.rawvoid.protovia.json.annotation.JsonField;
                @ProtoMessage
                public class Msg {
                  @ProtoField(number = 1) public String name;
                  @ProtoUnknown
                  @JsonField(name = "u")
                  public UnknownFields unknown;
                }
                """));
    }

    @Test
    void pojoFieldVsGetterMismatchFails() {
        assertSingleErrorNoJsonCodec(
            "demo.PojoJsonCodec",
            "@JsonField requires @ProtoField on the same member",
            JavaFileObjects.forSourceString(
                "demo.Pojo",
                """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.json.annotation.JsonField;
                @ProtoMessage
                public class Pojo {
                  @ProtoField(number = 1) public String name;
                  @JsonField(name = "n") public String getName() { return name; }
                  public void setName(String name) { this.name = name; }
                }
                """));

        assertSingleErrorNoJsonCodec(
            "demo.PojoJsonCodec",
            "@JsonField requires @ProtoField on the same member",
            JavaFileObjects.forSourceString(
                "demo.Pojo",
                """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.json.annotation.JsonField;
                @ProtoMessage
                public class Pojo {
                  @JsonField(name = "n") private String name;
                  @ProtoField(number = 1) public String getName() { return name; }
                  public void setName(String name) { this.name = name; }
                }
                """));
    }

    @Test
    void validAndOrphanJsonFieldOnMixinSuperclass() {
        Compilation valid = compileJson(
            JavaFileObjects.forSourceString(
                "demo.Base",
                """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.json.annotation.JsonField;
                public abstract class Base {
                  @ProtoField(number = 1)
                  @JsonField(name = "base_name")
                  public String name;
                }
                """),
            JavaFileObjects.forSourceString(
                "demo.Leaf",
                """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                @ProtoMessage
                public class Leaf extends Base {}
                """));

        assertThat(valid).succeeded();
        assertThat(valid).generatedSourceFile("demo.LeafJsonCodec")
            .contentsAsUtf8String()
            .contains("base_name");

        assertSingleErrorNoJsonCodec(
            "demo.LeafJsonCodec",
            "@JsonField requires @ProtoField on the same member",
            JavaFileObjects.forSourceString(
                "demo.Base",
                """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.json.annotation.JsonField;
                public abstract class Base {
                  @ProtoField(number = 1) public int id;
                  @JsonField(name = "orphan") public String extra;
                }
                """),
            JavaFileObjects.forSourceString(
                "demo.Leaf",
                """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                @ProtoMessage
                public class Leaf extends Base {}
                """));
    }

    @Test
    void subclassOverriddenGetterWithJsonFieldFails() {
        assertSingleErrorNoJsonCodec(
            "demo.LeafJsonCodec",
            "@JsonField requires @ProtoField on the same member",
            JavaFileObjects.forSourceString(
                "demo.Base",
                """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                public abstract class Base {
                  protected String name;
                  @ProtoField(number = 1) public String getName() { return name; }
                  public void setName(String name) { this.name = name; }
                }
                """),
            JavaFileObjects.forSourceString(
                "demo.Leaf",
                """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.json.annotation.JsonField;
                @ProtoMessage
                public class Leaf extends Base {
                  @Override
                  @JsonField(name = "override_name")
                  public String getName() { return super.getName(); }
                }
                """));
    }

    @Test
    void booleanIsFieldAndGetterJsonFieldMismatchFails() {
        assertSingleErrorNoJsonCodec(
            "demo.PojoJsonCodec",
            "@JsonField requires @ProtoField on the same member",
            JavaFileObjects.forSourceString(
                "demo.Pojo",
                """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.json.annotation.JsonField;
                @ProtoMessage
                public class Pojo {
                  @ProtoField(number = 1) public boolean active;
                  @JsonField(name = "flag") public boolean isActive() { return active; }
                  public void setActive(boolean active) { this.active = active; }
                }
                """));

        assertSingleErrorNoJsonCodec(
            "demo.PojoJsonCodec",
            "@JsonField requires @ProtoField on the same member",
            JavaFileObjects.forSourceString(
                "demo.Pojo",
                """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.json.annotation.JsonField;
                @ProtoMessage
                public class Pojo {
                  @JsonField(name = "flag") private boolean active;
                  @ProtoField(number = 1) public boolean isActive() { return active; }
                  public void setActive(boolean active) { this.active = active; }
                }
                """));
    }

    @Test
    void jsonFieldOnImplementedInterfaceGetterFails() {
        assertSingleErrorNoJsonCodec(
            "demo.ImplJsonCodec",
            "@JsonField is not supported on interface members",
            JavaFileObjects.forSourceString(
                "demo.HasLabel",
                """
                package demo;
                import io.github.rawvoid.protovia.json.annotation.JsonField;
                public interface HasLabel {
                  @JsonField(name = "l")
                  String getLabel();
                }
                """),
            JavaFileObjects.forSourceString(
                "demo.Impl",
                """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                @ProtoMessage
                public class Impl implements HasLabel {
                  @ProtoField(number = 1) private String label;
                  @Override public String getLabel() { return label; }
                  public void setLabel(String label) { this.label = label; }
                }
                """));
    }

    // ---- 4. Map vs non-Map & @JsonUseAdapters discovery rules ----

    @Test
    void adapterOnMapFieldFails() {
        assertSingleErrorNoJsonCodec(
            "demo.MsgJsonCodec",
            "map field 'dates' cannot use @JsonField.adapter; use keyAdapter / valueAdapter",
            localDateAdapter(),
            localDateJsonAdapter("LocalDateIso"),
            JavaFileObjects.forSourceString(
                "demo.Msg",
                """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.json.annotation.JsonField;
                import java.time.LocalDate;
                import java.util.Map;
                @ProtoMessage
                public class Msg {
                  @ProtoField(number = 1, valueAdapter = LocalDateEpochDay.class)
                  @JsonField(adapter = LocalDateIso.class)
                  public Map<String, LocalDate> dates;
                }
                """));
    }

    @Test
    void mapAdapterAttrsOnNonMapFieldsFail() {
        for (String[] pair : new String[][]{
            {"LocalDate", "keyAdapter = LocalDateIso.class"},
            {"LocalDate", "valueAdapter = LocalDateIso.class"},
            {"java.util.List<LocalDate>", "keyAdapter = LocalDateIso.class"},
            {"java.util.List<LocalDate>", "valueAdapter = LocalDateIso.class"}
        }) {
            assertSingleErrorNoJsonCodec(
                "demo.MsgJsonCodec",
                "@JsonField.keyAdapter / valueAdapter can only be used on Map fields",
                localDateAdapter(),
                localDateJsonAdapter("LocalDateIso"),
                JavaFileObjects.forSourceString(
                    "demo.Msg",
                    """
                    package demo;
                    import io.github.rawvoid.protovia.annotation.ProtoField;
                    import io.github.rawvoid.protovia.annotation.ProtoMessage;
                    import io.github.rawvoid.protovia.json.annotation.JsonField;
                    import java.time.LocalDate;
                    @ProtoMessage
                    public class Msg {
                      @ProtoField(number = 1, adapter = LocalDateEpochDay.class)
                      @JsonField(%s)
                      public %s field;
                    }
                    """.formatted(pair[1], pair[0])));
        }
    }

    @Test
    void useAdaptersNonStringAdapterOnMapKeyFailsFast() {
        assertSingleErrorNoJsonCodec(
            "demo.MsgJsonCodec",
            "JSON adapter UuidObjAdapter for map key of field 'byId' must implement JsonStringAdapter",
            uuidAdapter(),
            jsonObjectAdapterSource("UuidObjAdapter", "java.util.UUID"),
            JavaFileObjects.forSourceString(
                "demo.Msg",
                """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.json.annotation.JsonUseAdapters;
                import java.util.Map;
                import java.util.UUID;
                @ProtoMessage
                @JsonUseAdapters(UuidObjAdapter.class)
                public record Msg(
                    @ProtoField(number = 1, keyAdapter = UuidString.class) Map<UUID, String> byId) {}
                """));
    }

    @Test
    void explicitMapKeyAdapterOverridesNonStringUseAdapters() {
        Compilation compilation = compileJson(
            uuidAdapter(),
            jsonObjectAdapterSource("UuidObjAdapter", "java.util.UUID"),
            uuidJsonAdapter("UuidValidKeyAdapter"),
            JavaFileObjects.forSourceString(
                "demo.Msg",
                """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.json.annotation.JsonField;
                import io.github.rawvoid.protovia.json.annotation.JsonUseAdapters;
                import java.util.Map;
                import java.util.UUID;
                @ProtoMessage
                @JsonUseAdapters(UuidObjAdapter.class)
                public record Msg(
                    @ProtoField(number = 1, keyAdapter = UuidString.class)
                    @JsonField(keyAdapter = UuidValidKeyAdapter.class)
                    Map<UUID, String> byId) {}
                """));

        assertThat(compilation).succeeded();
        assertThat(compilation).generatedSourceFile("demo.MsgJsonCodec")
            .contentsAsUtf8String()
            .contains("UuidValidKeyAdapter.INSTANCE");
        assertThat(compilation).generatedSourceFile("demo.MsgJsonCodec")
            .contentsAsUtf8String()
            .doesNotContain("UuidObjAdapter.INSTANCE");
    }

    @Test
    void multiLevelMixinUseAdaptersPrecedence() {
        Compilation compilation = compileJson(
            localDateAdapter(),
            uuidAdapter(),
            localDateJsonAdapter("DateGrand"),
            localDateJsonAdapter("DateMid"),
            localDateJsonAdapter("DateLeaf"),
            uuidJsonAdapter("UuidGrand"),
            JavaFileObjects.forSourceString(
                "demo.GrandBase",
                """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.json.annotation.JsonUseAdapters;
                import java.time.LocalDate;
                import java.util.UUID;
                @JsonUseAdapters({DateGrand.class, UuidGrand.class})
                public abstract class GrandBase {
                  @ProtoField(number = 1, adapter = LocalDateEpochDay.class) public LocalDate grandDate;
                  @ProtoField(number = 2, adapter = UuidString.class) public UUID grandId;
                }
                """),
            JavaFileObjects.forSourceString(
                "demo.MidBase",
                """
                package demo;
                import io.github.rawvoid.protovia.json.annotation.JsonUseAdapters;
                @JsonUseAdapters(DateMid.class)
                public abstract class MidBase extends GrandBase {}
                """),
            JavaFileObjects.forSourceString(
                "demo.MidLeaf",
                """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                @ProtoMessage
                public class MidLeaf extends MidBase {}
                """),
            JavaFileObjects.forSourceString(
                "demo.Leaf",
                """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.json.annotation.JsonUseAdapters;
                import java.time.LocalDate;
                @ProtoMessage
                @JsonUseAdapters(DateLeaf.class)
                public class Leaf extends MidBase {
                  @ProtoField(number = 3, adapter = LocalDateEpochDay.class) public LocalDate leafDate;
                }
                """));

        assertThat(compilation).succeeded();

        assertThat(compilation).generatedSourceFile("demo.MidLeafJsonCodec")
            .contentsAsUtf8String().contains("DateMid.INSTANCE");
        assertThat(compilation).generatedSourceFile("demo.MidLeafJsonCodec")
            .contentsAsUtf8String().contains("UuidGrand.INSTANCE");
        assertThat(compilation).generatedSourceFile("demo.MidLeafJsonCodec")
            .contentsAsUtf8String().doesNotContain("DateGrand.INSTANCE");

        assertThat(compilation).generatedSourceFile("demo.LeafJsonCodec")
            .contentsAsUtf8String().contains("DateLeaf.INSTANCE");
        assertThat(compilation).generatedSourceFile("demo.LeafJsonCodec")
            .contentsAsUtf8String().contains("UuidGrand.INSTANCE");
        assertThat(compilation).generatedSourceFile("demo.LeafJsonCodec")
            .contentsAsUtf8String().doesNotContain("DateGrand.INSTANCE");
        assertThat(compilation).generatedSourceFile("demo.LeafJsonCodec")
            .contentsAsUtf8String().doesNotContain("DateMid.INSTANCE");
    }

    @Test
    void duplicateTargetInSameUseAdaptersFails() {
        assertSingleErrorNoJsonCodec(
            "demo.MsgJsonCodec",
            "duplicate JSON adapter for LocalDate",
            localDateAdapter(),
            localDateJsonAdapter("LocalDateIso"),
            localDateJsonAdapter("LocalDateAlt"),
            JavaFileObjects.forSourceString(
                "demo.Msg",
                """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.json.annotation.JsonUseAdapters;
                import java.time.LocalDate;
                @ProtoMessage
                @JsonUseAdapters({LocalDateIso.class, LocalDateAlt.class})
                public class Msg {
                  @ProtoField(number = 1, adapter = LocalDateEpochDay.class)
                  public LocalDate date;
                }
                """));
    }

    @Test
    void useAdaptersOverridesAcrossScopes() {
        Compilation compilation = compileJson(
            localDateAdapter(),
            uuidAdapter(),
            localDateJsonAdapter("DatePkg"),
            localDateJsonAdapter("DateBase"),
            localDateJsonAdapter("DateLeaf"),
            localDateJsonAdapter("DateField"),
            uuidJsonAdapter("UuidPkg"),
            uuidJsonAdapter("UuidBase"),
            JavaFileObjects.forSourceString(
                "demo.package-info",
                """
                @JsonUseAdapters({DatePkg.class, UuidPkg.class})
                package demo;
                import io.github.rawvoid.protovia.json.annotation.JsonUseAdapters;
                """),
            JavaFileObjects.forSourceString(
                "demo.PkgOnly",
                """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import java.time.LocalDate;
                import java.util.UUID;
                @ProtoMessage
                public class PkgOnly {
                  @ProtoField(number = 1, adapter = LocalDateEpochDay.class) public LocalDate date;
                  @ProtoField(number = 2, adapter = UuidString.class) public UUID id;
                }
                """),
            JavaFileObjects.forSourceString(
                "demo.BaseMixin",
                """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.json.annotation.JsonUseAdapters;
                import java.time.LocalDate;
                import java.util.UUID;
                @JsonUseAdapters({DateBase.class, UuidBase.class})
                public abstract class BaseMixin {
                  @ProtoField(number = 1, adapter = LocalDateEpochDay.class) public LocalDate inheritedDate;
                  @ProtoField(number = 2, adapter = UuidString.class) public UUID id;
                }
                """),
            JavaFileObjects.forSourceString(
                "demo.BaseOnly",
                """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                @ProtoMessage
                public class BaseOnly extends BaseMixin {}
                """),
            JavaFileObjects.forSourceString(
                "demo.Leaf",
                """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.json.annotation.JsonField;
                import io.github.rawvoid.protovia.json.annotation.JsonUseAdapters;
                import java.time.LocalDate;
                @ProtoMessage
                @JsonUseAdapters(DateLeaf.class)
                public class Leaf extends BaseMixin {
                  @ProtoField(number = 3, adapter = LocalDateEpochDay.class) public LocalDate leafDate;
                  @ProtoField(number = 4, adapter = LocalDateEpochDay.class)
                  @JsonField(adapter = DateField.class)
                  public LocalDate fieldDate;
                }
                """));

        assertThat(compilation).succeeded();

        assertThat(compilation).generatedSourceFile("demo.PkgOnlyJsonCodec")
            .contentsAsUtf8String().contains("DatePkg.INSTANCE");
        assertThat(compilation).generatedSourceFile("demo.PkgOnlyJsonCodec")
            .contentsAsUtf8String().contains("UuidPkg.INSTANCE");

        assertThat(compilation).generatedSourceFile("demo.BaseOnlyJsonCodec")
            .contentsAsUtf8String().contains("DateBase.INSTANCE");
        assertThat(compilation).generatedSourceFile("demo.BaseOnlyJsonCodec")
            .contentsAsUtf8String().contains("UuidBase.INSTANCE");
        assertThat(compilation).generatedSourceFile("demo.BaseOnlyJsonCodec")
            .contentsAsUtf8String().doesNotContain("DatePkg.INSTANCE");
        assertThat(compilation).generatedSourceFile("demo.BaseOnlyJsonCodec")
            .contentsAsUtf8String().doesNotContain("UuidPkg.INSTANCE");

        assertThat(compilation).generatedSourceFile("demo.LeafJsonCodec")
            .contentsAsUtf8String().contains("DateLeaf.INSTANCE");
        assertThat(compilation).generatedSourceFile("demo.LeafJsonCodec")
            .contentsAsUtf8String().contains("DateField.INSTANCE");
        assertThat(compilation).generatedSourceFile("demo.LeafJsonCodec")
            .contentsAsUtf8String().contains("UuidBase.INSTANCE");
        assertThat(compilation).generatedSourceFile("demo.LeafJsonCodec")
            .contentsAsUtf8String().doesNotContain("DatePkg.INSTANCE");
        assertThat(compilation).generatedSourceFile("demo.LeafJsonCodec")
            .contentsAsUtf8String().doesNotContain("DateBase.INSTANCE");
        assertThat(compilation).generatedSourceFile("demo.LeafJsonCodec")
            .contentsAsUtf8String().doesNotContain("UuidPkg.INSTANCE");
    }

    // ---- 5. Primitive rules ----

    @Test
    void jsonFieldNameOnPrimitiveAndPrimitiveArraySucceeds() {
        Compilation compilation = compileJson(
            JavaFileObjects.forSourceString(
                "demo.Prim",
                """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.json.annotation.JsonField;
                @ProtoMessage
                public class Prim {
                  @ProtoField(number = 1) @JsonField(name = "item_count") public int count;
                  @ProtoField(number = 2) @JsonField(name = "item_nums") public int[] nums;
                }
                """));

        assertThat(compilation).succeeded();
        assertThat(compilation).generatedSourceFile("demo.PrimJsonCodec")
            .contentsAsUtf8String().contains("item_count");
        assertThat(compilation).generatedSourceFile("demo.PrimJsonCodec")
            .contentsAsUtf8String().contains("item_nums");
    }

    @Test
    void useAdaptersIntegerCoexistsWithPrimitiveFieldsWithoutAdaptingThem() {
        Compilation compilation = compileJson(
            JavaFileObjects.forSourceString(
                "demo.IntStringJsonAdapter",
                """
                package demo;
                import io.github.rawvoid.protovia.json.JsonStringAdapter;
                public final class IntStringJsonAdapter implements JsonStringAdapter<Integer> {
                  public static final IntStringJsonAdapter INSTANCE = new IntStringJsonAdapter();
                  public String toJsonString(Integer value) { return value.toString(); }
                  public Integer fromJsonString(String value) { return Integer.valueOf(value); }
                }
                """),
            JavaFileObjects.forSourceString(
                "demo.PrimOnly",
                """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.json.annotation.JsonUseAdapters;
                @ProtoMessage
                @JsonUseAdapters(IntStringJsonAdapter.class)
                public class PrimOnly {
                  @ProtoField(number = 1) public int count;
                  @ProtoField(number = 2) public int[] nums;
                }
                """),
            JavaFileObjects.forSourceString(
                "demo.PrimAndBoxed",
                """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.json.annotation.JsonUseAdapters;
                @ProtoMessage
                @JsonUseAdapters(IntStringJsonAdapter.class)
                public class PrimAndBoxed {
                  @ProtoField(number = 1) public int count;
                  @ProtoField(number = 2) public int[] nums;
                  @ProtoField(number = 3) public Integer boxed;
                }
                """));

        assertThat(compilation).succeeded();
        assertThat(compilation).generatedSourceFile("demo.PrimOnlyJsonCodec")
            .contentsAsUtf8String()
            .doesNotContain("IntStringJsonAdapter");
        assertThat(compilation).generatedSourceFile("demo.PrimAndBoxedJsonCodec")
            .contentsAsUtf8String()
            .contains("IntStringJsonAdapter.INSTANCE");
    }

    @Test
    void jsonFieldAdapterOnPrimitiveAndPrimitiveArrayFails() {
        assertSingleErrorNoJsonCodec(
            "demo.PrimJsonCodec",
            "JsonAdapter cannot be applied to primitive field 'count'",
            localDateJsonAdapter("LocalDateIso"),
            JavaFileObjects.forSourceString(
                "demo.Prim",
                """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.json.annotation.JsonField;
                @ProtoMessage
                public class Prim {
                  @ProtoField(number = 1) @JsonField(adapter = LocalDateIso.class) public int count;
                }
                """));

        assertSingleErrorNoJsonCodec(
            "demo.PrimJsonCodec",
            "JsonAdapter cannot be applied to primitive field 'nums'",
            localDateJsonAdapter("LocalDateIso"),
            JavaFileObjects.forSourceString(
                "demo.Prim",
                """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.json.annotation.JsonField;
                @ProtoMessage
                public class Prim {
                  @ProtoField(number = 1) @JsonField(adapter = LocalDateIso.class) public int[] nums;
                }
                """));
    }

    // ---- 6. @JsonField(name) validation, collisions & -Aprotovia.json=false ----

    @Test
    void invalidCustomJsonFieldNamesRejected() {
        for (String[] pair : new String[][]{
            {"@type", "cannot be reserved name '@type'"},
            {"   ", "cannot be blank"},
            {"a\\nb", "cannot contain control characters"},
            {"a\\u0007b", "cannot contain control characters"},
            {"a\\uD800b", "contains an unpaired UTF-16 surrogate"},
            {"a\\uD800", "contains an unpaired UTF-16 surrogate"},
            {"\\uDC00", "contains an unpaired UTF-16 surrogate"},
            {"\\uDC00\\uD800", "contains an unpaired UTF-16 surrogate"}
        }) {
            assertSingleErrorNoJsonCodec(
                "demo.MsgJsonCodec",
                pair[1],
                JavaFileObjects.forSourceString(
                    "demo.Msg",
                    """
                    package demo;
                    import io.github.rawvoid.protovia.annotation.ProtoField;
                    import io.github.rawvoid.protovia.annotation.ProtoMessage;
                    import io.github.rawvoid.protovia.json.annotation.JsonField;
                    @ProtoMessage
                    public class Msg {
                      @ProtoField(number = 1)
                      @JsonField(name = "%s")
                      public String value;
                    }
                    """.formatted(pair[0])));
        }
    }

    @Test
    void validSurrogatePairCustomJsonNameAccepted() {
        Compilation compilation = compileJson(
            JavaFileObjects.forSourceString(
                "demo.Msg",
                """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.json.annotation.JsonField;
                @ProtoMessage
                public class Msg {
                  @ProtoField(number = 1)
                  @JsonField(name = "😀")
                  public String emoji;
                }
                """));

        assertThat(compilation).succeeded();
        assertThat(compilation).generatedSourceFile("demo.MsgJsonCodec")
            .contentsAsUtf8String()
            .contains("😀");
    }

    @Test
    void customJsonNameMatchingProtoNameDoesNotSelfCollideAndFreesCamelName() {
        Compilation compilation = compileJson(
            JavaFileObjects.forSourceString(
                "demo.Msg",
                """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.json.annotation.JsonField;
                @ProtoMessage
                public class Msg {
                  @ProtoField(number = 1, name = "first_name")
                  @JsonField(name = "first_name")
                  public String firstName;
                  @ProtoField(number = 2)
                  @JsonField(name = "firstName")
                  public String other;
                }
                """));

        assertThat(compilation).succeeded();
        assertThat(compilation).generatedSourceFile("demo.MsgJsonCodec")
            .contentsAsUtf8String()
            .contains("\"first_name\"");
        assertThat(compilation).generatedSourceFile("demo.MsgJsonCodec")
            .contentsAsUtf8String()
            .contains("\"firstName\"");
    }

    @Test
    void customJsonNameCollisionsRejected() {
        assertSingleErrorNoJsonCodec(
            "demo.MsgJsonCodec",
            "'firstName'",
            JavaFileObjects.forSourceString(
                "demo.Msg",
                """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.json.annotation.JsonField;
                @ProtoMessage
                public class Msg {
                  @ProtoField(number = 1, name = "first_name") public String firstName;
                  @ProtoField(number = 2) @JsonField(name = "firstName") public String alias;
                }
                """));

        assertSingleErrorNoJsonCodec(
            "demo.MsgJsonCodec",
            "'first_name'",
            JavaFileObjects.forSourceString(
                "demo.Msg",
                """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.json.annotation.JsonField;
                @ProtoMessage
                public class Msg {
                  @ProtoField(number = 1, name = "first_name") public String firstName;
                  @ProtoField(number = 2) @JsonField(name = "first_name") public String alias;
                }
                """));

        assertSingleErrorNoJsonCodec(
            "demo.MsgJsonCodec",
            "'caseAlpha'",
            oneofChoiceSource(),
            oneofCaseASource(),
            oneofCaseBSource(),
            JavaFileObjects.forSourceString(
                "demo.Msg",
                """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.annotation.ProtoOneof;
                import io.github.rawvoid.protovia.json.annotation.JsonField;
                @ProtoMessage
                public class Msg {
                  @ProtoOneof({
                    @ProtoOneof.Case(number = 1, of = CaseA.class, name = "case_alpha")
                  })
                  public Choice choice;
                  @ProtoField(number = 2) @JsonField(name = "caseAlpha") public String alias;
                }
                """));

        assertSingleErrorNoJsonCodec(
            "demo.MsgJsonCodec",
            "'case_alpha'",
            oneofChoiceSource(),
            oneofCaseASource(),
            oneofCaseBSource(),
            JavaFileObjects.forSourceString(
                "demo.Msg",
                """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.annotation.ProtoOneof;
                import io.github.rawvoid.protovia.json.annotation.JsonField;
                @ProtoMessage
                public class Msg {
                  @ProtoOneof({
                    @ProtoOneof.Case(number = 1, of = CaseA.class, name = "case_alpha")
                  })
                  public Choice choice;
                  @ProtoField(number = 2) @JsonField(name = "case_alpha") public String alias;
                }
                """));
    }

    @Test
    void jsonValidationBypassedWhenJsonOptionDisabled() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .withOptions("-Aprotovia.json=false")
            .compile(
                localDateJsonAdapter("LocalDateIso"),
                JavaFileObjects.forSourceString(
                    "demo.BadAdapter",
                    """
                    package demo;
                    import io.github.rawvoid.protovia.json.JsonStringAdapter;
                    final class BadAdapter implements JsonStringAdapter<String> {
                      public String toJsonString(String value) { return value; }
                      public String fromJsonString(String value) { return value; }
                    }
                    """),
                JavaFileObjects.forSourceString(
                    "demo.Bypass",
                    """
                    package demo;
                    import io.github.rawvoid.protovia.annotation.ProtoField;
                    import io.github.rawvoid.protovia.annotation.ProtoMessage;
                    import io.github.rawvoid.protovia.json.annotation.JsonField;
                    import io.github.rawvoid.protovia.json.annotation.JsonUseAdapters;
                    @ProtoMessage
                    @JsonUseAdapters({BadAdapter.class, LocalDateIso.class, LocalDateIso.class})
                    public class Bypass {
                      @ProtoField(number = 1) @JsonField(name = "@type") public String typeName;
                      @ProtoField(number = 2) @JsonField(name = "   ") public String blank;
                      @ProtoField(number = 3) @JsonField(name = "a\\nb\\u0007\\uD800") public String badChars;
                      @ProtoField(number = 4) @JsonField(name = "typeName") public String collides;
                      @ProtoField(number = 5) @JsonField(adapter = LocalDateIso.class) public int primitive;
                      @JsonField(name = "orphan") public String notProto;
                    }
                    """));

        assertThat(compilation).succeeded();
        assertThat(compilation).generatedSourceFile("demo.BypassProtoCodec").isNotNull();
        assertTrue(compilation.generatedSourceFile("demo.BypassJsonCodec").isEmpty());
    }

    // ---- 7. Upstream missing XxxJsonCodec (two-stage precompiled @TempDir) ----

    @Test
    void upstreamMissingJsonCodecExemptedWhenAdaptedOrCaughtWhenMixed(@TempDir Path dir)
        throws IOException {
        String baseClasspath = System.getProperty("java.class.path");

        Path libSrc = dir.resolve("lib-src");
        Path libClasses = dir.resolve("lib-classes");
        Path libGen = dir.resolve("lib-gen");
        Path libAddr = writeSource(
            libSrc,
            "lib/Addr.java",
            """
            package lib;
            import io.github.rawvoid.protovia.annotation.ProtoField;
            import io.github.rawvoid.protovia.annotation.ProtoMessage;
            @ProtoMessage
            public record Addr(@ProtoField(number = 1) String city) {}
            """);

        CompileResult stage1 = compileWithSystemJavac(
            baseClasspath, libClasses, libGen, List.of("-Aprotovia.json=false"), List.of(libAddr));
        assertTrue(stage1.success(), () -> "stage 1 failed: " + stage1.errors());
        assertTrue(Files.exists(libClasses.resolve("lib/AddrProtoCodec.class")));
        assertFalse(Files.exists(libClasses.resolve("lib/AddrJsonCodec.class")));

        String stage2Classpath = libClasses + File.pathSeparator + baseClasspath;
        Path appSrc = dir.resolve("app-src");
        Path adapterFile = writeSource(
            appSrc,
            "app/AddrStringAdapter.java",
            """
            package app;
            import io.github.rawvoid.protovia.json.JsonStringAdapter;
            import lib.Addr;
            public final class AddrStringAdapter implements JsonStringAdapter<Addr> {
              public static final AddrStringAdapter INSTANCE = new AddrStringAdapter();
              public String toJsonString(Addr value) { return value.city(); }
              public Addr fromJsonString(String value) { return new Addr(value); }
            }
            """);

        // Exempted by @JsonField(adapter = ...)
        Path fieldAdaptedFile = writeSource(
            appSrc,
            "app/FieldAdapted.java",
            """
            package app;
            import io.github.rawvoid.protovia.annotation.ProtoField;
            import io.github.rawvoid.protovia.annotation.ProtoMessage;
            import io.github.rawvoid.protovia.json.annotation.JsonField;
            import lib.Addr;
            @ProtoMessage
            public class FieldAdapted {
              @ProtoField(number = 1)
              @JsonField(adapter = AddrStringAdapter.class)
              public Addr addr;
            }
            """);
        Path fieldGen = dir.resolve("gen-field-adapted");
        CompileResult fieldResult = compileWithSystemJavac(
            stage2Classpath,
            dir.resolve("classes-field-adapted"),
            fieldGen,
            List.of("-Aprotovia.json=true"),
            List.of(adapterFile, fieldAdaptedFile));
        assertTrue(fieldResult.success(), () -> "field-adapted failed: " + fieldResult.errors());
        String fieldCodec = Files.readString(fieldGen.resolve("app/FieldAdaptedJsonCodec.java"), StandardCharsets.UTF_8);
        assertTrue(fieldCodec.contains("AddrStringAdapter.INSTANCE"), fieldCodec);
        assertFalse(fieldCodec.contains("lib.AddrJsonCodec"), fieldCodec);

        // Exempted by @JsonUseAdapters
        Path scopeAdaptedFile = writeSource(
            appSrc,
            "app/ScopeAdapted.java",
            """
            package app;
            import io.github.rawvoid.protovia.annotation.ProtoField;
            import io.github.rawvoid.protovia.annotation.ProtoMessage;
            import io.github.rawvoid.protovia.json.annotation.JsonUseAdapters;
            import lib.Addr;
            @ProtoMessage
            @JsonUseAdapters(AddrStringAdapter.class)
            public class ScopeAdapted {
              @ProtoField(number = 1)
              public Addr addr;
            }
            """);
        Path scopeGen = dir.resolve("gen-scope-adapted");
        CompileResult scopeResult = compileWithSystemJavac(
            stage2Classpath,
            dir.resolve("classes-scope-adapted"),
            scopeGen,
            List.of("-Aprotovia.json=true"),
            List.of(adapterFile, scopeAdaptedFile));
        assertTrue(scopeResult.success(), () -> "scope-adapted failed: " + scopeResult.errors());
        String scopeCodec = Files.readString(scopeGen.resolve("app/ScopeAdaptedJsonCodec.java"), StandardCharsets.UTF_8);
        assertTrue(scopeCodec.contains("AddrStringAdapter.INSTANCE"), scopeCodec);
        assertFalse(scopeCodec.contains("lib.AddrJsonCodec"), scopeCodec);

        // Mixed message: adapted first, unadapted second
        Path mixedAdaptedFirst = writeSource(
            appSrc,
            "app/MixedAdaptedFirst.java",
            """
            package app;
            import io.github.rawvoid.protovia.annotation.ProtoField;
            import io.github.rawvoid.protovia.annotation.ProtoMessage;
            import io.github.rawvoid.protovia.json.annotation.JsonField;
            import lib.Addr;
            @ProtoMessage
            public class MixedAdaptedFirst {
              @ProtoField(number = 1) @JsonField(adapter = AddrStringAdapter.class) public Addr adapted;
              @ProtoField(number = 2) public Addr raw;
            }
            """);
        Path mixed1Gen = dir.resolve("gen-mixed-1");
        CompileResult mixed1Result = compileWithSystemJavac(
            stage2Classpath,
            dir.resolve("classes-mixed-1"),
            mixed1Gen,
            List.of("-Aprotovia.json=true"),
            List.of(adapterFile, mixedAdaptedFirst));
        assertFalse(mixed1Result.success(), "expected failure when unadapted Addr follows adapted Addr");
        assertTrue(mixed1Result.errors().contains("AddrJsonCodec"), mixed1Result.errors());
        assertTrue(mixed1Result.errors().contains("-Aprotovia.json=false"), mixed1Result.errors());
        assertFalse(Files.exists(mixed1Gen.resolve("app/MixedAdaptedFirstJsonCodec.java")));

        // Mixed message: unadapted first, adapted second
        Path mixedUnadaptedFirst = writeSource(
            appSrc,
            "app/MixedUnadaptedFirst.java",
            """
            package app;
            import io.github.rawvoid.protovia.annotation.ProtoField;
            import io.github.rawvoid.protovia.annotation.ProtoMessage;
            import io.github.rawvoid.protovia.json.annotation.JsonField;
            import lib.Addr;
            @ProtoMessage
            public class MixedUnadaptedFirst {
              @ProtoField(number = 1) public Addr raw;
              @ProtoField(number = 2) @JsonField(adapter = AddrStringAdapter.class) public Addr adapted;
            }
            """);
        Path mixed2Gen = dir.resolve("gen-mixed-2");
        CompileResult mixed2Result = compileWithSystemJavac(
            stage2Classpath,
            dir.resolve("classes-mixed-2"),
            mixed2Gen,
            List.of("-Aprotovia.json=true"),
            List.of(adapterFile, mixedUnadaptedFirst));
        assertFalse(mixed2Result.success(), "expected failure when unadapted Addr precedes adapted Addr");
        assertTrue(mixed2Result.errors().contains("AddrJsonCodec"), mixed2Result.errors());
        assertTrue(mixed2Result.errors().contains("-Aprotovia.json=false"), mixed2Result.errors());
        assertFalse(Files.exists(mixed2Gen.resolve("app/MixedUnadaptedFirstJsonCodec.java")));
    }

    @Test
    void upstreamMissingJsonCodecSuppressedWhenExplicitAdapterInvalid(@TempDir Path dir)
        throws IOException {
        String stage2Classpath = compilePrecompiledAddr(dir);
        Path appSrc = dir.resolve("app-src");
        Path badAdapter = writeSource(
            appSrc,
            "app/BadAdapter.java",
            """
            package app;
            import io.github.rawvoid.protovia.json.JsonStringAdapter;
            import lib.Addr;
            final class BadAdapter implements JsonStringAdapter<Addr> {
              public static final BadAdapter INSTANCE = new BadAdapter();
              public String toJsonString(Addr value) { return value.city(); }
              public Addr fromJsonString(String value) { return new Addr(value); }
            }
            """);

        record Case(String className, String imports, String fieldDecl) {
        }
        List<Case> cases = List.of(
            new Case(
                "BadSingular",
                "",
                "@ProtoField(number = 1) @JsonField(adapter = BadAdapter.class) public Addr addr;"),
            new Case(
                "BadList",
                "import java.util.List;",
                "@ProtoField(number = 1) @JsonField(adapter = BadAdapter.class) public List<Addr> addrs;"),
            new Case(
                "BadMapValue",
                "import java.util.Map;",
                "@ProtoField(number = 1) @JsonField(valueAdapter = BadAdapter.class) public Map<String, Addr> byKey;"));

        for (Case c : cases) {
            Path msgFile = writeSource(
                appSrc,
                "app/" + c.className() + ".java",
                """
                package app;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.json.annotation.JsonField;
                import lib.Addr;
                %s
                @ProtoMessage
                public class %s {
                  %s
                }
                """.formatted(c.imports(), c.className(), c.fieldDecl()));
            Path genDir = dir.resolve("gen-" + c.className());
            CompileResult result = compileWithSystemJavac(
                stage2Classpath,
                dir.resolve("classes-" + c.className()),
                genDir,
                List.of("-Aprotovia.json=true"),
                List.of(badAdapter, msgFile));
            assertFalse(result.success(), () -> "expected failure for " + c.className());
            String errors = result.errors();
            assertTrue(errors.contains("must be a public top-level or public static nested class"), errors);
            assertFalse(errors.contains("has no generated"), errors);
            assertFalse(errors.contains("AddrJsonCodec"), errors);
            assertFalse(Files.exists(genDir.resolve("app/" + c.className() + "JsonCodec.java")));
        }
    }

    @Test
    void upstreamMissingJsonCodecExemptedInListMapAndOneof(@TempDir Path dir)
        throws IOException {
        String stage2Classpath = compilePrecompiledAddr(dir);
        Path appSrc = dir.resolve("app-src");
        Path adapterFile = writeSource(
            appSrc,
            "app/AddrStringAdapter.java",
            """
            package app;
            import io.github.rawvoid.protovia.json.JsonStringAdapter;
            import lib.Addr;
            public final class AddrStringAdapter implements JsonStringAdapter<Addr> {
              public static final AddrStringAdapter INSTANCE = new AddrStringAdapter();
              public String toJsonString(Addr value) { return value.city(); }
              public Addr fromJsonString(String value) { return new Addr(value); }
            }
            """);

        Path containerMsg = writeSource(
            appSrc,
            "app/ContainerAdapted.java",
            """
            package app;
            import io.github.rawvoid.protovia.annotation.ProtoField;
            import io.github.rawvoid.protovia.annotation.ProtoMessage;
            import io.github.rawvoid.protovia.json.annotation.JsonField;
            import lib.Addr;
            import java.util.List;
            import java.util.Map;
            @ProtoMessage
            public class ContainerAdapted {
              @ProtoField(number = 1) @JsonField(adapter = AddrStringAdapter.class) public List<Addr> addrs;
              @ProtoField(number = 2) @JsonField(valueAdapter = AddrStringAdapter.class) public Map<String, Addr> byKey;
            }
            """);
        Path containerGen = dir.resolve("gen-container-adapted");
        CompileResult containerResult = compileWithSystemJavac(
            stage2Classpath,
            dir.resolve("classes-container-adapted"),
            containerGen,
            List.of("-Aprotovia.json=true"),
            List.of(adapterFile, containerMsg));
        assertTrue(containerResult.success(), () -> "container-adapted failed: " + containerResult.errors());
        String containerCodec = Files.readString(
            containerGen.resolve("app/ContainerAdaptedJsonCodec.java"), StandardCharsets.UTF_8);
        assertTrue(containerCodec.contains("AddrStringAdapter.INSTANCE"), containerCodec);
        assertFalse(containerCodec.contains("lib.AddrJsonCodec"), containerCodec);

        Path targetFile = writeSource(
            appSrc,
            "app/Target.java",
            """
            package app;
            public sealed interface Target permits AddrTarget, LabelTarget {}
            """);
        Path addrTargetFile = writeSource(
            appSrc,
            "app/AddrTarget.java",
            """
            package app;
            import lib.Addr;
            public record AddrTarget(Addr addr) implements Target {}
            """);
        Path labelTargetFile = writeSource(
            appSrc,
            "app/LabelTarget.java",
            """
            package app;
            public record LabelTarget(String label) implements Target {}
            """);
        Path oneofMsg = writeSource(
            appSrc,
            "app/OneofAdapted.java",
            """
            package app;
            import io.github.rawvoid.protovia.annotation.ProtoMessage;
            import io.github.rawvoid.protovia.annotation.ProtoOneof;
            import io.github.rawvoid.protovia.json.annotation.JsonUseAdapters;
            @ProtoMessage
            @JsonUseAdapters(AddrStringAdapter.class)
            public class OneofAdapted {
              @ProtoOneof({
                @ProtoOneof.Case(number = 1, of = AddrTarget.class),
                @ProtoOneof.Case(number = 2, of = LabelTarget.class)
              })
              public Target target;
            }
            """);
        Path oneofGen = dir.resolve("gen-oneof-adapted");
        CompileResult oneofResult = compileWithSystemJavac(
            stage2Classpath,
            dir.resolve("classes-oneof-adapted"),
            oneofGen,
            List.of("-Aprotovia.json=true"),
            List.of(adapterFile, targetFile, addrTargetFile, labelTargetFile, oneofMsg));
        assertTrue(oneofResult.success(), () -> "oneof-adapted failed: " + oneofResult.errors());
        String oneofCodec = Files.readString(
            oneofGen.resolve("app/OneofAdaptedJsonCodec.java"), StandardCharsets.UTF_8);
        assertTrue(oneofCodec.contains("AddrStringAdapter.INSTANCE"), oneofCodec);
        assertFalse(oneofCodec.contains("lib.AddrJsonCodec"), oneofCodec);
    }

    // ---- Helpers ----

    private static String compilePrecompiledAddr(Path dir) throws IOException {
        String baseClasspath = System.getProperty("java.class.path");
        Path libSrc = dir.resolve("lib-src");
        Path libClasses = dir.resolve("lib-classes");
        Path libGen = dir.resolve("lib-gen");
        Path libAddr = writeSource(
            libSrc,
            "lib/Addr.java",
            """
            package lib;
            import io.github.rawvoid.protovia.annotation.ProtoField;
            import io.github.rawvoid.protovia.annotation.ProtoMessage;
            @ProtoMessage
            public record Addr(@ProtoField(number = 1) String city) {}
            """);
        CompileResult stage1 = compileWithSystemJavac(
            baseClasspath, libClasses, libGen, List.of("-Aprotovia.json=false"), List.of(libAddr));
        assertTrue(stage1.success(), () -> "stage 1 failed: " + stage1.errors());
        assertTrue(Files.exists(libClasses.resolve("lib/AddrProtoCodec.class")));
        assertFalse(Files.exists(libClasses.resolve("lib/AddrJsonCodec.class")));
        return libClasses + File.pathSeparator + baseClasspath;
    }

    private static Compilation compileJson(JavaFileObject... sources) {
        return javac()
            .withProcessors(new ProtoviaProcessor())
            .withOptions("-Aprotovia.json=true")
            .compile(sources);
    }

    private static void assertSingleErrorNoJsonCodec(
        String jsonCodecFqcn,
        String expectedMessage,
        JavaFileObject... sources) {
        assertFailedNoJsonCodec(jsonCodecFqcn, true, List.of(expectedMessage), sources);
    }

    private static void assertFailedNoJsonCodec(
        String jsonCodecFqcn,
        boolean requireSingleError,
        List<String> expectedFragments,
        JavaFileObject... sources) {
        Path tempRoot;
        try {
            tempRoot = Files.createTempDirectory("protovia-json-validation-test");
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
            CompileResult result = compileWithSystemJavac(
                System.getProperty("java.class.path"),
                classesDir,
                genDir,
                List.of("-Aprotovia.json=true"),
                files);
            assertFalse(result.success(), () -> "expected compilation failure for " + jsonCodecFqcn);
            String errors = result.errors();
            if (requireSingleError) {
                assertEquals(1, result.errorDiagnostics().size(), errors);
            }
            for (String expected : expectedFragments) {
                assertTrue(errors.contains(expected),
                    () -> "expected error containing \"" + expected + "\", but got:\n" + errors);
            }
            String relSource = jsonCodecFqcn.replace('.', '/') + ".java";
            assertFalse(Files.exists(genDir.resolve(relSource)),
                () -> "expected no generated source " + relSource);
            assertFalse(Files.exists(classesDir.resolve(jsonMetadataPath(jsonCodecFqcn))),
                () -> "expected no generated reflect-config.json for " + jsonCodecFqcn);
        } catch (IOException e) {
            throw new RuntimeException(e);
        } finally {
            try (var stream = Files.walk(tempRoot)) {
                stream.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
            } catch (IOException ignored) {
                // best-effort temp dir cleanup
            }
        }
    }

    private static String jsonMetadataPath(String codecFqcn) {
        return JSON_METADATA_ROOT + codecFqcn.replace('.', '/') + "/reflect-config.json";
    }

    private static JavaFileObject localDateMsg(String jsonFieldAnnotation) {
        return JavaFileObjects.forSourceString(
            "demo.Msg",
            """
            package demo;
            import io.github.rawvoid.protovia.annotation.ProtoField;
            import io.github.rawvoid.protovia.annotation.ProtoMessage;
            import io.github.rawvoid.protovia.json.annotation.JsonField;
            import java.time.LocalDate;
            @ProtoMessage
            public class Msg {
              @ProtoField(number = 1, adapter = LocalDateEpochDay.class)
              %s
              public LocalDate date;
            }
            """.formatted(jsonFieldAnnotation));
    }

    private static JavaFileObject useAdaptersMsg(String adapterClassLiteral) {
        return JavaFileObjects.forSourceString(
            "demo.Msg",
            """
            package demo;
            import io.github.rawvoid.protovia.annotation.ProtoField;
            import io.github.rawvoid.protovia.annotation.ProtoMessage;
            import io.github.rawvoid.protovia.json.annotation.JsonUseAdapters;
            @ProtoMessage
            @JsonUseAdapters(%s)
            public class Msg {
              @ProtoField(number = 1)
              public String name;
            }
            """.formatted(adapterClassLiteral));
    }

    private static JavaFileObject localDateJsonAdapter(String simpleName) {
        return JavaFileObjects.forSourceString(
            "demo." + simpleName,
            """
            package demo;
            import io.github.rawvoid.protovia.json.JsonStringAdapter;
            import java.time.LocalDate;
            public final class %s implements JsonStringAdapter<LocalDate> {
              public static final %s INSTANCE = new %s();
              public String toJsonString(LocalDate value) { return value.toString(); }
              public LocalDate fromJsonString(String value) { return LocalDate.parse(value); }
            }
            """.formatted(simpleName, simpleName, simpleName));
    }

    private static JavaFileObject uuidJsonAdapter(String simpleName) {
        return JavaFileObjects.forSourceString(
            "demo." + simpleName,
            """
            package demo;
            import io.github.rawvoid.protovia.json.JsonStringAdapter;
            import java.util.UUID;
            public final class %s implements JsonStringAdapter<UUID> {
              public static final %s INSTANCE = new %s();
              public String toJsonString(UUID value) { return value.toString(); }
              public UUID fromJsonString(String value) { return UUID.fromString(value); }
            }
            """.formatted(simpleName, simpleName, simpleName));
    }

    private static JavaFileObject jsonObjectAdapterSource(String simpleName, String targetType) {
        return JavaFileObjects.forSourceString(
            "demo." + simpleName,
            """
            package demo;
            import io.github.rawvoid.protovia.json.JsonAdapter;
            import io.github.rawvoid.protovia.json.io.JsonReader;
            import io.github.rawvoid.protovia.json.io.JsonWriter;
            public final class %s implements JsonAdapter<%s> {
              public static final %s INSTANCE = new %s();
              public void writeTo(JsonWriter writer, %s value) { writer.writeString(""); }
              public %s readFrom(JsonReader reader) { reader.readString(); return null; }
            }
            """.formatted(simpleName, targetType, simpleName, simpleName, targetType, targetType));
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

    private static final class UnnamedAdapterCheckProcessor extends AbstractProcessor {
        @Override
        public Set<String> getSupportedAnnotationTypes() {
            return Set.of("io.github.rawvoid.protovia.json.annotation.JsonUseAdapters");
        }

        @Override
        public SourceVersion getSupportedSourceVersion() {
            return SourceVersion.latestSupported();
        }

        @Override
        public boolean process(Set<? extends TypeElement> annotations, RoundEnvironment roundEnv) {
            if (annotations.isEmpty()) {
                return false;
            }
            TypeElement ann = processingEnv.getElementUtils().getTypeElement(
                "io.github.rawvoid.protovia.json.annotation.JsonUseAdapters");
            for (Element el : roundEnv.getElementsAnnotatedWith(ann)) {
                if (el instanceof TypeElement type) {
                    MessageModel model = MessageModel.builder()
                        .type(type)
                        .packageName("")
                        .protoPackage("")
                        .protoMessageName(type.getSimpleName().toString())
                        .protoCodecSimpleName(type.getSimpleName() + "ProtoCodec")
                        .jsonCodecSimpleName(type.getSimpleName() + "JsonCodec")
                        .record(false)
                        .build();
                    JsonBindingResolver.resolve(
                        model,
                        processingEnv.getTypeUtils(),
                        processingEnv.getElementUtils(),
                        processingEnv.getMessager(),
                        Set.of(type.getQualifiedName().toString()));
                }
            }
            return false;
        }
    }
}
