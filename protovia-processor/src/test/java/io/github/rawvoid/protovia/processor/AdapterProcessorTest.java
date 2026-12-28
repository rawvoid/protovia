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
import io.github.rawvoid.protovia.ProtoException;
import org.junit.jupiter.api.Test;

import javax.tools.JavaFileObject;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.google.testing.compile.CompilationSubject.assertThat;
import static com.google.testing.compile.Compiler.javac;
import static io.github.rawvoid.protovia.processor.ProcessorTestSupport.localDateAdapter;
import static io.github.rawvoid.protovia.processor.ProcessorTestSupport.uuidAdapter;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests field-level scalar adapter validation and code generation for singular fields, lists, optionals, and oneof cases.
 *
 * @author Rawvoid
 */
class AdapterProcessorTest {

    @Test
    void oneofMessageWrapperCannotDeclareAdapter() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                localDateAdapter(),
                JavaFileObjects.forSourceLines(
                    "demo.Addr",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "@ProtoMessage public record Addr(@ProtoField(number = 1) String city) {}"),
                JavaFileObjects.forSourceLines(
                    "demo.Home",
                    "package demo;",
                    "public record Home(Addr address) {}"),
                JavaFileObjects.forSourceLines(
                    "demo.Label",
                    "package demo;",
                    "public record Label(String s) {}"),
                JavaFileObjects.forSourceLines(
                    "demo.Holder",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import io.github.rawvoid.protovia.annotation.ProtoOneof;",
                    "@ProtoMessage public class Holder {",
                    "  @ProtoOneof({",
                    "    @ProtoOneof.Case(number = 10, of = Home.class, adapter = LocalDateEpochDay.class),",
                    "    @ProtoOneof.Case(number = 11, of = Label.class)",
                    "  })",
                    "  public Object target;",
                    "}"));
        assertThat(compilation).hadErrorContaining("cannot declare adapter");
    }

    @Test
    void oneofAcceptsNakedAdaptedLocalDate() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                localDateAdapter(),
                JavaFileObjects.forSourceLines(
                    "demo.Holder",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import io.github.rawvoid.protovia.annotation.ProtoOneof;",
                    "import java.time.LocalDate;",
                    "@ProtoMessage public class Holder {",
                    "  @ProtoOneof({",
                    "    @ProtoOneof.Case(number = 10, of = LocalDate.class, adapter = LocalDateEpochDay.class)",
                    "  })",
                    "  public Object event;",
                    "}"));
        assertThat(compilation).succeeded();
        assertThat(compilation)
            .generatedSourceFile("demo.HolderProtoCodec")
            .contentsAsUtf8String()
            .contains("instanceof LocalDate");
        assertThat(compilation)
            .generatedSourceFile("demo.HolderProtoCodec")
            .contentsAsUtf8String()
            .contains("LocalDateEpochDay.INSTANCE.toWire(_c)");
        assertThat(compilation)
            .generatedSourceFile("demo.HolderProtoCodec")
            .contentsAsUtf8String()
            .contains("LocalDateEpochDay.INSTANCE.fromWire");
    }

    @Test
    void adapterMissingProtoScalarFails() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                JavaFileObjects.forSourceLines(
                    "demo.NoScalar",
                    "package demo;",
                    "import io.github.rawvoid.protovia.ProtoAdapter;",
                    "import java.time.LocalDate;",
                    "public final class NoScalar implements ProtoAdapter<LocalDate, Integer> {",
                    "  public static final NoScalar INSTANCE = new NoScalar();",
                    "  public Integer toWire(LocalDate value) { return 0; }",
                    "  public LocalDate fromWire(Integer wire) { return LocalDate.ofEpochDay(wire); }",
                    "}"),
                JavaFileObjects.forSourceLines(
                    "demo.Person",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import java.time.LocalDate;",
                    "@ProtoMessage public class Person {",
                    "  @ProtoField(number = 1, adapter = NoScalar.class) public LocalDate birthDate;",
                    "}"));
        assertThat(compilation).hadErrorContaining("must be annotated with @ProtoScalar");
    }

    @Test
    void adapterMissingInstanceFails() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                localDateAdapterWithoutInstance(),
                JavaFileObjects.forSourceLines(
                    "demo.Person",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import java.time.LocalDate;",
                    "@ProtoMessage public class Person {",
                    "  @ProtoField(number = 1, adapter = NoInstance.class) public LocalDate birthDate;",
                    "}"));
        assertThat(compilation).hadErrorContaining("must declare public static final INSTANCE");
    }

    @Test
    void adapterJavaTypeMismatchFails() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                uuidAdapter(),
                JavaFileObjects.forSourceLines(
                    "demo.Person",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import java.time.LocalDate;",
                    "@ProtoMessage public class Person {",
                    "  @ProtoField(number = 1, adapter = UuidString.class) public LocalDate birthDate;",
                    "}"));
        assertThat(compilation).hadErrorContaining("handles UUID, not LocalDate");
    }

    @Test
    void adapterOnPrimitiveFails() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                localDateAdapter(),
                JavaFileObjects.forSourceLines(
                    "demo.Person",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "@ProtoMessage public class Person {",
                    "  @ProtoField(number = 1, adapter = LocalDateEpochDay.class) public int n;",
                    "}"));
        assertThat(compilation).hadErrorContaining("adapter cannot be applied to primitive field 'n'");
    }

    @Test
    void adapterProtoScalarAutoFails() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                JavaFileObjects.forSourceLines(
                    "demo.AsAuto",
                    "package demo;",
                    "import io.github.rawvoid.protovia.ProtoType;",
                    "import io.github.rawvoid.protovia.annotation.ProtoScalar;",
                    "import io.github.rawvoid.protovia.ProtoAdapter;",
                    "import java.time.LocalDate;",
                    "@ProtoScalar(ProtoType.AUTO)",
                    "public final class AsAuto implements ProtoAdapter<LocalDate, Integer> {",
                    "  public static final AsAuto INSTANCE = new AsAuto();",
                    "  public Integer toWire(LocalDate value) { return 0; }",
                    "  public LocalDate fromWire(Integer wire) { return LocalDate.ofEpochDay(wire); }",
                    "}"),
                JavaFileObjects.forSourceLines(
                    "demo.Person",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import java.time.LocalDate;",
                    "@ProtoMessage public class Person {",
                    "  @ProtoField(number = 1, adapter = AsAuto.class) public LocalDate birthDate;",
                    "}"));
        assertThat(compilation).hadErrorContaining("@ProtoScalar must name a scalar ProtoType");
    }

    @Test
    void adapterParameterizedJavaTypeFails() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                JavaFileObjects.forSourceLines(
                    "demo.Box",
                    "package demo;",
                    "public final class Box<T> { public T value; }"),
                JavaFileObjects.forSourceLines(
                    "demo.BoxAdapter",
                    "package demo;",
                    "import io.github.rawvoid.protovia.ProtoType;",
                    "import io.github.rawvoid.protovia.annotation.ProtoScalar;",
                    "import io.github.rawvoid.protovia.ProtoAdapter;",
                    "import java.time.LocalDate;",
                    "@ProtoScalar(ProtoType.INT32)",
                    "public final class BoxAdapter implements ProtoAdapter<Box<LocalDate>, Integer> {",
                    "  public static final BoxAdapter INSTANCE = new BoxAdapter();",
                    "  public Integer toWire(Box<LocalDate> value) { return 0; }",
                    "  public Box<LocalDate> fromWire(Integer wire) { return new Box<>(); }",
                    "}"),
                JavaFileObjects.forSourceLines(
                    "demo.Person",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "@ProtoMessage public class Person {",
                    "  @ProtoField(number = 1, adapter = BoxAdapter.class) public Box<java.time.LocalDate> birth;",
                    "}"));
        assertThat(compilation).hadErrorContaining("adapter J must be a non-parameterized class");
    }

    @Test
    void packedAdaptedListUsesArrayListAndFromWire() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                localDateAdapter(),
                JavaFileObjects.forSourceLines(
                    "demo.Person",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import java.time.LocalDate;",
                    "import java.util.List;",
                    "@ProtoMessage public class Person {",
                    "  @ProtoField(number = 1, adapter = LocalDateEpochDay.class) public List<LocalDate> days;",
                    "}"));
        assertThat(compilation).succeeded();
        assertThat(compilation)
            .generatedSourceFile("demo.PersonProtoCodec")
            .contentsAsUtf8String()
            .contains("toWire(_item)");
        assertThat(compilation)
            .generatedSourceFile("demo.PersonProtoCodec")
            .contentsAsUtf8String()
            .contains("TAG_1_PACKED");
        assertThat(compilation)
            .generatedSourceFile("demo.PersonProtoCodec")
            .contentsAsUtf8String()
            .contains("fromWire(reader.readInt32())");
        assertThat(compilation)
            .generatedSourceFile("demo.PersonProtoCodec")
            .contentsAsUtf8String()
            .contains("ArrayList");
        assertThat(compilation)
            .generatedSourceFile("demo.PersonProtoCodec")
            .contentsAsUtf8String()
            .doesNotContain("addInt");
        assertThat(compilation)
            .generatedSourceFile("demo.PersonProtoCodec")
            .contentsAsUtf8String()
            .doesNotContain("IntArrayList");
    }

    @Test
    void unpackedAdaptedListConvertsViaToWire() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                localDateAdapter(),
                JavaFileObjects.forSourceLines(
                    "demo.Person",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import java.time.LocalDate;",
                    "import java.util.List;",
                    "@ProtoMessage public class Person {",
                    "  @ProtoField(number = 2, packed = false, adapter = LocalDateEpochDay.class)",
                    "  public List<LocalDate> days;",
                    "}"));
        assertThat(compilation).succeeded();
        assertThat(compilation)
            .generatedSourceFile("demo.PersonProtoCodec")
            .contentsAsUtf8String()
            .contains("toWire(_item)");
        assertThat(compilation)
            .generatedSourceFile("demo.PersonProtoCodec")
            .contentsAsUtf8String()
            .contains("1 + CodedSize.int32NoTag(_itemWire)");
        assertThat(compilation)
            .generatedSourceFile("demo.PersonProtoCodec")
            .contentsAsUtf8String()
            .contains("writeInt32NoTag(_itemWire)");
        assertThat(compilation)
            .generatedSourceFile("demo.PersonProtoCodec")
            .contentsAsUtf8String()
            .contains("fromWire(reader.readInt32())");
        assertThat(compilation)
            .generatedSourceFile("demo.PersonProtoCodec")
            .contentsAsUtf8String()
            .doesNotContain("addInt");
    }

    @Test
    void adapterOnEmptyOneofCaseFailsWithE23() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                localDateAdapter(),
                JavaFileObjects.forSourceLines(
                    "demo.Event",
                    "package demo;",
                    "public sealed interface Event permits Empty, Label {}"),
                JavaFileObjects.forSourceLines(
                    "demo.Empty",
                    "package demo;",
                    "public record Empty() implements Event {}"),
                JavaFileObjects.forSourceLines(
                    "demo.Label",
                    "package demo;",
                    "public record Label(String s) implements Event {}"),
                JavaFileObjects.forSourceLines(
                    "demo.Holder",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import io.github.rawvoid.protovia.annotation.ProtoOneof;",
                    "@ProtoMessage public class Holder {",
                    "  @ProtoOneof({",
                    "    @ProtoOneof.Case(number = 10, of = Empty.class, adapter = LocalDateEpochDay.class),",
                    "    @ProtoOneof.Case(number = 11, of = Label.class)",
                    "  })",
                    "  public Event event;",
                    "}"));
        assertThat(compilation).hadErrorContaining(
            "@ProtoOneof.Case without a scalar payload cannot declare adapter");
    }

    @Test
    void adapterOnProtoMessageOneofCaseFailsWithE23() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                localDateAdapter(),
                JavaFileObjects.forSourceLines(
                    "demo.Target",
                    "package demo;",
                    "public sealed interface Target permits Addr, Label {}"),
                JavaFileObjects.forSourceLines(
                    "demo.Addr",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "@ProtoMessage",
                    "public class Addr implements Target {",
                    "  @ProtoField(number = 1) public String city;",
                    "}"),
                JavaFileObjects.forSourceLines(
                    "demo.Label",
                    "package demo;",
                    "public record Label(String s) implements Target {}"),
                JavaFileObjects.forSourceLines(
                    "demo.Holder",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import io.github.rawvoid.protovia.annotation.ProtoOneof;",
                    "@ProtoMessage public class Holder {",
                    "  @ProtoOneof({",
                    "    @ProtoOneof.Case(number = 10, of = Addr.class, adapter = LocalDateEpochDay.class),",
                    "    @ProtoOneof.Case(number = 11, of = Label.class)",
                    "  })",
                    "  public Target target;",
                    "}"));
        assertThat(compilation).hadErrorContaining(
            "@ProtoOneof.Case without a scalar payload cannot declare adapter");
    }

    @Test
    void adapterInterfaceAsValueFails() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                JavaFileObjects.forSourceLines(
                    "demo.AdapterIface",
                    "package demo;",
                    "import io.github.rawvoid.protovia.ProtoAdapter;",
                    "import java.time.LocalDate;",
                    "public interface AdapterIface extends ProtoAdapter<LocalDate, Integer> {}"),
                JavaFileObjects.forSourceLines(
                    "demo.Person",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import java.time.LocalDate;",
                    "@ProtoMessage public class Person {",
                    "  @ProtoField(number = 1, adapter = AdapterIface.class) public LocalDate birthDate;",
                    "}"));
        assertThat(compilation).hadErrorContaining("adapter must be a concrete type, not ProtoAdapter");
    }

    @Test
    void adapterWireTypeMustMatchProtoScalar() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                JavaFileObjects.forSourceLines(
                    "demo.WrongW",
                    "package demo;",
                    "import io.github.rawvoid.protovia.ProtoType;",
                    "import io.github.rawvoid.protovia.annotation.ProtoScalar;",
                    "import io.github.rawvoid.protovia.ProtoAdapter;",
                    "import java.time.LocalDate;",
                    "@ProtoScalar(ProtoType.INT32)",
                    "public final class WrongW implements ProtoAdapter<LocalDate, String> {",
                    "  public static final WrongW INSTANCE = new WrongW();",
                    "  public String toWire(LocalDate value) { return \"\"; }",
                    "  public LocalDate fromWire(String wire) { return LocalDate.EPOCH; }",
                    "}"),
                JavaFileObjects.forSourceLines(
                    "demo.Person",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import java.time.LocalDate;",
                    "@ProtoMessage public class Person {",
                    "  @ProtoField(number = 1, adapter = WrongW.class) public LocalDate birthDate;",
                    "}"));
        assertThat(compilation).hadErrorContaining("ProtoType.INT32 requires Integer, not String");
    }

    @Test
    void adapterFieldTypeOverrideMustStayInFamily() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                localDateAdapter(),
                JavaFileObjects.forSourceLines(
                    "demo.Person",
                    "package demo;",
                    "import io.github.rawvoid.protovia.ProtoType;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import java.time.LocalDate;",
                    "@ProtoMessage public class Person {",
                    "  @ProtoField(number = 1, type = ProtoType.STRING, adapter = LocalDateEpochDay.class)",
                    "  public LocalDate birth;",
                    "}"));
        assertThat(compilation).hadErrorContaining("field 'birth' Java type cannot use ProtoType.STRING");
    }

    @Test
    void adapterMustBePublic() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                JavaFileObjects.forSourceLines(
                    "demo.Hidden",
                    "package demo;",
                    "import io.github.rawvoid.protovia.ProtoType;",
                    "import io.github.rawvoid.protovia.annotation.ProtoScalar;",
                    "import io.github.rawvoid.protovia.ProtoAdapter;",
                    "import java.time.LocalDate;",
                    "@ProtoScalar(ProtoType.INT32)",
                    "final class Hidden implements ProtoAdapter<LocalDate, Integer> {",
                    "  public static final Hidden INSTANCE = new Hidden();",
                    "  public Integer toWire(LocalDate value) { return 0; }",
                    "  public LocalDate fromWire(Integer wire) { return LocalDate.ofEpochDay(wire); }",
                    "}"),
                JavaFileObjects.forSourceLines(
                    "demo.Person",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import java.time.LocalDate;",
                    "@ProtoMessage public class Person {",
                    "  @ProtoField(number = 1, adapter = Hidden.class) public LocalDate birthDate;",
                    "}"));
        assertThat(compilation).hadErrorContaining("adapter Hidden must be a public type");
    }

    @Test
    void singularAdapterGeneratesToWireAndFromWire() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                localDateAdapter(),
                JavaFileObjects.forSourceLines(
                    "demo.Person",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import java.time.LocalDate;",
                    "@ProtoMessage public class Person {",
                    "  @ProtoField(number = 1) public String name;",
                    "  @ProtoField(number = 3, adapter = LocalDateEpochDay.class) public LocalDate birthDate;",
                    "}"));
        assertThat(compilation).succeeded();
        assertThat(compilation)
            .generatedSourceFile("demo.PersonProtoCodec")
            .contentsAsUtf8String()
            .contains("LocalDateEpochDay.INSTANCE.toWire");
        assertThat(compilation)
            .generatedSourceFile("demo.PersonProtoCodec")
            .contentsAsUtf8String()
            .contains("LocalDateEpochDay.INSTANCE.fromWire");
        assertThat(compilation)
            .generatedSourceFile("demo.PersonProtoCodec")
            .contentsAsUtf8String()
            .contains("if (f_birthDate != null)");
        assertThat(compilation)
            .generatedSourceFile("demo.PersonProtoCodec")
            .contentsAsUtf8String()
            .doesNotContain("f_birthDate != 0");
        assertThat(compilation)
            .generatedSourceFile("demo.PersonProtoCodec")
            .contentsAsUtf8String()
            .contains("int _wire_3 =");
    }

    @Test
    void recordComponentAdapterGeneratesToWire() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                localDateAdapter(),
                JavaFileObjects.forSourceLines(
                    "demo.Event",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import java.time.LocalDate;",
                    "@ProtoMessage public record Event(",
                    "  @ProtoField(number = 1) String id,",
                    "  @ProtoField(number = 2, adapter = LocalDateEpochDay.class) LocalDate on) {}"));
        assertThat(compilation).succeeded();
        assertThat(compilation)
            .generatedSourceFile("demo.EventProtoCodec")
            .contentsAsUtf8String()
            .contains("LocalDateEpochDay.INSTANCE.toWire");
        assertThat(compilation)
            .generatedSourceFile("demo.EventProtoCodec")
            .contentsAsUtf8String()
            .contains("LocalDateEpochDay.INSTANCE.fromWire");
        assertThat(compilation)
            .generatedSourceFile("demo.EventProtoCodec")
            .contentsAsUtf8String()
            .contains("value.on()");
    }

    @Test
    void optionalLocalDateUsesIsPresentAndFromWire() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                localDateAdapter(),
                JavaFileObjects.forSourceLines(
                    "demo.Person",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import java.time.LocalDate;",
                    "import java.util.Optional;",
                    "@ProtoMessage public class Person {",
                    "  @ProtoField(number = 1, adapter = LocalDateEpochDay.class) public Optional<LocalDate> birthDate;",
                    "}"));
        assertThat(compilation).succeeded();
        assertThat(compilation)
            .generatedSourceFile("demo.PersonProtoCodec")
            .contentsAsUtf8String()
            .contains("isPresent()");
        assertThat(compilation)
            .generatedSourceFile("demo.PersonProtoCodec")
            .contentsAsUtf8String()
            .contains("LocalDateEpochDay.INSTANCE.fromWire");
        assertThat(compilation)
            .generatedSourceFile("demo.PersonProtoCodec")
            .contentsAsUtf8String()
            .contains("birthDate.get()");
        assertThat(compilation)
            .generatedSourceFile("demo.PersonProtoCodec")
            .contentsAsUtf8String()
            .doesNotContain("birthDate != 0");
    }

    @Test
    void oneofAdaptedCaseAlwaysWritesIncludingZero() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                localDateAdapter(),
                JavaFileObjects.forSourceLines(
                    "demo.Event",
                    "package demo;",
                    "public sealed interface Event permits Born, Label {}"),
                JavaFileObjects.forSourceLines(
                    "demo.Born",
                    "package demo;",
                    "import java.time.LocalDate;",
                    "public record Born(LocalDate d) implements Event {}"),
                JavaFileObjects.forSourceLines(
                    "demo.Label",
                    "package demo;",
                    "public record Label(String s) implements Event {}"),
                JavaFileObjects.forSourceLines(
                    "demo.Holder",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import io.github.rawvoid.protovia.annotation.ProtoOneof;",
                    "@ProtoMessage public class Holder {",
                    "  @ProtoOneof({",
                    "    @ProtoOneof.Case(number = 10, of = Born.class, adapter = LocalDateEpochDay.class),",
                    "    @ProtoOneof.Case(number = 11, of = Label.class)",
                    "  })",
                    "  public Event event;",
                    "}"));
        assertThat(compilation).succeeded();
        assertThat(compilation)
            .generatedSourceFile("demo.HolderProtoCodec")
            .contentsAsUtf8String()
            .contains("int _wire_10 = LocalDateEpochDay.INSTANCE.toWire(_p)");
        assertThat(compilation)
            .generatedSourceFile("demo.HolderProtoCodec")
            .contentsAsUtf8String()
            .contains("if (_p == null)");
        assertThat(compilation)
            .generatedSourceFile("demo.HolderProtoCodec")
            .contentsAsUtf8String()
            .contains("1 + CodedSize.int32NoTag(_wire_10)");
        assertThat(compilation)
            .generatedSourceFile("demo.HolderProtoCodec")
            .contentsAsUtf8String()
            .contains("writeRawByte(TAG_10)");
        assertThat(compilation)
            .generatedSourceFile("demo.HolderProtoCodec")
            .contentsAsUtf8String()
            .contains("writeInt32NoTag(_wire_10)");
        assertThat(compilation)
            .generatedSourceFile("demo.HolderProtoCodec")
            .contentsAsUtf8String()
            .contains("new Born(LocalDateEpochDay.INSTANCE.fromWire(reader.readInt32()))");
        assertThat(compilation)
            .generatedSourceFile("demo.HolderProtoCodec")
            .contentsAsUtf8String()
            .doesNotContain("if (_wire_10 != 0)");
    }

    @Test
    void oneofWrapperScalarNullGuardEmittedOnlyForNonPrimitiveScalars() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                localDateAdapter(),
                JavaFileObjects.forSourceLines(
                    "demo.Item",
                    "package demo;",
                    "import java.time.LocalDate;",
                    "public sealed interface Item permits Email, Count, Num, Born, Blob {}"),
                JavaFileObjects.forSourceLines(
                    "demo.Email",
                    "package demo;",
                    "public record Email(String value) implements Item {}"),
                JavaFileObjects.forSourceLines(
                    "demo.Count",
                    "package demo;",
                    "public record Count(int n) implements Item {}"),
                JavaFileObjects.forSourceLines(
                    "demo.Num",
                    "package demo;",
                    "public record Num(Integer n) implements Item {}"),
                JavaFileObjects.forSourceLines(
                    "demo.Born",
                    "package demo;",
                    "import java.time.LocalDate;",
                    "public record Born(LocalDate d) implements Item {}"),
                JavaFileObjects.forSourceLines(
                    "demo.Blob",
                    "package demo;",
                    "public record Blob(byte[] data) implements Item {}"),
                JavaFileObjects.forSourceLines(
                    "demo.Holder",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import io.github.rawvoid.protovia.annotation.ProtoOneof;",
                    "@ProtoMessage",
                    "public class Holder {",
                    "  @ProtoOneof({",
                    "    @ProtoOneof.Case(number = 10, of = Email.class),",
                    "    @ProtoOneof.Case(number = 11, of = Count.class),",
                    "    @ProtoOneof.Case(number = 12, of = Num.class),",
                    "    @ProtoOneof.Case(number = 13, of = Born.class, adapter = LocalDateEpochDay.class),",
                    "    @ProtoOneof.Case(number = 14, of = Blob.class)",
                    "  })",
                    "  public Item item;",
                    "}"));
        assertThat(compilation).succeeded();
        assertThat(compilation)
            .generatedSourceFile("demo.HolderProtoCodec")
            .contentsAsUtf8String()
            .contains("oneof case email payload cannot be null");
        assertThat(compilation)
            .generatedSourceFile("demo.HolderProtoCodec")
            .contentsAsUtf8String()
            .contains("oneof case num payload cannot be null");
        assertThat(compilation)
            .generatedSourceFile("demo.HolderProtoCodec")
            .contentsAsUtf8String()
            .contains("oneof case born payload cannot be null");
        assertThat(compilation)
            .generatedSourceFile("demo.HolderProtoCodec")
            .contentsAsUtf8String()
            .contains("oneof case blob payload cannot be null");
        assertThat(compilation)
            .generatedSourceFile("demo.HolderProtoCodec")
            .contentsAsUtf8String()
            .doesNotContain("oneof case count payload cannot be null");
    }

    @Test
    void abstractAdapterFails() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                JavaFileObjects.forSourceLines(
                    "demo.AbsAdapter",
                    "package demo;",
                    "import io.github.rawvoid.protovia.ProtoAdapter;",
                    "import io.github.rawvoid.protovia.ProtoType;",
                    "import io.github.rawvoid.protovia.annotation.ProtoScalar;",
                    "import java.time.LocalDate;",
                    "@ProtoScalar(ProtoType.INT32)",
                    "public abstract class AbsAdapter implements ProtoAdapter<LocalDate, Integer> {",
                    "  public static final AbsAdapter INSTANCE = null;",
                    "}"),
                JavaFileObjects.forSourceLines(
                    "demo.Person",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import java.time.LocalDate;",
                    "@ProtoMessage public class Person {",
                    "  @ProtoField(number = 1, adapter = AbsAdapter.class) public LocalDate birthDate;",
                    "}"));
        assertThat(compilation).hadErrorContaining("adapter AbsAdapter must be a concrete class");
    }

    @Test
    void nonPublicInstanceSubtypeAdapterFails() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                JavaFileObjects.forSourceLines(
                    "demo.MyAdapter",
                    "package demo;",
                    "import io.github.rawvoid.protovia.ProtoAdapter;",
                    "import io.github.rawvoid.protovia.ProtoType;",
                    "import io.github.rawvoid.protovia.annotation.ProtoScalar;",
                    "import java.time.LocalDate;",
                    "@ProtoScalar(ProtoType.INT32)",
                    "public class MyAdapter implements ProtoAdapter<LocalDate, Integer> {",
                    "  static final class Impl extends MyAdapter {}",
                    "  public static final Impl INSTANCE = new Impl();",
                    "  public Integer toWire(LocalDate value) { return (int) value.toEpochDay(); }",
                    "  public LocalDate fromWire(Integer wire) { return LocalDate.ofEpochDay(wire); }",
                    "}"),
                JavaFileObjects.forSourceLines(
                    "demo.Person",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import java.time.LocalDate;",
                    "@ProtoMessage public class Person {",
                    "  @ProtoField(number = 1, adapter = MyAdapter.class) public LocalDate birthDate;",
                    "}"));
        assertThat(compilation).hadErrorContaining(
            "adapter MyAdapter INSTANCE field type Impl must be a public type");
    }

    @Test
    void rawAndParameterizedInstanceSubtypeAdapters() {
        Compilation rejected = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                JavaFileObjects.forSourceLines(
                    "demo.RawSubAdapter",
                    "package demo;",
                    "import io.github.rawvoid.protovia.ProtoAdapter;",
                    "import io.github.rawvoid.protovia.ProtoType;",
                    "import io.github.rawvoid.protovia.annotation.ProtoScalar;",
                    "import java.time.LocalDate;",
                    "@ProtoScalar(ProtoType.INT32)",
                    "public class RawSubAdapter implements ProtoAdapter<LocalDate, Integer> {",
                    "  public static final class Sub<X> extends RawSubAdapter {}",
                    "  public static final Sub INSTANCE = new Sub();",
                    "  public Integer toWire(LocalDate value) { return (int) value.toEpochDay(); }",
                    "  public LocalDate fromWire(Integer wire) { return LocalDate.ofEpochDay(wire); }",
                    "}"),
                JavaFileObjects.forSourceLines(
                    "demo.Person",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import java.time.LocalDate;",
                    "@ProtoMessage public class Person {",
                    "  @ProtoField(number = 1, adapter = RawSubAdapter.class) public LocalDate birthDate;",
                    "}"));
        assertThat(rejected).hadErrorContaining(
            "adapter RawSubAdapter INSTANCE field type cannot be a raw generic type: Sub");

        Compilation accepted = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                JavaFileObjects.forSourceLines(
                    "demo.ParamSubAdapter",
                    "package demo;",
                    "import io.github.rawvoid.protovia.ProtoAdapter;",
                    "import io.github.rawvoid.protovia.ProtoType;",
                    "import io.github.rawvoid.protovia.annotation.ProtoScalar;",
                    "import java.time.LocalDate;",
                    "@ProtoScalar(ProtoType.INT32)",
                    "public class ParamSubAdapter implements ProtoAdapter<LocalDate, Integer> {",
                    "  public static final class Sub<X> extends ParamSubAdapter {}",
                    "  public static final Sub<String> INSTANCE = new Sub<>();",
                    "  public Integer toWire(LocalDate value) { return (int) value.toEpochDay(); }",
                    "  public LocalDate fromWire(Integer wire) { return LocalDate.ofEpochDay(wire); }",
                    "}"),
                JavaFileObjects.forSourceLines(
                    "demo.Person",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import java.time.LocalDate;",
                    "@ProtoMessage public class Person {",
                    "  @ProtoField(number = 1, adapter = ParamSubAdapter.class) public LocalDate birthDate;",
                    "}"));
        assertThat(accepted).succeeded();
        assertThat(accepted)
            .generatedSourceFile("demo.PersonProtoCodec")
            .contentsAsUtf8String()
            .contains("ParamSubAdapter.INSTANCE");
    }

    @Test
    void fixedWidthAdaptedPackedSkipsToWireDuringComputeSizeAndValidatesNulls() throws Exception {
        Compilation compilation = javac()
            .withOptions("--release", "21")
            .withProcessors(new ProtoviaProcessor())
            .compile(
                JavaFileObjects.forSourceLines(
                    "demo.Stamp",
                    "package demo;",
                    "public record Stamp(long epochMillis) {}"),
                JavaFileObjects.forSourceLines(
                    "demo.CountingFixed64Adapter",
                    "package demo;",
                    "import io.github.rawvoid.protovia.ProtoAdapter;",
                    "import io.github.rawvoid.protovia.ProtoType;",
                    "import io.github.rawvoid.protovia.annotation.ProtoScalar;",
                    "@ProtoScalar(ProtoType.FIXED64)",
                    "public final class CountingFixed64Adapter implements ProtoAdapter<Stamp, Long> {",
                    "  public static final CountingFixed64Adapter INSTANCE = new CountingFixed64Adapter();",
                    "  public int toWireCalls;",
                    "  public Long toWire(Stamp value) { toWireCalls++; return value.epochMillis(); }",
                    "  public Stamp fromWire(Long wire) { return new Stamp(wire); }",
                    "}"),
                JavaFileObjects.forSourceLines(
                    "demo.Batch",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import java.util.List;",
                    "@ProtoMessage",
                    "public class Batch {",
                    "  @ProtoField(number = 1, adapter = CountingFixed64Adapter.class)",
                    "  public List<Stamp> stamps;",
                    "}"));
        assertThat(compilation).succeeded();

        String source = compilation.generatedSourceFile("demo.BatchProtoCodec")
            .orElseThrow()
            .getCharContent(false)
            .toString();
        int helperStart = source.indexOf("private static int _packedSize_1(");
        assertTrue(helperStart >= 0, "expected _packedSize_1 helper in:\n" + source);
        int helperEnd = source.indexOf("}\n", helperStart);
        String helperBody = source.substring(helperStart, helperEnd);
        assertTrue(helperBody.contains("if (_item == null)"), helperBody);
        assertFalse(helperBody.contains("toWire"), "_packedSize_1 must not call toWire:\n" + helperBody);

        ClassLoader loader = loadGeneratedClasses(compilation);
        Class<?> stampCls = loader.loadClass("demo.Stamp");
        Class<?> adapterCls = loader.loadClass("demo.CountingFixed64Adapter");
        Class<?> batchCls = loader.loadClass("demo.Batch");
        Class<?> codecCls = loader.loadClass("demo.BatchProtoCodec");

        Object adapterInstance = adapterCls.getField("INSTANCE").get(null);
        Field callsField = adapterCls.getField("toWireCalls");
        @SuppressWarnings("unchecked")
        ProtoCodec<Object> codec = (ProtoCodec<Object>) codecCls.getField("INSTANCE").get(null);

        Object s1 = stampCls.getConstructor(long.class).newInstance(100L);
        Object s2 = stampCls.getConstructor(long.class).newInstance(200L);
        Object s3 = stampCls.getConstructor(long.class).newInstance(300L);

        Object batch = batchCls.getConstructor().newInstance();
        batchCls.getField("stamps").set(batch, List.of(s1, s2, s3));

        callsField.setInt(adapterInstance, 0);
        assertEquals(26, codec.computeSize(batch));
        assertEquals(0, callsField.getInt(adapterInstance), "computeSize must not invoke toWire");

        byte[] wire = codec.toBytes(batch);
        assertEquals(26, wire.length);
        assertEquals(3, callsField.getInt(adapterInstance), "toBytes must invoke toWire once per element");

        Object decoded = codec.fromBytes(wire);
        assertEquals(List.of(s1, s2, s3), batchCls.getField("stamps").get(decoded));

        Object nullBatch = batchCls.getConstructor().newInstance();
        batchCls.getField("stamps").set(nullBatch, Arrays.asList(s1, null, s3));
        callsField.setInt(adapterInstance, 0);
        ProtoException ex = assertThrows(ProtoException.class, () -> codec.computeSize(nullBatch));
        assertTrue(ex.getMessage().contains("null element in field stamps"), ex.getMessage());
        assertEquals(0, callsField.getInt(adapterInstance));
    }

    private static ClassLoader loadGeneratedClasses(Compilation compilation) throws IOException {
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
        return new ClassLoader(AdapterProcessorTest.class.getClassLoader()) {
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

    private static javax.tools.JavaFileObject localDateAdapterWithoutInstance() {
        return JavaFileObjects.forSourceLines(
            "demo.NoInstance",
            "package demo;",
            "import io.github.rawvoid.protovia.ProtoType;",
            "import io.github.rawvoid.protovia.annotation.ProtoScalar;",
            "import io.github.rawvoid.protovia.ProtoAdapter;",
            "import java.time.LocalDate;",
            "@ProtoScalar(ProtoType.INT32)",
            "public final class NoInstance implements ProtoAdapter<LocalDate, Integer> {",
            "  public Integer toWire(LocalDate value) { return (int) value.toEpochDay(); }",
            "  public LocalDate fromWire(Integer wire) { return LocalDate.ofEpochDay(wire); }",
            "}");
    }
}
