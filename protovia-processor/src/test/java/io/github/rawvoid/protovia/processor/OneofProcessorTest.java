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

/**
 * Tests oneof case validation, type-variable erasure, sealing, visibility, wrapper reuse, and instanceof switch code generation.
 *
 * @author Rawvoid
 */
class OneofProcessorTest {

    @Test
    void oneofGeneratesInstanceofSwitch() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                JavaFileObjects.forSourceLines(
                    "demo.Target",
                    "package demo;",
                    "public sealed interface Target permits Email, Home {}"),
                JavaFileObjects.forSourceLines(
                    "demo.Email",
                    "package demo;",
                    "public record Email(String value) implements Target {}"),
                JavaFileObjects.forSourceLines(
                    "demo.Addr",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "@ProtoMessage public record Addr(@ProtoField(number = 1) String city) {}"),
                JavaFileObjects.forSourceLines(
                    "demo.Home",
                    "package demo;",
                    "public record Home(Addr address) implements Target {}"),
                JavaFileObjects.forSourceLines(
                    "demo.Contact",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import io.github.rawvoid.protovia.annotation.ProtoOneof;",
                    "@ProtoMessage public class Contact {",
                    "  @ProtoField(number = 1) public String name;",
                    "  @ProtoOneof({",
                    "    @ProtoOneof.Case(number = 10, of = Email.class),",
                    "    @ProtoOneof.Case(number = 11, of = Home.class)",
                    "  })",
                    "  public Target target;",
                    "}"));
        assertThat(compilation).succeeded();
        assertThat(compilation)
            .generatedSourceFile("demo.ContactProtoCodec")
            .contentsAsUtf8String()
            .contains("else if (f_target instanceof Home");
        assertThat(compilation)
            .generatedSourceFile("demo.ContactProtoCodec")
            .contentsAsUtf8String()
            .contains("ProtoException");
        assertThat(compilation)
            .generatedSourceFile("demo.ContactProtoCodec")
            .contentsAsUtf8String()
            .contains("unexpected type");
    }

    @Test
    void oneofOnGetterIsAccepted() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                JavaFileObjects.forSourceLines(
                    "demo.Target",
                    "package demo;",
                    "public sealed interface Target permits Email, Home {}"),
                JavaFileObjects.forSourceLines(
                    "demo.Email",
                    "package demo;",
                    "public record Email(String value) implements Target {}"),
                JavaFileObjects.forSourceLines(
                    "demo.Addr",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "@ProtoMessage public record Addr(@ProtoField(number = 1) String city) {}"),
                JavaFileObjects.forSourceLines(
                    "demo.Home",
                    "package demo;",
                    "public record Home(Addr address) implements Target {}"),
                JavaFileObjects.forSourceLines(
                    "demo.Contact",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import io.github.rawvoid.protovia.annotation.ProtoOneof;",
                    "@ProtoMessage public class Contact {",
                    "  private String name;",
                    "  private Target target;",
                    "  @ProtoField(number = 1) public String getName() { return name; }",
                    "  public void setName(String name) { this.name = name; }",
                    "  @ProtoOneof({",
                    "    @ProtoOneof.Case(number = 10, of = Email.class),",
                    "    @ProtoOneof.Case(number = 11, of = Home.class)",
                    "  })",
                    "  public Target getTarget() { return target; }",
                    "  public void setTarget(Target target) { this.target = target; }",
                    "}"));
        assertThat(compilation).succeeded();
        assertThat(compilation)
            .generatedSourceFile("demo.ContactProtoCodec")
            .contentsAsUtf8String()
            .contains("value.getTarget()");
    }

    @Test
    void oneofRejectsUnassignableCases() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(withFieldOneof(
                JavaFileObjects.forSourceLines(
                    "demo.Bad",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import io.github.rawvoid.protovia.annotation.ProtoOneof;",
                    "@ProtoMessage public class Bad {",
                    "  @ProtoOneof({",
                    "    @ProtoOneof.Case(number = 10, of = Email.class),",
                    "    @ProtoOneof.Case(number = 11, of = Home.class)",
                    "  })",
                    "  public String target;",
                    "}")));
        assertThat(compilation).hadErrorContaining("is not assignable");
        org.junit.jupiter.api.Assertions.assertTrue(compilation.errors().stream().noneMatch(d ->
            d.getSource() != null && d.getSource().getName().contains("Email")));
    }

    @Test
    void oneofErasesTypeVariableBound() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(withFieldOneof(
                JavaFileObjects.forSourceLines(
                    "demo.Box",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import io.github.rawvoid.protovia.annotation.ProtoOneof;",
                    "@ProtoMessage public class Box<T extends Target> {",
                    "  @ProtoField(number = 1) public boolean success;",
                    "  @ProtoOneof({",
                    "    @ProtoOneof.Case(number = 10, of = Email.class),",
                    "    @ProtoOneof.Case(number = 11, of = Home.class)",
                    "  })",
                    "  public T data;",
                    "}")));
        assertThat(compilation).succeeded();
        assertThat(compilation)
            .generatedSourceFile("demo.BoxProtoCodec")
            .contentsAsUtf8String()
            .contains("else if (f_data instanceof Home");
        assertThat(compilation)
            .generatedSourceFile("demo.BoxProtoCodec")
            .contentsAsUtf8String()
            .doesNotContain(" T ");
    }

    @Test
    void oneofAcceptsTypeVariableOnGenericRecord() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(withFieldOneof(
                JavaFileObjects.forSourceLines(
                    "demo.BoxRecord",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import io.github.rawvoid.protovia.annotation.ProtoOneof;",
                    "@ProtoMessage public record BoxRecord<T extends Target>(",
                    "  @ProtoField(number = 1) boolean success,",
                    "  @ProtoOneof({",
                    "    @ProtoOneof.Case(number = 10, of = Email.class),",
                    "    @ProtoOneof.Case(number = 11, of = Home.class)",
                    "  }) T data) {}")));
        assertThat(compilation).succeeded();
        assertThat(compilation)
            .generatedSourceFile("demo.BoxRecordProtoCodec")
            .contentsAsUtf8String()
            .contains("Target f_data = existing != null ? existing.data() : null");
        assertThat(compilation)
            .generatedSourceFile("demo.BoxRecordProtoCodec")
            .contentsAsUtf8String()
            .contains("return new BoxRecord(");
        assertThat(compilation)
            .generatedSourceFile("demo.BoxRecordProtoCodec")
            .contentsAsUtf8String()
            .doesNotContain(" T ");
    }

    @Test
    void oneofAcceptsTypeVariableOnGetter() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(withFieldOneof(
                JavaFileObjects.forSourceLines(
                    "demo.Box",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import io.github.rawvoid.protovia.annotation.ProtoOneof;",
                    "@ProtoMessage public class Box<T extends Target> {",
                    "  private T data;",
                    "  @ProtoOneof({",
                    "    @ProtoOneof.Case(number = 10, of = Email.class),",
                    "    @ProtoOneof.Case(number = 11, of = Home.class)",
                    "  })",
                    "  public T getData() { return data; }",
                    "  public void setData(T data) { this.data = data; }",
                    "}")));
        assertThat(compilation).succeeded();
        assertThat(compilation)
            .generatedSourceFile("demo.BoxProtoCodec")
            .contentsAsUtf8String()
            .contains("value.getData()");
        assertThat(compilation)
            .generatedSourceFile("demo.BoxProtoCodec")
            .contentsAsUtf8String()
            .contains("instanceof Email");
    }

    @Test
    void oneofAcceptsIntersectionBound() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                JavaFileObjects.forSourceLines(
                    "demo.Target",
                    "package demo;",
                    "public interface Target {}"),
                JavaFileObjects.forSourceLines(
                    "demo.Email",
                    "package demo;",
                    "import java.io.Serializable;",
                    "public record Email(String value) implements Target, Serializable {}"),
                JavaFileObjects.forSourceLines(
                    "demo.Addr",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "@ProtoMessage public record Addr(@ProtoField(number = 1) String city) {}"),
                JavaFileObjects.forSourceLines(
                    "demo.Home",
                    "package demo;",
                    "import java.io.Serializable;",
                    "public record Home(Addr address) implements Target, Serializable {}"),
                JavaFileObjects.forSourceLines(
                    "demo.Box",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import io.github.rawvoid.protovia.annotation.ProtoOneof;",
                    "import java.io.Serializable;",
                    "@ProtoMessage public class Box<T extends Target & Serializable> {",
                    "  @ProtoOneof({",
                    "    @ProtoOneof.Case(number = 10, of = Email.class),",
                    "    @ProtoOneof.Case(number = 11, of = Home.class)",
                    "  })",
                    "  public T data;",
                    "}"));
        assertThat(compilation).succeeded();
        assertThat(compilation)
            .generatedSourceFile("demo.BoxProtoCodec")
            .contentsAsUtf8String()
            .contains("instanceof Email");
        assertThat(compilation)
            .generatedSourceFile("demo.BoxProtoCodec")
            .contentsAsUtf8String()
            .doesNotContain(" T ");
    }

    @Test
    void oneofErasesUnboundedTypeVariable() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(withFieldOneof(
                JavaFileObjects.forSourceLines(
                    "demo.Box",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import io.github.rawvoid.protovia.annotation.ProtoOneof;",
                    "@ProtoMessage public class Box<T> {",
                    "  @ProtoOneof({",
                    "    @ProtoOneof.Case(number = 10, of = Email.class),",
                    "    @ProtoOneof.Case(number = 11, of = Home.class)",
                    "  })",
                    "  public T data;",
                    "}")));
        assertThat(compilation).succeeded();
        assertThat(compilation)
            .generatedSourceFile("demo.BoxProtoCodec")
            .contentsAsUtf8String()
            .contains("Object f_data =");
        assertThat(compilation)
            .generatedSourceFile("demo.BoxProtoCodec")
            .contentsAsUtf8String()
            .contains("instanceof Email");
        assertThat(compilation)
            .generatedSourceFile("demo.BoxProtoCodec")
            .contentsAsUtf8String()
            .doesNotContain(" T ");
    }

    @Test
    void oneofEmptyCasesRejected() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(JavaFileObjects.forSourceLines(
                "demo.Bad",
                "package demo;",
                "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                "import io.github.rawvoid.protovia.annotation.ProtoOneof;",
                "@ProtoMessage public class Bad { @ProtoOneof({}) public Object target; }"));
        assertThat(compilation).hadErrorContaining("at least one @ProtoOneof.Case");
    }

    @Test
    void oneofAcceptsSingleWrapperCase() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                JavaFileObjects.forSourceLines(
                    "demo.Email",
                    "package demo;",
                    "public record Email(String value) {}"),
                JavaFileObjects.forSourceLines(
                    "demo.Holder",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import io.github.rawvoid.protovia.annotation.ProtoOneof;",
                    "@ProtoMessage public class Holder {",
                    "  @ProtoOneof({ @ProtoOneof.Case(number = 10, of = Email.class) })",
                    "  public Email target;",
                    "}"));
        assertThat(compilation).succeeded();
        assertThat(compilation)
            .generatedSourceFile("demo.HolderProtoCodec")
            .contentsAsUtf8String()
            .contains("instanceof Email");
        assertThat(compilation)
            .generatedSourceFile("demo.HolderProtoCodec")
            .contentsAsUtf8String()
            .contains("unexpected type");
    }

    @Test
    void oneofAcceptsNakedStringCase() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(JavaFileObjects.forSourceLines(
                "demo.Holder",
                "package demo;",
                "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                "import io.github.rawvoid.protovia.annotation.ProtoOneof;",
                "@ProtoMessage public class Holder {",
                "  @ProtoOneof({ @ProtoOneof.Case(number = 10, of = String.class, name = \"text\") })",
                "  public Object data;",
                "}"));
        assertThat(compilation).succeeded();
        assertThat(compilation)
            .generatedSourceFile("demo.HolderProtoCodec")
            .contentsAsUtf8String()
            .contains("instanceof String");
        assertThat(compilation)
            .generatedSourceFile("demo.HolderProtoCodec")
            .contentsAsUtf8String()
            .contains("readString()");
        assertThat(compilation)
            .generatedSourceFile("demo.HolderProtoCodec")
            .contentsAsUtf8String()
            .contains("writeStringNoTag(_c)");
        assertThat(compilation)
            .generatedSourceFile("demo.HolderProtoCodec")
            .contentsAsUtf8String()
            .doesNotContain("new String(");
    }

    @Test
    void oneofRejectsOverlappingCases() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                JavaFileObjects.forSourceLines(
                    "demo.Animal",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "@ProtoMessage public class Animal { @ProtoField(number = 1) public String name; }"),
                JavaFileObjects.forSourceLines(
                    "demo.Dog",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "@ProtoMessage public class Dog extends Animal { @ProtoField(number = 2) public int age; }"),
                JavaFileObjects.forSourceLines(
                    "demo.Holder",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import io.github.rawvoid.protovia.annotation.ProtoOneof;",
                    "@ProtoMessage public class Holder {",
                    "  @ProtoOneof({",
                    "    @ProtoOneof.Case(number = 10, of = Animal.class),",
                    "    @ProtoOneof.Case(number = 11, of = Dog.class)",
                    "  })",
                    "  public Animal target;",
                    "}"));
        assertThat(compilation).hadErrorContaining("overlap");
        org.junit.jupiter.api.Assertions.assertTrue(compilation.errors().stream().anyMatch(d ->
            d.getMessage(null).contains("overlap")
                && d.getSource() != null
                && d.getSource().getName().contains("Holder")));
    }

    @Test
    void oneofRejectsDuplicateOf() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(JavaFileObjects.forSourceLines(
                "demo.Holder",
                "package demo;",
                "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                "import io.github.rawvoid.protovia.annotation.ProtoOneof;",
                "@ProtoMessage public class Holder {",
                "  @ProtoOneof({",
                "    @ProtoOneof.Case(number = 10, of = String.class, name = \"a\"),",
                "    @ProtoOneof.Case(number = 11, of = String.class, name = \"b\")",
                "  })",
                "  public Object data;",
                "}"));
        assertThat(compilation).hadErrorContaining("overlap");
    }

    @Test
    void oneofCaseNumberCollidesWithField() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                JavaFileObjects.forSourceLines(
                    "demo.Email",
                    "package demo;",
                    "public record Email(String value) {}"),
                JavaFileObjects.forSourceLines(
                    "demo.Holder",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import io.github.rawvoid.protovia.annotation.ProtoOneof;",
                    "@ProtoMessage public class Holder {",
                    "  @ProtoField(number = 10) public String name;",
                    "  @ProtoOneof({ @ProtoOneof.Case(number = 10, of = Email.class) })",
                    "  public Email target;",
                    "}"));
        assertThat(compilation).hadErrorContaining("duplicate field number");
    }

    @Test
    void oneofRejectsContainerFieldTypes() {
        String message = "must be a reference type (not primitive, array, List, Set, Collection, Map, or Optional)";
        assertThat(compileOneofOn("java.util.List<String> target")).hadErrorContaining(message);
        assertThat(compileOneofOn("java.util.Set<String> target")).hadErrorContaining(message);
        assertThat(compileOneofOn("int target")).hadErrorContaining(message);
        assertThat(compileOneofOn("java.util.Optional<String> target")).hadErrorContaining(message);
        assertThat(compileOneofOn("String[] target")).hadErrorContaining(message);
    }

    @Test
    void oneofEmptyRecordCannotDeclareType() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                JavaFileObjects.forSourceLines(
                    "demo.Empty",
                    "package demo;",
                    "public record Empty() {}"),
                JavaFileObjects.forSourceLines(
                    "demo.Label",
                    "package demo;",
                    "public record Label(String s) {}"),
                JavaFileObjects.forSourceLines(
                    "demo.Holder",
                    "package demo;",
                    "import io.github.rawvoid.protovia.ProtoType;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import io.github.rawvoid.protovia.annotation.ProtoOneof;",
                    "@ProtoMessage public class Holder {",
                    "  @ProtoOneof({",
                    "    @ProtoOneof.Case(number = 10, of = Empty.class, type = ProtoType.SINT32),",
                    "    @ProtoOneof.Case(number = 11, of = Label.class)",
                    "  })",
                    "  public Object event;",
                    "}"));
        assertThat(compilation).hadErrorContaining("cannot declare type");
    }

    @Test
    void oneofAcceptsUnsealedInterface() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(withFieldOneof(
                JavaFileObjects.forSourceLines(
                    "demo.Contact",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import io.github.rawvoid.protovia.annotation.ProtoOneof;",
                    "@ProtoMessage public class Contact {",
                    "  @ProtoOneof({",
                    "    @ProtoOneof.Case(number = 10, of = Email.class),",
                    "    @ProtoOneof.Case(number = 11, of = Home.class)",
                    "  })",
                    "  public Target target;",
                    "}")));
        assertThat(compilation).succeeded();
        assertThat(compilation)
            .generatedSourceFile("demo.ContactProtoCodec")
            .contentsAsUtf8String()
            .contains("instanceof Email");
        assertThat(compilation)
            .generatedSourceFile("demo.ContactProtoCodec")
            .contentsAsUtf8String()
            .contains("else if (f_target instanceof Home");
    }

    @Test
    void oneofProtoMessageRecordIsSelfMessage() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                JavaFileObjects.forSourceLines(
                    "demo.Address",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "@ProtoMessage public record Address(",
                    "  @ProtoField(number = 1) String city,",
                    "  @ProtoField(number = 2) String street) {}"),
                JavaFileObjects.forSourceLines(
                    "demo.Bag",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import io.github.rawvoid.protovia.annotation.ProtoOneof;",
                    "@ProtoMessage public class Bag {",
                    "  @ProtoOneof({",
                    "    @ProtoOneof.Case(number = 10, of = String.class, name = \"text\"),",
                    "    @ProtoOneof.Case(number = 11, of = Address.class)",
                    "  })",
                    "  public Object data;",
                    "}"));
        assertThat(compilation).succeeded();
        assertThat(compilation)
            .generatedSourceFile("demo.BagProtoCodec")
            .contentsAsUtf8String()
            .contains("Address _cur = _raw instanceof Address _prev ? _prev : null;");
        assertThat(compilation)
            .generatedSourceFile("demo.BagProtoCodec")
            .contentsAsUtf8String()
            .contains("_val = _cur == null ? AddressProtoCodec.INSTANCE.readFrom(reader)"
                + " : AddressProtoCodec.INSTANCE.mergeFrom(reader, _cur);");
        assertThat(compilation)
            .generatedSourceFile("demo.BagProtoCodec")
            .contentsAsUtf8String()
            .contains("AddressProtoCodec.INSTANCE.writeTo(writer, _c)");
        assertThat(compilation)
            .generatedSourceFile("demo.BagProtoCodec")
            .contentsAsUtf8String()
            .doesNotContain("new Address(");
    }

    @Test
    void oneofOneComponentProtoMessageRecordIsNotFlattened() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                JavaFileObjects.forSourceLines(
                    "demo.City",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "@ProtoMessage public record City(@ProtoField(number = 1) String name) {}"),
                JavaFileObjects.forSourceLines(
                    "demo.Place",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import io.github.rawvoid.protovia.annotation.ProtoOneof;",
                    "@ProtoMessage public class Place {",
                    "  @ProtoOneof({ @ProtoOneof.Case(number = 1, of = City.class) })",
                    "  public City where;",
                    "}"));
        assertThat(compilation).succeeded();
        assertThat(compilation)
            .generatedSourceFile("demo.PlaceProtoCodec")
            .contentsAsUtf8String()
            .contains("City _cur = _raw instanceof City _prev ? _prev : null;");
        assertThat(compilation)
            .generatedSourceFile("demo.PlaceProtoCodec")
            .contentsAsUtf8String()
            .contains("_val = _cur == null ? CityProtoCodec.INSTANCE.readFrom(reader)"
                + " : CityProtoCodec.INSTANCE.mergeFrom(reader, _cur);");
        assertThat(compilation)
            .generatedSourceFile("demo.PlaceProtoCodec")
            .contentsAsUtf8String()
            .contains("CityProtoCodec.INSTANCE.writeTo(writer, _c)");
        assertThat(compilation)
            .generatedSourceFile("demo.PlaceProtoCodec")
            .contentsAsUtf8String()
            .doesNotContain("new City(");
        assertThat(compilation)
            .generatedSourceFile("demo.PlaceProtoCodec")
            .contentsAsUtf8String()
            .doesNotContain("reader.readString()");
    }

    @Test
    void oneofAcceptsSealedSubset() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                JavaFileObjects.forSourceLines(
                    "demo.Target",
                    "package demo;",
                    "public sealed interface Target permits Email, Home, Phone {}"),
                JavaFileObjects.forSourceLines(
                    "demo.Email",
                    "package demo;",
                    "public record Email(String value) implements Target {}"),
                JavaFileObjects.forSourceLines(
                    "demo.Addr",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "@ProtoMessage public record Addr(@ProtoField(number = 1) String city) {}"),
                JavaFileObjects.forSourceLines(
                    "demo.Home",
                    "package demo;",
                    "public record Home(Addr address) implements Target {}"),
                JavaFileObjects.forSourceLines(
                    "demo.Phone",
                    "package demo;",
                    "public record Phone(String n) implements Target {}"),
                JavaFileObjects.forSourceLines(
                    "demo.Contact",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import io.github.rawvoid.protovia.annotation.ProtoOneof;",
                    "@ProtoMessage public class Contact {",
                    "  @ProtoOneof({",
                    "    @ProtoOneof.Case(number = 10, of = Email.class),",
                    "    @ProtoOneof.Case(number = 11, of = Home.class)",
                    "  })",
                    "  public Target target;",
                    "}"));
        assertThat(compilation).succeeded();
        assertThat(compilation)
            .generatedSourceFile("demo.ContactProtoCodec")
            .contentsAsUtf8String()
            .contains("instanceof Email");
        assertThat(compilation)
            .generatedSourceFile("demo.ContactProtoCodec")
            .contentsAsUtf8String()
            .contains("else if (f_target instanceof Home");
        assertThat(compilation)
            .generatedSourceFile("demo.ContactProtoCodec")
            .contentsAsUtf8String()
            .doesNotContain("instanceof Phone");
    }

    @Test
    void oneofAcceptsNakedIntegerSint32() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(JavaFileObjects.forSourceLines(
                "demo.Holder",
                "package demo;",
                "import io.github.rawvoid.protovia.ProtoType;",
                "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                "import io.github.rawvoid.protovia.annotation.ProtoOneof;",
                "@ProtoMessage public class Holder {",
                "  @ProtoOneof({",
                "    @ProtoOneof.Case(number = 10, of = Integer.class, type = ProtoType.SINT32)",
                "  })",
                "  public Object data;",
                "}"));
        assertThat(compilation).succeeded();
        assertThat(compilation)
            .generatedSourceFile("demo.HolderProtoCodec")
            .contentsAsUtf8String()
            .contains("instanceof Integer");
        assertThat(compilation)
            .generatedSourceFile("demo.HolderProtoCodec")
            .contentsAsUtf8String()
            .contains("WireSpi.writeTag1SInt32");
        assertThat(compilation)
            .generatedSourceFile("demo.HolderProtoCodec")
            .contentsAsUtf8String()
            .contains("readSInt32()");
    }

    @Test
    void oneofCaseTypeEmitsSint32() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                JavaFileObjects.forSourceLines(
                    "demo.Event",
                    "package demo;",
                    "public sealed interface Event permits Count, Label {}"),
                JavaFileObjects.forSourceLines(
                    "demo.Count",
                    "package demo;",
                    "public record Count(int n) implements Event {}"),
                JavaFileObjects.forSourceLines(
                    "demo.Label",
                    "package demo;",
                    "public record Label(String s) implements Event {}"),
                JavaFileObjects.forSourceLines(
                    "demo.Holder",
                    "package demo;",
                    "import io.github.rawvoid.protovia.ProtoType;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import io.github.rawvoid.protovia.annotation.ProtoOneof;",
                    "@ProtoMessage public class Holder {",
                    "  @ProtoOneof({",
                    "    @ProtoOneof.Case(number = 10, of = Count.class, type = ProtoType.SINT32),",
                    "    @ProtoOneof.Case(number = 11, of = Label.class)",
                    "  })",
                    "  public Event event;",
                    "}"));
        assertThat(compilation).succeeded();
        assertThat(compilation)
            .generatedSourceFile("demo.HolderProtoCodec")
            .contentsAsUtf8String()
            .contains("WireSpi.writeTag1SInt32");
        assertThat(compilation)
            .generatedSourceFile("demo.HolderProtoCodec")
            .contentsAsUtf8String()
            .contains("CodedSize.sint32");
        assertThat(compilation)
            .generatedSourceFile("demo.HolderProtoCodec")
            .contentsAsUtf8String()
            .contains("readSInt32()");
    }

    @Test
    void oneofAcceptsNakedBytes() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(JavaFileObjects.forSourceLines(
                "demo.Holder",
                "package demo;",
                "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                "import io.github.rawvoid.protovia.annotation.ProtoOneof;",
                "@ProtoMessage public class Holder {",
                "  @ProtoOneof({ @ProtoOneof.Case(number = 10, of = byte[].class, name = \"blob\") })",
                "  public Object data;",
                "}"));
        assertThat(compilation).succeeded();
        assertThat(compilation)
            .generatedSourceFile("demo.HolderProtoCodec")
            .contentsAsUtf8String()
            .contains("instanceof byte[]");
        assertThat(compilation)
            .generatedSourceFile("demo.HolderProtoCodec")
            .contentsAsUtf8String()
            .contains("writeBytesNoTag");
    }

    @Test
    void oneofReusesWrappersWithDifferentNumbers() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(withFieldOneof(
                JavaFileObjects.forSourceLines(
                    "demo.Contact",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import io.github.rawvoid.protovia.annotation.ProtoOneof;",
                    "@ProtoMessage public class Contact {",
                    "  @ProtoOneof({",
                    "    @ProtoOneof.Case(number = 10, of = Email.class),",
                    "    @ProtoOneof.Case(number = 11, of = Home.class)",
                    "  })",
                    "  public Target target;",
                    "}"),
                JavaFileObjects.forSourceLines(
                    "demo.Alias",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import io.github.rawvoid.protovia.annotation.ProtoOneof;",
                    "@ProtoMessage public class Alias {",
                    "  @ProtoOneof({",
                    "    @ProtoOneof.Case(number = 1, of = Email.class),",
                    "    @ProtoOneof.Case(number = 2, of = Home.class)",
                    "  })",
                    "  public Target target;",
                    "}")));
        assertThat(compilation).succeeded();
        assertThat(compilation)
            .generatedSourceFile("demo.ContactProtoCodec")
            .contentsAsUtf8String()
            .contains("TAG_10");
        assertThat(compilation)
            .generatedSourceFile("demo.ContactProtoCodec")
            .contentsAsUtf8String()
            .contains("TAG_11");
        assertThat(compilation)
            .generatedSourceFile("demo.ContactProtoCodec")
            .contentsAsUtf8String()
            .doesNotContain("TAG_1 =");
        assertThat(compilation)
            .generatedSourceFile("demo.AliasProtoCodec")
            .contentsAsUtf8String()
            .contains("TAG_1");
        assertThat(compilation)
            .generatedSourceFile("demo.AliasProtoCodec")
            .contentsAsUtf8String()
            .contains("TAG_2");
        assertThat(compilation)
            .generatedSourceFile("demo.AliasProtoCodec")
            .contentsAsUtf8String()
            .doesNotContain("TAG_10");
        assertThat(compilation)
            .generatedSourceFile("demo.AliasProtoCodec")
            .contentsAsUtf8String()
            .doesNotContain("TAG_11");
    }

    @Test
    void oneofAllowsSamePackagePrivateCase() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                JavaFileObjects.forSourceLines(
                    "demo.LocalNote",
                    "package demo;",
                    "record LocalNote(String value) {}"),
                JavaFileObjects.forSourceLines(
                    "demo.Holder",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import io.github.rawvoid.protovia.annotation.ProtoOneof;",
                    "@ProtoMessage public class Holder {",
                    "  @ProtoOneof({ @ProtoOneof.Case(number = 10, of = LocalNote.class) })",
                    "  public Object note;",
                    "}"));
        assertThat(compilation).succeeded();
        assertThat(compilation).generatedSourceFile("demo.HolderProtoCodec");
    }

    @Test
    void oneofRejectsPrimitiveOf() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(JavaFileObjects.forSourceLines(
                "demo.Holder",
                "package demo;",
                "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                "import io.github.rawvoid.protovia.annotation.ProtoOneof;",
                "@ProtoMessage public class Holder {",
                "  @ProtoOneof({ @ProtoOneof.Case(number = 10, of = int.class) })",
                "  public Object data;",
                "}"));
        assertThat(compilation).hadErrorContaining(
            "must be a reference type (use Integer for int32)");
    }

    @Test
    void oneofRejectsGenericCaseType() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                JavaFileObjects.forSourceLines(
                    "demo.Box",
                    "package demo;",
                    "public record Box<T>(T v) {}"),
                JavaFileObjects.forSourceLines(
                    "demo.Holder",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import io.github.rawvoid.protovia.annotation.ProtoOneof;",
                    "@ProtoMessage public class Holder {",
                    "  @ProtoOneof({ @ProtoOneof.Case(number = 10, of = Box.class) })",
                    "  public Object data;",
                    "}"));
        assertThat(compilation).hadErrorContaining("cannot declare type parameters");
    }

    @Test
    void oneofRejectsPrivateNestedCase() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(JavaFileObjects.forSourceLines(
                "demo.Holder",
                "package demo;",
                "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                "import io.github.rawvoid.protovia.annotation.ProtoOneof;",
                "@ProtoMessage public class Holder {",
                "  private record Hidden(String value) {}",
                "  @ProtoOneof({ @ProtoOneof.Case(number = 10, of = Hidden.class) })",
                "  public Object data;",
                "}"));
        assertThat(compilation).hadErrorContaining("is not accessible");
    }

    @Test
    void oneofRejectsNonStaticInnerCase() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(JavaFileObjects.forSourceLines(
                "demo.Holder",
                "package demo;",
                "import io.github.rawvoid.protovia.annotation.ProtoField;",
                "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                "import io.github.rawvoid.protovia.annotation.ProtoOneof;",
                "@ProtoMessage public class Holder {",
                "  @ProtoMessage public class Inner { @ProtoField(number = 1) public String value; }",
                "  @ProtoOneof({ @ProtoOneof.Case(number = 10, of = Inner.class) })",
                "  public Object data;",
                "}"));
        assertThat(compilation).hadErrorContaining("is not accessible");
    }

    private static Compilation compileOneofOn(String fieldDecl) {
        return javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(JavaFileObjects.forSourceLines(
                "demo.Bad",
                "package demo;",
                "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                "import io.github.rawvoid.protovia.annotation.ProtoOneof;",
                "@ProtoMessage public class Bad {",
                "  @ProtoOneof({ @ProtoOneof.Case(number = 10, of = String.class, name = \"text\") })",
                "  public " + fieldDecl + ";",
                "}"));
    }

    private static java.util.List<javax.tools.JavaFileObject> withFieldOneof(
        javax.tools.JavaFileObject... extras) {
        java.util.ArrayList<javax.tools.JavaFileObject> files = new java.util.ArrayList<>();
        files.add(JavaFileObjects.forSourceLines(
            "demo.Target",
            "package demo;",
            "public interface Target {}"));
        files.add(JavaFileObjects.forSourceLines(
            "demo.Email",
            "package demo;",
            "public record Email(String value) implements Target {}"));
        files.add(JavaFileObjects.forSourceLines(
            "demo.Addr",
            "package demo;",
            "import io.github.rawvoid.protovia.annotation.ProtoField;",
            "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
            "@ProtoMessage public record Addr(@ProtoField(number = 1) String city) {}"));
        files.add(JavaFileObjects.forSourceLines(
            "demo.Home",
            "package demo;",
            "public record Home(Addr address) implements Target {}"));
        files.addAll(java.util.List.of(extras));
        return files;
    }
}
