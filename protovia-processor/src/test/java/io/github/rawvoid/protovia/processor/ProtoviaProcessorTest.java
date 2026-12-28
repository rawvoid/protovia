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

import javax.annotation.processing.SupportedSourceVersion;
import javax.lang.model.SourceVersion;

import static com.google.testing.compile.CompilationSubject.assertThat;
import static com.google.testing.compile.Compiler.javac;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Core validation and code generation tests for Protovia POJOs, records, enums, maps, cross-cutting oneof bindings, well-known types, and processor setup.
 *
 * @author Rawvoid
 */
class ProtoviaProcessorTest {

    @Test
    void generatesPojoAndRecordCodecs() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                JavaFileObjects.forSourceLines(
                    "demo.Person",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "@ProtoMessage",
                    "public class Person {",
                    "  @ProtoField(number = 1) private String name;",
                    "  @ProtoField(number = 2) private int age;",
                    "  public String getName() { return name; }",
                    "  public void setName(String name) { this.name = name; }",
                    "  public int getAge() { return age; }",
                    "  public void setAge(int age) { this.age = age; }",
                    "}"),
                JavaFileObjects.forSourceLines(
                    "demo.City",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "@ProtoMessage",
                    "public record City(@ProtoField(number = 1) String name) {}"));

        assertThat(compilation).succeeded();
        assertThat(compilation)
            .generatedSourceFile("demo.PersonProtoCodec")
            .contentsAsUtf8String()
            .contains("import io.github.rawvoid.protovia.runtime.Generated;\n");
        assertThat(compilation)
            .generatedSourceFile("demo.PersonProtoCodec")
            .contentsAsUtf8String()
            .contains("@Generated\npublic final class PersonProtoCodec");
        assertThat(compilation)
            .generatedSourceFile("demo.CityProtoCodec")
            .contentsAsUtf8String()
            .contains("@Generated\npublic final class CityProtoCodec");
    }

    @Test
    void privateFieldWithoutAccessorsFails() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(JavaFileObjects.forSourceLines(
                "demo.Bad",
                "package demo;",
                "import io.github.rawvoid.protovia.annotation.ProtoField;",
                "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                "@ProtoMessage",
                "public class Bad {",
                "  @ProtoField(number = 1) private int age;",
                "}"));
        assertThat(compilation).hadErrorContaining("needs an accessible JavaBean getter");
    }

    @Test
    void fieldAndGetterBothAnnotatedFails() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(JavaFileObjects.forSourceLines(
                "demo.Dup",
                "package demo;",
                "import io.github.rawvoid.protovia.annotation.ProtoField;",
                "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                "@ProtoMessage",
                "public class Dup {",
                "  @ProtoField(number = 1) private int age;",
                "  @ProtoField(number = 1) public int getAge() { return age; }",
                "}"));
        assertThat(compilation).hadErrorContaining("already annotated");
    }

    @Test
    void oneofOnFieldOccupiesNameEvenIfInvalid() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(JavaFileObjects.forSourceLines(
                "demo.Bad",
                "package demo;",
                "import io.github.rawvoid.protovia.annotation.ProtoField;",
                "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                "import io.github.rawvoid.protovia.annotation.ProtoOneof;",
                "@ProtoMessage",
                "public class Bad {",
                "  @ProtoOneof({}) public String data;",
                "  @ProtoField(number = 1) public String getData() { return data; }",
                "  public void setData(String data) { this.data = data; }",
                "}"));
        assertThat(compilation).hadErrorContaining("already annotated");
    }

    @Test
    void duplicateFieldNumberFails() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(JavaFileObjects.forSourceLines(
                "demo.Dup",
                "package demo;",
                "import io.github.rawvoid.protovia.annotation.ProtoField;",
                "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                "@ProtoMessage",
                "public class Dup {",
                "  @ProtoField(number = 1) public String a;",
                "  @ProtoField(number = 1) public String b;",
                "}"));
        assertThat(compilation).hadErrorContaining("duplicate field number");
    }

    @Test
    void reservedFieldNumberFails() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(JavaFileObjects.forSourceLines(
                "demo.Reserved",
                "package demo;",
                "import io.github.rawvoid.protovia.annotation.ProtoField;",
                "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                "@ProtoMessage",
                "public class Reserved {",
                "  @ProtoField(number = 19000) public String a;",
                "}"));
        assertThat(compilation).hadErrorContaining("invalid field number");
    }

    @Test
    void optionalPrimitiveFails() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(JavaFileObjects.forSourceLines(
                "demo.Opt",
                "package demo;",
                "import io.github.rawvoid.protovia.annotation.ProtoField;",
                "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                "@ProtoMessage",
                "public class Opt {",
                "  @ProtoField(number = 1, optional = true) public int age;",
                "}"));
        assertThat(compilation).hadErrorContaining("cannot be a primitive");
    }

    @Test
    void enumMissingZeroFails() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(JavaFileObjects.forSourceLines(
                "demo.Color",
                "package demo;",
                "import io.github.rawvoid.protovia.annotation.ProtoEnum;",
                "import io.github.rawvoid.protovia.annotation.ProtoEnumValue;",
                "@ProtoEnum",
                "public enum Color {",
                "  @ProtoEnumValue(1) RED",
                "}"));
        assertThat(compilation).hadErrorContaining("number 0");
    }

    @Test
    void mapKeyMustBeScalar() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                JavaFileObjects.forSourceLines(
                    "demo.Addr",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "@ProtoMessage",
                    "public class Addr { @ProtoField(number = 1) public String city; }"),
                JavaFileObjects.forSourceLines(
                    "demo.BadMap",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import java.util.Map;",
                    "@ProtoMessage",
                    "public class BadMap {",
                    "  @ProtoField(number = 1) public Map<Addr, String> values;",
                    "}"));
        assertThat(compilation).hadErrorContaining("map key");
    }

    @Test
    void unrecognizedCannotHaveNumber() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(JavaFileObjects.forSourceLines(
                "demo.Color",
                "package demo;",
                "import io.github.rawvoid.protovia.annotation.ProtoEnum;",
                "import io.github.rawvoid.protovia.annotation.ProtoEnumValue;",
                "import io.github.rawvoid.protovia.annotation.ProtoUnrecognized;",
                "@ProtoEnum public enum Color {",
                "  @ProtoEnumValue(0) UNKNOWN,",
                "  @ProtoUnrecognized @ProtoEnumValue(-1) UNRECOGNIZED",
                "}"));
        assertThat(compilation).hadErrorContaining("@ProtoUnrecognized");
    }

    @Test
    void fieldAndOneofCaseWithDistinctExportNamesCompile() {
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
                    "demo.Home",
                    "package demo;",
                    "public record Home(String city) implements Target {}"),
                JavaFileObjects.forSourceLines(
                    "demo.Mail",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import io.github.rawvoid.protovia.annotation.ProtoOneof;",
                    "@ProtoMessage public class Mail {",
                    "  @ProtoField(number = 1) public String email;",
                    "  @ProtoOneof({",
                    "    @ProtoOneof.Case(number = 10, of = Email.class, name = \"mail\"),",
                    "    @ProtoOneof.Case(number = 11, of = Home.class)",
                    "  })",
                    "  public Target target;",
                    "}"));
        assertThat(compilation).succeeded();
        assertThat(compilation)
            .generatedSourceFile("demo.MailProtoCodec")
            .contentsAsUtf8String()
            .contains("TAG_1");
        assertThat(compilation)
            .generatedSourceFile("demo.MailProtoCodec")
            .contentsAsUtf8String()
            .contains("TAG_10");
    }

    @Test
    void oneofPayloadCodecUsesParentPackage() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                JavaFileObjects.forSourceLines(
                    "other.Target",
                    "package other;",
                    "public sealed interface Target permits Email, Home {}"),
                JavaFileObjects.forSourceLines(
                    "other.Email",
                    "package other;",
                    "public record Email(String value) implements Target {}"),
                JavaFileObjects.forSourceLines(
                    "other.Addr",
                    "package other;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "@ProtoMessage public record Addr(@ProtoField(number = 1) String city) {}"),
                JavaFileObjects.forSourceLines(
                    "other.Home",
                    "package other;",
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
                    "    @ProtoOneof.Case(number = 10, of = other.Email.class),",
                    "    @ProtoOneof.Case(number = 11, of = other.Home.class)",
                    "  })",
                    "  public other.Target target;",
                    "}"));
        assertThat(compilation).succeeded();
        assertThat(compilation)
            .generatedSourceFile("demo.ContactProtoCodec")
            .contentsAsUtf8String()
            .contains("import other.AddrProtoCodec");
        assertThat(compilation)
            .generatedSourceFile("demo.ContactProtoCodec")
            .contentsAsUtf8String()
            .contains("AddrProtoCodec.INSTANCE");
    }

    @Test
    void stringCannotBeBytes() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(JavaFileObjects.forSourceLines(
                "demo.Bad",
                "package demo;",
                "import io.github.rawvoid.protovia.ProtoType;",
                "import io.github.rawvoid.protovia.annotation.ProtoField;",
                "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                "@ProtoMessage public class Bad {",
                "  @ProtoField(number = 1, type = ProtoType.BYTES) public String name;",
                "}"));
        assertThat(compilation).hadErrorContaining("ProtoType.BYTES");
    }

    @Test
    void oneofAndUnknownOnSameFieldFails() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(JavaFileObjects.forSourceLines(
                "demo.Bad",
                "package demo;",
                "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                "import io.github.rawvoid.protovia.annotation.ProtoOneof;",
                "import io.github.rawvoid.protovia.annotation.ProtoUnknown;",
                "@ProtoMessage",
                "public class Bad {",
                "  @ProtoOneof({}) @ProtoUnknown public String data;",
                "}"));
        assertThat(compilation).hadErrorContaining("cannot combine @ProtoOneof with @ProtoUnknown");
    }

    @Test
    void recordOneofOnComponentFieldOnAccessorFails() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(JavaFileObjects.forSourceLines(
                "demo.Box",
                "package demo;",
                "import io.github.rawvoid.protovia.annotation.ProtoField;",
                "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                "import io.github.rawvoid.protovia.annotation.ProtoOneof;",
                "@ProtoMessage",
                "public record Box(@ProtoOneof({}) String target) {",
                "  @ProtoField(number = 1) public String target() { return target; }",
                "}"));
        assertThat(compilation).hadErrorContaining("cannot combine @ProtoOneof with @ProtoField");
    }

    @Test
    void recordConflictingOneofAnnotationsDoNotBind() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(JavaFileObjects.forSourceLines(
                "demo.Box",
                "package demo;",
                "import io.github.rawvoid.protovia.annotation.ProtoField;",
                "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                "import io.github.rawvoid.protovia.annotation.ProtoOneof;",
                "@ProtoMessage",
                "public record Box(",
                "  @ProtoField(number = 10) String name,",
                "  @ProtoOneof({ @ProtoOneof.Case(number = 10, of = String.class, name = \"text\") }) Object data) {",
                "  @ProtoOneof({ @ProtoOneof.Case(number = 11, of = Integer.class) })",
                "  public Object data() { return data; }",
                "}"));
        assertThat(compilation).hadErrorContaining(
            "do not annotate both the record component and its accessor with @ProtoOneof");
        org.junit.jupiter.api.Assertions.assertTrue(compilation.errors().stream().noneMatch(d ->
            d.getMessage(null) != null && d.getMessage(null).contains("duplicate field number")));
    }

    @Test
    void wellKnownAnyAndWrappersUseBuiltinCodecs() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(JavaFileObjects.forSourceLines(
                "demo.Box",
                "package demo;",
                "import io.github.rawvoid.protovia.ProtoAny;",
                "import io.github.rawvoid.protovia.annotation.ProtoField;",
                "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                "import io.github.rawvoid.protovia.wkt.Int32Value;",
                "import java.time.Instant;",
                "@ProtoMessage(name = \"Box\", packageName = \"example.v1\")",
                "public class Box {",
                "  @ProtoField(number = 1) public Instant at;",
                "  @ProtoField(number = 2) public ProtoAny extra;",
                "  @ProtoField(number = 3) public Int32Value count;",
                "}"));
        assertThat(compilation).succeeded();
        assertThat(compilation)
            .generatedSourceFile("demo.BoxProtoCodec")
            .contentsAsUtf8String()
            .contains("return \"example.v1.Box\";");
        assertThat(compilation)
            .generatedSourceFile("demo.BoxProtoCodec")
            .contentsAsUtf8String()
            .contains("AnyProtoCodec.INSTANCE");
        assertThat(compilation)
            .generatedSourceFile("demo.BoxProtoCodec")
            .contentsAsUtf8String()
            .contains("WrapperProtoCodecs.INT32");
        assertThat(compilation)
            .generatedSourceFile("demo.BoxProtoCodec")
            .contentsAsUtf8String()
            .contains("TimestampProtoCodec.INSTANCE");
    }

    @Test
    void wellKnownWrapperRecordInOneofUsesMessageCodecAndProtoImport() throws Exception {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(JavaFileObjects.forSourceLines(
                "demo.Choice",
                "package demo;",
                "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                "import io.github.rawvoid.protovia.annotation.ProtoOneof;",
                "import io.github.rawvoid.protovia.wkt.Int32Value;",
                "@ProtoMessage",
                "public class Choice {",
                "  @ProtoOneof({",
                "    @ProtoOneof.Case(number = 1, of = Int32Value.class),",
                "    @ProtoOneof.Case(number = 2, of = String.class, name = \"text\")",
                "  })",
                "  public Object value;",
                "}"));
        assertThat(compilation).succeeded();
        assertThat(compilation)
            .generatedSourceFile("demo.ChoiceProtoCodec")
            .contentsAsUtf8String()
            .contains("WrapperProtoCodecs.INT32");
        assertThat(compilation)
            .generatedFile(javax.tools.StandardLocation.SOURCE_OUTPUT, "proto/demo/choice.proto")
            .contentsAsUtf8String()
            .contains("import \"google/protobuf/wrappers.proto\";");
        assertThat(compilation)
            .generatedFile(javax.tools.StandardLocation.SOURCE_OUTPUT, "proto/demo/choice.proto")
            .contentsAsUtf8String()
            .contains(".google.protobuf.Int32Value int32Value = 1;");
    }

    @Test
    void overloadedGettersAndSettersPickCompatibleOverloads() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(JavaFileObjects.forSourceLines(
                "demo.Overloaded",
                "package demo;",
                "import io.github.rawvoid.protovia.annotation.ProtoField;",
                "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                "@ProtoMessage",
                "public class Overloaded {",
                "  @ProtoField(number = 1) private String name;",
                "  @ProtoField(number = 2) private boolean active;",
                "  private String title;",
                "  public String getName() { return name; }",
                "  public String getName(int index) { return name; }",
                "  public void setName(String name) { this.name = name; }",
                "  public void setName(int index) {}",
                "  public String isActive() { return String.valueOf(active); }",
                "  public boolean getActive() { return active; }",
                "  public void setActive(String wrong) {}",
                "  public void setActive(boolean active) { this.active = active; }",
                "  @ProtoField(number = 3) public String getTitle() { return title; }",
                "  public String getTitle(int index) { return title; }",
                "  public void setTitle(int wrong) {}",
                "  public void setTitle(String title) { this.title = title; }",
                "}"));
        assertThat(compilation).succeeded();
        assertThat(compilation)
            .generatedSourceFile("demo.OverloadedProtoCodec")
            .contentsAsUtf8String()
            .contains("value.getName()");
        assertThat(compilation)
            .generatedSourceFile("demo.OverloadedProtoCodec")
            .contentsAsUtf8String()
            .contains("msg.setName(");
        assertThat(compilation)
            .generatedSourceFile("demo.OverloadedProtoCodec")
            .contentsAsUtf8String()
            .contains("value.getActive()");
        assertThat(compilation)
            .generatedSourceFile("demo.OverloadedProtoCodec")
            .contentsAsUtf8String()
            .contains("msg.setActive(");
        assertThat(compilation)
            .generatedSourceFile("demo.OverloadedProtoCodec")
            .contentsAsUtf8String()
            .contains("value.getTitle()");
        assertThat(compilation)
            .generatedSourceFile("demo.OverloadedProtoCodec")
            .contentsAsUtf8String()
            .contains("msg.setTitle(");
    }

    @Test
    void incompatibleSetterOverloadIsNotTreatedAsWritable() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(JavaFileObjects.forSourceLines(
                "demo.BadSetter",
                "package demo;",
                "import io.github.rawvoid.protovia.annotation.ProtoField;",
                "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                "@ProtoMessage",
                "public class BadSetter {",
                "  @ProtoField(number = 1) private String name;",
                "  public String getName() { return name; }",
                "  public void setName(int wrong) {}",
                "}"));
        assertThat(compilation).hadErrorContaining("cannot be instantiated");
    }

    @Test
    void unnamedDefaultPackageMessageFails() {
        Compilation pojo = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(JavaFileObjects.forSourceLines(
                "RootMessage",
                "import io.github.rawvoid.protovia.annotation.ProtoField;",
                "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                "@ProtoMessage",
                "public class RootMessage {",
                "  @ProtoField(number = 1) public String name;",
                "}"));
        assertThat(pojo).hadErrorContaining("cannot be in the default (unnamed) package");

        Compilation record = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(JavaFileObjects.forSourceLines(
                "RootRecord",
                "import io.github.rawvoid.protovia.annotation.ProtoField;",
                "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                "@ProtoMessage",
                "public record RootRecord(@ProtoField(number = 1) String name) {}"));
        assertThat(record).hadErrorContaining("cannot be in the default (unnamed) package");
    }

    @Test
    void crossPackageSameSimpleNameEnumsCompileInSameMessage() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                JavaFileObjects.forSourceLines(
                    "com.a.Status",
                    "package com.a;",
                    "import io.github.rawvoid.protovia.annotation.ProtoEnum;",
                    "import io.github.rawvoid.protovia.annotation.ProtoEnumValue;",
                    "@ProtoEnum public enum Status { @ProtoEnumValue(0) UNKNOWN, @ProtoEnumValue(1) A_ONE }"),
                JavaFileObjects.forSourceLines(
                    "com.b.Status",
                    "package com.b;",
                    "import io.github.rawvoid.protovia.annotation.ProtoEnum;",
                    "import io.github.rawvoid.protovia.annotation.ProtoEnumValue;",
                    "import io.github.rawvoid.protovia.annotation.ProtoUnrecognized;",
                    "@ProtoEnum public enum Status {",
                    "  @ProtoEnumValue(0) UNKNOWN,",
                    "  @ProtoEnumValue(2) B_TWO,",
                    "  @ProtoUnrecognized UNRECOGNIZED",
                    "}"),
                JavaFileObjects.forSourceLines(
                    "com.a_b.Status",
                    "package com.a_b;",
                    "import io.github.rawvoid.protovia.annotation.ProtoEnum;",
                    "import io.github.rawvoid.protovia.annotation.ProtoEnumValue;",
                    "@ProtoEnum public enum Status { @ProtoEnumValue(0) ZERO, @ProtoEnumValue(3) THREE }"),
                JavaFileObjects.forSourceLines(
                    "com.a.b_Status",
                    "package com.a;",
                    "import io.github.rawvoid.protovia.annotation.ProtoEnum;",
                    "import io.github.rawvoid.protovia.annotation.ProtoEnumValue;",
                    "@ProtoEnum public enum b_Status { @ProtoEnumValue(0) ZERO, @ProtoEnumValue(4) FOUR }"),
                JavaFileObjects.forSourceLines(
                    "demo.Holder",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import java.util.List;",
                    "import java.util.Map;",
                    "import java.util.Optional;",
                    "@ProtoMessage",
                    "public class Holder {",
                    "  @ProtoField(number = 1) public com.a.Status first;",
                    "  @ProtoField(number = 2) public com.b.Status second;",
                    "  @ProtoField(number = 3) public Optional<com.b.Status> optSecond = Optional.empty();",
                    "  @ProtoField(number = 4) public List<com.a.Status> firstList;",
                    "  @ProtoField(number = 5) public Map<String, com.b.Status> secondMap;",
                    "  @ProtoField(number = 6) public com.a_b.Status third;",
                    "  @ProtoField(number = 7) public com.a.b_Status fourth;",
                    "}"));
        assertThat(compilation).succeeded();
        assertThat(compilation)
            .generatedSourceFile("demo.HolderProtoCodec")
            .contentsAsUtf8String()
            .contains("private static int _enumNumber_com_a_Status(");
        assertThat(compilation)
            .generatedSourceFile("demo.HolderProtoCodec")
            .contentsAsUtf8String()
            .contains("private static Status _enumFrom_com_a_Status(");
        assertThat(compilation)
            .generatedSourceFile("demo.HolderProtoCodec")
            .contentsAsUtf8String()
            .contains("private static int _enumNumber_com_b_Status(");
        assertThat(compilation)
            .generatedSourceFile("demo.HolderProtoCodec")
            .contentsAsUtf8String()
            .contains("private static com.b.Status _enumFrom_com_b_Status(");
        assertThat(compilation)
            .generatedSourceFile("demo.HolderProtoCodec")
            .contentsAsUtf8String()
            .contains("private static int _enumNumber_com_a_0b_Status(");
        assertThat(compilation)
            .generatedSourceFile("demo.HolderProtoCodec")
            .contentsAsUtf8String()
            .contains("private static int _enumNumber_com_a_b_0Status(");
    }

    @Test
    void processorSupportsLatestRuntimeSourceVersionWithoutWarnings() {
        ProtoviaProcessor processor = new ProtoviaProcessor();
        assertEquals(SourceVersion.latestSupported(), processor.getSupportedSourceVersion());
        assertNull(ProtoviaProcessor.class.getAnnotation(SupportedSourceVersion.class));

        Compilation compilation = javac()
            .withOptions("--release", String.valueOf(Runtime.version().feature()), "-Werror")
            .withProcessors(processor)
            .compile(
                JavaFileObjects.forSourceLines(
                    "demo.Ping",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "@ProtoMessage public class Ping {",
                    "  @ProtoField(number = 1) public int value;",
                    "}"));
        assertThat(compilation).succeededWithoutWarnings();
    }
}
