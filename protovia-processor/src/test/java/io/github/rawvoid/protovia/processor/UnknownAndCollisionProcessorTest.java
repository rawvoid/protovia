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
 * Tests unknown-field slot handling, closed-enum unknown exclusion codegen, and colliding field or builder member names.
 *
 * @author Rawvoid
 */
class UnknownAndCollisionProcessorTest {

    @Test
    void unknownFieldsSlotGeneratesMerge() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(JavaFileObjects.forSourceLines(
                "demo.Env",
                "package demo;",
                "import io.github.rawvoid.protovia.UnknownFields;",
                "import io.github.rawvoid.protovia.annotation.ProtoField;",
                "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                "import io.github.rawvoid.protovia.annotation.ProtoUnknown;",
                "@ProtoMessage",
                "public class Env {",
                "  @ProtoField(number = 1) public String name;",
                "  @ProtoUnknown public UnknownFields unknown;",
                "}"));
        assertThat(compilation).succeeded();
        assertThat(compilation)
            .generatedSourceFile("demo.EnvProtoCodec")
            .contentsAsUtf8String()
            .contains("UnknownFields.builder");
        assertThat(compilation)
            .generatedSourceFile("demo.EnvProtoCodec")
            .contentsAsUtf8String()
            .contains("_ub.merge(reader)");
    }

    @Test
    void unknownMustBeUnknownFieldsType() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(JavaFileObjects.forSourceLines(
                "demo.Env",
                "package demo;",
                "import io.github.rawvoid.protovia.annotation.ProtoField;",
                "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                "import io.github.rawvoid.protovia.annotation.ProtoUnknown;",
                "@ProtoMessage",
                "public class Env {",
                "  @ProtoField(number = 1) public String name;",
                "  @ProtoUnknown public byte[] unknown;",
                "}"));
        assertThat(compilation).hadErrorContaining("UnknownFields");
    }

    @Test
    void unknownWrongTypeOnPrivateFieldReportsTypeNotAccess() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(JavaFileObjects.forSourceLines(
                "demo.Env",
                "package demo;",
                "import io.github.rawvoid.protovia.annotation.ProtoField;",
                "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                "import io.github.rawvoid.protovia.annotation.ProtoUnknown;",
                "@ProtoMessage",
                "public class Env {",
                "  @ProtoField(number = 1) public String name;",
                "  @ProtoUnknown private String extra;",
                "}"));
        assertThat(compilation).hadErrorContaining("UnknownFields");
        org.junit.jupiter.api.Assertions.assertFalse(
            compilation.errors().stream()
                .anyMatch(d -> String.valueOf(d.getMessage(null)).contains("getter and setter")));
    }

    @Test
    void collidingFieldNamesCompileOnPublicPojoGettersPojoRecordAndBuilder() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                localDateAdapter(),
                uuidAdapter(),
                JavaFileObjects.forSourceLines(
                    "demo.Addr",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "@ProtoMessage public record Addr(@ProtoField(number = 1) String city) {}"),
                JavaFileObjects.forSourceLines(
                    "demo.State",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoEnum;",
                    "import io.github.rawvoid.protovia.annotation.ProtoEnumValue;",
                    "@ProtoEnum public enum State { @ProtoEnumValue(0) UNKNOWN, @ProtoEnumValue(1) ON }"),
                JavaFileObjects.forSourceLines(
                    "demo.Wrap",
                    "package demo;",
                    "import java.time.LocalDate;",
                    "public record Wrap(LocalDate f_x) {}"),
                JavaFileObjects.forSourceLines(
                    "demo.CollidingPublicPojo",
                    "package demo;",
                    "import io.github.rawvoid.protovia.UnknownFields;",
                    "import io.github.rawvoid.protovia.annotation.ProtoUseAdapters;",
                    "import io.github.rawvoid.protovia.annotation.ProtoDeterministic;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import io.github.rawvoid.protovia.annotation.ProtoOneof;",
                    "import io.github.rawvoid.protovia.annotation.ProtoUnknown;",
                    "import java.time.LocalDate;",
                    "import java.util.List;",
                    "import java.util.Map;",
                    "import java.util.UUID;",
                    "@ProtoMessage",
                    "@ProtoUseAdapters({LocalDateEpochDay.class, UuidString.class})",
                    "public class CollidingPublicPojo {",
                    "  @ProtoField(number = 1) public String value;",
                    "  @ProtoField(number = 2) public int size;",
                    "  @ProtoField(number = 3) public String cache;",
                    "  @ProtoField(number = 4) public String writer;",
                    "  @ProtoField(number = 5) public String reader;",
                    "  @ProtoField(number = 6) public String existing;",
                    "  @ProtoField(number = 7) public String msg;",
                    "  @ProtoField(number = 8) public int tag;",
                    "  @ProtoField(number = 9) public List<String> item;",
                    "  @ProtoField(number = 10) public Map<String, Integer> e;",
                    "  @ProtoField(number = 11) public List<Integer> oldLimit;",
                    "  @ProtoField(number = 12) public State _n;",
                    "  @ProtoField(number = 13) public State _e;",
                    "  @ProtoField(number = 14) public String _c;",
                    "  @ProtoField(number = 15) public String _p;",
                    "  @ProtoField(number = 16) public List<State> _item;",
                    "  @ProtoField(number = 17) public String builder;",
                    "  @ProtoField(number = 18) public String f_size;",
                    "  @ProtoField(number = 19) public String _sz_1;",
                    "  @ProtoField(number = 20) public List<Integer> foo;",
                    "  @ProtoField(number = 21) public List<Integer> Foo;",
                    "  @ProtoField(number = 22) public Map<String, Integer> bar;",
                    "  @ProtoField(number = 23) public Map<String, Integer> Bar;",
                    "  @ProtoField(number = 24) public Addr x;",
                    "  @ProtoField(number = 25) public int xSize;",
                    "  @ProtoField(number = 26) public int xSlot;",
                    "  @ProtoField(number = 27) public int[] arr;",
                    "  @ProtoField(number = 28) public String arrBuilder;",
                    "  @ProtoField(number = 29) public List<Integer> nums;",
                    "  @ProtoField(number = 30) public String numsPacked;",
                    "  @ProtoField(number = 31) public String numsPrim;",
                    "  @ProtoField(number = 32) public LocalDate day;",
                    "  @ProtoField(number = 33) public String dayWire;",
                    "  @ProtoField(number = 34) public State st;",
                    "  @ProtoField(number = 35) public String stNumber;",
                    "  @ProtoField(number = 36) public String k;",
                    "  @ProtoField(number = 37) @ProtoDeterministic public Map<UUID, Integer> detMap;",
                    "  @ProtoField(number = 38) public String xWire;",
                    "  @ProtoOneof({ @ProtoOneof.Case(number = 50, of = Wrap.class) }) public Object choice;",
                    "  @ProtoUnknown public UnknownFields _old;",
                    "}"),
                JavaFileObjects.forSourceLines(
                    "demo.CollidingGetterPojo",
                    "package demo;",
                    "import io.github.rawvoid.protovia.UnknownFields;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import io.github.rawvoid.protovia.annotation.ProtoUnknown;",
                    "import java.util.List;",
                    "import java.util.Map;",
                    "import java.util.Optional;",
                    "@ProtoMessage",
                    "public class CollidingGetterPojo {",
                    "  @ProtoField(number = 1) private List<String> msg;",
                    "  @ProtoField(number = 2) private Map<String, Integer> existing;",
                    "  @ProtoField(number = 3) private List<Integer> oldLimit;",
                    "  @ProtoField(number = 4) private int[] builder;",
                    "  @ProtoField(number = 5) private Optional<Addr> _cur = Optional.empty();",
                    "  @ProtoUnknown private UnknownFields tag;",
                    "  public List<String> getMsg() { return msg; }",
                    "  public void setMsg(List<String> msg) { this.msg = msg; }",
                    "  public Map<String, Integer> getExisting() { return existing; }",
                    "  public void setExisting(Map<String, Integer> existing) { this.existing = existing; }",
                    "  public List<Integer> getOldLimit() { return oldLimit; }",
                    "  public void setOldLimit(List<Integer> oldLimit) { this.oldLimit = oldLimit; }",
                    "  public int[] getBuilder() { return builder; }",
                    "  public void setBuilder(int[] builder) { this.builder = builder; }",
                    "  public Optional<Addr> get_cur() { return _cur; }",
                    "  public void set_cur(Optional<Addr> _cur) { this._cur = _cur; }",
                    "  public UnknownFields getTag() { return tag; }",
                    "  public void setTag(UnknownFields tag) { this.tag = tag; }",
                    "}"),
                JavaFileObjects.forSourceLines(
                    "demo.CollidingUnknownMsgPojo",
                    "package demo;",
                    "import io.github.rawvoid.protovia.UnknownFields;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import io.github.rawvoid.protovia.annotation.ProtoUnknown;",
                    "@ProtoMessage",
                    "public class CollidingUnknownMsgPojo {",
                    "  @ProtoField(number = 1) public String value;",
                    "  @ProtoUnknown public UnknownFields msg;",
                    "}"),
                JavaFileObjects.forSourceLines(
                    "demo.CollidingRecord",
                    "package demo;",
                    "import io.github.rawvoid.protovia.UnknownFields;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import io.github.rawvoid.protovia.annotation.ProtoUnknown;",
                    "import java.util.List;",
                    "import java.util.Map;",
                    "@ProtoMessage",
                    "public record CollidingRecord(",
                    "  @ProtoField(number = 1) String value,",
                    "  @ProtoField(number = 2) int size,",
                    "  @ProtoField(number = 3) String cache,",
                    "  @ProtoField(number = 4) String writer,",
                    "  @ProtoField(number = 5) String reader,",
                    "  @ProtoField(number = 6) String existing,",
                    "  @ProtoField(number = 7) String msg,",
                    "  @ProtoField(number = 8) int tag,",
                    "  @ProtoField(number = 9) List<String> item,",
                    "  @ProtoField(number = 10) Map<String, Integer> e,",
                    "  @ProtoField(number = 11) List<Integer> oldLimit,",
                    "  @ProtoField(number = 12) String _n,",
                    "  @ProtoField(number = 13) String _e,",
                    "  @ProtoField(number = 14) String _c,",
                    "  @ProtoField(number = 15) String _p,",
                    "  @ProtoField(number = 16) String _item,",
                    "  @ProtoField(number = 17) String builder,",
                    "  @ProtoField(number = 18) int[] x,",
                    "  @ProtoField(number = 19) String xBuilder,",
                    "  @ProtoField(number = 20) List<Integer> foo,",
                    "  @ProtoField(number = 21) List<Integer> Foo,",
                    "  @ProtoUnknown UnknownFields _old,",
                    "  int _i,",
                    "  String _cur) {}"),
                JavaFileObjects.forSourceLines(
                    "demo.CollidingBuilderEntity",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "@ProtoMessage",
                    "public class CollidingBuilderEntity {",
                    "  @ProtoField(number = 1) private final String builder;",
                    "  @ProtoField(number = 2) private final int size;",
                    "  private CollidingBuilderEntity(String builder, int size) { this.builder = builder; this.size = size; }",
                    "  public String getBuilder() { return builder; }",
                    "  public int getSize() { return size; }",
                    "  public static Builder builder() { return new Builder(); }",
                    "  public static final class Builder {",
                    "    private String builder;",
                    "    private int size;",
                    "    public Builder builder(String builder) { this.builder = builder; return this; }",
                    "    public Builder size(int size) { this.size = size; return this; }",
                    "    public CollidingBuilderEntity build() { return new CollidingBuilderEntity(builder, size); }",
                    "  }",
                    "}"));
        assertThat(compilation).succeeded();
        assertThat(compilation)
            .generatedSourceFile("demo.CollidingPublicPojoProtoCodec")
            .contentsAsUtf8String()
            .contains("PackedWire.sizeInt32(f_foo, \"foo\")");
        assertThat(compilation)
            .generatedSourceFile("demo.CollidingPublicPojoProtoCodec")
            .contentsAsUtf8String()
            .contains("PackedWire.sizeInt32(f_Foo, \"Foo\")");
        assertThat(compilation)
            .generatedSourceFile("demo.CollidingPublicPojoProtoCodec")
            .contentsAsUtf8String()
            .contains("_sizeMapEntry_22");
        assertThat(compilation)
            .generatedSourceFile("demo.CollidingPublicPojoProtoCodec")
            .contentsAsUtf8String()
            .contains("_sizeMapEntry_23");
    }

    @Test
    void unknownBuilderAndEnumExclusionCodegen() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                JavaFileObjects.forSourceLines(
                    "demo.OpenEnum",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoEnum;",
                    "import io.github.rawvoid.protovia.annotation.ProtoEnumValue;",
                    "import io.github.rawvoid.protovia.annotation.ProtoUnrecognized;",
                    "@ProtoEnum public enum OpenEnum {",
                    "  @ProtoEnumValue(0) ZERO,",
                    "  @ProtoEnumValue(1) ONE,",
                    "  @ProtoUnrecognized UNRECOGNIZED",
                    "}"),
                JavaFileObjects.forSourceLines(
                    "demo.ClosedEnum",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoEnum;",
                    "import io.github.rawvoid.protovia.annotation.ProtoEnumValue;",
                    "@ProtoEnum public enum ClosedEnum {",
                    "  @ProtoEnumValue(0) ZERO,",
                    "  @ProtoEnumValue(1) ONE",
                    "}"),
                JavaFileObjects.forSourceLines(
                    "demo.OpenWrap",
                    "package demo;",
                    "public record OpenWrap(OpenEnum value) {}"),
                JavaFileObjects.forSourceLines(
                    "demo.ClosedWrap",
                    "package demo;",
                    "public record ClosedWrap(ClosedEnum value) {}"),
                JavaFileObjects.forSourceLines(
                    "demo.EmptyBranch",
                    "package demo;",
                    "public record EmptyBranch() {}"),
                JavaFileObjects.forSourceLines(
                    "demo.PlainUnknown",
                    "package demo;",
                    "import io.github.rawvoid.protovia.UnknownFields;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import io.github.rawvoid.protovia.annotation.ProtoUnknown;",
                    "import java.util.List;",
                    "@ProtoMessage public class PlainUnknown {",
                    "  @ProtoField(number = 1) public String name;",
                    "  @ProtoField(number = 2) public List<OpenEnum> flags;",
                    "  @ProtoUnknown public UnknownFields extra;",
                    "}"),
                JavaFileObjects.forSourceLines(
                    "demo.RichRecord",
                    "package demo;",
                    "import io.github.rawvoid.protovia.UnknownFields;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import io.github.rawvoid.protovia.annotation.ProtoOneof;",
                    "import io.github.rawvoid.protovia.annotation.ProtoUnknown;",
                    "@ProtoMessage public record RichRecord(",
                    "  @ProtoUnknown UnknownFields extra,",
                    "  @ProtoField(number = 1) OpenEnum status,",
                    "  @ProtoOneof({",
                    "    @ProtoOneof.Case(number = 10, of = OpenWrap.class),",
                    "    @ProtoOneof.Case(number = 11, of = ClosedWrap.class),",
                    "    @ProtoOneof.Case(number = 12, of = OpenEnum.class),",
                    "    @ProtoOneof.Case(number = 13, of = ClosedEnum.class),",
                    "    @ProtoOneof.Case(number = 14, of = EmptyBranch.class),",
                    "    @ProtoOneof.Case(number = 15, of = String.class, name = \"label\")",
                    "  }) Object choice) {}"),
                JavaFileObjects.forSourceLines(
                    "demo.ImmutableWithUnknown",
                    "package demo;",
                    "import io.github.rawvoid.protovia.UnknownFields;",
                    "import io.github.rawvoid.protovia.annotation.ProtoCreator;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import io.github.rawvoid.protovia.annotation.ProtoUnknown;",
                    "@ProtoMessage public class ImmutableWithUnknown {",
                    "  @ProtoField(number = 1) private final OpenEnum status;",
                    "  @ProtoUnknown private final UnknownFields extra;",
                    "  private ImmutableWithUnknown(OpenEnum status, UnknownFields extra) {",
                    "    this.status = status; this.extra = extra;",
                    "  }",
                    "  public OpenEnum getStatus() { return status; }",
                    "  public UnknownFields getExtra() { return extra; }",
                    "  @ProtoCreator public static ImmutableWithUnknown of(OpenEnum status, UnknownFields extra) {",
                    "    return new ImmutableWithUnknown(status, extra);",
                    "  }",
                    "}"));
        assertThat(compilation).succeeded();
        assertThat(compilation)
            .generatedSourceFile("demo.PlainUnknownProtoCodec")
            .contentsAsUtf8String()
            .doesNotContain("serializedSizeExcluding");
        assertThat(compilation)
            .generatedSourceFile("demo.PlainUnknownProtoCodec")
            .contentsAsUtf8String()
            .doesNotContain("writeToExcluding");
        assertThat(compilation)
            .generatedSourceFile("demo.RichRecordProtoCodec")
            .contentsAsUtf8String()
            .contains("UnknownFields _existingUnknown = existing != null ? existing.extra() : null;");
        assertThat(compilation)
            .generatedSourceFile("demo.RichRecordProtoCodec")
            .contentsAsUtf8String()
            .contains("UnknownFields.Builder _ub = null;");
        assertThat(compilation)
            .generatedSourceFile("demo.RichRecordProtoCodec")
            .contentsAsUtf8String()
            .contains("UnknownFields f_extra = _ub != null ? _ub.build()"
                + " : (_existingUnknown != null ? _existingUnknown : UnknownFields.EMPTY);");
        assertThat(compilation)
            .generatedSourceFile("demo.RichRecordProtoCodec")
            .contentsAsUtf8String()
            .contains("_removeUnknownField(_ub, _existingUnknown, 1)");
        assertThat(compilation)
            .generatedSourceFile("demo.RichRecordProtoCodec")
            .contentsAsUtf8String()
            .contains("_mergeUnknownVarint(UnknownFields.Builder _ub,\n"
                + "            UnknownFields _existingUnknown, int tag, int value)");
        assertThat(compilation)
            .generatedSourceFile("demo.RichRecordProtoCodec")
            .contentsAsUtf8String()
            .contains("_removeUnknownField(UnknownFields.Builder _ub,\n"
                + "            UnknownFields _existingUnknown, int fieldNumber)");
        assertThat(compilation)
            .generatedSourceFile("demo.RichRecordProtoCodec")
            .contentsAsUtf8String()
            .contains("_removeUnknownFields(UnknownFields.Builder _ub,\n"
                + "            UnknownFields _existingUnknown, int[] fieldNumbers)");
        assertThat(compilation)
            .generatedSourceFile("demo.RichRecordProtoCodec")
            .contentsAsUtf8String()
            .contains("private static final int[] ONEOF_ENUMS_10 = { 10, 11, 12, 13 };");
        assertThat(compilation)
            .generatedSourceFile("demo.RichRecordProtoCodec")
            .contentsAsUtf8String()
            .contains("private static final int[] ONEOF_ENUMS_10_EX_10 = { 11, 12, 13 };");
        assertThat(compilation)
            .generatedSourceFile("demo.RichRecordProtoCodec")
            .contentsAsUtf8String()
            .contains("private static final int[] ONEOF_ENUMS_10_EX_11 = { 10, 12, 13 };");
        assertThat(compilation)
            .generatedSourceFile("demo.RichRecordProtoCodec")
            .contentsAsUtf8String()
            .contains("private static final int[] ONEOF_ENUMS_10_EX_12 = { 10, 11, 13 };");
        assertThat(compilation)
            .generatedSourceFile("demo.RichRecordProtoCodec")
            .contentsAsUtf8String()
            .contains("private static final int[] ONEOF_ENUMS_10_EX_13 = { 10, 11, 12 };");
        assertThat(compilation)
            .generatedSourceFile("demo.RichRecordProtoCodec")
            .contentsAsUtf8String()
            .contains("f_choice = null;");
        assertThat(compilation)
            .generatedSourceFile("demo.RichRecordProtoCodec")
            .contentsAsUtf8String()
            .contains("UnknownFieldsSupport.serializedSizeExcluding(f_extra, _excl, _exclN)");
        assertThat(compilation)
            .generatedSourceFile("demo.RichRecordProtoCodec")
            .contentsAsUtf8String()
            .contains("UnknownFieldsSupport.writeToExcluding(f_extra, writer, _excl, _exclN)");
        assertThat(compilation)
            .generatedSourceFile("demo.ImmutableWithUnknownProtoCodec")
            .contentsAsUtf8String()
            .contains("UnknownFields f_extra = _ub != null ? _ub.build()"
                + " : (_existingUnknown != null ? _existingUnknown : UnknownFields.EMPTY);");
        assertThat(compilation)
            .generatedSourceFile("demo.ImmutableWithUnknownProtoCodec")
            .contentsAsUtf8String()
            .contains("return ImmutableWithUnknown.of(f_status, f_extra)");
    }

    @Test
    void closedEnumUnknownBranchClearsFieldAndSingleEnumOneofSkipsSelfRemoval() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                JavaFileObjects.forSourceLines(
                    "demo.ClosedEnum",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoEnum;",
                    "import io.github.rawvoid.protovia.annotation.ProtoEnumValue;",
                    "@ProtoEnum public enum ClosedEnum {",
                    "  @ProtoEnumValue(0) ZERO,",
                    "  @ProtoEnumValue(1) ONE",
                    "}"),
                JavaFileObjects.forSourceLines(
                    "demo.ClosedWrap",
                    "package demo;",
                    "public record ClosedWrap(ClosedEnum value) {}"),
                JavaFileObjects.forSourceLines(
                    "demo.ClosedHolder",
                    "package demo;",
                    "import io.github.rawvoid.protovia.UnknownFields;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import io.github.rawvoid.protovia.annotation.ProtoOneof;",
                    "import io.github.rawvoid.protovia.annotation.ProtoUnknown;",
                    "import java.util.Optional;",
                    "@ProtoMessage public class ClosedHolder {",
                    "  @ProtoField(number = 1) public ClosedEnum plain = ClosedEnum.ZERO;",
                    "  @ProtoField(number = 2) public Optional<ClosedEnum> opt = Optional.empty();",
                    "  @ProtoOneof({",
                    "    @ProtoOneof.Case(number = 10, of = ClosedWrap.class),",
                    "    @ProtoOneof.Case(number = 11, of = String.class, name = \"label\")",
                    "  }) public Object choice;",
                    "  @ProtoUnknown public UnknownFields extra;",
                    "}"));
        assertThat(compilation).succeeded();
        assertThat(compilation)
            .generatedSourceFile("demo.ClosedHolderProtoCodec")
            .contentsAsUtf8String()
            .contains("msg.plain = null;");
        assertThat(compilation)
            .generatedSourceFile("demo.ClosedHolderProtoCodec")
            .contentsAsUtf8String()
            .contains("msg.opt = Optional.empty();");
        assertThat(compilation)
            .generatedSourceFile("demo.ClosedHolderProtoCodec")
            .contentsAsUtf8String()
            .contains("msg.choice = null;");
        assertThat(compilation)
            .generatedSourceFile("demo.ClosedHolderProtoCodec")
            .contentsAsUtf8String()
            .doesNotContain("_ub.removeFields(");
    }

    @Test
    void oneofRecordMergeAndMapUnknownEnumCodegen() {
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
                    "demo.CityWrap",
                    "package demo;",
                    "public record CityWrap(City city) {}"),
                JavaFileObjects.forSourceLines(
                    "demo.SingleCaseRecord",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import io.github.rawvoid.protovia.annotation.ProtoOneof;",
                    "@ProtoMessage public record SingleCaseRecord(",
                    "  @ProtoOneof({ @ProtoOneof.Case(number = 1, of = City.class) }) City direct,",
                    "  @ProtoOneof({ @ProtoOneof.Case(number = 2, of = CityWrap.class, name = \"wrappedCity\") }) CityWrap wrapped) {}"),
                JavaFileObjects.forSourceLines(
                    "demo.State",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoEnum;",
                    "import io.github.rawvoid.protovia.annotation.ProtoEnumValue;",
                    "import io.github.rawvoid.protovia.annotation.ProtoUnrecognized;",
                    "@ProtoEnum public enum State {",
                    "  @ProtoEnumValue(0) ZERO,",
                    "  @ProtoEnumValue(1) ON,",
                    "  @ProtoUnrecognized UNRECOGNIZED",
                    "}"),
                JavaFileObjects.forSourceLines(
                    "demo.MapHolderWithUnknown",
                    "package demo;",
                    "import io.github.rawvoid.protovia.UnknownFields;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import io.github.rawvoid.protovia.annotation.ProtoUnknown;",
                    "import java.util.Map;",
                    "@ProtoMessage public class MapHolderWithUnknown {",
                    "  @ProtoField(number = 1) public Map<String, State> states;",
                    "  @ProtoField(number = 2) public Map<String, City> cities;",
                    "  @ProtoUnknown public UnknownFields extra;",
                    "}"),
                JavaFileObjects.forSourceLines(
                    "demo.MapHolderBare",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import java.util.Map;",
                    "@ProtoMessage public class MapHolderBare {",
                    "  @ProtoField(number = 1) public Map<String, State> states;",
                    "}"));
        assertThat(compilation).succeeded();
        assertThat(compilation)
            .generatedSourceFile("demo.SingleCaseRecordProtoCodec")
            .contentsAsUtf8String()
            .contains("City _cur = f_direct instanceof City _prev ? _prev : null;");
        assertThat(compilation)
            .generatedSourceFile("demo.SingleCaseRecordProtoCodec")
            .contentsAsUtf8String()
            .contains("City _cur = f_wrapped instanceof CityWrap _prev ? _prev.city() : null;");
        assertThat(compilation)
            .generatedSourceFile("demo.SingleCaseRecordProtoCodec")
            .contentsAsUtf8String()
            .contains("_val = _cur == null ? CityProtoCodec.INSTANCE.readFrom(reader)"
                + " : CityProtoCodec.INSTANCE.mergeFrom(reader, _cur);");
        assertThat(compilation)
            .generatedSourceFile("demo.MapHolderWithUnknownProtoCodec")
            .contentsAsUtf8String()
            .contains("_ub = _readMapEntry_1(reader, _col_1, _existingUnknown, _ub)");
        assertThat(compilation)
            .generatedSourceFile("demo.MapHolderWithUnknownProtoCodec")
            .contentsAsUtf8String()
            .contains("byte[] _entryBytes = reader.readBytes();");
        assertThat(compilation)
            .generatedSourceFile("demo.MapHolderWithUnknownProtoCodec")
            .contentsAsUtf8String()
            .contains("reader = reader.subReader(_entryBytes);");
        assertThat(compilation)
            .generatedSourceFile("demo.MapHolderWithUnknownProtoCodec")
            .contentsAsUtf8String()
            .contains("_ub.mergeLengthDelimited(TAG_1, _entryBytes)");
        assertThat(compilation)
            .generatedSourceFile("demo.MapHolderWithUnknownProtoCodec")
            .contentsAsUtf8String()
            .contains("_v = _v == null ? CityProtoCodec.INSTANCE.readFrom(reader)"
                + " : CityProtoCodec.INSTANCE.mergeFrom(reader, _v);");
        assertThat(compilation)
            .generatedSourceFile("demo.MapHolderBareProtoCodec")
            .contentsAsUtf8String()
            .contains("_readMapEntry_1(reader, _col_1)");
        assertThat(compilation)
            .generatedSourceFile("demo.MapHolderBareProtoCodec")
            .contentsAsUtf8String()
            .doesNotContain("mergeLengthDelimited");
        assertThat(compilation)
            .generatedSourceFile("demo.MapHolderBareProtoCodec")
            .contentsAsUtf8String()
            .doesNotContain("subReader");
    }

    @Test
    void collidingNamesWithUnknownBuilderAndExclusionsCompile() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                JavaFileObjects.forSourceLines(
                    "demo.State",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoEnum;",
                    "import io.github.rawvoid.protovia.annotation.ProtoEnumValue;",
                    "import io.github.rawvoid.protovia.annotation.ProtoUnrecognized;",
                    "@ProtoEnum public enum State {",
                    "  @ProtoEnumValue(0) ZERO,",
                    "  @ProtoEnumValue(1) ON,",
                    "  @ProtoUnrecognized UNRECOGNIZED",
                    "}"),
                JavaFileObjects.forSourceLines(
                    "demo.StateWrap",
                    "package demo;",
                    "public record StateWrap(State value) {}"),
                JavaFileObjects.forSourceLines(
                    "demo.CollidingUnknowns",
                    "package demo;",
                    "import io.github.rawvoid.protovia.UnknownFields;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import io.github.rawvoid.protovia.annotation.ProtoOneof;",
                    "import io.github.rawvoid.protovia.annotation.ProtoUnknown;",
                    "import java.util.Map;",
                    "@ProtoMessage public class CollidingUnknowns {",
                    "  @ProtoField(number = 1) public State _excl;",
                    "  @ProtoField(number = 2) public int _exclN;",
                    "  @ProtoField(number = 3) public String _prev;",
                    "  @ProtoField(number = 4) public String _unknownEnum;",
                    "  @ProtoField(number = 5) public int _entryStart;",
                    "  @ProtoField(number = 6) public String _uc_10;",
                    "  @ProtoField(number = 7) public Map<String, State> _map;",
                    "  @ProtoOneof({ @ProtoOneof.Case(number = 10, of = StateWrap.class) }) public Object _oneof;",
                    "  @ProtoUnknown public UnknownFields _ub;",
                    "}"));
        assertThat(compilation).succeeded();
    }
}
