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
import io.github.rawvoid.protovia.wire.ProtoReader;
import io.github.rawvoid.protovia.wire.ProtoWriter;
import org.junit.jupiter.api.Test;

import javax.tools.JavaFileObject;
import javax.tools.StandardLocation;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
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
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Compile-time codegen and bytecode verification for generated codec optimizations.
 *
 * @author Rawvoid
 */
class CodecOptimizationProcessorTest {

    private static final int HOTSPOT_HUGE_METHOD_LIMIT = 8000;

    @Test
    void oneByteTagFastWriteForLowFieldsAndMapInnerTags() throws Exception {
        Compilation compilation = javac()
            .withOptions("--release", "21", "-Xlint:unchecked", "-Werror")
            .withProcessors(new ProtoviaProcessor())
            .compile(
                src("demo.OneofBase", """
                    package demo;
                    public sealed interface OneofBase permits LowCase, HighCase {}
                    """),
                src("demo.LowCase", """
                    package demo;
                    public record LowCase(String s) implements OneofBase {}
                    """),
                src("demo.HighCase", """
                    package demo;
                    public record HighCase(int v) implements OneofBase {}
                    """),
                src("demo.Tagged", """
                    package demo;
                    import io.github.rawvoid.protovia.annotation.ProtoField;
                    import io.github.rawvoid.protovia.annotation.ProtoMessage;
                    import io.github.rawvoid.protovia.annotation.ProtoOneof;
                    import java.util.List;
                    import java.util.Map;
                    @ProtoMessage
                    public class Tagged {
                      @ProtoField(number = 1) public int f1;
                      @ProtoField(number = 14) public List<Integer> packedLow;
                      @ProtoField(number = 15) public Map<String, Integer> mapLow;
                      @ProtoField(number = 16) public int f16;
                      @ProtoField(number = 17) public List<Integer> packedHigh;
                      @ProtoField(number = 18) public Map<String, Integer> mapHigh;
                      @ProtoField(number = 2047) public int f2047;
                      @ProtoField(number = 2048) public int f2048;
                      @ProtoOneof({
                        @ProtoOneof.Case(number = 13, of = LowCase.class),
                        @ProtoOneof.Case(number = 20, of = HighCase.class)
                      })
                      public OneofBase choice;
                    }
                    """));
        assertThat(compilation).succeededWithoutWarnings();
        String code = generated(compilation, "demo.TaggedProtoCodec");
        assertTrue(code.contains("WireSpi.writeTag1Int32(writer, TAG_1, f_f1);"));
        assertTrue(code.contains("writer.writeRawByte(TAG_13);"));
        assertTrue(code.contains("WireSpi.writeTag1UInt32(writer, TAG_14_PACKED, _packed_14);"));
        assertTrue(code.contains("WireSpi.writeTag1UInt32(writer, TAG_15, _entrySize);"));
        assertTrue(code.contains("WireSpi.writeTag2Int32(writer, TAG_16_LE, f_f16);"));
        assertTrue(code.contains("WireSpi.writeRawShort(writer, TAG_17_PACKED_LE);"));
        assertTrue(code.contains("WireSpi.writeRawShort(writer, TAG_18_LE);"));
        assertTrue(code.contains("WireSpi.writeTag2Int32(writer, TAG_20_LE, _c.v());"));
        assertTrue(code.contains("TAG_2047_LE"));
        assertTrue(code.contains("WireSpi.writeTag2Int32(writer, TAG_2047_LE, f_f2047);"));
        assertFalse(code.contains("TAG_2048_LE"));
        assertTrue(code.contains("writer.writeUInt32NoTag(TAG_2048);"));
        // Map inner tags 1 (string -> 10) and 2 (int32 -> 16): string stays writeRawByte(10), int32 fuses into writeTag1Int32.
        assertTrue(code.contains("writer.writeRawByte(10);"));
        assertTrue(code.contains("WireSpi.writeTag1Int32(writer, 16, v);"));
        assertFalse(code.contains("writer.writeUInt32NoTag(10)"));
        assertFalse(code.contains("writer.writeUInt32NoTag(16)"));
    }

    @Test
    void flatMessagesSkipSizeCacheWhileStructuredMessagesKeepIt() throws Exception {
        Compilation compilation = javac()
            .withOptions("--release", "21", "-Xlint:unchecked", "-Werror")
            .withProcessors(new ProtoviaProcessor())
            .compile(
                src("demo.Color", """
                    package demo;
                    import io.github.rawvoid.protovia.annotation.ProtoEnum;
                    import io.github.rawvoid.protovia.annotation.ProtoEnumValue;
                    @ProtoEnum
                    public enum Color {
                      @ProtoEnumValue(0) UNKNOWN,
                      @ProtoEnumValue(1) RED
                    }
                    """),
                src("demo.ScalarChoice", """
                    package demo;
                    public sealed interface ScalarChoice permits TextCase, EmptyCase {}
                    """),
                src("demo.TextCase", """
                    package demo;
                    public record TextCase(String text) implements ScalarChoice {}
                    """),
                src("demo.EmptyCase", """
                    package demo;
                    public record EmptyCase() implements ScalarChoice {}
                    """),
                src("demo.FlatMsg", """
                    package demo;
                    import io.github.rawvoid.protovia.UnknownFields;
                    import io.github.rawvoid.protovia.annotation.ProtoField;
                    import io.github.rawvoid.protovia.annotation.ProtoMessage;
                    import io.github.rawvoid.protovia.annotation.ProtoOneof;
                    import io.github.rawvoid.protovia.annotation.ProtoUnknown;
                    import java.util.List;
                    @ProtoMessage
                    public class FlatMsg {
                      @ProtoField(number = 1) public int id;
                      @ProtoField(number = 2) public String name;
                      @ProtoField(number = 3) public byte[] raw;
                      @ProtoField(number = 4) public Color color;
                      @ProtoField(number = 5) public List<String> tags;
                      @ProtoField(number = 6, packed = false) public List<Integer> unpackedNums;
                      @ProtoOneof({
                        @ProtoOneof.Case(number = 7, of = TextCase.class),
                        @ProtoOneof.Case(number = 8, of = EmptyCase.class)
                      })
                      public ScalarChoice choice;
                      @ProtoUnknown public UnknownFields unknown;
                    }
                    """),
                src("demo.HasNested", """
                    package demo;
                    import io.github.rawvoid.protovia.annotation.ProtoField;
                    import io.github.rawvoid.protovia.annotation.ProtoMessage;
                    @ProtoMessage
                    public class HasNested {
                      @ProtoField(number = 1) public FlatMsg nested;
                    }
                    """),
                src("demo.HasScalarMap", """
                    package demo;
                    import io.github.rawvoid.protovia.annotation.ProtoField;
                    import io.github.rawvoid.protovia.annotation.ProtoMessage;
                    import java.util.Map;
                    @ProtoMessage
                    public class HasScalarMap {
                      @ProtoField(number = 1) public Map<Integer, Long> counters;
                      @ProtoField(number = 2) public Map<Long, byte[]> blobs;
                    }
                    """),
                src("demo.HasMap", """
                    package demo;
                    import io.github.rawvoid.protovia.annotation.ProtoField;
                    import io.github.rawvoid.protovia.annotation.ProtoMessage;
                    import java.util.Map;
                    @ProtoMessage
                    public class HasMap {
                      @ProtoField(number = 1) public Map<String, Integer> scores;
                    }
                    """),
                src("demo.HasMessageMap", """
                    package demo;
                    import io.github.rawvoid.protovia.annotation.ProtoField;
                    import io.github.rawvoid.protovia.annotation.ProtoMessage;
                    import java.util.Map;
                    @ProtoMessage
                    public class HasMessageMap {
                      @ProtoField(number = 1) public Map<String, FlatMsg> children;
                    }
                    """),
                src("demo.HasPacked", """
                    package demo;
                    import io.github.rawvoid.protovia.annotation.ProtoField;
                    import io.github.rawvoid.protovia.annotation.ProtoMessage;
                    import java.util.List;
                    @ProtoMessage
                    public class HasPacked {
                      @ProtoField(number = 1) public List<Integer> nums;
                    }
                    """),
                src("demo.MsgCase", """
                    package demo;
                    public record MsgCase(FlatMsg msg) {}
                    """),
                src("demo.HasMsgOneof", """
                    package demo;
                    import io.github.rawvoid.protovia.annotation.ProtoMessage;
                    import io.github.rawvoid.protovia.annotation.ProtoOneof;
                    @ProtoMessage
                    public class HasMsgOneof {
                      @ProtoOneof({ @ProtoOneof.Case(number = 1, of = MsgCase.class) })
                      public MsgCase choice;
                    }
                    """));
        assertThat(compilation).succeededWithoutWarnings();

        String flat = generated(compilation, "demo.FlatMsgProtoCodec");
        assertFalse(flat.contains("needsSizeCache()"));
        assertFalse(flat.contains("SizeCache"));
        assertFalse(flat.contains("cachesNestedSizes"));

        String flatScalarMap = generated(compilation, "demo.HasScalarMapProtoCodec");
        assertFalse(flatScalarMap.contains("needsSizeCache()"));
        assertFalse(flatScalarMap.contains("SizeCache"));

        assertTrue(generated(compilation, "demo.HasNestedProtoCodec").contains("public boolean needsSizeCache()"));
        assertTrue(generated(compilation, "demo.HasMapProtoCodec").contains("public boolean needsSizeCache()"));
        assertTrue(generated(compilation, "demo.HasMessageMapProtoCodec").contains("public boolean needsSizeCache()"));
        assertTrue(generated(compilation, "demo.HasPackedProtoCodec").contains("public boolean needsSizeCache()"));
        assertTrue(generated(compilation, "demo.HasMsgOneofProtoCodec").contains("public boolean needsSizeCache()"));
    }

    @Test
    void packedDecodeChecksFixedAlignmentSkipsVarintPreallocAndHoistsInstanceof() throws Exception {
        Compilation compilation = javac()
            .withOptions("--release", "21", "-Xlint:unchecked", "-Werror")
            .withProcessors(new ProtoviaProcessor())
            .compile(src("demo.PackedHolder", """
                package demo;
                import io.github.rawvoid.protovia.ProtoType;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.collect.DoubleArrayList;
                import io.github.rawvoid.protovia.collect.IntArrayList;
                import java.util.List;
                @ProtoMessage
                public class PackedHolder {
                  @ProtoField(number = 1) public List<Double> doubles;
                  @ProtoField(number = 2, type = ProtoType.FIXED32) public List<Integer> fixed32s;
                  @ProtoField(number = 3) public List<Long> varintLongs;
                  @ProtoField(number = 4) public IntArrayList concreteInts;
                  @ProtoField(number = 5) public DoubleArrayList concreteDoubles;
                  @ProtoField(number = 6) public double[] doubleArray;
                  @ProtoField(number = 7) public List<Boolean> bools;
                }
                """));
        assertThat(compilation).succeededWithoutWarnings();
        String code = generated(compilation, "demo.PackedHolderProtoCodec");
        assertTrue(code.contains("PackedWire.readDouble(reader, _col_1);"));
        assertTrue(code.contains("PackedWire.readFixed32(reader, _col_2);"));
        assertTrue(code.contains("PackedWire.readInt64(reader, _col_3);"));
        assertTrue(code.contains("PackedWire.readInt32(reader, _col_4);"));
        assertTrue(code.contains("PackedWire.readDouble(reader, _col_5);"));
        assertTrue(code.contains("PackedWire.readDouble(reader, _builder_6);"));
        assertTrue(code.contains("PackedWire.readBool(reader, _col_7);"));
        assertFalse(code.contains("ProtoLists.ensureLongCapacity"));
        // Concrete IntArrayList and DoubleArrayList must NOT emit unconditional instanceof.
        assertFalse(code.contains("_col_4 instanceof IntArrayList"));
        assertFalse(code.contains("_col_5 instanceof DoubleArrayList"));
        assertTrue(code.contains("_col_4.addInt(reader.readInt32())"));
        assertTrue(code.contains("_col_5.addDouble(reader.readDouble())"));
    }

    @Test
    void deterministicMapCachesSortedArrayAndAdaptedKeysWithoutUncheckedWarnings() throws Exception {
        Compilation compilation = javac()
            .withOptions("--release", "21", "-Xlint:unchecked", "-Werror")
            .withProcessors(new ProtoviaProcessor())
            .compile(
                src("demo.KeyAdapter", """
                    package demo;
                    import io.github.rawvoid.protovia.ProtoType;
                    import io.github.rawvoid.protovia.annotation.ProtoScalar;
                    import io.github.rawvoid.protovia.ProtoAdapter;
                    import java.util.UUID;
                    @ProtoScalar(ProtoType.STRING)
                    public final class KeyAdapter implements ProtoAdapter<UUID, String> {
                      public static final KeyAdapter INSTANCE = new KeyAdapter();
                      public String toWire(UUID value) { return value.toString(); }
                      public UUID fromWire(String wire) { return UUID.fromString(wire); }
                    }
                    """),
                src("demo.DetMaps", """
                    package demo;
                    import io.github.rawvoid.protovia.annotation.ProtoUseAdapters;
                    import io.github.rawvoid.protovia.annotation.ProtoDeterministic;
                    import io.github.rawvoid.protovia.annotation.ProtoField;
                    import io.github.rawvoid.protovia.annotation.ProtoMessage;
                    import java.util.Map;
                    import java.util.UUID;
                    @ProtoMessage
                    @ProtoUseAdapters(KeyAdapter.class)
                    public class DetMaps {
                      @ProtoField(number = 1) @ProtoDeterministic public Map<String, Integer> plain;
                      @ProtoField(number = 2) @ProtoDeterministic public Map<UUID, Integer> adapted;
                    }
                    """));
        assertThat(compilation).succeededWithoutWarnings();
        String code = generated(compilation, "demo.DetMapsProtoCodec");
        assertTrue(code.contains("ProtoMaps.sortedEntriesArray(f_plain, Comparator.naturalOrder())"));
        assertTrue(code.contains("cache.pushObject(_sorted_1)"));
        assertTrue(code.contains("Map.Entry<String, Integer>[] _sorted_1 = WireSpi.takeObjectOrNull(writer);"));
        assertTrue(code.contains("ProtoMaps.sortedAdaptedEntries(f_adapted, _k -> KeyAdapter.INSTANCE.toWire(_k), Comparator.naturalOrder())"));
        assertTrue(code.contains("cache.pushObject(_sorted_2)"));
        assertTrue(code.contains("_e.wireKey(), _e.value()"));
        // _sizeMapEntry_2 and _writeMapEntry_2 accept pre-adapted String k directly and keep SizeCache for String entry sizing.
        assertTrue(code.contains("private static int _sizeMapEntry_2(String k, Integer v, SizeCache cache)"));
        assertTrue(code.contains("private static void _writeMapEntry_2(ProtoWriter writer, String k, Integer v)"));
        assertTrue(code.contains("cache.ensureAdditional(f_plain.size());"));
        assertTrue(code.contains("cache.ensureAdditional(f_adapted.size());"));
    }

    @Test
    void widePojo160FieldsSplitsMethodsBelowHotSpotHugeMethodLimit() throws Exception {
        StringBuilder sb = new StringBuilder();
        sb.append("package demo;\n");
        sb.append("import io.github.rawvoid.protovia.ProtoType;\n");
        sb.append("import io.github.rawvoid.protovia.UnknownFields;\n");
        sb.append("import io.github.rawvoid.protovia.annotation.ProtoDeterministic;\n");
        sb.append("import io.github.rawvoid.protovia.annotation.ProtoField;\n");
        sb.append("import io.github.rawvoid.protovia.annotation.ProtoMessage;\n");
        sb.append("import io.github.rawvoid.protovia.annotation.ProtoUnknown;\n");
        sb.append("import java.util.List;\n");
        sb.append("import java.util.Map;\n");
        sb.append("import java.util.Optional;\n");
        sb.append("@ProtoMessage\n");
        sb.append("public class WidePojo {\n");
        for (int i = 1; i <= 160; i++) {
            switch (i % 10) {
                case 0 -> sb.append("  @ProtoField(number = ").append(i).append(") public List<Integer> list").append(i).append(";\n");
                case 1 -> sb.append("  @ProtoField(number = ").append(i).append(") public String str").append(i).append(";\n");
                case 2 -> sb.append("  @ProtoField(number = ").append(i).append(") public int num").append(i).append(";\n");
                case 3 -> sb.append("  @ProtoField(number = ").append(i).append(") public long lng").append(i).append(";\n");
                case 4 -> sb.append("  @ProtoField(number = ").append(i).append(") public Optional<String> opt").append(i).append(";\n");
                case 5 -> sb.append("  @ProtoField(number = ").append(i).append(") public Status st").append(i).append(";\n");
                case 6 -> sb.append("  @ProtoField(number = ").append(i).append(") public List<Double> dbl").append(i).append(";\n");
                case 7 -> sb.append("  @ProtoField(number = ").append(i).append(") @ProtoDeterministic public Map<String, Integer> map").append(i).append(";\n");
                case 8 -> sb.append("  @ProtoField(number = ").append(i).append(") public int[] arr").append(i).append(";\n");
                default -> sb.append("  @ProtoField(number = ").append(i).append(", type = ProtoType.FIXED32) public int fix").append(i).append(";\n");
            }
        }
        sb.append("  @ProtoUnknown public UnknownFields unknown;\n");
        sb.append("}\n");

        Compilation compilation = javac()
            .withOptions("--release", "21", "-Xlint:unchecked", "-Werror")
            .withProcessors(new ProtoviaProcessor())
            .compile(
                src("demo.Status", """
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
                    """),
                src("demo.WidePojo", sb.toString()));
        assertThat(compilation).succeededWithoutWarnings();

        String source = generated(compilation, "demo.WidePojoProtoCodec");
        assertTrue(source.contains("@Generated\npublic final class WidePojoProtoCodec"));
        assertTrue(source.contains("@Generated\n    private static final class _ArrayState"));
        assertTrue(source.contains("_computeSize_0("));
        assertTrue(source.contains("_writeTo_0("));
        assertTrue(source.contains("_readChunk_0("));
        assertTrue(source.contains("_unknownSize("));
        assertTrue(source.contains("_writeUnknown("));
        assertTrue(source.contains("_collectExcludedEnums("));

        assertAllMethodsUnderLimit(compilation, "demo/WidePojoProtoCodec.class");
        assertAllMethodsUnderLimit(compilation, "demo/WidePojoProtoCodec$_ArrayState.class");
    }

    @Test
    void wideRecord160FieldsSplitsMethodsBelowHotSpotHugeMethodLimit() throws Exception {
        StringBuilder sb = new StringBuilder();
        sb.append("package demo;\n");
        sb.append("import io.github.rawvoid.protovia.UnknownFields;\n");
        sb.append("import io.github.rawvoid.protovia.annotation.ProtoField;\n");
        sb.append("import io.github.rawvoid.protovia.annotation.ProtoMessage;\n");
        sb.append("import io.github.rawvoid.protovia.annotation.ProtoUnknown;\n");
        sb.append("import java.util.List;\n");
        sb.append("import java.util.Map;\n");
        sb.append("import java.util.Optional;\n");
        sb.append("@ProtoMessage\n");
        sb.append("public record WideRecord(\n");
        for (int i = 1; i <= 160; i++) {
            switch (i % 8) {
                case 0 -> sb.append("  @ProtoField(number = ").append(i).append(") List<Integer> list").append(i).append(",\n");
                case 1 -> sb.append("  @ProtoField(number = ").append(i).append(") String str").append(i).append(",\n");
                case 2 -> sb.append("  @ProtoField(number = ").append(i).append(") int num").append(i).append(",\n");
                case 3 -> sb.append("  @ProtoField(number = ").append(i).append(") boolean flag").append(i).append(",\n");
                case 4 -> sb.append("  @ProtoField(number = ").append(i).append(") Optional<String> opt").append(i).append(",\n");
                case 5 -> sb.append("  @ProtoField(number = ").append(i).append(") Status st").append(i).append(",\n");
                case 6 -> sb.append("  @ProtoField(number = ").append(i).append(") Map<String, Integer> map").append(i).append(",\n");
                default -> sb.append("  @ProtoField(number = ").append(i).append(") int[] arr").append(i).append(",\n");
            }
        }
        sb.append("  @ProtoUnknown UnknownFields unknown,\n");
        sb.append("  String transientNote) {}\n");

        Compilation compilation = javac()
            .withOptions("--release", "21", "-Xlint:unchecked", "-Werror")
            .withProcessors(new ProtoviaProcessor())
            .compile(
                src("demo.Status", """
                    package demo;
                    import io.github.rawvoid.protovia.annotation.ProtoEnum;
                    import io.github.rawvoid.protovia.annotation.ProtoEnumValue;
                    @ProtoEnum
                    public enum Status {
                      @ProtoEnumValue(0) UNKNOWN,
                      @ProtoEnumValue(1) ACTIVE
                    }
                    """),
                src("demo.WideRecord", sb.toString()));
        assertThat(compilation).succeededWithoutWarnings();

        String source = generated(compilation, "demo.WideRecordProtoCodec");
        assertTrue(source.contains("@Generated\npublic final class WideRecordProtoCodec"));
        assertTrue(source.contains("@Generated\n    private static final class _ReadState"));
        assertTrue(source.contains("_initState_0("));
        assertTrue(source.contains("_readChunk_0("));
        assertTrue(source.contains("_finalizeArrays_0("));
        assertTrue(source.contains("_computeSize_0("));
        assertTrue(source.contains("_writeTo_0("));

        assertAllMethodsUnderLimit(compilation, "demo/WideRecordProtoCodec.class");
        assertAllMethodsUnderLimit(compilation, "demo/WideRecordProtoCodec$_ReadState.class");
    }

    @Test
    void wideGetterSetterPojoAndBuilderImmutable160FieldsStayBelowHugeMethodLimit() throws Exception {
        StringBuilder pojo = new StringBuilder();
        pojo.append("package demo;\n");
        pojo.append("import io.github.rawvoid.protovia.UnknownFields;\n");
        pojo.append("import io.github.rawvoid.protovia.annotation.ProtoField;\n");
        pojo.append("import io.github.rawvoid.protovia.annotation.ProtoMessage;\n");
        pojo.append("import io.github.rawvoid.protovia.annotation.ProtoUnknown;\n");
        pojo.append("import java.util.List;\n");
        pojo.append("import java.util.Map;\n");
        pojo.append("@ProtoMessage\n");
        pojo.append("public class WideAccessorPojo {\n");
        for (int i = 1; i <= 160; i++) {
            String type = switch (i % 4) {
                case 0 -> "Status";
                case 1 -> "List<Integer>";
                case 2 -> "Map<String, Integer>";
                default -> i == 159 ? "Status" : "String";
            };
            pojo.append("  @ProtoField(number = ").append(i).append(") private ").append(type).append(" f").append(i).append(";\n");
            pojo.append("  public ").append(type).append(" getF").append(i).append("() { return f").append(i).append("; }\n");
            pojo.append("  public void setF").append(i).append("(").append(type).append(" v) { this.f").append(i).append(" = v; }\n");
        }
        pojo.append("  @ProtoUnknown private UnknownFields unknown;\n");
        pojo.append("  public UnknownFields getUnknown() { return unknown; }\n");
        pojo.append("  public void setUnknown(UnknownFields unknown) { this.unknown = unknown; }\n");
        pojo.append("}\n");

        StringBuilder builderMsg = new StringBuilder();
        builderMsg.append("package demo;\n");
        builderMsg.append("import io.github.rawvoid.protovia.UnknownFields;\n");
        builderMsg.append("import io.github.rawvoid.protovia.annotation.ProtoField;\n");
        builderMsg.append("import io.github.rawvoid.protovia.annotation.ProtoMessage;\n");
        builderMsg.append("import io.github.rawvoid.protovia.annotation.ProtoUnknown;\n");
        builderMsg.append("import java.util.List;\n");
        builderMsg.append("@ProtoMessage\n");
        builderMsg.append("public final class WideBuilderMsg {\n");
        for (int i = 1; i <= 160; i++) {
            String type = (i % 5 == 0) ? "List<Integer>" : "int";
            builderMsg.append("  @ProtoField(number = ").append(i).append(") private final ").append(type).append(" f").append(i).append(";\n");
            builderMsg.append("  public ").append(type).append(" getF").append(i).append("() { return f").append(i).append("; }\n");
        }
        builderMsg.append("  @ProtoUnknown private final UnknownFields unknown;\n");
        builderMsg.append("  public UnknownFields getUnknown() { return unknown; }\n");
        builderMsg.append("  private WideBuilderMsg(Builder b) {\n");
        for (int i = 1; i <= 160; i++) {
            builderMsg.append("    this.f").append(i).append(" = b.f").append(i).append(";\n");
        }
        builderMsg.append("    this.unknown = b.unknown;\n");
        builderMsg.append("  }\n");
        builderMsg.append("  public static Builder builder() { return new Builder(); }\n");
        builderMsg.append("  public static final class Builder {\n");
        for (int i = 1; i <= 160; i++) {
            String type = (i % 5 == 0) ? "List<Integer>" : "int";
            builderMsg.append("    private ").append(type).append(" f").append(i).append(";\n");
            builderMsg.append("    public Builder f").append(i).append("(").append(type).append(" v) { this.f").append(i).append(" = v; return this; }\n");
        }
        builderMsg.append("    private UnknownFields unknown;\n");
        builderMsg.append("    public Builder unknown(UnknownFields v) { this.unknown = v; return this; }\n");
        builderMsg.append("    public WideBuilderMsg build() { return new WideBuilderMsg(this); }\n");
        builderMsg.append("  }\n");
        builderMsg.append("}\n");

        Compilation compilation = javac()
            .withOptions("--release", "21", "-Xlint:unchecked", "-Werror")
            .withProcessors(new ProtoviaProcessor())
            .compile(
                src("demo.Status", """
                    package demo;
                    import io.github.rawvoid.protovia.annotation.ProtoEnum;
                    import io.github.rawvoid.protovia.annotation.ProtoEnumValue;
                    @ProtoEnum
                    public enum Status {
                      @ProtoEnumValue(0) UNKNOWN,
                      @ProtoEnumValue(1) ACTIVE
                    }
                    """),
                src("demo.WideAccessorPojo", pojo.toString()),
                src("demo.WideBuilderMsg", builderMsg.toString()));
        assertThat(compilation).succeededWithoutWarnings();

        // 41 enum fields (> CHUNK_SIZE = 40) -> _collectExcludedEnums splits into _collectExcludedEnums_0 / _1.
        String accessorSource = generated(compilation, "demo.WideAccessorPojoProtoCodec");
        assertTrue(accessorSource.contains("_collectExcludedEnums_0("));
        assertTrue(accessorSource.contains("_fillAbsent_0("));

        assertAllMethodsUnderLimit(compilation, "demo/WideAccessorPojoProtoCodec.class");
        assertAllMethodsUnderLimit(compilation, "demo/WideBuilderMsgProtoCodec.class");
        assertAllMethodsUnderLimit(compilation, "demo/WideBuilderMsgProtoCodec$_ReadState.class");
    }

    @Test
    void mixed70FieldPojoAndRecordStayUnsplitBelowHugeMethodLimit() throws Exception {
        // 70 fields with 5 packable repeated fields: 5 * 3 + 65 * 1 = 80 units (== SPLIT_THRESHOLD, stays unsplit).
        StringBuilder pojo = new StringBuilder();
        pojo.append("package demo;\n");
        pojo.append("import io.github.rawvoid.protovia.UnknownFields;\n");
        pojo.append("import io.github.rawvoid.protovia.annotation.ProtoField;\n");
        pojo.append("import io.github.rawvoid.protovia.annotation.ProtoMessage;\n");
        pojo.append("import io.github.rawvoid.protovia.annotation.ProtoUnknown;\n");
        pojo.append("import java.util.List;\n");
        pojo.append("import java.util.Map;\n");
        pojo.append("import java.util.Optional;\n");
        pojo.append("@ProtoMessage\n");
        pojo.append("public class MediumPojo {\n");
        for (int i = 1; i <= 70; i++) {
            String type = switch (i) {
                case 1, 2 -> "List<Integer>";
                case 3 -> "List<Double>";
                case 4, 5 -> "int[]";
                default -> switch (i % 7) {
                    case 0 -> "Map<String, Integer>";
                    case 1 -> "String";
                    case 2 -> "int";
                    case 3 -> "long";
                    case 4 -> "boolean";
                    case 5 -> "Optional<String>";
                    default -> (i % 2 == 0) ? "Status" : "List<String>";
                };
            };
            pojo.append("  @ProtoField(number = ").append(i).append(") public ").append(type).append(" f").append(i).append(";\n");
        }
        pojo.append("  @ProtoUnknown public UnknownFields unknown;\n");
        pojo.append("}\n");

        StringBuilder rec = new StringBuilder();
        rec.append("package demo;\n");
        rec.append("import io.github.rawvoid.protovia.UnknownFields;\n");
        rec.append("import io.github.rawvoid.protovia.annotation.ProtoField;\n");
        rec.append("import io.github.rawvoid.protovia.annotation.ProtoMessage;\n");
        rec.append("import io.github.rawvoid.protovia.annotation.ProtoUnknown;\n");
        rec.append("import java.util.List;\n");
        rec.append("import java.util.Map;\n");
        rec.append("import java.util.Optional;\n");
        rec.append("@ProtoMessage\n");
        rec.append("public record MediumRecord(\n");
        for (int i = 1; i <= 70; i++) {
            String type = switch (i) {
                case 1, 2 -> "List<Integer>";
                case 3 -> "List<Double>";
                case 4, 5 -> "int[]";
                default -> switch (i % 7) {
                    case 0 -> "Map<String, Integer>";
                    case 1 -> "String";
                    case 2 -> "int";
                    case 3 -> "long";
                    case 4 -> "boolean";
                    case 5 -> "Optional<String>";
                    default -> (i % 2 == 0) ? "Status" : "List<String>";
                };
            };
            rec.append("  @ProtoField(number = ").append(i).append(") ").append(type).append(" f").append(i).append(",\n");
        }
        rec.append("  @ProtoUnknown UnknownFields unknown) {}\n");

        Compilation compilation = javac()
            .withOptions("--release", "21", "-Xlint:unchecked", "-Werror")
            .withProcessors(new ProtoviaProcessor())
            .compile(
                src("demo.Status", """
                    package demo;
                    import io.github.rawvoid.protovia.annotation.ProtoEnum;
                    import io.github.rawvoid.protovia.annotation.ProtoEnumValue;
                    @ProtoEnum
                    public enum Status {
                      @ProtoEnumValue(0) UNKNOWN,
                      @ProtoEnumValue(1) ACTIVE
                    }
                    """),
                src("demo.MediumPojo", pojo.toString()),
                src("demo.MediumRecord", rec.toString()));
        assertThat(compilation).succeededWithoutWarnings();

        String pojoSrc = generated(compilation, "demo.MediumPojoProtoCodec");
        assertFalse(pojoSrc.contains("_readChunk_0("));
        assertFalse(pojoSrc.contains("_computeSize_0("));
        assertFalse(pojoSrc.contains("_writeTo_0("));
        assertFalse(pojoSrc.contains("_ArrayState"));
        assertTrue(pojoSrc.contains("_col_1"));

        String recSrc = generated(compilation, "demo.MediumRecordProtoCodec");
        assertFalse(recSrc.contains("_readChunk_0("));
        assertFalse(recSrc.contains("_computeSize_0("));
        assertFalse(recSrc.contains("_writeTo_0("));
        assertFalse(recSrc.contains("_ReadState"));

        assertAllMethodsUnderLimit(compilation, "demo/MediumPojoProtoCodec.class");
        assertAllMethodsUnderLimit(compilation, "demo/MediumRecordProtoCodec.class");
    }

    @Test
    void fortyPackedDoubleListsSplitAutomaticallyBelowHugeMethodLimit() throws Exception {
        // 40 packed List<Double> fields: 40 * 3 = 120 units > SPLIT_THRESHOLD (80).
        StringBuilder pojo = new StringBuilder();
        pojo.append("package demo;\n");
        pojo.append("import io.github.rawvoid.protovia.annotation.ProtoField;\n");
        pojo.append("import io.github.rawvoid.protovia.annotation.ProtoMessage;\n");
        pojo.append("import java.util.List;\n");
        pojo.append("@ProtoMessage\n");
        pojo.append("public class AllPackedDoublesPojo {\n");
        for (int i = 1; i <= 40; i++) {
            pojo.append("  @ProtoField(number = ").append(i).append(") public List<Double> d").append(i).append(";\n");
        }
        pojo.append("}\n");

        StringBuilder rec = new StringBuilder();
        rec.append("package demo;\n");
        rec.append("import io.github.rawvoid.protovia.annotation.ProtoField;\n");
        rec.append("import io.github.rawvoid.protovia.annotation.ProtoMessage;\n");
        rec.append("import java.util.List;\n");
        rec.append("@ProtoMessage\n");
        rec.append("public record AllPackedDoublesRecord(\n");
        for (int i = 1; i <= 40; i++) {
            rec.append("  @ProtoField(number = ").append(i).append(") List<Double> d").append(i)
                .append(i < 40 ? ",\n" : ") {}\n");
        }

        Compilation compilation = javac()
            .withOptions("--release", "21", "-Xlint:unchecked", "-Werror")
            .withProcessors(new ProtoviaProcessor())
            .compile(
                src("demo.AllPackedDoublesPojo", pojo.toString()),
                src("demo.AllPackedDoublesRecord", rec.toString()));
        assertThat(compilation).succeededWithoutWarnings();

        String pojoSrc = generated(compilation, "demo.AllPackedDoublesPojoProtoCodec");
        assertTrue(pojoSrc.contains("_readChunk_0("));
        assertTrue(pojoSrc.contains("_computeSize_0("));
        assertTrue(pojoSrc.contains("_writeTo_0("));

        String recSrc = generated(compilation, "demo.AllPackedDoublesRecordProtoCodec");
        assertTrue(recSrc.contains("private static final class _ReadState"));
        assertTrue(recSrc.contains("_readChunk_0("));
        assertTrue(recSrc.contains("_computeSize_0("));
        assertTrue(recSrc.contains("_writeTo_0("));

        assertAllMethodsUnderLimit(compilation, "demo/AllPackedDoublesPojoProtoCodec.class");
        assertAllMethodsUnderLimit(compilation, "demo/AllPackedDoublesRecordProtoCodec.class");
        assertAllMethodsUnderLimit(compilation, "demo/AllPackedDoublesRecordProtoCodec$_ReadState.class");
    }

    @Test
    void multiCaseEnumOneofExclusionsChunkByUnitWeight() throws Exception {
        // 21 enum oneofs (2 enum cases * 2 = 4 units each -> 84 units > CHUNK_SIZE 40, though exclFields.size() == 21 <= 40)
        // + 40 scalar ints = 124 units > SPLIT_THRESHOLD 80.
        StringBuilder sb = new StringBuilder();
        sb.append("package demo;\n");
        sb.append("import io.github.rawvoid.protovia.UnknownFields;\n");
        sb.append("import io.github.rawvoid.protovia.annotation.ProtoField;\n");
        sb.append("import io.github.rawvoid.protovia.annotation.ProtoMessage;\n");
        sb.append("import io.github.rawvoid.protovia.annotation.ProtoOneof;\n");
        sb.append("import io.github.rawvoid.protovia.annotation.ProtoUnknown;\n");
        sb.append("@ProtoMessage\n");
        sb.append("public class ManyEnumOneofs {\n");
        for (int i = 1; i <= 21; i++) {
            int n1 = i * 2 - 1;
            int n2 = i * 2;
            sb.append("  @ProtoOneof({\n");
            sb.append("    @ProtoOneof.Case(number = ").append(n1).append(", name = \"c").append(i).append("_a\", of = CaseA.class),\n");
            sb.append("    @ProtoOneof.Case(number = ").append(n2).append(", name = \"c").append(i).append("_b\", of = CaseB.class)\n");
            sb.append("  })\n");
            sb.append("  public EnumChoice c").append(i).append(";\n");
        }
        for (int i = 101; i <= 140; i++) {
            sb.append("  @ProtoField(number = ").append(i).append(") public int s").append(i).append(";\n");
        }
        sb.append("  @ProtoUnknown public UnknownFields unknown;\n");
        sb.append("}\n");

        Compilation compilation = javac()
            .withOptions("--release", "21", "-Xlint:unchecked", "-Werror")
            .withProcessors(new ProtoviaProcessor())
            .compile(
                src("demo.Status", """
                    package demo;
                    import io.github.rawvoid.protovia.annotation.ProtoEnum;
                    import io.github.rawvoid.protovia.annotation.ProtoEnumValue;
                    @ProtoEnum
                    public enum Status {
                      @ProtoEnumValue(0) UNKNOWN,
                      @ProtoEnumValue(1) ACTIVE
                    }
                    """),
                src("demo.EnumChoice", """
                    package demo;
                    public sealed interface EnumChoice permits CaseA, CaseB {}
                    """),
                src("demo.CaseA", """
                    package demo;
                    public record CaseA(Status a) implements EnumChoice {}
                    """),
                src("demo.CaseB", """
                    package demo;
                    public record CaseB(Status b) implements EnumChoice {}
                    """),
                src("demo.ManyEnumOneofs", sb.toString()));
        assertThat(compilation).succeededWithoutWarnings();

        String source = generated(compilation, "demo.ManyEnumOneofsProtoCodec");
        assertTrue(source.contains("_collectExcludedEnums_0("));
        assertTrue(source.contains("_collectExcludedEnums_1("));
        assertAllMethodsUnderLimit(compilation, "demo/ManyEnumOneofsProtoCodec.class");
    }

    @Test
    void adversarialNestedMessageListsAndNonPackableArraysSplitBelowHugeMethodLimit() throws Exception {
        // 80 List<Addr> (2 units each = 160), 80 String[] (2 units each = 160), 80 Addr[] (2 units each = 160).
        StringBuilder listPojo = new StringBuilder();
        listPojo.append("package demo;\n");
        listPojo.append("import io.github.rawvoid.protovia.annotation.ProtoField;\n");
        listPojo.append("import io.github.rawvoid.protovia.annotation.ProtoMessage;\n");
        listPojo.append("import java.util.List;\n");
        listPojo.append("@ProtoMessage\n");
        listPojo.append("public class NestedList80Pojo {\n");
        for (int i = 1; i <= 80; i++) {
            listPojo.append("  @ProtoField(number = ").append(i).append(") public List<Addr> f").append(i).append(";\n");
        }
        listPojo.append("}\n");

        StringBuilder strArrPojo = new StringBuilder();
        strArrPojo.append("package demo;\n");
        strArrPojo.append("import io.github.rawvoid.protovia.annotation.ProtoField;\n");
        strArrPojo.append("import io.github.rawvoid.protovia.annotation.ProtoMessage;\n");
        strArrPojo.append("@ProtoMessage\n");
        strArrPojo.append("public class StringArray80Pojo {\n");
        for (int i = 1; i <= 80; i++) {
            strArrPojo.append("  @ProtoField(number = ").append(i).append(") public String[] f").append(i).append(";\n");
        }
        strArrPojo.append("}\n");

        StringBuilder addrArrPojo = new StringBuilder();
        addrArrPojo.append("package demo;\n");
        addrArrPojo.append("import io.github.rawvoid.protovia.annotation.ProtoField;\n");
        addrArrPojo.append("import io.github.rawvoid.protovia.annotation.ProtoMessage;\n");
        addrArrPojo.append("@ProtoMessage\n");
        addrArrPojo.append("public class AddrArray80Pojo {\n");
        for (int i = 1; i <= 80; i++) {
            addrArrPojo.append("  @ProtoField(number = ").append(i).append(") public Addr[] f").append(i).append(";\n");
        }
        addrArrPojo.append("}\n");

        Compilation compilation = javac()
            .withOptions("--release", "21", "-Xlint:unchecked", "-Werror")
            .withProcessors(new ProtoviaProcessor())
            .compile(
                src("demo.Addr", """
                    package demo;
                    import io.github.rawvoid.protovia.annotation.ProtoField;
                    import io.github.rawvoid.protovia.annotation.ProtoMessage;
                    @ProtoMessage
                    public class Addr {
                      @ProtoField(number = 1) public String city;
                    }
                    """),
                src("demo.NestedList80Pojo", listPojo.toString()),
                src("demo.StringArray80Pojo", strArrPojo.toString()),
                src("demo.AddrArray80Pojo", addrArrPojo.toString()));
        assertThat(compilation).succeededWithoutWarnings();

        for (String name : new String[]{"NestedList80Pojo", "StringArray80Pojo", "AddrArray80Pojo"}) {
            String src = generated(compilation, "demo." + name + "ProtoCodec");
            assertTrue(src.contains("_computeSize_0("), name + " should split computeSize");
            assertTrue(src.contains("_writeTo_0("), name + " should split writeTo");
            assertTrue(src.contains("_readChunk_0("), name + " should split read");
            assertAllMethodsUnderLimit(compilation, "demo/" + name + "ProtoCodec.class");
        }
        assertAllMethodsUnderLimit(compilation, "demo/StringArray80PojoProtoCodec$_ArrayState.class");
        assertAllMethodsUnderLimit(compilation, "demo/AddrArray80PojoProtoCodec$_ArrayState.class");
    }

    @Test
    void adversarialDeterministicMapsSplitBelowHugeMethodLimit() throws Exception {
        // 80 @ProtoDeterministic Map<String, Addr> (2 units each = 160 > SPLIT_THRESHOLD 80).
        StringBuilder mapPojo = new StringBuilder();
        mapPojo.append("package demo;\n");
        mapPojo.append("import io.github.rawvoid.protovia.annotation.ProtoDeterministic;\n");
        mapPojo.append("import io.github.rawvoid.protovia.annotation.ProtoField;\n");
        mapPojo.append("import io.github.rawvoid.protovia.annotation.ProtoMessage;\n");
        mapPojo.append("import java.util.Map;\n");
        mapPojo.append("@ProtoMessage\n");
        mapPojo.append("public class DetMap80Pojo {\n");
        for (int i = 1; i <= 80; i++) {
            mapPojo.append("  @ProtoField(number = ").append(i)
                .append(") @ProtoDeterministic public Map<String, Addr> m").append(i).append(";\n");
        }
        mapPojo.append("}\n");

        Compilation compilation = javac()
            .withOptions("--release", "21", "-Xlint:unchecked", "-Werror")
            .withProcessors(new ProtoviaProcessor())
            .compile(
                src("demo.Addr", """
                    package demo;
                    import io.github.rawvoid.protovia.annotation.ProtoField;
                    import io.github.rawvoid.protovia.annotation.ProtoMessage;
                    @ProtoMessage
                    public class Addr {
                      @ProtoField(number = 1) public String city;
                    }
                    """),
                src("demo.DetMap80Pojo", mapPojo.toString()));
        assertThat(compilation).succeededWithoutWarnings();

        String src = generated(compilation, "demo.DetMap80PojoProtoCodec");
        assertTrue(src.contains("_computeSize_0("));
        assertTrue(src.contains("_writeTo_0("));
        assertTrue(src.contains("_readChunk_0("));
        assertAllMethodsUnderLimit(compilation, "demo/DetMap80PojoProtoCodec.class");
    }

    @Test
    void adversarialEnumOneofsAndEnumArraysSplitBelowHugeMethodLimit() throws Exception {
        // 40 2-case enum @ProtoOneof + @ProtoUnknown (40 * 4 = 160 units > SPLIT_THRESHOLD 80).
        StringBuilder oneofPojo = new StringBuilder();
        oneofPojo.append("package demo;\n");
        oneofPojo.append("import io.github.rawvoid.protovia.UnknownFields;\n");
        oneofPojo.append("import io.github.rawvoid.protovia.annotation.ProtoMessage;\n");
        oneofPojo.append("import io.github.rawvoid.protovia.annotation.ProtoOneof;\n");
        oneofPojo.append("import io.github.rawvoid.protovia.annotation.ProtoUnknown;\n");
        oneofPojo.append("@ProtoMessage\n");
        oneofPojo.append("public class EnumOneof40Pojo {\n");
        for (int i = 1; i <= 40; i++) {
            int n1 = i * 2 - 1;
            int n2 = i * 2;
            oneofPojo.append("  @ProtoOneof({\n");
            oneofPojo.append("    @ProtoOneof.Case(number = ").append(n1).append(", name = \"c").append(i).append("_a\", of = CaseA.class),\n");
            oneofPojo.append("    @ProtoOneof.Case(number = ").append(n2).append(", name = \"c").append(i).append("_b\", of = CaseB.class)\n");
            oneofPojo.append("  })\n");
            oneofPojo.append("  public EnumChoice c").append(i).append(";\n");
        }
        oneofPojo.append("  @ProtoUnknown public UnknownFields unknown;\n");
        oneofPojo.append("}\n");

        // 26 Status[] with @ProtoUnrecognized + @ProtoUnknown on getter/setter POJO (26 * 4 = 104 units > 80).
        StringBuilder enumArrPojo = new StringBuilder();
        enumArrPojo.append("package demo;\n");
        enumArrPojo.append("import io.github.rawvoid.protovia.UnknownFields;\n");
        enumArrPojo.append("import io.github.rawvoid.protovia.annotation.ProtoField;\n");
        enumArrPojo.append("import io.github.rawvoid.protovia.annotation.ProtoMessage;\n");
        enumArrPojo.append("import io.github.rawvoid.protovia.annotation.ProtoUnknown;\n");
        enumArrPojo.append("@ProtoMessage\n");
        enumArrPojo.append("public class EnumArray26AccessorPojo {\n");
        for (int i = 1; i <= 26; i++) {
            enumArrPojo.append("  @ProtoField(number = ").append(i).append(") private Status[] s").append(i).append(";\n");
            enumArrPojo.append("  public Status[] getS").append(i).append("() { return s").append(i).append("; }\n");
            enumArrPojo.append("  public void setS").append(i).append("(Status[] v) { this.s").append(i).append(" = v; }\n");
        }
        enumArrPojo.append("  @ProtoUnknown private UnknownFields unknown;\n");
        enumArrPojo.append("  public UnknownFields getUnknown() { return unknown; }\n");
        enumArrPojo.append("  public void setUnknown(UnknownFields unknown) { this.unknown = unknown; }\n");
        enumArrPojo.append("}\n");

        Compilation compilation = javac()
            .withOptions("--release", "21", "-Xlint:unchecked", "-Werror")
            .withProcessors(new ProtoviaProcessor())
            .compile(
                src("demo.Status", """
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
                    """),
                src("demo.EnumChoice", """
                    package demo;
                    public sealed interface EnumChoice permits CaseA, CaseB {}
                    """),
                src("demo.CaseA", """
                    package demo;
                    public record CaseA(Status a) implements EnumChoice {}
                    """),
                src("demo.CaseB", """
                    package demo;
                    public record CaseB(Status b) implements EnumChoice {}
                    """),
                src("demo.EnumOneof40Pojo", oneofPojo.toString()),
                src("demo.EnumArray26AccessorPojo", enumArrPojo.toString()));
        assertThat(compilation).succeededWithoutWarnings();

        String oneofSrc = generated(compilation, "demo.EnumOneof40PojoProtoCodec");
        assertTrue(oneofSrc.contains("_computeSize_0("));
        assertTrue(oneofSrc.contains("_writeTo_0("));
        assertTrue(oneofSrc.contains("_readChunk_0("));
        assertTrue(oneofSrc.contains("_collectExcludedEnums_0("));
        assertFalse(oneofSrc.contains("needsSizeCache()"));
        assertFalse(oneofSrc.contains("SizeCache"));
        assertAllMethodsUnderLimit(compilation, "demo/EnumOneof40PojoProtoCodec.class");

        String enumArrSrc = generated(compilation, "demo.EnumArray26AccessorPojoProtoCodec");
        assertTrue(enumArrSrc.contains("_computeSize_0("));
        assertTrue(enumArrSrc.contains("_writeTo_0("));
        assertTrue(enumArrSrc.contains("_readChunk_0("));
        assertAllMethodsUnderLimit(compilation, "demo/EnumArray26AccessorPojoProtoCodec.class");
        assertAllMethodsUnderLimit(compilation, "demo/EnumArray26AccessorPojoProtoCodec$_ArrayState.class");
    }

    @Test
    void heavyShapesAtExact80UnitBoundaryStayUnsplitBelowHugeMethodLimit() throws Exception {
        // Exact SPLIT_THRESHOLD = 80 units unsplit for each heavy category:
        // 40 List<Addr> (40 * 2 = 80), 40 Addr[] (40 * 2 = 80), 40 @ProtoDeterministic Map<String, Addr> (40 * 2 = 80),
        // 20 2-case enum @ProtoOneof + @ProtoUnknown (20 * 4 = 80), 20 Status[] getter/setter + @ProtoUnknown (20 * 4 = 80).
        StringBuilder list40 = new StringBuilder();
        list40.append("package demo;\n");
        list40.append("import io.github.rawvoid.protovia.annotation.ProtoField;\n");
        list40.append("import io.github.rawvoid.protovia.annotation.ProtoMessage;\n");
        list40.append("import java.util.List;\n");
        list40.append("@ProtoMessage\npublic class List40Boundary {\n");
        for (int i = 1; i <= 40; i++) {
            list40.append("  @ProtoField(number = ").append(i).append(") public List<Addr> f").append(i).append(";\n");
        }
        list40.append("}\n");

        StringBuilder arr40 = new StringBuilder();
        arr40.append("package demo;\n");
        arr40.append("import io.github.rawvoid.protovia.annotation.ProtoField;\n");
        arr40.append("import io.github.rawvoid.protovia.annotation.ProtoMessage;\n");
        arr40.append("@ProtoMessage\npublic class AddrArr40Boundary {\n");
        for (int i = 1; i <= 40; i++) {
            arr40.append("  @ProtoField(number = ").append(i).append(") public Addr[] f").append(i).append(";\n");
        }
        arr40.append("}\n");

        StringBuilder map40 = new StringBuilder();
        map40.append("package demo;\n");
        map40.append("import io.github.rawvoid.protovia.annotation.ProtoDeterministic;\n");
        map40.append("import io.github.rawvoid.protovia.annotation.ProtoField;\n");
        map40.append("import io.github.rawvoid.protovia.annotation.ProtoMessage;\n");
        map40.append("import java.util.Map;\n");
        map40.append("@ProtoMessage\npublic class DetMap40Boundary {\n");
        for (int i = 1; i <= 40; i++) {
            map40.append("  @ProtoField(number = ").append(i)
                .append(") @ProtoDeterministic public Map<String, Addr> m").append(i).append(";\n");
        }
        map40.append("}\n");

        StringBuilder oneof20 = new StringBuilder();
        oneof20.append("package demo;\n");
        oneof20.append("import io.github.rawvoid.protovia.UnknownFields;\n");
        oneof20.append("import io.github.rawvoid.protovia.annotation.ProtoMessage;\n");
        oneof20.append("import io.github.rawvoid.protovia.annotation.ProtoOneof;\n");
        oneof20.append("import io.github.rawvoid.protovia.annotation.ProtoUnknown;\n");
        oneof20.append("@ProtoMessage\npublic class EnumOneof20Boundary {\n");
        for (int i = 1; i <= 20; i++) {
            int n1 = i * 2 - 1;
            int n2 = i * 2;
            oneof20.append("  @ProtoOneof({\n");
            oneof20.append("    @ProtoOneof.Case(number = ").append(n1).append(", name = \"c").append(i).append("_a\", of = CaseA.class),\n");
            oneof20.append("    @ProtoOneof.Case(number = ").append(n2).append(", name = \"c").append(i).append("_b\", of = CaseB.class)\n");
            oneof20.append("  })\n");
            oneof20.append("  public EnumChoice c").append(i).append(";\n");
        }
        oneof20.append("  @ProtoUnknown public UnknownFields unknown;\n");
        oneof20.append("}\n");

        StringBuilder enumArr20 = new StringBuilder();
        enumArr20.append("package demo;\n");
        enumArr20.append("import io.github.rawvoid.protovia.UnknownFields;\n");
        enumArr20.append("import io.github.rawvoid.protovia.annotation.ProtoField;\n");
        enumArr20.append("import io.github.rawvoid.protovia.annotation.ProtoMessage;\n");
        enumArr20.append("import io.github.rawvoid.protovia.annotation.ProtoUnknown;\n");
        enumArr20.append("@ProtoMessage\npublic class EnumArr20Boundary {\n");
        for (int i = 1; i <= 20; i++) {
            enumArr20.append("  @ProtoField(number = ").append(i).append(") private Status[] s").append(i).append(";\n");
            enumArr20.append("  public Status[] getS").append(i).append("() { return s").append(i).append("; }\n");
            enumArr20.append("  public void setS").append(i).append("(Status[] v) { this.s").append(i).append(" = v; }\n");
        }
        enumArr20.append("  @ProtoUnknown private UnknownFields unknown;\n");
        enumArr20.append("  public UnknownFields getUnknown() { return unknown; }\n");
        enumArr20.append("  public void setUnknown(UnknownFields unknown) { this.unknown = unknown; }\n");
        enumArr20.append("}\n");

        Compilation compilation = javac()
            .withOptions("--release", "21", "-Xlint:unchecked", "-Werror")
            .withProcessors(new ProtoviaProcessor())
            .compile(
                src("demo.Addr", """
                    package demo;
                    import io.github.rawvoid.protovia.annotation.ProtoField;
                    import io.github.rawvoid.protovia.annotation.ProtoMessage;
                    @ProtoMessage
                    public class Addr {
                      @ProtoField(number = 1) public String city;
                    }
                    """),
                src("demo.Status", """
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
                    """),
                src("demo.EnumChoice", """
                    package demo;
                    public sealed interface EnumChoice permits CaseA, CaseB {}
                    """),
                src("demo.CaseA", """
                    package demo;
                    public record CaseA(Status a) implements EnumChoice {}
                    """),
                src("demo.CaseB", """
                    package demo;
                    public record CaseB(Status b) implements EnumChoice {}
                    """),
                src("demo.List40Boundary", list40.toString()),
                src("demo.AddrArr40Boundary", arr40.toString()),
                src("demo.DetMap40Boundary", map40.toString()),
                src("demo.EnumOneof20Boundary", oneof20.toString()),
                src("demo.EnumArr20Boundary", enumArr20.toString()));
        assertThat(compilation).succeededWithoutWarnings();

        for (String name : new String[]{
            "List40Boundary", "AddrArr40Boundary", "DetMap40Boundary", "EnumOneof20Boundary", "EnumArr20Boundary"}) {
            String src = generated(compilation, "demo." + name + "ProtoCodec");
            assertFalse(src.contains("_computeSize_0("), name + " should stay unsplit at exact 80 units");
            assertFalse(src.contains("_writeTo_0("), name + " should stay unsplit at exact 80 units");
            assertFalse(src.contains("_readChunk_0("), name + " should stay unsplit at exact 80 units");
            assertAllMethodsUnderLimit(compilation, "demo/" + name + "ProtoCodec.class");
        }
    }

    @Test
    void mapMessageMissingValueReusesExhaustedReaderBeforePopLimit() throws Exception {
        Compilation compilation = javac()
            .withOptions("--release", "21", "-Xlint:unchecked", "-Werror")
            .withProcessors(new ProtoviaProcessor())
            .compile(
                src("demo.UuidString", """
                    package demo;
                    import io.github.rawvoid.protovia.annotation.ProtoScalar;
                    import io.github.rawvoid.protovia.ProtoAdapter;
                    import io.github.rawvoid.protovia.ProtoType;
                    import java.util.UUID;
                    @ProtoScalar(ProtoType.STRING)
                    public final class UuidString implements ProtoAdapter<UUID, String> {
                      public static final UuidString INSTANCE = new UuidString();
                      @Override public String toWire(UUID value) { return value.toString(); }
                      @Override public UUID fromWire(String wire) { return UUID.fromString(wire); }
                    }
                    """),
                src("demo.Item", """
                    package demo;
                    import io.github.rawvoid.protovia.annotation.ProtoField;
                    import io.github.rawvoid.protovia.annotation.ProtoMessage;
                    @ProtoMessage
                    public class Item {
                      @ProtoField(number = 1) public String name;
                    }
                    """),
                src("demo.Holder", """
                    package demo;
                    import io.github.rawvoid.protovia.annotation.ProtoUseAdapters;
                    import io.github.rawvoid.protovia.annotation.ProtoField;
                    import io.github.rawvoid.protovia.annotation.ProtoMessage;
                    import io.github.rawvoid.protovia.wkt.Int32Value;
                    import java.time.Instant;
                    import java.util.Map;
                    import java.util.UUID;
                    @ProtoMessage
                    @ProtoUseAdapters(UuidString.class)
                    public class Holder {
                      @ProtoField(number = 1) public Map<String, Item> items;
                      @ProtoField(number = 2) public Map<UUID, Item> adaptedItems;
                      @ProtoField(number = 3) public Map<String, Instant> times;
                      @ProtoField(number = 4) public Map<String, Int32Value> ints;
                    }
                    """));
        assertThat(compilation).succeededWithoutWarnings();
        String code = generated(compilation, "demo.HolderProtoCodec");
        assertFalse(code.contains("new ProtoReader("), code);
        assertFalse(code.contains("ProtoReader.of("), code);
        assertFalse(code.contains("subReader("), code);

        String m1 = methodBody(code, "_readMapEntry_1(");
        assertTrue(m1.contains("Item _v = null;"), m1);
        int m1Missing = m1.indexOf("if (_v == null)");
        int m1Read = m1.lastIndexOf("_v = ItemProtoCodec.INSTANCE.readFrom(reader);");
        int m1Pop = m1.indexOf("reader.popLimit(_oldLimit)");
        assertTrue(m1Missing >= 0 && m1Read > m1Missing && m1Read < m1Pop, m1);

        String m2 = methodBody(code, "_readMapEntry_2(");
        assertTrue(m2.contains("String _kWire = \"\";"), m2);
        assertTrue(m2.contains("Item _v = null;"), m2);
        int m2Missing = m2.indexOf("if (_v == null)");
        int m2Read = m2.lastIndexOf("ItemProtoCodec.INSTANCE.readFrom(reader);");
        int m2Pop = m2.indexOf("reader.popLimit(_oldLimit)");
        int m2From = m2.indexOf("UuidString.INSTANCE.fromWire(_kWire)");
        assertTrue(m2Missing >= 0 && m2Read > m2Missing && m2Read < m2Pop && m2Pop < m2From, m2);

        String m3 = methodBody(code, "_readMapEntry_3(");
        int m3Missing = m3.indexOf("if (_v == null)");
        int m3Read = m3.lastIndexOf("TimestampProtoCodec.INSTANCE.readFrom(reader);");
        int m3Pop = m3.indexOf("reader.popLimit(_oldLimit)");
        assertTrue(m3Missing >= 0 && m3Read > m3Missing && m3Read < m3Pop, m3);

        String m4 = methodBody(code, "_readMapEntry_4(");
        int m4Missing = m4.indexOf("if (_v == null)");
        int m4Read = m4.lastIndexOf("WrapperProtoCodecs.INT32.readFrom(reader);");
        int m4Pop = m4.indexOf("reader.popLimit(_oldLimit)");
        assertTrue(m4Missing >= 0 && m4Read > m4Missing && m4Read < m4Pop, m4);
    }

    @Test
    void mapBytesAndByteBufferValuesInitializeLazilyAfterPopLimit() throws Exception {
        Compilation compilation = javac()
            .withOptions("--release", "21", "-Xlint:unchecked", "-Werror")
            .withProcessors(new ProtoviaProcessor())
            .compile(
                src("demo.UuidString", """
                    package demo;
                    import io.github.rawvoid.protovia.annotation.ProtoScalar;
                    import io.github.rawvoid.protovia.ProtoAdapter;
                    import io.github.rawvoid.protovia.ProtoType;
                    import java.util.UUID;
                    @ProtoScalar(ProtoType.STRING)
                    public final class UuidString implements ProtoAdapter<UUID, String> {
                      public static final UuidString INSTANCE = new UuidString();
                      @Override public String toWire(UUID value) { return value.toString(); }
                      @Override public UUID fromWire(String wire) { return UUID.fromString(wire); }
                    }
                    """),
                src("demo.Label", """
                    package demo;
                    public record Label(String value) {}
                    """),
                src("demo.LabelBytes", """
                    package demo;
                    import io.github.rawvoid.protovia.annotation.ProtoScalar;
                    import io.github.rawvoid.protovia.ProtoAdapter;
                    import io.github.rawvoid.protovia.ProtoType;
                    import java.nio.charset.StandardCharsets;
                    @ProtoScalar(ProtoType.BYTES)
                    public final class LabelBytes implements ProtoAdapter<Label, byte[]> {
                      public static final LabelBytes INSTANCE = new LabelBytes();
                      @Override public byte[] toWire(Label value) {
                        return value.value().getBytes(StandardCharsets.UTF_8);
                      }
                      @Override public Label fromWire(byte[] wire) {
                        return new Label(new String(wire, StandardCharsets.UTF_8));
                      }
                    }
                    """),
                src("demo.Holder", """
                    package demo;
                    import io.github.rawvoid.protovia.annotation.ProtoUseAdapters;
                    import io.github.rawvoid.protovia.annotation.ProtoField;
                    import io.github.rawvoid.protovia.annotation.ProtoMessage;
                    import java.nio.ByteBuffer;
                    import java.util.Map;
                    import java.util.UUID;
                    @ProtoMessage
                    @ProtoUseAdapters({UuidString.class, LabelBytes.class})
                    public class Holder {
                      @ProtoField(number = 1) public Map<String, byte[]> raw;
                      @ProtoField(number = 2) public Map<String, ByteBuffer> buffers;
                      @ProtoField(number = 3) public Map<UUID, Label> adapted;
                    }
                    """));
        assertThat(compilation).succeededWithoutWarnings();
        String code = generated(compilation, "demo.HolderProtoCodec");

        String m1 = methodBody(code, "_readMapEntry_1(");
        int m1Decl = m1.indexOf("byte[] _v = null;");
        assertTrue(m1Decl >= 0 && m1Decl < m1.indexOf("while ((_tag = reader.readTag()) != 0)"), m1);
        int m1Pop = m1.indexOf("reader.popLimit(_oldLimit)");
        int m1Lazy = m1.indexOf("if (_v == null)");
        int m1Put = m1.indexOf("target.put(_k, _v);");
        assertTrue(m1Pop >= 0 && m1Pop < m1Lazy && m1Lazy < m1Put && m1.indexOf("_v = new byte[0];") > m1Lazy, m1);

        String m2 = methodBody(code, "_readMapEntry_2(");
        int m2Decl = m2.indexOf("ByteBuffer _v = null;");
        assertTrue(m2Decl >= 0 && m2Decl < m2.indexOf("while ((_tag = reader.readTag()) != 0)"), m2);
        int m2Pop = m2.indexOf("reader.popLimit(_oldLimit)");
        int m2Lazy = m2.indexOf("if (_v == null)");
        int m2Put = m2.indexOf("target.put(_k, _v);");
        assertTrue(
            m2Pop >= 0 && m2Pop < m2Lazy && m2Lazy < m2Put && m2.indexOf("_v = ByteBuffer.allocate(0);") > m2Lazy,
            m2);

        String m3 = methodBody(code, "_readMapEntry_3(");
        assertTrue(m3.contains("byte[] _vWire = null;"), m3);
        int m3Pop = m3.indexOf("reader.popLimit(_oldLimit)");
        int m3KeyFrom = m3.indexOf("UuidString.INSTANCE.fromWire(_kWire)");
        int m3Lazy = m3.indexOf("if (_vWire == null)");
        int m3ValFrom = m3.indexOf("LabelBytes.INSTANCE.fromWire(_vWire)");
        assertTrue(m3Pop >= 0 && m3Pop < m3KeyFrom && m3KeyFrom < m3Lazy && m3Lazy < m3ValFrom, m3);
    }

    @Test
    void mapScalarLocalsAreUnboxedPrimitives() throws Exception {
        Compilation compilation = javac()
            .withOptions("--release", "21", "-Xlint:unchecked", "-Werror")
            .withProcessors(new ProtoviaProcessor())
            .compile(
                src("demo.Status", """
                    package demo;
                    import io.github.rawvoid.protovia.annotation.ProtoEnum;
                    import io.github.rawvoid.protovia.annotation.ProtoEnumValue;
                    @ProtoEnum
                    public enum Status {
                      @ProtoEnumValue(0) UNKNOWN,
                      @ProtoEnumValue(1) ACTIVE
                    }
                    """),
                src("demo.Holder", """
                    package demo;
                    import io.github.rawvoid.protovia.annotation.ProtoField;
                    import io.github.rawvoid.protovia.annotation.ProtoMessage;
                    import java.util.Map;
                    import java.util.TreeMap;
                    @ProtoMessage
                    public class Holder {
                      @ProtoField(number = 1) public Map<Integer, Float> intFloat;
                      @ProtoField(number = 2) public Map<Long, Double> longDouble;
                      @ProtoField(number = 3) public Map<Boolean, Long> boolLong;
                      @ProtoField(number = 4) public TreeMap<Integer, Double> sortedIntDouble;
                      @ProtoField(number = 5) public Map<Integer, Status> intStatus;
                    }
                    """));
        assertThat(compilation).succeededWithoutWarnings();
        String code = generated(compilation, "demo.HolderProtoCodec");

        String m1 = methodBody(code, "_readMapEntry_1(");
        assertTrue(m1.contains("int _k = 0;"), m1);
        assertTrue(m1.contains("float _v = 0F;"), m1);

        String m2 = methodBody(code, "_readMapEntry_2(");
        assertTrue(m2.contains("long _k = 0L;"), m2);
        assertTrue(m2.contains("double _v = 0D;"), m2);

        String m3 = methodBody(code, "_readMapEntry_3(");
        assertTrue(m3.contains("boolean _k = false;"), m3);
        assertTrue(m3.contains("long _v = 0L;"), m3);

        String m4 = methodBody(code, "_readMapEntry_4(");
        assertTrue(m4.contains("int _k = 0;"), m4);
        assertTrue(m4.contains("double _v = 0D;"), m4);

        String m5 = methodBody(code, "_readMapEntry_5(");
        assertTrue(m5.contains("int _k = 0;"), m5);
    }

    @Test
    void speculativePojoAndMapEntryTagMatchingAndEligibility() throws Exception {
        Compilation compilation = javac()
            .withOptions("--release", "21", "-Xlint:unchecked", "-Werror")
            .withProcessors(new ProtoviaProcessor())
            .compile(
                src("demo.Item", """
                    package demo;
                    import io.github.rawvoid.protovia.annotation.ProtoField;
                    import io.github.rawvoid.protovia.annotation.ProtoMessage;
                    @ProtoMessage
                    public class Item {
                      @ProtoField(number = 1) public String name;
                    }
                    """),
                src("demo.Choice", """
                    package demo;
                    public sealed interface Choice permits CaseLow, CaseHigh {}
                    """),
                src("demo.CaseLow", """
                    package demo;
                    public record CaseLow(String s) implements Choice {}
                    """),
                src("demo.CaseHigh", """
                    package demo;
                    public record CaseHigh(int v) implements Choice {}
                    """),
                src("demo.SpecPojo", """
                    package demo;
                    import io.github.rawvoid.protovia.UnknownFields;
                    import io.github.rawvoid.protovia.annotation.ProtoField;
                    import io.github.rawvoid.protovia.annotation.ProtoMessage;
                    import io.github.rawvoid.protovia.annotation.ProtoOneof;
                    import io.github.rawvoid.protovia.annotation.ProtoUnknown;
                    import java.util.List;
                    import java.util.Map;
                    @ProtoMessage
                    public class SpecPojo {
                      @ProtoField(number = 1) public String f1;
                      @ProtoOneof({
                        @ProtoOneof.Case(number = 2, of = CaseLow.class),
                        @ProtoOneof.Case(number = 10, of = CaseHigh.class)
                      })
                      public Choice choice;
                      @ProtoField(number = 5) public int f5;
                      @ProtoField(number = 12) public List<Integer> packed;
                      @ProtoField(number = 14) public Map<String, Integer> scores;
                      @ProtoField(number = 15) public Map<String, Item> items;
                      @ProtoField(number = 16) public String f16;
                      @ProtoField(number = 18, packed = false) public List<Integer> unpackedWide;
                      @ProtoField(number = 2047) public int f2047;
                      @ProtoUnknown public UnknownFields unknown;
                    }
                    """),
                src("demo.Field2048Pojo", """
                    package demo;
                    import io.github.rawvoid.protovia.annotation.ProtoField;
                    import io.github.rawvoid.protovia.annotation.ProtoMessage;
                    @ProtoMessage
                    public class Field2048Pojo {
                      @ProtoField(number = 1) public int f1;
                      @ProtoField(number = 2048) public int f2048;
                    }
                    """),
                src("demo.ArrayPojo", """
                    package demo;
                    import io.github.rawvoid.protovia.annotation.ProtoField;
                    import io.github.rawvoid.protovia.annotation.ProtoMessage;
                    @ProtoMessage
                    public class ArrayPojo {
                      @ProtoField(number = 1) public int f1;
                      @ProtoField(number = 2) public int[] nums;
                    }
                    """),
                src("demo.Oneof2048Pojo", """
                    package demo;
                    import io.github.rawvoid.protovia.annotation.ProtoField;
                    import io.github.rawvoid.protovia.annotation.ProtoMessage;
                    import io.github.rawvoid.protovia.annotation.ProtoOneof;
                    @ProtoMessage
                    public class Oneof2048Pojo {
                      @ProtoField(number = 1) public int f1;
                      @ProtoOneof({
                        @ProtoOneof.Case(number = 2048, of = CaseHigh.class)
                      })
                      public Choice choice;
                    }
                    """));
        assertThat(compilation).succeededWithoutWarnings();

        String spec = generated(compilation, "demo.SpecPojoProtoCodec");
        String merge = methodBodyFromHeader(spec, "public SpecPojo mergeFrom(");
        assertTrue(merge.contains("WireSpi.matchTag1(reader, "), merge);
        assertTrue(merge.contains("WireSpi.matchTag2(reader, "), merge);
        assertTrue(merge.contains("if (reader.remaining() > 0)"), merge);
        assertTrue(merge.contains("_mergeFallback(reader, msg, _existingUnknown, _ub)"), merge);
        assertTrue(spec.contains("private static UnknownFields.Builder _mergeFallback("), spec);

        assertTrue(spec.contains("TAG_18_LE"), spec);
        // Interleaved @ProtoOneof cases emitted in ascending order: 1 -> 2 -> 5 -> 10 -> 16 -> 18 -> 2047.
        int i1 = merge.indexOf("WireSpi.matchTag1(reader, TAG_1)");
        int i2 = merge.indexOf("WireSpi.matchTag1(reader, TAG_2)");
        int i5 = merge.indexOf("WireSpi.matchTag1(reader, TAG_5)");
        int i10 = merge.indexOf("WireSpi.matchTag1(reader, TAG_10)");
        int i12 = merge.indexOf("WireSpi.matchTag1(reader, TAG_12_PACKED)");
        int i14 = merge.indexOf("WireSpi.matchTag1(reader, TAG_14)");
        int i15 = merge.indexOf("WireSpi.matchTag1(reader, TAG_15)");
        int i16 = merge.indexOf("WireSpi.matchTag2(reader, TAG_16_LE)");
        int i18 = merge.indexOf("WireSpi.matchTag2(reader, TAG_18_LE)");
        int i2047 = merge.indexOf("WireSpi.matchTag2(reader, TAG_2047_LE)");
        assertTrue(i1 >= 0 && i1 < i2 && i2 < i5 && i5 < i10 && i10 < i12
            && i12 < i14 && i14 < i15 && i15 < i16 && i16 < i18 && i18 < i2047, merge);

        // Map entry _readMapEntry_14 emits matchTag1 fast path + fallback loop.
        String e14 = methodBody(spec, "_readMapEntry_14(");
        assertTrue(e14.contains("if (WireSpi.matchTag1(reader, 10))"), e14);
        assertTrue(e14.contains("if (WireSpi.matchTag1(reader, 16))"), e14);
        assertTrue(e14.contains("if (reader.remaining() > 0)"), e14);
        assertTrue(e14.contains("while ((_tag = reader.readTag()) != 0)"), e14);

        // Message-valued _readMapEntry_15 uses fresh readFrom on speculative match and mergeFrom in fallback switch.
        String e15 = methodBody(spec, "_readMapEntry_15(");
        int specMsg = e15.indexOf("if (WireSpi.matchTag1(reader, 18))");
        int fallbackLoop = e15.indexOf("while ((_tag = reader.readTag()) != 0)");
        assertTrue(specMsg >= 0 && fallbackLoop > specMsg, e15);
        assertTrue(e15.substring(specMsg, fallbackLoop).contains("ItemProtoCodec.INSTANCE.readFrom(reader)"), e15);
        assertTrue(e15.substring(fallbackLoop).contains("ItemProtoCodec.INSTANCE.mergeFrom(reader, _v)"), e15);

        // Field 2048, array field, and oneof case 2048 must skip speculation and use standard readTag() switch loop.
        for (String name : new String[]{"Field2048Pojo", "ArrayPojo", "Oneof2048Pojo"}) {
            String nonSpec = generated(compilation, "demo." + name + "ProtoCodec");
            assertFalse(nonSpec.contains("matchTag1("), name + " must not speculate");
            assertFalse(nonSpec.contains("matchTag2("), name + " must not speculate");
            assertFalse(nonSpec.contains("_mergeFallback("), name + " must not emit _mergeFallback");
            assertTrue(nonSpec.contains("while ((_tag = reader.readTag()) != 0)"), name + " must use switch loop");
        }
    }

    @Test
    void speculativeImmutableCodegenFreshPrefixMergeFallbackAndEligibility() throws Exception {
        StringBuilder boundary36 = new StringBuilder();
        boundary36.append("package demo;\n")
            .append("import io.github.rawvoid.protovia.annotation.ProtoField;\n")
            .append("import io.github.rawvoid.protovia.annotation.ProtoMessage;\n")
            .append("@ProtoMessage\npublic record Boundary36Record(\n");
        for (int i = 1; i <= 36; i++) {
            boundary36.append("  @ProtoField(number = ").append(i).append(") int f").append(i);
            if (i < 36) {
                boundary36.append(',');
            }
            boundary36.append('\n');
        }
        boundary36.append(") {}\n");

        StringBuilder wide37 = new StringBuilder();
        wide37.append("package demo;\n")
            .append("import io.github.rawvoid.protovia.annotation.ProtoField;\n")
            .append("import io.github.rawvoid.protovia.annotation.ProtoMessage;\n")
            .append("@ProtoMessage\npublic record Wide37Record(\n");
        for (int i = 1; i <= 37; i++) {
            wide37.append("  @ProtoField(number = ").append(i).append(") int f").append(i);
            if (i < 37) {
                wide37.append(',');
            }
            wide37.append('\n');
        }
        wide37.append(") {}\n");

        StringBuilder split81 = new StringBuilder();
        split81.append("package demo;\n")
            .append("import io.github.rawvoid.protovia.annotation.ProtoField;\n")
            .append("import io.github.rawvoid.protovia.annotation.ProtoMessage;\n")
            .append("@ProtoMessage\npublic record Split81Record(\n");
        for (int i = 1; i <= 81; i++) {
            split81.append("  @ProtoField(number = ").append(i).append(") int f").append(i);
            if (i < 81) {
                split81.append(',');
            }
            split81.append('\n');
        }
        split81.append(") {}\n");

        Compilation compilation = javac()
            .withOptions("--release", "21", "-Xlint:unchecked", "-Werror")
            .withProcessors(new ProtoviaProcessor())
            .compile(
                src("demo.Color", """
                    package demo;
                    import io.github.rawvoid.protovia.annotation.ProtoEnum;
                    import io.github.rawvoid.protovia.annotation.ProtoEnumValue;
                    @ProtoEnum
                    public enum Color {
                      @ProtoEnumValue(0) UNKNOWN,
                      @ProtoEnumValue(1) RED
                    }
                    """),
                src("demo.Item", """
                    package demo;
                    import io.github.rawvoid.protovia.annotation.ProtoField;
                    import io.github.rawvoid.protovia.annotation.ProtoMessage;
                    @ProtoMessage
                    public record Item(@ProtoField(number = 1) String a, @ProtoField(number = 2) String b) {}
                    """),
                src("demo.Choice", """
                    package demo;
                    public sealed interface Choice permits EnumCase, SelfMsgCase, WrappedMsgCase {}
                    """),
                src("demo.EnumCase", "package demo; public record EnumCase(Color c) implements Choice {}"),
                src("demo.SelfMsgCase", """
                    package demo;
                    import io.github.rawvoid.protovia.annotation.ProtoField;
                    import io.github.rawvoid.protovia.annotation.ProtoMessage;
                    @ProtoMessage
                    public record SelfMsgCase(
                        @ProtoField(number = 1) String x,
                        @ProtoField(number = 2) String y) implements Choice {}
                    """),
                src("demo.WrappedMsgCase", "package demo; public record WrappedMsgCase(Item item) implements Choice {}"),
                src("demo.SpecRecord", """
                    package demo;
                    import io.github.rawvoid.protovia.UnknownFields;
                    import io.github.rawvoid.protovia.annotation.ProtoField;
                    import io.github.rawvoid.protovia.annotation.ProtoMessage;
                    import io.github.rawvoid.protovia.annotation.ProtoOneof;
                    import io.github.rawvoid.protovia.annotation.ProtoUnknown;
                    import java.util.List;
                    import java.util.Map;
                    import java.util.Optional;
                    @ProtoMessage
                    public record SpecRecord(
                        @ProtoField(number = 1) String title,
                        @ProtoOneof({
                          @ProtoOneof.Case(number = 2, of = EnumCase.class),
                          @ProtoOneof.Case(number = 6, of = SelfMsgCase.class),
                          @ProtoOneof.Case(number = 10, of = WrappedMsgCase.class)
                        }) Choice choice,
                        @ProtoField(number = 5) Item primary,
                        @ProtoField(number = 8) Optional<Item> optionalItem,
                        @ProtoField(number = 16) String wideStr,
                        @ProtoField(number = 17) List<Integer> packedNums,
                        @ProtoField(number = 18) List<String> tags,
                        @ProtoField(number = 19) Map<String, Color> colors,
                        @ProtoField(number = 2047) int maxTwoByte,
                        @ProtoUnknown UnknownFields unknown,
                        String transientNote) {}
                    """),
                src("demo.SpecCreatorCtor", """
                    package demo;
                    import io.github.rawvoid.protovia.UnknownFields;
                    import io.github.rawvoid.protovia.annotation.ProtoCreator;
                    import io.github.rawvoid.protovia.annotation.ProtoField;
                    import io.github.rawvoid.protovia.annotation.ProtoMessage;
                    import io.github.rawvoid.protovia.annotation.ProtoUnknown;
                    @ProtoMessage
                    public final class SpecCreatorCtor {
                      @ProtoField(number = 1) private final String name;
                      @ProtoField(number = 2) private final Item item;
                      @ProtoUnknown private final UnknownFields unknown;
                      @ProtoCreator
                      public SpecCreatorCtor(String name, Item item, UnknownFields unknown) {
                        this.name = name;
                        this.item = item;
                        this.unknown = unknown;
                      }
                      public String getName() { return name; }
                      public Item getItem() { return item; }
                      public UnknownFields getUnknown() { return unknown; }
                    }
                    """),
                src("demo.SpecCreatorFactory", """
                    package demo;
                    import io.github.rawvoid.protovia.annotation.ProtoCreator;
                    import io.github.rawvoid.protovia.annotation.ProtoField;
                    import io.github.rawvoid.protovia.annotation.ProtoMessage;
                    @ProtoMessage
                    public final class SpecCreatorFactory {
                      @ProtoField(number = 1) private final String name;
                      @ProtoField(number = 2) private final int count;
                      private SpecCreatorFactory(String name, int count) {
                        this.name = name;
                        this.count = count;
                      }
                      @ProtoCreator
                      public static SpecCreatorFactory of(String name, int count) {
                        return new SpecCreatorFactory(name, count);
                      }
                      public String getName() { return name; }
                      public int getCount() { return count; }
                    }
                    """),
                src("demo.SpecBuilderMsg", """
                    package demo;
                    import io.github.rawvoid.protovia.UnknownFields;
                    import io.github.rawvoid.protovia.annotation.ProtoBuilder;
                    import io.github.rawvoid.protovia.annotation.ProtoField;
                    import io.github.rawvoid.protovia.annotation.ProtoMessage;
                    import io.github.rawvoid.protovia.annotation.ProtoUnknown;
                    @ProtoMessage
                    @ProtoBuilder(builderMethod = "builder", buildMethod = "build")
                    public final class SpecBuilderMsg {
                      @ProtoField(number = 1) private final String name;
                      @ProtoField(number = 2) private final Item item;
                      @ProtoUnknown private final UnknownFields unknown;
                      private SpecBuilderMsg(String name, Item item, UnknownFields unknown) {
                        this.name = name;
                        this.item = item;
                        this.unknown = unknown;
                      }
                      public String getName() { return name; }
                      public Item getItem() { return item; }
                      public UnknownFields getUnknown() { return unknown; }
                      public static Builder builder() { return new Builder(); }
                      public static final class Builder {
                        private String name;
                        private Item item;
                        private UnknownFields unknown;
                        public Builder name(String name) { this.name = name; return this; }
                        public Builder item(Item item) { this.item = item; return this; }
                        public Builder unknown(UnknownFields unknown) { this.unknown = unknown; return this; }
                        public SpecBuilderMsg build() { return new SpecBuilderMsg(name, item, unknown); }
                      }
                    }
                    """),
                src("demo.Boundary36Record", boundary36.toString()),
                src("demo.Wide37Record", wide37.toString()),
                src("demo.ArrayRecord", """
                    package demo;
                    import io.github.rawvoid.protovia.annotation.ProtoField;
                    import io.github.rawvoid.protovia.annotation.ProtoMessage;
                    @ProtoMessage
                    public record ArrayRecord(@ProtoField(number = 1) int[] nums) {}
                    """),
                src("demo.Field2048Record", """
                    package demo;
                    import io.github.rawvoid.protovia.annotation.ProtoField;
                    import io.github.rawvoid.protovia.annotation.ProtoMessage;
                    @ProtoMessage
                    public record Field2048Record(@ProtoField(number = 1) int id, @ProtoField(number = 2048) int wide) {}
                    """),
                src("demo.Split81Record", split81.toString()));
        assertThat(compilation).succeededWithoutWarnings();

        // 1. Eligible record: independent readFrom with fresh speculative prefix + merge fallback loop.
        String specRec = generated(compilation, "demo.SpecRecordProtoCodec");
        assertTrue(specRec.contains("TAG_16_LE"), specRec);
        assertTrue(specRec.contains("TAG_17_PACKED_LE"), specRec);
        assertTrue(specRec.contains("TAG_18_LE"), specRec);
        assertTrue(specRec.contains("TAG_19_LE"), specRec);
        assertTrue(specRec.contains("TAG_2047_LE"), specRec);

        String readFrom = methodBodyFromHeader(specRec, "public SpecRecord readFrom(");
        assertFalse(readFrom.contains("existing != null"), readFrom);
        assertFalse(readFrom.contains("_existingUnknown"), readFrom);
        assertTrue(readFrom.contains("UnknownFields.Builder _ub = null;"), readFrom);
        assertTrue(readFrom.contains("String f_transientNote = null;"), readFrom);
        assertTrue(readFrom.contains("_ub == null ? UnknownFields.EMPTY : _ub.build()"), readFrom);

        int fallbackIdx = readFrom.indexOf("if (reader.remaining() > 0)");
        assertTrue(fallbackIdx > 0, readFrom);
        String prefix = readFrom.substring(0, fallbackIdx);
        String fallback = readFrom.substring(fallbackIdx);

        // Ascending order in speculative prefix including interleaved oneof cases (1, 2, 5, 6, 8, 10, 16, 17, 18, 19, 2047).
        int p1 = prefix.indexOf("WireSpi.matchTag1(reader, TAG_1)");
        int p2 = prefix.indexOf("WireSpi.matchTag1(reader, TAG_2)");
        int p5 = prefix.indexOf("WireSpi.matchTag1(reader, TAG_5)");
        int p6 = prefix.indexOf("WireSpi.matchTag1(reader, TAG_6)");
        int p8 = prefix.indexOf("WireSpi.matchTag1(reader, TAG_8)");
        int p10 = prefix.indexOf("WireSpi.matchTag1(reader, TAG_10)");
        int p16 = prefix.indexOf("WireSpi.matchTag2(reader, TAG_16_LE)");
        int p17 = prefix.indexOf("WireSpi.matchTag2(reader, TAG_17_PACKED_LE)");
        int p18 = prefix.indexOf("WireSpi.matchTag2(reader, TAG_18_LE)");
        int p19 = prefix.indexOf("WireSpi.matchTag2(reader, TAG_19_LE)");
        int p2047 = prefix.indexOf("WireSpi.matchTag2(reader, TAG_2047_LE)");
        assertTrue(p1 >= 0 && p1 < p2 && p2 < p5 && p5 < p6 && p6 < p8 && p8 < p10
            && p10 < p16 && p16 < p17 && p17 < p18 && p18 < p19 && p19 < p2047, prefix);

        // Fresh reads in prefix (no mergeFrom), AND removeUnknownField retained for oneof message cases.
        assertFalse(prefix.contains(".mergeFrom("), prefix);
        assertTrue(prefix.contains("f_primary = ItemProtoCodec.INSTANCE.readFrom(reader);"), prefix);
        assertTrue(prefix.contains("f_choice = SelfMsgCaseProtoCodec.INSTANCE.readFrom(reader);"), prefix);
        assertTrue(prefix.substring(p6, p8).contains("_removeUnknownField(_ub, null, 2)"), prefix);
        assertTrue(prefix.substring(p10, p16).contains("_removeUnknownField(_ub, null, 2)"), prefix);
        assertTrue(prefix.contains("PackedWire.readInt32(reader, f_packedNums)"), prefix);
        assertFalse(prefix.contains("ensureArrayList"), prefix);

        // Fallback loop keeps mergeFrom for all message fields and oneof message cases.
        assertTrue(fallback.contains("ItemProtoCodec.INSTANCE.mergeFrom(reader, _cur)"), fallback);
        assertTrue(fallback.contains("SelfMsgCaseProtoCodec.INSTANCE.mergeFrom(reader, _cur)"), fallback);

        // mergeFrom delegates null existing to readFrom(reader) and keeps existing logic.
        String mergeFrom = methodBodyFromHeader(specRec, "public SpecRecord mergeFrom(");
        assertTrue(mergeFrom.contains("if (existing == null) {\n            return readFrom(reader);"), mergeFrom);
        assertTrue(mergeFrom.contains("existing != null"), mergeFrom);

        // 2. @ProtoCreator constructor, @ProtoCreator factory, and @ProtoBuilder all speculate cleanly.
        for (String name : new String[]{"SpecCreatorCtor", "SpecCreatorFactory", "SpecBuilderMsg"}) {
            String src = generated(compilation, "demo." + name + "ProtoCodec");
            String rf = methodBodyFromHeader(src, "public " + name + " readFrom(");
            assertTrue(rf.contains("WireSpi.matchTag1(reader, TAG_1)"), name + " must speculate");
            String mf = methodBodyFromHeader(src, "public " + name + " mergeFrom(");
            assertTrue(mf.contains("return readFrom(reader);"), name + " mergeFrom must delegate null");
        }

        // 3. Exact 36-unit boundary speculates and stays well below HotSpot HugeMethodLimit (8000 bytes).
        String boundary36Src = generated(compilation, "demo.Boundary36RecordProtoCodec");
        assertTrue(boundary36Src.contains("WireSpi.matchTag1(reader, TAG_1)"), boundary36Src);
        assertTrue(boundary36Src.contains("WireSpi.matchTag2(reader, TAG_36_LE)"), boundary36Src);
        assertAllMethodsUnderLimit(compilation, "demo/Boundary36RecordProtoCodec.class");
        assertAllMethodsUnderLimit(compilation, "demo/SpecRecordProtoCodec.class");

        // 4. Over-36-unit record, array record, field-2048 record, and split record must NOT speculate.
        for (String name : new String[]{"Wide37Record", "ArrayRecord", "Field2048Record", "Split81Record"}) {
            String nonSpec = generated(compilation, "demo." + name + "ProtoCodec");
            assertFalse(nonSpec.contains("matchTag1("), name + " must not speculate");
            assertFalse(nonSpec.contains("matchTag2("), name + " must not speculate");
            assertTrue(nonSpec.contains("return mergeFrom(reader, null);"), name + " readFrom must delegate");
        }
        String splitSrc = generated(compilation, "demo.Split81RecordProtoCodec");
        assertTrue(splitSrc.contains("class _ReadState"), splitSrc);
    }

    @Test
    void nonMessageMapsSkipSizeCacheAndRepeatedOrCachedMapsPreallocateSizeCache() throws Exception {
        Compilation compilation = javac()
            .withOptions("--release", "21", "-Xlint:unchecked", "-Werror")
            .withProcessors(new ProtoviaProcessor())
            .compile(
                src("demo.Color", """
                    package demo;
                    import io.github.rawvoid.protovia.annotation.ProtoEnum;
                    import io.github.rawvoid.protovia.annotation.ProtoEnumValue;
                    @ProtoEnum
                    public enum Color {
                      @ProtoEnumValue(0) UNKNOWN,
                      @ProtoEnumValue(1) RED
                    }
                    """),
                src("demo.LongAdapter", """
                    package demo;
                    import io.github.rawvoid.protovia.ProtoAdapter;
                    import io.github.rawvoid.protovia.ProtoType;
                    import io.github.rawvoid.protovia.annotation.ProtoScalar;
                    @ProtoScalar(ProtoType.INT64)
                    public final class LongAdapter implements ProtoAdapter<LongVal, Long> {
                      public static final LongAdapter INSTANCE = new LongAdapter();
                      public Long toWire(LongVal value) { return value.v(); }
                      public LongVal fromWire(Long wire) { return new LongVal(wire); }
                    }
                    """),
                src("demo.LongVal", """
                    package demo;
                    import io.github.rawvoid.protovia.annotation.ProtoAdapted;
                    @ProtoAdapted(LongAdapter.class)
                    public record LongVal(long v) {}
                    """),
                src("demo.StrAdapter", """
                    package demo;
                    import io.github.rawvoid.protovia.ProtoAdapter;
                    import io.github.rawvoid.protovia.ProtoType;
                    import io.github.rawvoid.protovia.annotation.ProtoScalar;
                    @ProtoScalar(ProtoType.STRING)
                    public final class StrAdapter implements ProtoAdapter<StrVal, String> {
                      public static final StrAdapter INSTANCE = new StrAdapter();
                      public String toWire(StrVal value) { return value.v(); }
                      public StrVal fromWire(String wire) { return new StrVal(wire); }
                    }
                    """),
                src("demo.StrVal", """
                    package demo;
                    import io.github.rawvoid.protovia.annotation.ProtoAdapted;
                    @ProtoAdapted(StrAdapter.class)
                    public record StrVal(String v) {}
                    """),
                src("demo.NonStringMaps", """
                    package demo;
                    import io.github.rawvoid.protovia.annotation.ProtoField;
                    import io.github.rawvoid.protovia.annotation.ProtoMessage;
                    import java.nio.ByteBuffer;
                    import java.util.Map;
                    @ProtoMessage
                    public class NonStringMaps {
                      @ProtoField(number = 1) public Map<Integer, Long> scalarMap;
                      @ProtoField(number = 2) public Map<Long, Color> enumMap;
                      @ProtoField(number = 3) public Map<Long, byte[]> bytesMap;
                      @ProtoField(number = 4) public Map<Integer, ByteBuffer> bufferMap;
                      @ProtoField(number = 5) public Map<LongVal, Color> adaptedNumEnumMap;
                    }
                    """),
                src("demo.DetPureScalarMap", """
                    package demo;
                    import io.github.rawvoid.protovia.annotation.ProtoDeterministic;
                    import io.github.rawvoid.protovia.annotation.ProtoField;
                    import io.github.rawvoid.protovia.annotation.ProtoMessage;
                    import java.util.Map;
                    @ProtoMessage
                    public class DetPureScalarMap {
                      @ProtoField(number = 1) @ProtoDeterministic public Map<Integer, Long> counters;
                    }
                    """),
                src("demo.CachedMapsAndRepeated", """
                    package demo;
                    import io.github.rawvoid.protovia.annotation.ProtoField;
                    import io.github.rawvoid.protovia.annotation.ProtoMessage;
                    import java.util.List;
                    import java.util.Map;
                    @ProtoMessage
                    public class CachedMapsAndRepeated {
                      @ProtoField(number = 1) public List<NonStringMaps> itemList;
                      @ProtoField(number = 2) public NonStringMaps[] itemArray;
                      @ProtoField(number = 3) public Map<String, NonStringMaps> childMap;
                      @ProtoField(number = 4) public Map<StrVal, Integer> adaptedStrMap;
                      @ProtoField(number = 5) public List<String> plainStrings;
                      @ProtoField(number = 6) public Map<String, String> stringMap;
                      @ProtoField(number = 7) public Map<Integer, String> intStringMap;
                    }
                    """));
        assertThat(compilation).succeededWithoutWarnings();

        String nonStr = generated(compilation, "demo.NonStringMapsProtoCodec");
        assertFalse(nonStr.contains("needsSizeCache()"), nonStr);
        assertFalse(nonStr.contains("SizeCache"), nonStr);
        assertTrue(nonStr.contains("private static int _sizeMapEntry_1(Integer k, Long v)"), nonStr);
        assertTrue(nonStr.contains("private static int _sizeMapEntry_2(Long k, Color v)"), nonStr);
        assertTrue(nonStr.contains("private static int _sizeMapEntry_3(Long k, byte[] v)"), nonStr);
        assertTrue(nonStr.contains("private static int _sizeMapEntry_4(Integer k, ByteBuffer v)"), nonStr);
        assertTrue(nonStr.contains("private static int _sizeMapEntry_5(LongVal k, Color v)"), nonStr);

        // Pure scalar/enum 1B-tag maps fuse tag + 1-byte entry size via writeRawShort; bytes/ByteBuffer 1B-tag maps fuse via writeTag1UInt32.
        String w1 = methodBody(nonStr, "_writeMapEntry_1(");
        assertTrue(w1.contains("WireSpi.writeRawShort(writer, TAG_1 | (_entrySize << 8));"), w1);
        String w2 = methodBody(nonStr, "_writeMapEntry_2(");
        assertTrue(w2.contains("WireSpi.writeRawShort(writer, TAG_2 | (_entrySize << 8));"), w2);
        String w3 = methodBody(nonStr, "_writeMapEntry_3(");
        assertTrue(w3.contains("WireSpi.writeTag1UInt32(writer, TAG_3, _entrySize);"), w3);
        String w4 = methodBody(nonStr, "_writeMapEntry_4(");
        assertTrue(w4.contains("WireSpi.writeTag1UInt32(writer, TAG_4, _entrySize);"), w4);
        String w5 = methodBody(nonStr, "_writeMapEntry_5(");
        assertTrue(w5.contains("WireSpi.writeRawShort(writer, TAG_5 | (_entrySize << 8));"), w5);
        int firstToWire = w5.indexOf("LongAdapter.INSTANCE.toWire(k)");
        assertTrue(firstToWire >= 0, w5);
        assertEquals(-1, w5.indexOf("LongAdapter.INSTANCE.toWire(k)", firstToWire + 1), w5);

        // Deterministic pure scalar map caches sorted snapshot in objects[] only (no int SizeCache slots).
        String detScalar = generated(compilation, "demo.DetPureScalarMapProtoCodec");
        assertTrue(detScalar.contains("public boolean needsSizeCache()"), detScalar);
        assertTrue(detScalar.contains("cache.pushObject(_sorted_1);"), detScalar);
        assertTrue(detScalar.contains("private static int _sizeMapEntry_1(Integer k, Long v)"), detScalar);
        assertFalse(detScalar.contains("cache.reserve()"), detScalar);
        assertFalse(detScalar.contains("cache.ensureAdditional("), detScalar);

        // Cached maps (message, adapted-ref, and String maps) & repeated messages preallocate SizeCache slots before loops.
        String cached = generated(compilation, "demo.CachedMapsAndRepeatedProtoCodec");
        assertTrue(cached.contains("public boolean needsSizeCache()"), cached);
        assertTrue(cached.contains("cache.ensureAdditional(f_itemList.size());"), cached);
        assertTrue(cached.contains("cache.ensureAdditional(f_itemArray.length);"), cached);
        assertTrue(cached.contains("cache.ensureAdditional(f_childMap.size());"), cached);
        assertTrue(cached.contains("cache.ensureAdditional(f_adaptedStrMap.size());"), cached);
        assertTrue(cached.contains("cache.ensureAdditional(f_stringMap.size());"), cached);
        assertTrue(cached.contains("cache.ensureAdditional(f_intStringMap.size());"), cached);
        assertFalse(cached.contains("cache.ensureAdditional(f_plainStrings.size());"), cached);
        assertTrue(cached.contains("private static int _sizeMapEntry_3(String k, NonStringMaps v, SizeCache cache)"),
            cached);
        assertTrue(cached.contains("private static int _sizeMapEntry_4(StrVal k, Integer v, SizeCache cache)"), cached);
        assertTrue(cached.contains("private static int _sizeMapEntry_6(String k, String v, SizeCache cache)"), cached);
        assertTrue(cached.contains("private static int _sizeMapEntry_7(Integer k, String v, SizeCache cache)"), cached);
    }

    private static String methodBodyFromHeader(String source, String header) {
        int start = source.indexOf(header);
        assertTrue(start >= 0, () -> "missing method " + header + " in:\n" + source);
        int end = source.indexOf("\n    }", start);
        assertTrue(end > start, () -> "unclosed method " + header);
        return source.substring(start, end);
    }

    private static String methodBody(String source, String signature) {
        String header = "private static void " + signature;
        int start = source.indexOf(header);
        assertTrue(start >= 0, () -> "missing method " + header + " in:\n" + source);
        int end = source.indexOf("\n    }", start);
        assertTrue(end > start, () -> "unclosed method " + header);
        return source.substring(start, end);
    }

    private static void assertAllMethodsUnderLimit(Compilation compilation, String classPath) throws IOException {
        JavaFileObject classFile = compilation.generatedFile(StandardLocation.CLASS_OUTPUT, classPath)
            .orElseThrow(() -> new AssertionError("missing generated class file: " + classPath));
        byte[] bytes;
        try (InputStream in = classFile.openInputStream()) {
            bytes = in.readAllBytes();
        }
        Map<String, Integer> codeLengths = parseMethodCodeLengths(bytes);
        assertFalse(codeLengths.isEmpty(), "expected methods in " + classPath);
        for (Map.Entry<String, Integer> entry : codeLengths.entrySet()) {
            assertTrue(entry.getValue() < HOTSPOT_HUGE_METHOD_LIMIT,
                () -> classPath + "#" + entry.getKey() + " bytecode length "
                    + entry.getValue() + " >= " + HOTSPOT_HUGE_METHOD_LIMIT);
        }
    }

    /**
     * Minimal JVMS §4.1 class-file parser returning each method's {@code Code} attribute {@code code_length}.
     */
    private static Map<String, Integer> parseMethodCodeLengths(byte[] classBytes) throws IOException {
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(classBytes));
        int magic = in.readInt();
        if (magic != 0xCAFEBABE) {
            throw new IllegalArgumentException("not a class file");
        }
        in.readUnsignedShort(); // minor
        in.readUnsignedShort(); // major
        int cpCount = in.readUnsignedShort();
        String[] utf8 = new String[cpCount];
        for (int i = 1; i < cpCount; i++) {
            int tag = in.readUnsignedByte();
            switch (tag) {
                case 1 -> {
                    int len = in.readUnsignedShort();
                    byte[] data = in.readNBytes(len);
                    utf8[i] = new String(data, StandardCharsets.UTF_8);
                }
                case 3, 4, 9, 10, 11, 12, 17, 18 -> in.skipNBytes(4);
                case 5, 6 -> {
                    in.skipNBytes(8);
                    i++;
                }
                case 7, 8, 16, 19, 20 -> in.skipNBytes(2);
                case 15 -> in.skipNBytes(3);
                default -> throw new IllegalStateException("unknown constant pool tag: " + tag);
            }
        }
        in.skipNBytes(6); // access_flags, this_class, super_class
        int interfacesCount = in.readUnsignedShort();
        in.skipNBytes(interfacesCount * 2L);
        int fieldsCount = in.readUnsignedShort();
        for (int i = 0; i < fieldsCount; i++) {
            in.skipNBytes(6);
            skipAttributes(in);
        }
        Map<String, Integer> lengths = new LinkedHashMap<>();
        int methodsCount = in.readUnsignedShort();
        for (int i = 0; i < methodsCount; i++) {
            in.readUnsignedShort(); // access_flags
            int nameIdx = in.readUnsignedShort();
            int descIdx = in.readUnsignedShort();
            int attrCount = in.readUnsignedShort();
            for (int a = 0; a < attrCount; a++) {
                int attrNameIdx = in.readUnsignedShort();
                long attrLen = Integer.toUnsignedLong(in.readInt());
                if ("Code".equals(utf8[attrNameIdx])) {
                    in.readUnsignedShort(); // max_stack
                    in.readUnsignedShort(); // max_locals
                    int codeLen = in.readInt();
                    lengths.put(utf8[nameIdx] + utf8[descIdx], codeLen);
                    in.skipNBytes(attrLen - 8L);
                } else {
                    in.skipNBytes(attrLen);
                }
            }
        }
        return lengths;
    }

    private static void skipAttributes(DataInputStream in) throws IOException {
        int attrCount = in.readUnsignedShort();
        for (int a = 0; a < attrCount; a++) {
            in.readUnsignedShort(); // name_index
            long attrLen = Integer.toUnsignedLong(in.readInt());
            in.skipNBytes(attrLen);
        }
    }

    @Test
    void fusedTagWritesAndFiveFalseWritableBoolPathsAreGuarded() throws Exception {
        Compilation compilation = javac()
            .withOptions("--release", "21", "-Xlint:unchecked", "-Werror")
            .withProcessors(new ProtoviaProcessor())
            .compile(
                src("demo.FlagBox", """
                    package demo;
                    public record FlagBox(boolean on) {}
                    """),
                src("demo.FlagBoxAdapter", """
                    package demo;
                    import io.github.rawvoid.protovia.ProtoAdapter;
                    import io.github.rawvoid.protovia.ProtoType;
                    import io.github.rawvoid.protovia.annotation.ProtoScalar;
                    @ProtoScalar(ProtoType.BOOL)
                    public final class FlagBoxAdapter implements ProtoAdapter<FlagBox, Boolean> {
                      public static final FlagBoxAdapter INSTANCE = new FlagBoxAdapter();
                      public Boolean toWire(FlagBox value) { return value.on(); }
                      public FlagBox fromWire(Boolean wire) { return new FlagBox(wire); }
                    }
                    """),
                src("demo.BoolChoice", """
                    package demo;
                    public sealed interface BoolChoice permits BoolCase1, BoolCase2 {}
                    """),
                src("demo.BoolCase1", """
                    package demo;
                    public record BoolCase1(boolean b) implements BoolChoice {}
                    """),
                src("demo.BoolCase2", """
                    package demo;
                    public record BoolCase2(boolean b) implements BoolChoice {}
                    """),
                src("demo.Kind", """
                    package demo;
                    import io.github.rawvoid.protovia.annotation.ProtoEnum;
                    import io.github.rawvoid.protovia.annotation.ProtoEnumValue;
                    @ProtoEnum
                    public enum Kind {
                      @ProtoEnumValue(0) ZERO,
                      @ProtoEnumValue(1) ONE
                    }
                    """),
                src("demo.FusedAll", """
                    package demo;
                    import io.github.rawvoid.protovia.ProtoType;
                    import io.github.rawvoid.protovia.annotation.ProtoField;
                    import io.github.rawvoid.protovia.annotation.ProtoMessage;
                    import io.github.rawvoid.protovia.annotation.ProtoOneof;
                    import java.util.List;
                    import java.util.Map;
                    import java.util.Optional;
                    @ProtoMessage
                    public class FusedAll {
                      // 1B tag knownTrue bools (primitive + boxed)
                      @ProtoField(number = 1) public boolean primBool1;
                      @ProtoField(number = 2) public Boolean boxBool1;
                      // 1B tag scalars + enum
                      @ProtoField(number = 3, type = ProtoType.UINT32) public int u32;
                      @ProtoField(number = 4, type = ProtoType.SINT32) public int s32;
                      @ProtoField(number = 5) public long i64;
                      @ProtoField(number = 6, type = ProtoType.SINT64) public long s64;
                      @ProtoField(number = 7, type = ProtoType.FIXED32) public int f32;
                      @ProtoField(number = 8) public float flt;
                      @ProtoField(number = 9, type = ProtoType.FIXED64) public long f64;
                      @ProtoField(number = 10) public double dbl;
                      @ProtoField(number = 11) public Kind kind1;
                      @ProtoField(number = 12) public Map<Boolean, Boolean> boolMap;
                      // 1B tag false-writable bool paths (1..3 + 4 in oneof + 5 unpacked)
                      @ProtoField(number = 13, optional = true) public Boolean optBool1;
                      @ProtoField(number = 14) public Optional<Boolean> joptBool1;
                      @ProtoField(number = 15, adapter = FlagBoxAdapter.class) public FlagBox adaptedBool1;
                      // 2B tag knownTrue bools + fused scalars + enum
                      @ProtoField(number = 16) public boolean primBool2;
                      @ProtoField(number = 17) public Boolean boxBool2;
                      @ProtoField(number = 18) public int int2;
                      @ProtoField(number = 19) public Kind kind2;
                      @ProtoField(number = 20, type = ProtoType.FIXED64) public long f64_2;
                      @ProtoField(number = 21) public double dbl2;
                      // 2B tag false-writable bool paths
                      @ProtoField(number = 22, optional = true) public Boolean optBool2;
                      @ProtoField(number = 23) public Optional<Boolean> joptBool2;
                      @ProtoField(number = 24, adapter = FlagBoxAdapter.class) public FlagBox adaptedBool2;
                      @ProtoField(number = 25, packed = false) public List<Boolean> unpackedBool2;
                      @ProtoOneof({
                        @ProtoOneof.Case(number = 26, of = BoolCase1.class),
                        @ProtoOneof.Case(number = 27, of = BoolCase2.class)
                      })
                      public BoolChoice oneofBool;
                    }
                    """));
        assertThat(compilation).succeededWithoutWarnings();
        String code = generated(compilation, "demo.FusedAllProtoCodec");

        // 1B tag fused writes
        assertTrue(code.contains("WireSpi.writeRawShort(writer, TAG_1 | 0x0100);"), code);
        assertTrue(code.contains("WireSpi.writeRawShort(writer, TAG_2 | 0x0100);"), code);
        assertTrue(code.contains("WireSpi.writeTag1UInt32(writer, TAG_3, f_u32);"), code);
        assertTrue(code.contains("WireSpi.writeTag1SInt32(writer, TAG_4, f_s32);"), code);
        assertTrue(code.contains("WireSpi.writeTag1Int64(writer, TAG_5, f_i64);"), code);
        assertTrue(code.contains("WireSpi.writeTag1SInt64(writer, TAG_6, f_s64);"), code);
        assertTrue(code.contains("WireSpi.writeTag1Fixed32(writer, TAG_7, f_f32);"), code);
        assertTrue(code.contains("WireSpi.writeTag1Float(writer, TAG_8, f_flt);"), code);
        assertTrue(code.contains("WireSpi.writeTag1Fixed64(writer, TAG_9, f_f64);"), code);
        assertTrue(code.contains("WireSpi.writeTag1Double(writer, TAG_10, f_dbl);"), code);
        assertTrue(code.contains("WireSpi.writeTag1Int32(writer, TAG_11, _num_11);"), code);
        // Map BOOL key (tag 8) & value (tag 16) are knownTrue inside mapDefaultSkip
        assertTrue(code.contains("WireSpi.writeRawShort(writer, 8 | 0x0100);"), code);
        assertTrue(code.contains("WireSpi.writeRawShort(writer, 16 | 0x0100);"), code);

        // 2B tag fused writes
        assertTrue(code.contains("WireSpi.writeTag2BoolTrue(writer, TAG_16_LE);"), code);
        assertTrue(code.contains("WireSpi.writeTag2BoolTrue(writer, TAG_17_LE);"), code);
        assertTrue(code.contains("WireSpi.writeTag2Int32(writer, TAG_18_LE, f_int2);"), code);
        assertTrue(code.contains("WireSpi.writeTag2Int32(writer, TAG_19_LE, _num_19);"), code);
        assertTrue(code.contains("WireSpi.writeTag2Fixed64(writer, TAG_20_LE, f_f64_2);"), code);
        assertTrue(code.contains("WireSpi.writeTag2Double(writer, TAG_21_LE, f_dbl2);"), code);

        // All 5 false-writable BOOL paths MUST NEVER use BoolTrue fusion!
        assertFalse(code.contains("TAG_13 | 0x0100"), code);
        assertFalse(code.contains("TAG_14 | 0x0100"), code);
        assertFalse(code.contains("TAG_15 | 0x0100"), code);
        assertFalse(code.contains("writeTag2BoolTrue(writer, TAG_22_LE)"), code);
        assertFalse(code.contains("writeTag2BoolTrue(writer, TAG_23_LE)"), code);
        assertFalse(code.contains("writeTag2BoolTrue(writer, TAG_24_LE)"), code);
        assertFalse(code.contains("writeTag2BoolTrue(writer, TAG_25_LE)"), code);
        assertFalse(code.contains("writeTag2BoolTrue(writer, TAG_26_LE)"), code);
        assertFalse(code.contains("writeTag2BoolTrue(writer, TAG_27_LE)"), code);
        assertTrue(code.contains("writer.writeBoolNoTag(f_optBool1);"), code);
        assertTrue(code.contains("writer.writeBoolNoTag(f_joptBool1.get());"), code);
        assertTrue(code.contains("writer.writeBoolNoTag(_wire_15);"), code);
        assertTrue(code.contains("writer.writeBoolNoTag(f_optBool2);"), code);
        assertTrue(code.contains("writer.writeBoolNoTag(f_joptBool2.get());"), code);
        assertTrue(code.contains("writer.writeBoolNoTag(_wire_24);"), code);
        assertTrue(code.contains("writer.writeBoolNoTag(_item);"), code);
        assertTrue(code.contains("writer.writeBoolNoTag(_c.b());"), code);
    }

    @Test
    void multiCollectionPojoOutlinesAbsentCollectionsWhileSingleCollectionStaysInline() throws Exception {
        Compilation compilation = javac()
            .withOptions("--release", "21", "-Xlint:unchecked", "-Werror")
            .withProcessors(new ProtoviaProcessor())
            .compile(
                src("demo.Addr", """
                    package demo;
                    import io.github.rawvoid.protovia.annotation.ProtoField;
                    import io.github.rawvoid.protovia.annotation.ProtoMessage;
                    @ProtoMessage
                    public class Addr {
                      @ProtoField(number = 1) private String city;
                      @ProtoField(number = 2) private String street;
                      public String getCity() { return city; }
                      public void setCity(String city) { this.city = city; }
                      public String getStreet() { return street; }
                      public void setStreet(String street) { this.street = street; }
                    }
                    """),
                src("demo.ZeroColPojo", """
                    package demo;
                    import io.github.rawvoid.protovia.annotation.ProtoField;
                    import io.github.rawvoid.protovia.annotation.ProtoMessage;
                    @ProtoMessage
                    public class ZeroColPojo {
                      @ProtoField(number = 1) public int id;
                    }
                    """),
                src("demo.SingleColPojo", """
                    package demo;
                    import io.github.rawvoid.protovia.annotation.ProtoField;
                    import io.github.rawvoid.protovia.annotation.ProtoMessage;
                    import java.util.List;
                    @ProtoMessage
                    public class SingleColPojo {
                      @ProtoField(number = 1) public List<String> tags;
                    }
                    """),
                src("demo.UserLikePojo", """
                    package demo;
                    import io.github.rawvoid.protovia.annotation.ProtoField;
                    import io.github.rawvoid.protovia.annotation.ProtoMessage;
                    import java.util.List;
                    import java.util.Map;
                    @ProtoMessage
                    public class UserLikePojo {
                      @ProtoField(number = 1) private String name;
                      @ProtoField(number = 2) private int age;
                      @ProtoField(number = 3) private List<String> tags;
                      @ProtoField(number = 4) private Addr address;
                      @ProtoField(number = 5) private Map<String, Integer> scores;
                      @ProtoField(number = 6) private List<Integer> ranks;
                      @ProtoField(number = 7) private String bio;
                      public String getName() { return name; }
                      public void setName(String name) { this.name = name; }
                      public int getAge() { return age; }
                      public void setAge(int age) { this.age = age; }
                      public List<String> getTags() { return tags; }
                      public void setTags(List<String> tags) { this.tags = tags; }
                      public Addr getAddress() { return address; }
                      public void setAddress(Addr address) { this.address = address; }
                      public Map<String, Integer> getScores() { return scores; }
                      public void setScores(Map<String, Integer> scores) { this.scores = scores; }
                      public List<Integer> getRanks() { return ranks; }
                      public void setRanks(List<Integer> ranks) { this.ranks = ranks; }
                      public String getBio() { return bio; }
                      public void setBio(String bio) { this.bio = bio; }
                    }
                    """),
                src("demo.NonSpecMultiColPojo", """
                    package demo;
                    import io.github.rawvoid.protovia.annotation.ProtoField;
                    import io.github.rawvoid.protovia.annotation.ProtoMessage;
                    import java.util.List;
                    import java.util.Map;
                    @ProtoMessage
                    public class NonSpecMultiColPojo {
                      @ProtoField(number = 1) public int[] arr;
                      @ProtoField(number = 2) public List<String> tags;
                      @ProtoField(number = 3) public Map<String, Integer> scores;
                    }
                    """));
        assertThat(compilation).succeededWithoutWarnings();

        // 0-collection and 1-collection POJOs do not emit _fillAbsentCollections.
        String zeroSrc = generated(compilation, "demo.ZeroColPojoProtoCodec");
        assertNoOverloadedOrUnusedPrivateHelpers("demo.ZeroColPojoProtoCodec", zeroSrc);
        assertFalse(zeroSrc.contains("_fillAbsentCollections"));
        String singleSrc = generated(compilation, "demo.SingleColPojoProtoCodec");
        assertNoOverloadedOrUnusedPrivateHelpers("demo.SingleColPojoProtoCodec", singleSrc);
        assertFalse(singleSrc.contains("_fillAbsentCollections"), singleSrc);
        assertTrue(singleSrc.contains("if (_col_1 == null && msg.tags == null)"), singleSrc);

        // Multi-collection speculative POJO outlines _fillAbsentCollections so mergeFrom fits <= 325 B
        // while keeping small-message computeSize/writeTo > 325 B to avoid double-pass SizeCache EA regression.
        String userSrc = generated(compilation, "demo.UserLikePojoProtoCodec");
        assertNoOverloadedOrUnusedPrivateHelpers("demo.UserLikePojoProtoCodec", userSrc);
        String userMerge = methodBodyFromHeader(userSrc, "public UserLikePojo mergeFrom(");
        assertTrue(userMerge.contains("if (_col_3 == null || _col_5 == null || _col_6 == null) {"), userMerge);
        assertTrue(userMerge.contains("_fillAbsentCollections(msg);"), userMerge);
        assertFalse(userMerge.contains("new ArrayList<>()"), userMerge);
        assertFalse(userMerge.contains("new LinkedHashMap<>()"), userMerge);
        assertFalse(userMerge.contains("new IntArrayList()"), userMerge);
        String userFill = methodBodyFromHeader(userSrc, "private static void _fillAbsentCollections(UserLikePojo msg)");
        assertTrue(userFill.contains("if (msg.getTags() == null)"), userFill);
        assertTrue(userFill.contains("if (msg.getScores() == null)"), userFill);
        assertTrue(userFill.contains("if (msg.getRanks() == null)"), userFill);

        // Verify FreqInlineSize (325 B) invariant: mergeFrom <= 325 B while computeSize/writeTo remain > 325 B.
        Map<String, Integer> userLengths = parseClassCodeLengths(compilation, "demo/UserLikePojoProtoCodec.class");
        int computeSizeLen = userLengths.get("computeSize(Ldemo/UserLikePojo;Lio/github/rawvoid/protovia/wire/SizeCache;)I");
        int writeToLen = userLengths.get("writeTo(Lio/github/rawvoid/protovia/wire/ProtoWriter;Ldemo/UserLikePojo;)V");
        int mergeFromLen = userLengths.get("mergeFrom(Lio/github/rawvoid/protovia/wire/ProtoReader;Ldemo/UserLikePojo;)Ldemo/UserLikePojo;");
        assertTrue(computeSizeLen > 325, "UserLikePojoProtoCodec.computeSize unexpectedly dropped <= 325 B: " + computeSizeLen);
        assertTrue(writeToLen > 325, "UserLikePojoProtoCodec.writeTo unexpectedly dropped <= 325 B: " + writeToLen);
        assertTrue(mergeFromLen <= 325, "UserLikePojoProtoCodec.mergeFrom exceeded 325 B: " + mergeFromLen);

        // Non-speculative unsplit multi-collection POJO also outlines _fillAbsentCollections.
        String nonSpecSrc = generated(compilation, "demo.NonSpecMultiColPojoProtoCodec");
        assertNoOverloadedOrUnusedPrivateHelpers("demo.NonSpecMultiColPojoProtoCodec", nonSpecSrc);
        String nonSpecMerge = methodBodyFromHeader(nonSpecSrc, "public NonSpecMultiColPojo mergeFrom(");
        assertTrue(nonSpecMerge.contains("if (_col_2 == null || _col_3 == null)"), nonSpecMerge);
        assertTrue(nonSpecMerge.contains("_fillAbsentCollections(msg);"), nonSpecMerge);

        // Runtime verification: empty, full canonical (short-circuit), out-of-order (_mergeFallback),
        // merge-into-existing, and non-speculative empty + partial decode / merge-into-existing payloads.
        ClassLoader loader = loadGenerated(compilation);
        Class<?> addrClass = loader.loadClass("demo.Addr");
        Class<?> userClass = loader.loadClass("demo.UserLikePojo");
        @SuppressWarnings("unchecked")
        ProtoCodec<Object> userCodec = (ProtoCodec<Object>) loader
            .loadClass("demo.UserLikePojoProtoCodec").getField("INSTANCE").get(null);

        // 1. Empty payload -> all collections initialized to non-null mutable empty collections.
        Object empty = userCodec.fromBytes(new byte[0]);
        @SuppressWarnings("unchecked")
        List<String> emptyTags = (List<String>) userClass.getMethod("getTags").invoke(empty);
        @SuppressWarnings("unchecked")
        Map<String, Integer> emptyScores = (Map<String, Integer>) userClass.getMethod("getScores").invoke(empty);
        @SuppressWarnings("unchecked")
        List<Integer> emptyRanks = (List<Integer>) userClass.getMethod("getRanks").invoke(empty);
        assertTrue(emptyTags.isEmpty());
        assertTrue(emptyScores.isEmpty());
        assertTrue(emptyRanks.isEmpty());
        emptyTags.add("mutable");
        emptyScores.put("k", 1);
        emptyRanks.add(42);
        assertEquals(List.of("mutable"), emptyTags);
        assertEquals(Map.of("k", 1), emptyScores);
        assertEquals(List.of(42), emptyRanks);

        // 2. Full canonical payload -> all 3 collections populated on wire (short-circuit skips _fillAbsentCollections).
        Object full = userClass.getConstructor().newInstance();
        Object addr = addrClass.getConstructor().newInstance();
        addrClass.getMethod("setCity", String.class).invoke(addr, "NYC");
        addrClass.getMethod("setStreet", String.class).invoke(addr, "5th");
        userClass.getMethod("setName", String.class).invoke(full, "Grace");
        userClass.getMethod("setAge", int.class).invoke(full, 31);
        userClass.getMethod("setTags", List.class).invoke(full, List.of("core", "wire"));
        userClass.getMethod("setAddress", addrClass).invoke(full, addr);
        Map<String, Integer> fullScores = new LinkedHashMap<>();
        fullScores.put("perf", 10);
        userClass.getMethod("setScores", Map.class).invoke(full, fullScores);
        userClass.getMethod("setRanks", List.class).invoke(full, List.of(1, 2, 3));
        userClass.getMethod("setBio", String.class).invoke(full, "systems");
        Object roundTripped = userCodec.fromBytes(userCodec.toBytes(full));
        assertEquals("Grace", userClass.getMethod("getName").invoke(roundTripped));
        assertEquals(31, userClass.getMethod("getAge").invoke(roundTripped));
        assertEquals(List.of("core", "wire"), userClass.getMethod("getTags").invoke(roundTripped));
        Object decodedAddr = userClass.getMethod("getAddress").invoke(roundTripped);
        assertEquals("NYC", addrClass.getMethod("getCity").invoke(decodedAddr));
        assertEquals("5th", addrClass.getMethod("getStreet").invoke(decodedAddr));
        assertEquals(Map.of("perf", 10), userClass.getMethod("getScores").invoke(roundTripped));
        assertEquals(List.of(1, 2, 3), userClass.getMethod("getRanks").invoke(roundTripped));
        assertEquals("systems", userClass.getMethod("getBio").invoke(roundTripped));

        // 3. Out-of-order wire payload (bio tag 7 before tags tag 3 -> triggers _mergeFallback) preserves tags and fills absent scores/ranks.
        ProtoWriter ooo = ProtoWriter.of(64);
        ooo.writeRawByte((7 << 3) | 2);
        ooo.writeStringNoTag("late-bio");
        ooo.writeRawByte((3 << 3) | 2);
        ooo.writeStringNoTag("fallback-tag");
        byte[] oooBytes = ooo.toByteArray();
        Object fromFallback = userCodec.fromBytes(oooBytes);
        assertEquals("late-bio", userClass.getMethod("getBio").invoke(fromFallback));
        assertEquals(List.of("fallback-tag"), userClass.getMethod("getTags").invoke(fromFallback));
        assertEquals(Map.of(), userClass.getMethod("getScores").invoke(fromFallback));
        assertEquals(List.of(), userClass.getMethod("getRanks").invoke(fromFallback));

        // 4. mergeFrom(reader, existing) preserves pre-populated collections omitted on the wire.
        Object existing = userClass.getConstructor().newInstance();
        Map<String, Integer> existingScores = new LinkedHashMap<>();
        existingScores.put("keep", 99);
        userClass.getMethod("setScores", Map.class).invoke(existing, existingScores);
        ProtoWriter partial = ProtoWriter.of(32);
        partial.writeRawByte((1 << 3) | 2);
        partial.writeStringNoTag("Ada");
        byte[] partialBytes = partial.toByteArray();
        Object merged = userCodec.mergeFrom(ProtoReader.of(partialBytes), existing);
        assertEquals("Ada", userClass.getMethod("getName").invoke(merged));
        assertEquals(Map.of("keep", 99), userClass.getMethod("getScores").invoke(merged));
        assertEquals(List.of(), userClass.getMethod("getTags").invoke(merged));
        assertEquals(List.of(), userClass.getMethod("getRanks").invoke(merged));

        // 5. Non-speculative multi-collection POJO: empty payload, partial decode, and merge-into-existing.
        Class<?> nonSpecClass = loader.loadClass("demo.NonSpecMultiColPojo");
        @SuppressWarnings("unchecked")
        ProtoCodec<Object> nonSpecCodec = (ProtoCodec<Object>) loader
            .loadClass("demo.NonSpecMultiColPojoProtoCodec").getField("INSTANCE").get(null);
        Object nonSpecEmpty = nonSpecCodec.fromBytes(new byte[0]);
        assertEquals(List.of(), nonSpecClass.getField("tags").get(nonSpecEmpty));
        assertEquals(Map.of(), nonSpecClass.getField("scores").get(nonSpecEmpty));

        ProtoWriter nonSpecPartial = ProtoWriter.of(32);
        nonSpecPartial.writeRawByte((2 << 3) | 2);
        nonSpecPartial.writeStringNoTag("ns-tag");
        byte[] nonSpecPartialBytes = nonSpecPartial.toByteArray();
        Object nonSpecDecoded = nonSpecCodec.fromBytes(nonSpecPartialBytes);
        assertEquals(List.of("ns-tag"), nonSpecClass.getField("tags").get(nonSpecDecoded));
        assertEquals(Map.of(), nonSpecClass.getField("scores").get(nonSpecDecoded));

        Object nonSpecExisting = nonSpecClass.getConstructor().newInstance();
        Map<String, Integer> preScores = new LinkedHashMap<>();
        preScores.put("pre", 7);
        nonSpecClass.getField("scores").set(nonSpecExisting, preScores);
        Object nonSpecMerged = nonSpecCodec.mergeFrom(ProtoReader.of(nonSpecPartialBytes), nonSpecExisting);
        assertEquals(List.of("ns-tag"), nonSpecClass.getField("tags").get(nonSpecMerged));
        assertEquals(Map.of("pre", 7), nonSpecClass.getField("scores").get(nonSpecMerged));
    }

    private static final Pattern PRIVATE_HELPER_METHOD = Pattern.compile(
        "(?m)^\\s*private\\s+(?:static\\s+)?(?:final\\s+)?(?:<[^>]+>\\s+)?[\\w.<>\\[\\], ?]+?\\s+"
            + "([a-zA-Z_$][a-zA-Z0-9_$]*)\\s*\\(");

    private static void assertNoOverloadedOrUnusedPrivateHelpers(String codecName, String source) {
        Matcher matcher = PRIVATE_HELPER_METHOD.matcher(source);
        Set<String> declared = new HashSet<>();
        while (matcher.find()) {
            String methodName = matcher.group(1);
            assertTrue(methodName.startsWith("_"), codecName + " unprefixed private helper: " + methodName);
            assertTrue(declared.add(methodName), codecName + " overloaded private helper: " + methodName);
            Matcher refs = Pattern.compile("\\b" + Pattern.quote(methodName) + "\\s*\\(").matcher(source);
            int count = 0;
            while (refs.find()) {
                count++;
            }
            assertTrue(count >= 2, codecName + " unused private helper: " + methodName);
        }
    }

    private static Map<String, Integer> parseClassCodeLengths(Compilation compilation, String classPath)
        throws IOException {
        JavaFileObject classFile = compilation.generatedFile(StandardLocation.CLASS_OUTPUT, classPath)
            .orElseThrow(() -> new AssertionError("missing generated class file: " + classPath));
        try (InputStream in = classFile.openInputStream()) {
            return parseMethodCodeLengths(in.readAllBytes());
        }
    }

    private static ClassLoader loadGenerated(Compilation compilation) throws IOException {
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
        return new ClassLoader(CodecOptimizationProcessorTest.class.getClassLoader()) {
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

    private static JavaFileObject src(String fqcn, String source) {
        return JavaFileObjects.forSourceString(fqcn, source);
    }

    private static String generated(Compilation compilation, String fqcn) throws IOException {
        return compilation.generatedSourceFile(fqcn).orElseThrow().getCharContent(false).toString();
    }
}
