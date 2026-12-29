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

package io.github.rawvoid.protovia.processor.gen.wire;

import com.google.testing.compile.Compilation;
import com.google.testing.compile.JavaFileObjects;
import io.github.rawvoid.protovia.annotation.ProtoMessage;
import io.github.rawvoid.protovia.processor.gen.wire.WireMessagePlan.ListRandomAccessStrategy;
import io.github.rawvoid.protovia.processor.gen.wire.WireMessagePlan.MapEntryPlan;
import io.github.rawvoid.protovia.processor.gen.wire.WireMessagePlan.SpecStep;
import io.github.rawvoid.protovia.processor.gen.wire.WireMessagePlan.WireFieldPlan;
import io.github.rawvoid.protovia.processor.gen.wire.WireMessagePlan.WireOneofCasePlan;
import io.github.rawvoid.protovia.processor.model.FieldKind;
import io.github.rawvoid.protovia.processor.model.FieldModel;
import io.github.rawvoid.protovia.processor.model.MessageModel;
import io.github.rawvoid.protovia.processor.model.WellKnownType;
import io.github.rawvoid.protovia.processor.parse.SchemaParser;
import io.github.rawvoid.protovia.wire.WireType;
import org.junit.jupiter.api.Test;

import javax.annotation.processing.AbstractProcessor;
import javax.annotation.processing.RoundEnvironment;
import javax.annotation.processing.SupportedAnnotationTypes;
import javax.lang.model.SourceVersion;
import javax.lang.model.element.Element;
import javax.lang.model.element.TypeElement;
import javax.tools.JavaFileObject;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.google.testing.compile.CompilationSubject.assertThat;
import static com.google.testing.compile.Compiler.javac;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests verifying immutable {@link WireMessagePlan} SSOT invariants.
 *
 * @author Rawvoid
 */
class WireMessagePlanTest {

    @Test
    void needsSizeCacheDerivedAcrossAllFieldShapes() {
        Map<String, WireMessagePlan> plans = compilePlans(
            JavaFileObjects.forSourceString("demo.Color", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoEnum;
                import io.github.rawvoid.protovia.annotation.ProtoEnumValue;
                @ProtoEnum
                public enum Color {
                  @ProtoEnumValue(0) UNKNOWN,
                  @ProtoEnumValue(1) RED
                }
                """),
            JavaFileObjects.forSourceString("demo.StrAdapter", """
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
            JavaFileObjects.forSourceString("demo.StrVal", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoAdapted;
                @ProtoAdapted(StrAdapter.class)
                public record StrVal(String v) {}
                """),
            JavaFileObjects.forSourceString("demo.BytesAdapter", """
                package demo;
                import io.github.rawvoid.protovia.ProtoAdapter;
                import io.github.rawvoid.protovia.ProtoType;
                import io.github.rawvoid.protovia.annotation.ProtoScalar;
                @ProtoScalar(ProtoType.BYTES)
                public final class BytesAdapter implements ProtoAdapter<BytesVal, byte[]> {
                  public static final BytesAdapter INSTANCE = new BytesAdapter();
                  public byte[] toWire(BytesVal value) { return value.v(); }
                  public BytesVal fromWire(byte[] wire) { return new BytesVal(wire); }
                }
                """),
            JavaFileObjects.forSourceString("demo.BytesVal", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoAdapted;
                @ProtoAdapted(BytesAdapter.class)
                public record BytesVal(byte[] v) {}
                """),
            JavaFileObjects.forSourceString("demo.LongAdapter", """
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
            JavaFileObjects.forSourceString("demo.LongVal", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoAdapted;
                @ProtoAdapted(LongAdapter.class)
                public record LongVal(long v) {}
                """),
            JavaFileObjects.forSourceString("demo.FlatScalarEnum", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                @ProtoMessage
                public class FlatScalarEnum {
                  @ProtoField(number = 1) public int id;
                  @ProtoField(number = 2) public String name;
                  @ProtoField(number = 3) public Color color;
                }
                """),
            JavaFileObjects.forSourceString("demo.FixedPackedOnly", """
                package demo;
                import io.github.rawvoid.protovia.ProtoType;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import java.util.List;
                @ProtoMessage
                public class FixedPackedOnly {
                  @ProtoField(number = 1) public List<Double> doubles;
                  @ProtoField(number = 2, type = ProtoType.FIXED32) public List<Integer> fixed32s;
                  @ProtoField(number = 3) public List<Boolean> bools;
                }
                """),
            JavaFileObjects.forSourceString("demo.O1WktMsg", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.wkt.Int32Value;
                import java.time.Duration;
                import java.time.Instant;
                @ProtoMessage
                public class O1WktMsg {
                  @ProtoField(number = 1) public Instant ts;
                  @ProtoField(number = 2) public Duration dur;
                  @ProtoField(number = 3) public Int32Value count;
                }
                """),
            JavaFileObjects.forSourceString("demo.DirectO1WktOneof", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.annotation.ProtoOneof;
                import io.github.rawvoid.protovia.wkt.Int32Value;
                import java.time.Duration;
                import java.time.Instant;
                @ProtoMessage
                public class DirectO1WktOneof {
                  @ProtoOneof({
                    @ProtoOneof.Case(number = 1, of = Instant.class),
                    @ProtoOneof.Case(number = 2, of = Duration.class),
                    @ProtoOneof.Case(number = 3, of = Int32Value.class)
                  })
                  public Object payload;
                }
                """),
            JavaFileObjects.forSourceString("demo.StringValueMsg", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.wkt.StringValue;
                @ProtoMessage
                public class StringValueMsg {
                  @ProtoField(number = 1) public StringValue text;
                }
                """),
            JavaFileObjects.forSourceString("demo.AnyMsg", """
                package demo;
                import io.github.rawvoid.protovia.ProtoAny;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                @ProtoMessage
                public class AnyMsg {
                  @ProtoField(number = 1) public ProtoAny any;
                }
                """),
            JavaFileObjects.forSourceString("demo.AdaptedStrMsg", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                @ProtoMessage
                public class AdaptedStrMsg {
                  @ProtoField(number = 1) public StrVal val;
                }
                """),
            JavaFileObjects.forSourceString("demo.AdaptedBytesMsg", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                @ProtoMessage
                public class AdaptedBytesMsg {
                  @ProtoField(number = 1) public BytesVal val;
                }
                """),
            JavaFileObjects.forSourceString("demo.AdaptedLongMsg", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                @ProtoMessage
                public class AdaptedLongMsg {
                  @ProtoField(number = 1) public LongVal val;
                }
                """),
            JavaFileObjects.forSourceString("demo.VarintPackedMsg", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import java.util.List;
                @ProtoMessage
                public class VarintPackedMsg {
                  @ProtoField(number = 1) public List<Integer> nums;
                }
                """),
            JavaFileObjects.forSourceString("demo.MapMsg", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import java.util.Map;
                @ProtoMessage
                public class MapMsg {
                  @ProtoField(number = 1) public Map<String, Integer> scores;
                }
                """),
            JavaFileObjects.forSourceString("demo.PureScalarMapMsg", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import java.util.Map;
                @ProtoMessage
                public class PureScalarMapMsg {
                  @ProtoField(number = 1) public Map<Integer, Double> metrics;
                  @ProtoField(number = 2) public Map<Long, Color> colors;
                }
                """),
            JavaFileObjects.forSourceString("demo.BytesMapMsg", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import java.nio.ByteBuffer;
                import java.util.Map;
                @ProtoMessage
                public class BytesMapMsg {
                  @ProtoField(number = 1) public Map<Long, byte[]> blobs;
                  @ProtoField(number = 2) public Map<Integer, ByteBuffer> buffers;
                }
                """),
            JavaFileObjects.forSourceString("demo.StringMapMsg", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import java.util.Map;
                @ProtoMessage
                public class StringMapMsg {
                  @ProtoField(number = 1) public Map<String, String> labels;
                  @ProtoField(number = 2) public Map<Integer, String> names;
                }
                """),
            JavaFileObjects.forSourceString("demo.DeterministicScalarMapMsg", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoDeterministic;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import java.util.Map;
                @ProtoMessage
                public class DeterministicScalarMapMsg {
                  @ProtoField(number = 1) @ProtoDeterministic public Map<String, String> labels;
                  @ProtoField(number = 2) @ProtoDeterministic public Map<Integer, Long> counters;
                }
                """),
            JavaFileObjects.forSourceString("demo.MessageMapMsg", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import java.util.Map;
                @ProtoMessage
                public class MessageMapMsg {
                  @ProtoField(number = 1) public Map<String, FlatScalarEnum> children;
                }
                """),
            JavaFileObjects.forSourceString("demo.AdaptedStrMapMsg", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import java.util.Map;
                @ProtoMessage
                public class AdaptedStrMapMsg {
                  @ProtoField(number = 1) public Map<StrVal, Integer> entries;
                }
                """),
            JavaFileObjects.forSourceString("demo.AdaptedBytesMapMsg", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import java.util.Map;
                @ProtoMessage
                public class AdaptedBytesMapMsg {
                  @ProtoField(number = 1) public Map<String, BytesVal> entries;
                }
                """),
            JavaFileObjects.forSourceString("demo.AdaptedLongMapMsg", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import java.util.Map;
                @ProtoMessage
                public class AdaptedLongMapMsg {
                  @ProtoField(number = 1) public Map<LongVal, Integer> entries;
                }
                """));

        assertFalse(plans.get("demo.FlatScalarEnum").needsSizeCache());
        assertFalse(plans.get("demo.FixedPackedOnly").needsSizeCache());
        assertFalse(plans.get("demo.O1WktMsg").needsSizeCache());
        assertFalse(plans.get("demo.DirectO1WktOneof").needsSizeCache());
        assertFalse(plans.get("demo.AdaptedLongMsg").needsSizeCache());
        assertFalse(plans.get("demo.PureScalarMapMsg").needsSizeCache());
        assertFalse(plans.get("demo.BytesMapMsg").needsSizeCache());
        assertFalse(plans.get("demo.AdaptedLongMapMsg").needsSizeCache());

        assertTrue(plans.get("demo.StringValueMsg").needsSizeCache());
        assertTrue(plans.get("demo.AnyMsg").needsSizeCache());
        assertTrue(plans.get("demo.AdaptedStrMsg").needsSizeCache());
        assertTrue(plans.get("demo.AdaptedBytesMsg").needsSizeCache());
        assertTrue(plans.get("demo.VarintPackedMsg").needsSizeCache());
        assertTrue(plans.get("demo.MapMsg").needsSizeCache());
        assertTrue(plans.get("demo.StringMapMsg").needsSizeCache());
        assertTrue(plans.get("demo.DeterministicScalarMapMsg").needsSizeCache());
        assertTrue(plans.get("demo.MessageMapMsg").needsSizeCache());
        assertTrue(plans.get("demo.AdaptedStrMapMsg").needsSizeCache());
        assertTrue(plans.get("demo.AdaptedBytesMapMsg").needsSizeCache());

        assertTrue(plans.get("demo.AdaptedStrMsg").fieldPlans().getFirst().cachesObject());
        assertTrue(plans.get("demo.AdaptedBytesMsg").fieldPlans().getFirst().cachesObject());
        assertFalse(plans.get("demo.AdaptedLongMsg").fieldPlans().getFirst().cachesObject());
        assertTrue(plans.get("demo.VarintPackedMsg").fieldPlans().getFirst().cachesPackedSize());

        assertTrue(plans.get("demo.MapMsg").fieldPlans().getFirst().cachesIntSize());
        assertFalse(plans.get("demo.MapMsg").fieldPlans().getFirst().cachesObject());
        assertTrue(plans.get("demo.MapMsg").fieldPlans().getFirst().mapEntryPlan().cachesEntrySize());
        for (WireFieldPlan fp : plans.get("demo.PureScalarMapMsg").fieldPlans()) {
            assertFalse(fp.cachesIntSize());
            assertFalse(fp.cachesObject());
            assertTrue(fp.mapEntryPlan().pureScalarOrEnum());
            assertFalse(fp.mapEntryPlan().cachesEntrySize());
        }
        for (WireFieldPlan fp : plans.get("demo.BytesMapMsg").fieldPlans()) {
            assertFalse(fp.cachesIntSize());
            assertFalse(fp.cachesObject());
            assertFalse(fp.mapEntryPlan().pureScalarOrEnum());
            assertFalse(fp.mapEntryPlan().cachesEntrySize());
        }
        for (WireFieldPlan fp : plans.get("demo.StringMapMsg").fieldPlans()) {
            assertTrue(fp.cachesIntSize());
            assertFalse(fp.cachesObject());
            assertFalse(fp.mapEntryPlan().pureScalarOrEnum());
            assertTrue(fp.mapEntryPlan().cachesEntrySize());
        }
        Map<Integer, WireFieldPlan> detByNum = byFieldNumber(plans.get("demo.DeterministicScalarMapMsg"));
        assertTrue(detByNum.get(1).cachesIntSize());
        assertTrue(detByNum.get(1).cachesObject());
        assertTrue(detByNum.get(1).mapEntryPlan().cachesEntrySize());
        assertFalse(detByNum.get(2).cachesIntSize());
        assertTrue(detByNum.get(2).cachesObject());
        assertFalse(detByNum.get(2).mapEntryPlan().cachesEntrySize());
        WireFieldPlan msgMap = plans.get("demo.MessageMapMsg").fieldPlans().getFirst();
        assertTrue(msgMap.cachesIntSize());
        assertFalse(msgMap.cachesObject());
        assertTrue(msgMap.mapEntryPlan().cachesEntrySize());
        assertTrue(msgMap.mapEntryPlan().cachesValueSize());

        WireFieldPlan adaptedStrMap = plans.get("demo.AdaptedStrMapMsg").fieldPlans().getFirst();
        assertTrue(adaptedStrMap.cachesIntSize());
        assertTrue(adaptedStrMap.cachesObject());
        assertTrue(adaptedStrMap.mapEntryPlan().cachesEntrySize());
        assertTrue(adaptedStrMap.mapEntryPlan().cachesKeyObject());

        WireFieldPlan adaptedBytesMap = plans.get("demo.AdaptedBytesMapMsg").fieldPlans().getFirst();
        assertTrue(adaptedBytesMap.cachesIntSize());
        assertTrue(adaptedBytesMap.cachesObject());
        assertTrue(adaptedBytesMap.mapEntryPlan().cachesEntrySize());
        assertTrue(adaptedBytesMap.mapEntryPlan().cachesValueObject());

        WireFieldPlan adaptedLongMap = plans.get("demo.AdaptedLongMapMsg").fieldPlans().getFirst();
        assertFalse(adaptedLongMap.cachesIntSize());
        assertFalse(adaptedLongMap.cachesObject());
        assertFalse(adaptedLongMap.mapEntryPlan().cachesEntrySize());
        assertTrue(adaptedLongMap.mapEntryPlan().pureScalarOrEnum());
    }

    @Test
    void tagAndLeConstantsMatchExactBoundariesForPackedUnpackedAndOneof() {
        Map<String, WireMessagePlan> plans = compilePlans(
            JavaFileObjects.forSourceString("demo.Choice", """
                package demo;
                public sealed interface Choice permits C15, C16, C2047, C2048 {}
                """),
            JavaFileObjects.forSourceString("demo.C15", "package demo; public record C15(int v) implements Choice {}"),
            JavaFileObjects.forSourceString("demo.C16", "package demo; public record C16(int v) implements Choice {}"),
            JavaFileObjects.forSourceString("demo.C2047",
                "package demo; public record C2047(int v) implements Choice {}"),
            JavaFileObjects.forSourceString("demo.C2048",
                "package demo; public record C2048(int v) implements Choice {}"),
            JavaFileObjects.forSourceString("demo.UnpackedBounds", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import java.util.List;
                @ProtoMessage
                public class UnpackedBounds {
                  @ProtoField(number = 15, packed = false) public List<Integer> u15;
                  @ProtoField(number = 16, packed = false) public List<Integer> u16;
                  @ProtoField(number = 2047, packed = false) public List<Integer> u2047;
                  @ProtoField(number = 2048, packed = false) public List<Integer> u2048;
                }
                """),
            JavaFileObjects.forSourceString("demo.PackedBounds", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import java.util.List;
                @ProtoMessage
                public class PackedBounds {
                  @ProtoField(number = 15) public List<Integer> p15;
                  @ProtoField(number = 16) public List<Integer> p16;
                  @ProtoField(number = 2047) public List<Integer> p2047;
                  @ProtoField(number = 2048) public List<Integer> p2048;
                }
                """),
            JavaFileObjects.forSourceString("demo.OneofBounds", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.annotation.ProtoOneof;
                @ProtoMessage
                public class OneofBounds {
                  @ProtoOneof({
                    @ProtoOneof.Case(number = 15, of = C15.class),
                    @ProtoOneof.Case(number = 16, of = C16.class),
                    @ProtoOneof.Case(number = 2047, of = C2047.class),
                    @ProtoOneof.Case(number = 2048, of = C2048.class)
                  })
                  public Choice choice;
                }
                """));

        Map<Integer, WireFieldPlan> unpacked = byFieldNumber(plans.get("demo.UnpackedBounds"));
        assertFalse(unpacked.get(15).writesPacked());
        assertNull(unpacked.get(15).unpackedLeConst());
        assertNull(unpacked.get(15).packedLeConst());
        assertFalse(unpacked.get(16).writesPacked());
        assertEquals("TAG_16_LE", unpacked.get(16).unpackedLeConst());
        assertNull(unpacked.get(16).packedLeConst());
        assertFalse(unpacked.get(2047).writesPacked());
        assertEquals("TAG_2047_LE", unpacked.get(2047).unpackedLeConst());
        assertNull(unpacked.get(2047).packedLeConst());
        assertFalse(unpacked.get(2048).writesPacked());
        assertNull(unpacked.get(2048).unpackedLeConst());
        assertNull(unpacked.get(2048).packedLeConst());

        Map<Integer, WireFieldPlan> packed = byFieldNumber(plans.get("demo.PackedBounds"));
        assertTrue(packed.get(15).writesPacked());
        assertNull(packed.get(15).packedLeConst());
        assertNull(packed.get(15).unpackedLeConst());
        assertTrue(packed.get(16).writesPacked());
        assertEquals("TAG_16_PACKED_LE", packed.get(16).packedLeConst());
        assertNull(packed.get(16).unpackedLeConst());
        assertTrue(packed.get(2047).writesPacked());
        assertEquals("TAG_2047_PACKED_LE", packed.get(2047).packedLeConst());
        assertNull(packed.get(2047).unpackedLeConst());
        assertTrue(packed.get(2048).writesPacked());
        assertNull(packed.get(2048).packedLeConst());
        assertNull(packed.get(2048).unpackedLeConst());

        Map<Integer, WireOneofCasePlan> oneofCases = new LinkedHashMap<>();
        for (WireOneofCasePlan cp : plans.get("demo.OneofBounds").fieldPlans().getFirst().oneofCasePlans()) {
            oneofCases.put(cp.number(), cp);
        }
        assertNull(oneofCases.get(15).tagLeConst());
        assertEquals("TAG_16_LE", oneofCases.get(16).tagLeConst());
        assertEquals("TAG_2047_LE", oneofCases.get(2047).tagLeConst());
        assertNull(oneofCases.get(2048).tagLeConst());
    }

    @Test
    void speculativePojoEligibilityInterleavedSpecStepsAndListStrategies() {
        List<JavaFileObject> sources = new ArrayList<>();
        sources.add(JavaFileObjects.forSourceString("demo.Choice", """
            package demo;
            public sealed interface Choice permits CaseTwo, CaseTen {}
            """));
        sources.add(JavaFileObjects.forSourceString("demo.CaseTwo", """
            package demo;
            public record CaseTwo(String s) implements Choice {}
            """));
        sources.add(JavaFileObjects.forSourceString("demo.CaseTen", """
            package demo;
            public record CaseTen(int v) implements Choice {}
            """));
        sources.add(JavaFileObjects.forSourceString("demo.EligiblePojo", """
            package demo;
            import io.github.rawvoid.protovia.annotation.ProtoField;
            import io.github.rawvoid.protovia.annotation.ProtoMessage;
            import io.github.rawvoid.protovia.annotation.ProtoOneof;
            import java.util.ArrayList;
            import java.util.LinkedList;
            import java.util.List;
            @ProtoMessage
            public class EligiblePojo {
              @ProtoField(number = 1) public int low;
              @ProtoOneof({
                @ProtoOneof.Case(number = 10, of = CaseTen.class),
                @ProtoOneof.Case(number = 2, of = CaseTwo.class)
              })
              public Choice choice;
              @ProtoField(number = 5) public ArrayList<String> directRa;
              @ProtoField(number = 6) public LinkedList<String> directSeq;
              @ProtoField(number = 7) public List<String> polyList;
              @ProtoField(number = 16, packed = false) public List<Integer> unpackedWide;
              @ProtoField(number = 17) public List<Double> packedFixedWide;
              @ProtoField(number = 2047) public int maxTwoByte;
            }
            """));
        sources.add(JavaFileObjects.forSourceString("demo.ArrayPojo", """
            package demo;
            import io.github.rawvoid.protovia.annotation.ProtoField;
            import io.github.rawvoid.protovia.annotation.ProtoMessage;
            @ProtoMessage
            public class ArrayPojo {
              @ProtoField(number = 1) public int[] values;
            }
            """));
        sources.add(JavaFileObjects.forSourceString("demo.WideTagPojo", """
            package demo;
            import io.github.rawvoid.protovia.annotation.ProtoField;
            import io.github.rawvoid.protovia.annotation.ProtoMessage;
            @ProtoMessage
            public class WideTagPojo {
              @ProtoField(number = 2048) public int threeByteTag;
            }
            """));
        sources.add(JavaFileObjects.forSourceString("demo.SimpleRecord", """
            package demo;
            import io.github.rawvoid.protovia.annotation.ProtoField;
            import io.github.rawvoid.protovia.annotation.ProtoMessage;
            @ProtoMessage
            public record SimpleRecord(@ProtoField(number = 1) int id) {}
            """));
        sources.add(widePojoSource("demo.SplitPojo", 81, false));

        Map<String, WireMessagePlan> plans = compilePlans(sources.toArray(JavaFileObject[]::new));

        // SchemaParser rejects fieldless @ProtoMessage classes; build an empty MessageModel directly
        // to verify WireMessagePlan.of still disables speculativePojo for empty field lists.
        WireMessagePlan emptyPlan = compileEmptyPlan();

        WireMessagePlan eligible = plans.get("demo.EligiblePojo");
        assertTrue(eligible.speculativePojo());
        assertFalse(eligible.speculativeImmutable());
        assertEquals(List.of(1, 2, 5, 6, 7, 10, 16, 17, 2047),
            eligible.specSteps().stream().map(SpecStep::number).toList());

        Map<Integer, WireFieldPlan> byNum = byFieldNumber(eligible);
        assertEquals(ListRandomAccessStrategy.DIRECT_RANDOM_ACCESS, byNum.get(5).listRandomAccessStrategy());
        assertEquals(ListRandomAccessStrategy.DIRECT_SEQUENTIAL, byNum.get(6).listRandomAccessStrategy());
        assertEquals(ListRandomAccessStrategy.DISPATCH_WITH_FALLBACK, byNum.get(7).listRandomAccessStrategy());
        assertEquals(ListRandomAccessStrategy.NONE, byNum.get(17).listRandomAccessStrategy());

        assertTrue(plans.get("demo.ArrayPojo").hasArrays());
        assertFalse(plans.get("demo.ArrayPojo").speculativePojo());
        assertFalse(plans.get("demo.WideTagPojo").speculativePojo());
        assertFalse(emptyPlan.speculativePojo());
        assertFalse(emptyPlan.speculativeImmutable());
        assertFalse(plans.get("demo.SimpleRecord").speculativePojo());
        assertTrue(plans.get("demo.SimpleRecord").speculativeImmutable());
        assertTrue(plans.get("demo.SplitPojo").splitRead());
        assertFalse(plans.get("demo.SplitPojo").speculativePojo());
    }

    @Test
    void speculativeImmutableEligibilityAndUnitBudgetBoundary() {
        List<JavaFileObject> sources = new ArrayList<>();
        sources.add(JavaFileObjects.forSourceString("demo.SmallRecord", """
            package demo;
            import io.github.rawvoid.protovia.annotation.ProtoField;
            import io.github.rawvoid.protovia.annotation.ProtoMessage;
            @ProtoMessage
            public record SmallRecord(@ProtoField(number = 1) int id, @ProtoField(number = 2047) String tag) {}
            """));
        sources.add(JavaFileObjects.forSourceString("demo.CreatorCtor", """
            package demo;
            import io.github.rawvoid.protovia.annotation.ProtoCreator;
            import io.github.rawvoid.protovia.annotation.ProtoField;
            import io.github.rawvoid.protovia.annotation.ProtoMessage;
            @ProtoMessage
            public final class CreatorCtor {
              @ProtoField(number = 1) private final int id;
              @ProtoCreator
              public CreatorCtor(int id) { this.id = id; }
              public int getId() { return id; }
            }
            """));
        sources.add(JavaFileObjects.forSourceString("demo.CreatorFactory", """
            package demo;
            import io.github.rawvoid.protovia.annotation.ProtoCreator;
            import io.github.rawvoid.protovia.annotation.ProtoField;
            import io.github.rawvoid.protovia.annotation.ProtoMessage;
            @ProtoMessage
            public final class CreatorFactory {
              @ProtoField(number = 1) private final int id;
              private CreatorFactory(int id) { this.id = id; }
              @ProtoCreator
              public static CreatorFactory of(int id) { return new CreatorFactory(id); }
              public int getId() { return id; }
            }
            """));
        sources.add(JavaFileObjects.forSourceString("demo.BuilderImmutable", """
            package demo;
            import io.github.rawvoid.protovia.annotation.ProtoBuilder;
            import io.github.rawvoid.protovia.annotation.ProtoField;
            import io.github.rawvoid.protovia.annotation.ProtoMessage;
            @ProtoMessage
            @ProtoBuilder(builderMethod = "builder", buildMethod = "build")
            public final class BuilderImmutable {
              @ProtoField(number = 1) private final int id;
              private BuilderImmutable(int id) { this.id = id; }
              public int getId() { return id; }
              public static Builder builder() { return new Builder(); }
              public static final class Builder {
                private int id;
                public Builder id(int id) { this.id = id; return this; }
                public BuilderImmutable build() { return new BuilderImmutable(id); }
              }
            }
            """));
        sources.add(wideRecordSource("demo.Boundary36Record", WireMessagePlan.IMMUTABLE_SPEC_MAX_UNITS, false));
        sources.add(wideRecordSource("demo.Over37Record", WireMessagePlan.IMMUTABLE_SPEC_MAX_UNITS + 1, false));
        sources.add(JavaFileObjects.forSourceString("demo.Packed36Record", """
            package demo;
            import io.github.rawvoid.protovia.annotation.ProtoField;
            import io.github.rawvoid.protovia.annotation.ProtoMessage;
            import java.util.List;
            @ProtoMessage
            public record Packed36Record(
              @ProtoField(number = 1) List<Integer> p1,
              @ProtoField(number = 2) List<Integer> p2,
              @ProtoField(number = 3) List<Integer> p3,
              @ProtoField(number = 4) List<Integer> p4,
              @ProtoField(number = 5) List<Integer> p5,
              @ProtoField(number = 6) List<Integer> p6,
              @ProtoField(number = 7) List<Integer> p7,
              @ProtoField(number = 8) List<Integer> p8,
              @ProtoField(number = 9) List<Integer> p9,
              @ProtoField(number = 10) List<Integer> p10,
              @ProtoField(number = 11) List<Integer> p11,
              @ProtoField(number = 12) List<Integer> p12
            ) {}
            """));
        sources.add(JavaFileObjects.forSourceString("demo.Packed37Record", """
            package demo;
            import io.github.rawvoid.protovia.annotation.ProtoField;
            import io.github.rawvoid.protovia.annotation.ProtoMessage;
            import java.util.List;
            @ProtoMessage
            public record Packed37Record(
              @ProtoField(number = 1) List<Integer> p1,
              @ProtoField(number = 2) List<Integer> p2,
              @ProtoField(number = 3) List<Integer> p3,
              @ProtoField(number = 4) List<Integer> p4,
              @ProtoField(number = 5) List<Integer> p5,
              @ProtoField(number = 6) List<Integer> p6,
              @ProtoField(number = 7) List<Integer> p7,
              @ProtoField(number = 8) List<Integer> p8,
              @ProtoField(number = 9) List<Integer> p9,
              @ProtoField(number = 10) List<Integer> p10,
              @ProtoField(number = 11) List<Integer> p11,
              @ProtoField(number = 12) List<Integer> p12,
              @ProtoField(number = 13) int extra
            ) {}
            """));
        sources.add(JavaFileObjects.forSourceString("demo.ArrayRecord", """
            package demo;
            import io.github.rawvoid.protovia.annotation.ProtoField;
            import io.github.rawvoid.protovia.annotation.ProtoMessage;
            @ProtoMessage
            public record ArrayRecord(@ProtoField(number = 1) int[] nums) {}
            """));
        sources.add(JavaFileObjects.forSourceString("demo.WideTagRecord", """
            package demo;
            import io.github.rawvoid.protovia.annotation.ProtoField;
            import io.github.rawvoid.protovia.annotation.ProtoMessage;
            @ProtoMessage
            public record WideTagRecord(@ProtoField(number = 1) int id, @ProtoField(number = 2048) int wide) {}
            """));
        sources.add(wideRecordSource("demo.SplitRecord", 81, false));

        Map<String, WireMessagePlan> plans = compilePlans(sources.toArray(JavaFileObject[]::new));

        assertTrue(plans.get("demo.SmallRecord").speculativeImmutable());
        assertFalse(plans.get("demo.SmallRecord").speculativePojo());
        assertTrue(plans.get("demo.CreatorCtor").speculativeImmutable());
        assertTrue(plans.get("demo.CreatorFactory").speculativeImmutable());
        assertTrue(plans.get("demo.BuilderImmutable").speculativeImmutable());

        assertTrue(plans.get("demo.Boundary36Record").speculativeImmutable());
        assertFalse(plans.get("demo.Over37Record").speculativeImmutable());
        assertFalse(plans.get("demo.Over37Record").splitRead());

        assertTrue(plans.get("demo.Packed36Record").speculativeImmutable());
        assertFalse(plans.get("demo.Packed37Record").speculativeImmutable());

        assertFalse(plans.get("demo.ArrayRecord").speculativeImmutable());
        assertFalse(plans.get("demo.WideTagRecord").speculativeImmutable());
        assertTrue(plans.get("demo.SplitRecord").splitRead());
        assertFalse(plans.get("demo.SplitRecord").speculativeImmutable());
    }

    @Test
    void usesLazyUnknownConsistentAcrossAllFourReadModes() {
        Map<String, WireMessagePlan> plans = compilePlans(
            JavaFileObjects.forSourceString("demo.PojoUnknown", """
                package demo;
                import io.github.rawvoid.protovia.UnknownFields;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.annotation.ProtoUnknown;
                @ProtoMessage
                public class PojoUnknown {
                  @ProtoField(number = 1) public int id;
                  @ProtoUnknown public UnknownFields unknown;
                }
                """),
            JavaFileObjects.forSourceString("demo.PojoNoUnknown", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                @ProtoMessage
                public class PojoNoUnknown {
                  @ProtoField(number = 1) public int id;
                }
                """),
            JavaFileObjects.forSourceString("demo.RecordUnknown", """
                package demo;
                import io.github.rawvoid.protovia.UnknownFields;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.annotation.ProtoUnknown;
                @ProtoMessage
                public record RecordUnknown(
                    @ProtoField(number = 1) int id,
                    @ProtoUnknown UnknownFields unknown) {}
                """),
            JavaFileObjects.forSourceString("demo.RecordNoUnknown", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                @ProtoMessage
                public record RecordNoUnknown(@ProtoField(number = 1) int id) {}
                """),
            widePojoSource("demo.WidePojoUnknown", 81, true),
            wideRecordSource("demo.WideRecordUnknown", 81, true));

        // POJO (unsplit) -> lazy
        WireMessagePlan pojo = plans.get("demo.PojoUnknown");
        assertFalse(pojo.model().instantiation.usesLocals());
        assertFalse(pojo.splitRead());
        assertTrue(pojo.usesLazyUnknown());

        // POJO_SPLIT -> eager (so chunk helpers share _ub without returning it)
        WireMessagePlan pojoSplit = plans.get("demo.WidePojoUnknown");
        assertFalse(pojoSplit.model().instantiation.usesLocals());
        assertTrue(pojoSplit.splitRead());
        assertFalse(pojoSplit.usesLazyUnknown());

        // LOCALS (unsplit) -> lazy
        WireMessagePlan locals = plans.get("demo.RecordUnknown");
        assertTrue(locals.model().instantiation.usesLocals());
        assertFalse(locals.splitRead());
        assertTrue(locals.usesLazyUnknown());

        // LOCALS_SPLIT -> lazy
        WireMessagePlan localsSplit = plans.get("demo.WideRecordUnknown");
        assertTrue(localsSplit.model().instantiation.usesLocals());
        assertTrue(localsSplit.splitRead());
        assertTrue(localsSplit.usesLazyUnknown());

        // No @ProtoUnknown -> false
        assertFalse(plans.get("demo.PojoNoUnknown").usesLazyUnknown());
        assertFalse(plans.get("demo.RecordNoUnknown").usesLazyUnknown());
    }

    @Test
    void mapEntryPlanPrecomputesTagsCachingAndLaziness() {
        Map<String, WireMessagePlan> plans = compilePlans(
            JavaFileObjects.forSourceString("demo.StrAdapter", """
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
            JavaFileObjects.forSourceString("demo.StrVal", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoAdapted;
                @ProtoAdapted(StrAdapter.class)
                public record StrVal(String v) {}
                """),
            JavaFileObjects.forSourceString("demo.BytesAdapter", """
                package demo;
                import io.github.rawvoid.protovia.ProtoAdapter;
                import io.github.rawvoid.protovia.ProtoType;
                import io.github.rawvoid.protovia.annotation.ProtoScalar;
                @ProtoScalar(ProtoType.BYTES)
                public final class BytesAdapter implements ProtoAdapter<BytesVal, byte[]> {
                  public static final BytesAdapter INSTANCE = new BytesAdapter();
                  public byte[] toWire(BytesVal value) { return value.v(); }
                  public BytesVal fromWire(byte[] wire) { return new BytesVal(wire); }
                }
                """),
            JavaFileObjects.forSourceString("demo.BytesVal", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoAdapted;
                @ProtoAdapted(BytesAdapter.class)
                public record BytesVal(byte[] v) {}
                """),
            JavaFileObjects.forSourceString("demo.LongAdapter", """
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
            JavaFileObjects.forSourceString("demo.LongVal", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoAdapted;
                @ProtoAdapted(LongAdapter.class)
                public record LongVal(long v) {}
                """),
            JavaFileObjects.forSourceString("demo.Child", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                @ProtoMessage
                public class Child {
                  @ProtoField(number = 1) public int x;
                }
                """),
            JavaFileObjects.forSourceString("demo.AllMaps", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoDeterministic;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.wkt.StringValue;
                import java.time.Instant;
                import java.util.Map;
                @ProtoMessage
                public class AllMaps {
                  @ProtoField(number = 1) public int scalar;
                  @ProtoField(number = 2) public Map<String, Integer> plain;
                  @ProtoField(number = 3) public Map<Integer, byte[]> bytesVal;
                  @ProtoField(number = 4) public Map<String, Child> msgVal;
                  @ProtoField(number = 5) public Map<String, Instant> o1WktVal;
                  @ProtoField(number = 6) public Map<String, StringValue> cachedWktVal;
                  @ProtoField(number = 7) public Map<StrVal, BytesVal> adaptedUnsorted;
                  @ProtoField(number = 8) @ProtoDeterministic public Map<StrVal, LongVal> adaptedDeterministic;
                }
                """));

        Map<Integer, WireFieldPlan> byNum = byFieldNumber(plans.get("demo.AllMaps"));
        assertNull(byNum.get(1).mapEntryPlan());

        MapEntryPlan plain = byNum.get(2).mapEntryPlan();
        assertNotNull(plain);
        assertEquals(WireType.tag(1, WireType.LEN), plain.keyTag());
        assertEquals(WireType.tag(2, WireType.VARINT), plain.valueTag());
        assertFalse(plain.preAdaptedKey());
        assertTrue(plain.cachesEntrySize());
        assertFalse(plain.cachesKeyObject());
        assertFalse(plain.cachesValueSize());
        assertFalse(plain.cachesValueObject());
        assertFalse(plain.pureScalarOrEnum());
        assertTrue(plain.sizeHelperNeedsCache());
        assertFalse(plain.lazyValue());
        assertTrue(byNum.get(2).cachesIntSize());
        assertFalse(byNum.get(2).cachesObject());

        MapEntryPlan bytesVal = byNum.get(3).mapEntryPlan();
        assertEquals(WireType.tag(1, WireType.VARINT), bytesVal.keyTag());
        assertEquals(WireType.tag(2, WireType.LEN), bytesVal.valueTag());
        assertTrue(bytesVal.lazyValue());
        assertFalse(bytesVal.cachesEntrySize());
        assertFalse(bytesVal.cachesValueSize());
        assertFalse(bytesVal.pureScalarOrEnum());
        assertFalse(byNum.get(3).cachesIntSize());

        MapEntryPlan msgVal = byNum.get(4).mapEntryPlan();
        assertTrue(msgVal.cachesEntrySize());
        assertTrue(msgVal.cachesValueSize());
        assertTrue(msgVal.sizeHelperNeedsCache());
        assertTrue(msgVal.lazyValue());
        assertTrue(byNum.get(4).cachesIntSize());

        MapEntryPlan o1Wkt = byNum.get(5).mapEntryPlan();
        assertTrue(o1Wkt.cachesEntrySize());
        assertFalse(o1Wkt.cachesValueSize());
        assertFalse(o1Wkt.pureScalarOrEnum());
        assertTrue(o1Wkt.lazyValue());
        assertTrue(byNum.get(5).cachesIntSize());

        MapEntryPlan cachedWkt = byNum.get(6).mapEntryPlan();
        assertTrue(cachedWkt.cachesEntrySize());
        assertTrue(cachedWkt.cachesValueSize());
        assertTrue(cachedWkt.lazyValue());
        assertTrue(byNum.get(6).cachesIntSize());

        MapEntryPlan adaptedUnsorted = byNum.get(7).mapEntryPlan();
        assertFalse(adaptedUnsorted.preAdaptedKey());
        assertTrue(adaptedUnsorted.cachesEntrySize());
        assertTrue(adaptedUnsorted.cachesKeyObject());
        assertTrue(adaptedUnsorted.cachesValueObject());
        assertTrue(byNum.get(7).cachesIntSize());
        assertTrue(byNum.get(7).cachesObject());

        MapEntryPlan adaptedDet = byNum.get(8).mapEntryPlan();
        assertTrue(adaptedDet.preAdaptedKey());
        assertTrue(adaptedDet.cachesEntrySize());
        assertFalse(adaptedDet.cachesKeyObject());
        assertFalse(adaptedDet.cachesValueObject());
        assertTrue(byNum.get(8).cachesIntSize());
        assertTrue(byNum.get(8).cachesObject());
    }

    @Test
    void wellKnownTypeCachingAndSizeCachePassThroughAreExhaustive() {
        FieldModel userMessage = FieldModel.builder()
            .number(1)
            .name("child")
            .localName("f_child")
            .kind(FieldKind.MESSAGE)
            .build();
        assertTrue(WireMessagePlan.cachesMessageSize(userMessage));
        assertTrue(WireMessagePlan.passesSizeCache(userMessage));

        Set<WellKnownType> cachedWkts = Set.of(WellKnownType.STRING_VALUE, WellKnownType.ANY);
        for (WellKnownType wkt : WellKnownType.values()) {
            FieldModel field = FieldModel.builder()
                .number(1)
                .name("w")
                .localName("f_w")
                .kind(FieldKind.MESSAGE)
                .wellKnownType(wkt)
                .protoCodec(wkt.protoCodec())
                .build();
            assertEquals(cachedWkts.contains(wkt), WireMessagePlan.cachesMessageSize(field),
                () -> "unexpected cachesMessageSize for " + wkt);
            assertFalse(WireMessagePlan.passesSizeCache(field),
                () -> "unexpected passesSizeCache for " + wkt);
            String nestedSizeCode = WireExprs.computeNestedSize(field, "v").toString();
            assertFalse(nestedSizeCode.contains("cache"),
                () -> "WKT " + wkt + " must not pass SizeCache: " + nestedSizeCode);
        }
    }

    @Test
    void negativeIntTagConstantsAreCompactedWithoutBlankLines() {
        Map<String, WireMessagePlan> plans = compilePlans(
            JavaFileObjects.forSourceString("demo.HighTags", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                @ProtoMessage
                public class HighTags {
                  @ProtoField(number = 268435456) public int firstNeg;
                  @ProtoField(number = 536870911) public int maxField;
                }
                """));

        String source = new WireCodecGenerator().generate(plans.get("demo.HighTags"));
        assertTrue(source.contains(
            "private static final int TAG_268435456 = -2147483648;\n"
                + "    private static final int TAG_536870911 = -8;"),
            () -> "expected compacted negative TAG constants in:\n" + source);
    }

    private static WireMessagePlan compileEmptyPlan() {
        WireMessagePlan[] holder = new WireMessagePlan[1];
        Compilation compilation = javac()
            .withOptions("--release", "21")
            .withProcessors(new AbstractProcessor() {
                @Override
                public SourceVersion getSupportedSourceVersion() {
                    return SourceVersion.latestSupported();
                }

                @Override
                public Set<String> getSupportedAnnotationTypes() {
                    return Set.of("*");
                }

                @Override
                public boolean process(Set<? extends TypeElement> annotations, RoundEnvironment roundEnv) {
                    if (holder[0] == null) {
                        TypeElement type = processingEnv.getElementUtils().getTypeElement("demo.EmptyModel");
                        if (type != null) {
                            MessageModel model = MessageModel.builder()
                                .type(type)
                                .packageName("demo")
                                .protoPackage("demo")
                                .protoMessageName("EmptyModel")
                                .protoCodecSimpleName("EmptyModelProtoCodec")
                                .jsonCodecSimpleName("EmptyModelJsonCodec")
                                .build();
                            holder[0] = WireMessagePlan.of(model);
                        }
                    }
                    return false;
                }
            })
            .compile(JavaFileObjects.forSourceString("demo.EmptyModel", "package demo; public class EmptyModel {}"));
        assertThat(compilation).succeeded();
        assertNotNull(holder[0]);
        return holder[0];
    }

    private static Map<String, WireMessagePlan> compilePlans(JavaFileObject... sources) {
        Map<String, WireMessagePlan> plans = new LinkedHashMap<>();
        Compilation compilation = javac()
            .withOptions("--release", "21")
            .withProcessors(new PlanCaptureProcessor(plans))
            .compile(sources);
        assertThat(compilation).succeeded();
        return plans;
    }

    private static Map<Integer, WireFieldPlan> byFieldNumber(WireMessagePlan plan) {
        Map<Integer, WireFieldPlan> byNum = new LinkedHashMap<>();
        for (WireFieldPlan fp : plan.fieldPlans()) {
            byNum.put(fp.field().number, fp);
        }
        return byNum;
    }

    private static JavaFileObject widePojoSource(String fqcn, int fieldCount, boolean withUnknown) {
        int dot = fqcn.lastIndexOf('.');
        String pkg = fqcn.substring(0, dot);
        String name = fqcn.substring(dot + 1);
        StringBuilder sb = new StringBuilder();
        sb.append("package ").append(pkg).append(";\n");
        if (withUnknown) {
            sb.append("import io.github.rawvoid.protovia.UnknownFields;\n");
            sb.append("import io.github.rawvoid.protovia.annotation.ProtoUnknown;\n");
        }
        sb.append("import io.github.rawvoid.protovia.annotation.ProtoField;\n");
        sb.append("import io.github.rawvoid.protovia.annotation.ProtoMessage;\n");
        sb.append("@ProtoMessage\npublic class ").append(name).append(" {\n");
        for (int i = 1; i <= fieldCount; i++) {
            sb.append("  @ProtoField(number = ").append(i).append(") public int f").append(i).append(";\n");
        }
        if (withUnknown) {
            sb.append("  @ProtoUnknown public UnknownFields unknown;\n");
        }
        sb.append("}\n");
        return JavaFileObjects.forSourceString(fqcn, sb.toString());
    }

    private static JavaFileObject wideRecordSource(String fqcn, int fieldCount, boolean withUnknown) {
        int dot = fqcn.lastIndexOf('.');
        String pkg = fqcn.substring(0, dot);
        String name = fqcn.substring(dot + 1);
        StringBuilder sb = new StringBuilder();
        sb.append("package ").append(pkg).append(";\n");
        if (withUnknown) {
            sb.append("import io.github.rawvoid.protovia.UnknownFields;\n");
            sb.append("import io.github.rawvoid.protovia.annotation.ProtoUnknown;\n");
        }
        sb.append("import io.github.rawvoid.protovia.annotation.ProtoField;\n");
        sb.append("import io.github.rawvoid.protovia.annotation.ProtoMessage;\n");
        sb.append("@ProtoMessage\npublic record ").append(name).append("(\n");
        for (int i = 1; i <= fieldCount; i++) {
            sb.append("  @ProtoField(number = ").append(i).append(") int f").append(i);
            if (i < fieldCount || withUnknown) {
                sb.append(',');
            }
            sb.append('\n');
        }
        if (withUnknown) {
            sb.append("  @ProtoUnknown UnknownFields unknown\n");
        }
        sb.append(") {}\n");
        return JavaFileObjects.forSourceString(fqcn, sb.toString());
    }

    @SupportedAnnotationTypes("io.github.rawvoid.protovia.annotation.ProtoMessage")
    private static final class PlanCaptureProcessor extends AbstractProcessor {

        private final Map<String, WireMessagePlan> out;

        PlanCaptureProcessor(Map<String, WireMessagePlan> out) {
            this.out = out;
        }

        @Override
        public SourceVersion getSupportedSourceVersion() {
            return SourceVersion.latestSupported();
        }

        @Override
        public boolean process(Set<? extends TypeElement> annotations, RoundEnvironment roundEnv) {
            SchemaParser parser = new SchemaParser(
                processingEnv.getTypeUtils(),
                processingEnv.getElementUtils(),
                processingEnv.getMessager());
            for (Element e : roundEnv.getElementsAnnotatedWith(ProtoMessage.class)) {
                if (e instanceof TypeElement type) {
                    MessageModel model = parser.parseMessage(type, false);
                    if (model != null) {
                        out.put(type.getQualifiedName().toString(), WireMessagePlan.of(model));
                    }
                }
            }
            return false;
        }
    }
}
