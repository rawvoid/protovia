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

import static com.google.testing.compile.CompilationSubject.assertThat;
import static com.google.testing.compile.Compiler.javac;
import static io.github.rawvoid.protovia.processor.ProcessorTestSupport.localDateAdapter;
import static io.github.rawvoid.protovia.processor.ProcessorTestSupport.uuidAdapter;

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
                    "import io.github.rawvoid.protovia.codec.ProtoAdapter;",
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
                    "import io.github.rawvoid.protovia.codec.ProtoAdapter;",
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
                    "import io.github.rawvoid.protovia.codec.ProtoAdapter;",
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
            .contains("toWire(item)");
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
            .contains("toWire(item)");
        assertThat(compilation)
            .generatedSourceFile("demo.PersonProtoCodec")
            .contentsAsUtf8String()
            .contains("1 + CodedSize.int32(itemWire)");
        assertThat(compilation)
            .generatedSourceFile("demo.PersonProtoCodec")
            .contentsAsUtf8String()
            .contains("writeInt32NoTag(itemWire)");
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
                    "import io.github.rawvoid.protovia.codec.ProtoAdapter;",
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
                    "import io.github.rawvoid.protovia.codec.ProtoAdapter;",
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
                    "import io.github.rawvoid.protovia.codec.ProtoAdapter;",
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
            .contains("1 + CodedSize.int32(_wire_10)");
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

    private static javax.tools.JavaFileObject localDateAdapterWithoutInstance() {
        return JavaFileObjects.forSourceLines(
            "demo.NoInstance",
            "package demo;",
            "import io.github.rawvoid.protovia.ProtoType;",
            "import io.github.rawvoid.protovia.annotation.ProtoScalar;",
            "import io.github.rawvoid.protovia.codec.ProtoAdapter;",
            "import java.time.LocalDate;",
            "@ProtoScalar(ProtoType.INT32)",
            "public final class NoInstance implements ProtoAdapter<LocalDate, Integer> {",
            "  public Integer toWire(LocalDate value) { return (int) value.toEpochDay(); }",
            "  public LocalDate fromWire(Integer wire) { return LocalDate.ofEpochDay(wire); }",
            "}");
    }
}
