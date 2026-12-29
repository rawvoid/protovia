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
 * Tests message- and package-level adapter discovery, {@code @ProtoAdapted} declarations, Instant overrides, and map key/value adapters.
 *
 * @author Rawvoid
 */
class AdapterDiscoveryProcessorTest {

    @Test
    void fieldLevelInstantOverrideIsScalarNotTimestamp() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                instantAdapter(),
                JavaFileObjects.forSourceLines(
                    "demo.Audit",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import java.time.Instant;",
                    "@ProtoMessage public class Audit {",
                    "  @ProtoField(number = 1) public String id;",
                    "  @ProtoField(number = 2, adapter = InstantEpochMilli.class) public Instant created;",
                    "  @ProtoField(number = 3) public Instant published;",
                    "}"));
        assertThat(compilation).succeeded();
        assertThat(compilation)
            .generatedSourceFile("demo.AuditProtoCodec")
            .contentsAsUtf8String()
            .contains("InstantEpochMilli.INSTANCE.toWire");
        assertThat(compilation)
            .generatedSourceFile("demo.AuditProtoCodec")
            .contentsAsUtf8String()
            .contains("InstantEpochMilli.INSTANCE.fromWire");
        assertThat(compilation)
            .generatedSourceFile("demo.AuditProtoCodec")
            .contentsAsUtf8String()
            .contains("WireSpi.writeTag1Int64(writer, TAG_2, _wire_2)");
        assertThat(compilation)
            .generatedSourceFile("demo.AuditProtoCodec")
            .contentsAsUtf8String()
            .contains("TimestampProtoCodec.INSTANCE");
        assertThat(compilation)
            .generatedSourceFile("demo.AuditProtoCodec")
            .contentsAsUtf8String()
            .doesNotContain("TimestampProtoCodec.INSTANCE.writeTo(writer, f_created)");
    }

    @Test
    void mapValueAdapterConvertsThenSkipsOnWire() throws Exception {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                localDateAdapter(),
                JavaFileObjects.forSourceLines(
                    "demo.Holder",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import java.time.LocalDate;",
                    "import java.util.Map;",
                    "@ProtoMessage public class Holder {",
                    "  @ProtoField(number = 5, valueAdapter = LocalDateEpochDay.class)",
                    "  public Map<String, LocalDate> dates;",
                    "}"));
        assertThat(compilation).succeeded();
        assertThat(compilation)
            .generatedSourceFile("demo.HolderProtoCodec")
            .contentsAsUtf8String()
            .contains("int _vWire = LocalDateEpochDay.INSTANCE.toWire(v)");
        assertThat(compilation)
            .generatedSourceFile("demo.HolderProtoCodec")
            .contentsAsUtf8String()
            .contains("if (_vWire != 0)");
        assertThat(compilation)
            .generatedSourceFile("demo.HolderProtoCodec")
            .contentsAsUtf8String()
            .contains("int _vWire = 0");
        assertThat(compilation)
            .generatedSourceFile("demo.HolderProtoCodec")
            .contentsAsUtf8String()
            .contains("LocalDateEpochDay.INSTANCE.fromWire(_vWire)");
        assertThat(compilation)
            .generatedSourceFile("demo.HolderProtoCodec")
            .contentsAsUtf8String()
            .doesNotContain("fromWire(\"\")");
        assertThat(compilation)
            .generatedSourceFile("demo.HolderProtoCodec")
            .contentsAsUtf8String()
            .doesNotContain("fromWire(0)");
        String source = compilation.generatedSourceFile("demo.HolderProtoCodec")
            .orElseThrow()
            .getCharContent(false)
            .toString();
        if (source.indexOf("reader.popLimit(_oldLimit)") >= source.lastIndexOf("fromWire(_vWire)")) {
            throw new AssertionError("fromWire must run after popLimit:\n" + source);
        }
    }

    @Test
    void mapKeyBytesAdapterFailsWithE14() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                uuidBytesAdapter(),
                JavaFileObjects.forSourceLines(
                    "demo.Holder",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import java.util.Map;",
                    "import java.util.UUID;",
                    "@ProtoMessage public class Holder {",
                    "  @ProtoField(number = 1, keyAdapter = UuidBytes.class) public Map<UUID, String> ids;",
                    "}"));
        assertThat(compilation).hadErrorContaining(
            "map key of field 'ids' must be an integral type, bool, or string");
    }

    @Test
    void mapBytesValueAdapterSkipsOnLength() throws Exception {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                uuidBytesAdapter(),
                JavaFileObjects.forSourceLines(
                    "demo.Holder",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import java.util.Map;",
                    "import java.util.UUID;",
                    "@ProtoMessage public class Holder {",
                    "  @ProtoField(number = 1, valueAdapter = UuidBytes.class) public Map<String, UUID> ids;",
                    "}"));
        assertThat(compilation).succeeded();
        assertThat(compilation)
            .generatedSourceFile("demo.HolderProtoCodec")
            .contentsAsUtf8String()
            .contains("vWire.length != 0");
        assertThat(compilation)
            .generatedSourceFile("demo.HolderProtoCodec")
            .contentsAsUtf8String()
            .doesNotContain("if (_vWire != 0)");
        String source = compilation.generatedSourceFile("demo.HolderProtoCodec")
            .orElseThrow()
            .getCharContent(false)
            .toString();
        assertThat(compilation)
            .generatedSourceFile("demo.HolderProtoCodec")
            .contentsAsUtf8String()
            .contains("byte[] _vWire = null;");
        assertThat(compilation)
            .generatedSourceFile("demo.HolderProtoCodec")
            .contentsAsUtf8String()
            .doesNotContain("byte[] _vWire = new byte[0]");
        assertThat(compilation)
            .generatedSourceFile("demo.HolderProtoCodec")
            .contentsAsUtf8String()
            .contains("if (_vWire == null)");
        assertThat(compilation)
            .generatedSourceFile("demo.HolderProtoCodec")
            .contentsAsUtf8String()
            .contains("_vWire = new byte[0];");
        int popLimitIdx = source.indexOf("reader.popLimit(_oldLimit)");
        int lazyIdx = source.indexOf("if (_vWire == null)", popLimitIdx);
        int fromWireIdx = source.lastIndexOf("UuidBytes.INSTANCE.fromWire(_vWire)");
        if (!(popLimitIdx >= 0 && popLimitIdx < lazyIdx && lazyIdx < fromWireIdx)) {
            throw new AssertionError("expected popLimit < lazy init < fromWire:\n" + source);
        }
    }

    @Test
    void messageLevelAdaptersApplyToTwoLocalDateFields() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                localDateAdapter(),
                JavaFileObjects.forSourceLines(
                    "demo.Person",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoUseAdapters;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import java.time.LocalDate;",
                    "@ProtoMessage",
                    "@ProtoUseAdapters(LocalDateEpochDay.class)",
                    "public class Person {",
                    "  @ProtoField(number = 1) public LocalDate birth;",
                    "  @ProtoField(number = 2) public LocalDate hired;",
                    "}"));
        assertThat(compilation).succeeded();
        assertThat(compilation)
            .generatedSourceFile("demo.PersonProtoCodec")
            .contentsAsUtf8String()
            .contains("LocalDateEpochDay.INSTANCE.toWire(f_birth)");
        assertThat(compilation)
            .generatedSourceFile("demo.PersonProtoCodec")
            .contentsAsUtf8String()
            .contains("LocalDateEpochDay.INSTANCE.toWire(f_hired)");
        assertThat(compilation)
            .generatedSourceFile("demo.PersonProtoCodec")
            .contentsAsUtf8String()
            .contains("LocalDateEpochDay.INSTANCE.fromWire");
    }

    @Test
    void fieldLevelAdapterOverridesMessageLevel() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                localDateAdapter(),
                localDateIsoAdapter(),
                JavaFileObjects.forSourceLines(
                    "demo.Person",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoUseAdapters;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import java.time.LocalDate;",
                    "@ProtoMessage",
                    "@ProtoUseAdapters(LocalDateEpochDay.class)",
                    "public class Person {",
                    "  @ProtoField(number = 1) public LocalDate birth;",
                    "  @ProtoField(number = 2, adapter = LocalDateIso.class) public LocalDate hired;",
                    "}"));
        assertThat(compilation).succeeded();
        assertThat(compilation)
            .generatedSourceFile("demo.PersonProtoCodec")
            .contentsAsUtf8String()
            .contains("LocalDateEpochDay.INSTANCE.toWire(f_birth)");
        assertThat(compilation)
            .generatedSourceFile("demo.PersonProtoCodec")
            .contentsAsUtf8String()
            .contains("LocalDateIso.INSTANCE.toWire(f_hired)");
    }

    @Test
    void messageLevelAdaptersDoNotEmitUnsupportedType() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                localDateAdapter(),
                JavaFileObjects.forSourceLines(
                    "demo.Person",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoUseAdapters;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import java.time.LocalDate;",
                    "@ProtoMessage",
                    "@ProtoUseAdapters(LocalDateEpochDay.class)",
                    "public class Person {",
                    "  @ProtoField(number = 1) public LocalDate birth;",
                    "}"));
        assertThat(compilation).succeeded();
        assertThat(compilation)
            .generatedSourceFile("demo.PersonProtoCodec")
            .contentsAsUtf8String()
            .contains("LocalDateEpochDay.INSTANCE.toWire");
    }

    @Test
    void classLevelInstantOverrideLeavesSiblingAsTimestamp() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                instantAdapter(),
                JavaFileObjects.forSourceLines(
                    "demo.Event",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoUseAdapters;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import java.time.Instant;",
                    "@ProtoMessage",
                    "@ProtoUseAdapters(InstantEpochMilli.class)",
                    "public class Event {",
                    "  @ProtoField(number = 1) public Instant created;",
                    "  @ProtoField(number = 2) public Instant updated;",
                    "}"),
                JavaFileObjects.forSourceLines(
                    "demo.Timed",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import java.time.Instant;",
                    "@ProtoMessage public class Timed {",
                    "  @ProtoField(number = 1) public Instant at;",
                    "}"));
        assertThat(compilation).succeeded();
        assertThat(compilation)
            .generatedSourceFile("demo.EventProtoCodec")
            .contentsAsUtf8String()
            .contains("InstantEpochMilli.INSTANCE.toWire(f_created)");
        assertThat(compilation)
            .generatedSourceFile("demo.EventProtoCodec")
            .contentsAsUtf8String()
            .contains("InstantEpochMilli.INSTANCE.toWire(f_updated)");
        assertThat(compilation)
            .generatedSourceFile("demo.EventProtoCodec")
            .contentsAsUtf8String()
            .doesNotContain("TimestampProtoCodec");
        assertThat(compilation)
            .generatedSourceFile("demo.TimedProtoCodec")
            .contentsAsUtf8String()
            .contains("TimestampProtoCodec.INSTANCE");
        assertThat(compilation)
            .generatedSourceFile("demo.TimedProtoCodec")
            .contentsAsUtf8String()
            .doesNotContain("InstantEpochMilli");
    }

    @Test
    void classLevelIntegerAdapterUsesReferencePresence() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                alwaysWriteIntAdapter(),
                JavaFileObjects.forSourceLines(
                    "demo.Counter",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoUseAdapters;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "@ProtoMessage",
                    "@ProtoUseAdapters(AlwaysWriteInt.class)",
                    "public class Counter {",
                    "  @ProtoField(number = 1) public Integer count;",
                    "}"));
        assertThat(compilation).succeeded();
        assertThat(compilation)
            .generatedSourceFile("demo.CounterProtoCodec")
            .contentsAsUtf8String()
            .contains("if (f_count != null)");
        assertThat(compilation)
            .generatedSourceFile("demo.CounterProtoCodec")
            .contentsAsUtf8String()
            .doesNotContain("f_count != 0");
        assertThat(compilation)
            .generatedSourceFile("demo.CounterProtoCodec")
            .contentsAsUtf8String()
            .contains("AlwaysWriteInt.INSTANCE.toWire");
    }

    @Test
    void protoAdaptedJavaTypeMismatchIsE8() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                localDateAdapter(),
                JavaFileObjects.forSourceLines(
                    "demo.Money",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoAdapted;",
                    "@ProtoAdapted(LocalDateEpochDay.class)",
                    "public record Money(long cents) {}"),
                JavaFileObjects.forSourceLines(
                    "demo.Order",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "@ProtoMessage public class Order {",
                    "  @ProtoField(number = 1) public Money total;",
                    "}"));
        assertThat(compilation).hadErrorContaining("handles LocalDate, not Money");
        assertThat(compilation).failed();
    }

    @Test
    void protoAdaptedOnMoneyWorks() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                moneyType(),
                moneyCentsRecordAdapter(),
                JavaFileObjects.forSourceLines(
                    "demo.Order",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "@ProtoMessage public class Order {",
                    "  @ProtoField(number = 1) public Money total;",
                    "}"));
        assertThat(compilation).succeeded();
        assertThat(compilation)
            .generatedSourceFile("demo.OrderProtoCodec")
            .contentsAsUtf8String()
            .contains("MoneyCents.INSTANCE.toWire");
        assertThat(compilation)
            .generatedSourceFile("demo.OrderProtoCodec")
            .contentsAsUtf8String()
            .contains("MoneyCents.INSTANCE.fromWire");
        assertThat(compilation)
            .generatedSourceFile("demo.OrderProtoCodec")
            .contentsAsUtf8String()
            .contains("if (f_total != null)");
    }

    @Test
    void protoAdaptedIsNotInherited() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                moneyClass(),
                moneyCentsClassAdapter(),
                JavaFileObjects.forSourceLines(
                    "demo.SpecialMoney",
                    "package demo;",
                    "public class SpecialMoney extends Money {}"),
                JavaFileObjects.forSourceLines(
                    "demo.Order",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "@ProtoMessage public class Order {",
                    "  @ProtoField(number = 1) public SpecialMoney extra;",
                    "}"));
        assertThat(compilation).hadErrorContaining("unsupported type");
    }

    @Test
    void protoAdaptedOnProtoMessageIsE12() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                addressJsonAdapter(),
                JavaFileObjects.forSourceLines(
                    "demo.Address",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoAdapted;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "@ProtoMessage",
                    "@ProtoAdapted(AddressJson.class)",
                    "public class Address {",
                    "  @ProtoField(number = 1) public String city;",
                    "}"),
                JavaFileObjects.forSourceLines(
                    "demo.Person",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "@ProtoMessage public class Person {",
                    "  @ProtoField(number = 1) public Address home;",
                    "}"));
        assertThat(compilation).hadErrorContaining(
            "@ProtoAdapted cannot be applied to @ProtoMessage type Address");
    }

    @Test
    void duplicateJavaTypeInProtoUseAdaptersIsE13() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                localDateAdapter(),
                localDateIsoAdapter(),
                JavaFileObjects.forSourceLines(
                    "demo.Person",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoUseAdapters;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import java.time.LocalDate;",
                    "@ProtoMessage",
                    "@ProtoUseAdapters({LocalDateEpochDay.class, LocalDateIso.class})",
                    "public class Person {",
                    "  @ProtoField(number = 1) public LocalDate birth;",
                    "}"));
        assertThat(compilation).hadErrorContaining("duplicate adapter for LocalDate");
    }

    @Test
    void packageInfoAdaptersApplyInSameCompile() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                localDateAdapter(),
                uuidAdapter(),
                JavaFileObjects.forSourceLines(
                    "demo.package-info",
                    "@ProtoUseAdapters({LocalDateEpochDay.class, UuidString.class})",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoUseAdapters;"),
                JavaFileObjects.forSourceLines(
                    "demo.Person",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import java.time.LocalDate;",
                    "import java.util.UUID;",
                    "@ProtoMessage public class Person {",
                    "  @ProtoField(number = 1) public LocalDate birth;",
                    "  @ProtoField(number = 2) public UUID id;",
                    "}"));
        assertThat(compilation).succeeded();
        assertThat(compilation)
            .generatedSourceFile("demo.PersonProtoCodec")
            .contentsAsUtf8String()
            .contains("LocalDateEpochDay.INSTANCE.toWire");
        assertThat(compilation)
            .generatedSourceFile("demo.PersonProtoCodec")
            .contentsAsUtf8String()
            .contains("UuidString.INSTANCE.toWire");
    }

    @Test
    void protoUseAdaptersAdaptMapKeyAndValueWithWireLocals() throws Exception {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                localDateAdapter(),
                uuidAdapter(),
                JavaFileObjects.forSourceLines(
                    "demo.Holder",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoUseAdapters;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import java.time.LocalDate;",
                    "import java.util.Map;",
                    "import java.util.UUID;",
                    "@ProtoMessage",
                    "@ProtoUseAdapters({UuidString.class, LocalDateEpochDay.class})",
                    "public class Holder {",
                    "  @ProtoField(number = 1) public Map<UUID, LocalDate> ids;",
                    "}"));
        assertThat(compilation).succeeded();
        assertThat(compilation)
            .generatedSourceFile("demo.HolderProtoCodec")
            .contentsAsUtf8String()
            .contains("String _kWire = \"\"");
        assertThat(compilation)
            .generatedSourceFile("demo.HolderProtoCodec")
            .contentsAsUtf8String()
            .doesNotContain("fromWire(\"\")");
        assertThat(compilation)
            .generatedSourceFile("demo.HolderProtoCodec")
            .contentsAsUtf8String()
            .contains("UuidString.INSTANCE.fromWire(_kWire)");
        assertThat(compilation)
            .generatedSourceFile("demo.HolderProtoCodec")
            .contentsAsUtf8String()
            .contains("LocalDateEpochDay.INSTANCE.fromWire(_vWire)");
        String source = compilation.generatedSourceFile("demo.HolderProtoCodec")
            .orElseThrow()
            .getCharContent(false)
            .toString();
        if (source.indexOf("reader.popLimit(_oldLimit)") >= source.lastIndexOf("fromWire(_kWire)")) {
            throw new AssertionError("fromWire must run after popLimit:\n" + source);
        }
    }

    @Test
    void wrongMapFieldAdapterIsE8EvenWhenDiscoveryMatchesASide() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                localDateAdapter(),
                uuidAdapter(),
                JavaFileObjects.forSourceLines(
                    "demo.Holder",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoUseAdapters;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import java.time.LocalDate;",
                    "import java.util.Map;",
                    "@ProtoMessage",
                    "@ProtoUseAdapters(LocalDateEpochDay.class)",
                    "public class Holder {",
                    "  @ProtoField(number = 1, adapter = UuidString.class)",
                    "  public Map<String, LocalDate> dates;",
                    "}"));
        assertThat(compilation).hadErrorContaining("cannot use adapter; use keyAdapter / valueAdapter");
        assertThat(compilation).failed();
    }

    @Test
    void wrongFieldAdapterDoesNotFallThroughToMessageAdapters() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                localDateAdapter(),
                uuidAdapter(),
                JavaFileObjects.forSourceLines(
                    "demo.Person",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoUseAdapters;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import java.time.LocalDate;",
                    "@ProtoMessage",
                    "@ProtoUseAdapters(LocalDateEpochDay.class)",
                    "public class Person {",
                    "  @ProtoField(number = 1, adapter = UuidString.class) public LocalDate birthDate;",
                    "}"));
        assertThat(compilation).hadErrorContaining("handles UUID, not LocalDate");
        assertThat(compilation).failed();
    }

    @Test
    void mapFieldAdapterMatchingNeitherSideIsE8() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                uuidAdapter(),
                JavaFileObjects.forSourceLines(
                    "demo.Holder",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import java.util.Map;",
                    "@ProtoMessage public class Holder {",
                    "  @ProtoField(number = 1, adapter = UuidString.class)",
                    "  public Map<String, Integer> scores;",
                    "}"));
        assertThat(compilation).hadErrorContaining("cannot use adapter; use keyAdapter / valueAdapter");
    }

    @Test
    void mapKeyAndValueAdaptersSupportSameAndDifferentTypes() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                uuidAdapter(),
                uuidBytesAdapter(),
                localDateAdapter(),
                JavaFileObjects.forSourceLines(
                    "demo.Holder",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoDeterministic;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import java.time.LocalDate;",
                    "import java.util.Map;",
                    "import java.util.UUID;",
                    "@ProtoMessage public class Holder {",
                    "  @ProtoField(number = 1, keyAdapter = UuidString.class, valueAdapter = UuidBytes.class)",
                    "  public Map<UUID, UUID> links;",
                    "  @ProtoField(number = 2, keyAdapter = UuidString.class, valueAdapter = UuidBytes.class)",
                    "  @ProtoDeterministic",
                    "  public Map<UUID, UUID> detLinks;",
                    "  @ProtoField(number = 3, keyAdapter = UuidString.class, valueAdapter = LocalDateEpochDay.class)",
                    "  public Map<UUID, LocalDate> dates;",
                    "}"));
        assertThat(compilation).succeededWithoutWarnings();
        assertThat(compilation)
            .generatedSourceFile("demo.HolderProtoCodec")
            .contentsAsUtf8String()
            .contains("UuidString.INSTANCE.toWire(k)");
        assertThat(compilation)
            .generatedSourceFile("demo.HolderProtoCodec")
            .contentsAsUtf8String()
            .contains("UuidBytes.INSTANCE.toWire(v)");
        assertThat(compilation)
            .generatedSourceFile("demo.HolderProtoCodec")
            .contentsAsUtf8String()
            .contains("LocalDateEpochDay.INSTANCE.toWire(v)");
    }

    @Test
    void mapSideAdapterOverridesWhileOtherSideInheritsProtoUseAdapters() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                uuidAdapter(),
                uuidBytesAdapter(),
                JavaFileObjects.forSourceLines(
                    "demo.Holder",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoUseAdapters;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import java.util.Map;",
                    "import java.util.UUID;",
                    "@ProtoMessage @ProtoUseAdapters(UuidString.class)",
                    "public class Holder {",
                    "  @ProtoField(number = 1, valueAdapter = UuidBytes.class)",
                    "  public Map<UUID, UUID> links;",
                    "}"));
        assertThat(compilation).succeededWithoutWarnings();
        assertThat(compilation)
            .generatedSourceFile("demo.HolderProtoCodec")
            .contentsAsUtf8String()
            .contains("UuidString.INSTANCE.toWire(k)");
        assertThat(compilation)
            .generatedSourceFile("demo.HolderProtoCodec")
            .contentsAsUtf8String()
            .contains("UuidBytes.INSTANCE.toWire(v)");
    }

    @Test
    void mapKeyAndValueAdaptersValidateSideAndContainer() {
        // Mismatched keyAdapter must not fall through to @ProtoUseAdapters
        Compilation badKey = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                uuidAdapter(),
                localDateAdapter(),
                JavaFileObjects.forSourceLines(
                    "demo.Holder",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoUseAdapters;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import java.time.LocalDate;",
                    "import java.util.Map;",
                    "import java.util.UUID;",
                    "@ProtoMessage @ProtoUseAdapters(UuidString.class)",
                    "public class Holder {",
                    "  @ProtoField(number = 1, keyAdapter = LocalDateEpochDay.class)",
                    "  public Map<UUID, String> bad;",
                    "}"));
        assertThat(badKey).hadErrorContaining("handles LocalDate, not UUID");

        // Mismatched valueAdapter must not fall through to @ProtoUseAdapters
        Compilation badVal = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                uuidAdapter(),
                localDateAdapter(),
                JavaFileObjects.forSourceLines(
                    "demo.Holder",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoUseAdapters;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import java.time.LocalDate;",
                    "import java.util.Map;",
                    "import java.util.UUID;",
                    "@ProtoMessage @ProtoUseAdapters(LocalDateEpochDay.class)",
                    "public class Holder {",
                    "  @ProtoField(number = 1, valueAdapter = UuidString.class)",
                    "  public Map<String, LocalDate> bad;",
                    "}"));
        assertThat(badVal).hadErrorContaining("handles UUID, not LocalDate");

        // keyAdapter / valueAdapter rejected on singular and repeated fields
        Compilation badSingular = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                uuidAdapter(),
                JavaFileObjects.forSourceLines(
                    "demo.Holder",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import java.util.UUID;",
                    "@ProtoMessage public class Holder {",
                    "  @ProtoField(number = 1, keyAdapter = UuidString.class) public UUID id;",
                    "}"));
        assertThat(badSingular).hadErrorContaining("keyAdapter / valueAdapter can only be used on Map fields");

        Compilation badRepeated = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                uuidAdapter(),
                JavaFileObjects.forSourceLines(
                    "demo.Holder",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import java.util.List;",
                    "import java.util.UUID;",
                    "@ProtoMessage public class Holder {",
                    "  @ProtoField(number = 1, valueAdapter = UuidString.class) public List<UUID> ids;",
                    "}"));
        assertThat(badRepeated).hadErrorContaining("keyAdapter / valueAdapter can only be used on Map fields");

        // Enum map key still rejected cleanly without NPE
        Compilation enumKey = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                JavaFileObjects.forSourceLines(
                    "demo.State",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoEnum;",
                    "import io.github.rawvoid.protovia.annotation.ProtoEnumValue;",
                    "@ProtoEnum public enum State { @ProtoEnumValue(0) ZERO }",
                    ""),
                JavaFileObjects.forSourceLines(
                    "demo.Holder",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import java.util.Map;",
                    "@ProtoMessage public class Holder {",
                    "  @ProtoField(number = 1) public Map<State, String> byState;",
                    "}"));
        assertThat(enumKey).hadErrorContaining("map key of field 'byState' must be an integral type, bool, or string");
    }

    private static javax.tools.JavaFileObject addressJsonAdapter() {
        return JavaFileObjects.forSourceLines(
            "demo.AddressJson",
            "package demo;",
            "import io.github.rawvoid.protovia.ProtoType;",
            "import io.github.rawvoid.protovia.annotation.ProtoScalar;",
            "import io.github.rawvoid.protovia.ProtoAdapter;",
            "@ProtoScalar(ProtoType.STRING)",
            "public final class AddressJson implements ProtoAdapter<Address, String> {",
            "  public static final AddressJson INSTANCE = new AddressJson();",
            "  public String toWire(Address value) { return value.city; }",
            "  public Address fromWire(String wire) { Address a = new Address(); a.city = wire; return a; }",
            "}");
    }

    private static javax.tools.JavaFileObject alwaysWriteIntAdapter() {
        return JavaFileObjects.forSourceLines(
            "demo.AlwaysWriteInt",
            "package demo;",
            "import io.github.rawvoid.protovia.ProtoType;",
            "import io.github.rawvoid.protovia.annotation.ProtoScalar;",
            "import io.github.rawvoid.protovia.ProtoAdapter;",
            "@ProtoScalar(ProtoType.INT32)",
            "public final class AlwaysWriteInt implements ProtoAdapter<Integer, Integer> {",
            "  public static final AlwaysWriteInt INSTANCE = new AlwaysWriteInt();",
            "  public Integer toWire(Integer value) { return value; }",
            "  public Integer fromWire(Integer wire) { return wire; }",
            "}");
    }

    private static javax.tools.JavaFileObject instantAdapter() {
        return JavaFileObjects.forSourceLines(
            "demo.InstantEpochMilli",
            "package demo;",
            "import io.github.rawvoid.protovia.ProtoType;",
            "import io.github.rawvoid.protovia.annotation.ProtoScalar;",
            "import io.github.rawvoid.protovia.ProtoAdapter;",
            "import java.time.Instant;",
            "@ProtoScalar(ProtoType.INT64)",
            "public final class InstantEpochMilli implements ProtoAdapter<Instant, Long> {",
            "  public static final InstantEpochMilli INSTANCE = new InstantEpochMilli();",
            "  public Long toWire(Instant value) { return value.toEpochMilli(); }",
            "  public Instant fromWire(Long wire) { return Instant.ofEpochMilli(wire); }",
            "}");
    }

    private static javax.tools.JavaFileObject localDateIsoAdapter() {
        return JavaFileObjects.forSourceLines(
            "demo.LocalDateIso",
            "package demo;",
            "import io.github.rawvoid.protovia.ProtoType;",
            "import io.github.rawvoid.protovia.annotation.ProtoScalar;",
            "import io.github.rawvoid.protovia.ProtoAdapter;",
            "import java.time.LocalDate;",
            "@ProtoScalar(ProtoType.STRING)",
            "public final class LocalDateIso implements ProtoAdapter<LocalDate, String> {",
            "  public static final LocalDateIso INSTANCE = new LocalDateIso();",
            "  public String toWire(LocalDate value) { return value.toString(); }",
            "  public LocalDate fromWire(String wire) { return LocalDate.parse(wire); }",
            "}");
    }

    private static javax.tools.JavaFileObject moneyCentsClassAdapter() {
        return JavaFileObjects.forSourceLines(
            "demo.MoneyCents",
            "package demo;",
            "import io.github.rawvoid.protovia.ProtoType;",
            "import io.github.rawvoid.protovia.annotation.ProtoScalar;",
            "import io.github.rawvoid.protovia.ProtoAdapter;",
            "@ProtoScalar(ProtoType.INT64)",
            "public final class MoneyCents implements ProtoAdapter<Money, Long> {",
            "  public static final MoneyCents INSTANCE = new MoneyCents();",
            "  public Long toWire(Money value) { return value.cents; }",
            "  public Money fromWire(Long wire) { Money m = new Money(); m.cents = wire; return m; }",
            "}");
    }

    private static javax.tools.JavaFileObject moneyCentsRecordAdapter() {
        return JavaFileObjects.forSourceLines(
            "demo.MoneyCents",
            "package demo;",
            "import io.github.rawvoid.protovia.ProtoType;",
            "import io.github.rawvoid.protovia.annotation.ProtoScalar;",
            "import io.github.rawvoid.protovia.ProtoAdapter;",
            "@ProtoScalar(ProtoType.INT64)",
            "public final class MoneyCents implements ProtoAdapter<Money, Long> {",
            "  public static final MoneyCents INSTANCE = new MoneyCents();",
            "  public Long toWire(Money value) { return value.cents(); }",
            "  public Money fromWire(Long wire) { return new Money(wire); }",
            "}");
    }

    private static javax.tools.JavaFileObject moneyClass() {
        return JavaFileObjects.forSourceLines(
            "demo.Money",
            "package demo;",
            "import io.github.rawvoid.protovia.annotation.ProtoAdapted;",
            "@ProtoAdapted(MoneyCents.class)",
            "public class Money {",
            "  public long cents;",
            "}");
    }

    private static javax.tools.JavaFileObject moneyType() {
        return JavaFileObjects.forSourceLines(
            "demo.Money",
            "package demo;",
            "import io.github.rawvoid.protovia.annotation.ProtoAdapted;",
            "@ProtoAdapted(MoneyCents.class)",
            "public record Money(long cents) {}");
    }

    private static javax.tools.JavaFileObject uuidBytesAdapter() {
        return JavaFileObjects.forSourceLines(
            "demo.UuidBytes",
            "package demo;",
            "import io.github.rawvoid.protovia.ProtoType;",
            "import io.github.rawvoid.protovia.annotation.ProtoScalar;",
            "import io.github.rawvoid.protovia.ProtoAdapter;",
            "import java.util.UUID;",
            "@ProtoScalar(ProtoType.BYTES)",
            "public final class UuidBytes implements ProtoAdapter<UUID, byte[]> {",
            "  public static final UuidBytes INSTANCE = new UuidBytes();",
            "  public byte[] toWire(UUID value) { return new byte[16]; }",
            "  public UUID fromWire(byte[] wire) { return new UUID(0L, 0L); }",
            "}");
    }
}
