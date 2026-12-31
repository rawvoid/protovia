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

package io.github.rawvoid.protovia.processor.gen.json;

import com.google.testing.compile.Compilation;
import com.google.testing.compile.JavaFileObjects;
import com.palantir.javapoet.ClassName;
import io.github.rawvoid.protovia.annotation.ProtoMessage;
import io.github.rawvoid.protovia.processor.gen.json.JsonMessagePlan.HashBucket;
import io.github.rawvoid.protovia.processor.gen.json.JsonMessagePlan.HashEntry;
import io.github.rawvoid.protovia.processor.gen.json.JsonMessagePlan.ListTraversalStrategy;
import io.github.rawvoid.protovia.processor.gen.json.JsonMessagePlan.PrimitiveBatchOp;
import io.github.rawvoid.protovia.processor.gen.json.JsonMessagePlan.RepeatedPlan;
import io.github.rawvoid.protovia.processor.gen.json.JsonMessagePlan.Slot;
import io.github.rawvoid.protovia.processor.gen.json.JsonMessagePlan.SpecStep;
import io.github.rawvoid.protovia.processor.gen.json.JsonMessagePlan.WriteChunk;
import io.github.rawvoid.protovia.processor.gen.json.JsonMessagePlan.WriteFlags;
import io.github.rawvoid.protovia.processor.model.FieldModel;
import io.github.rawvoid.protovia.processor.model.MessageModel;
import io.github.rawvoid.protovia.processor.parse.SchemaParser;
import org.junit.jupiter.api.Test;

import javax.annotation.processing.AbstractProcessor;
import javax.annotation.processing.RoundEnvironment;
import javax.annotation.processing.SupportedAnnotationTypes;
import javax.lang.model.SourceVersion;
import javax.lang.model.element.Element;
import javax.lang.model.element.TypeElement;
import javax.tools.JavaFileObject;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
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
 * Unit tests verifying immutable {@link JsonMessagePlan} SSOT precomputation, split/speculative
 * boundaries, adapter binding resolution, and acyclic dependency invariants.
 *
 * @author Rawvoid
 */
class JsonMessagePlanTest {

    @Test
    void precomputesTypesSlotsHashBucketsEnumsMapsAndCollections() {
        Map<String, JsonMessagePlan> plans = compilePlans(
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
            JavaFileObjects.forSourceString("demo.Size", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoEnum;
                import io.github.rawvoid.protovia.annotation.ProtoEnumValue;
                @ProtoEnum
                public enum Size {
                  @ProtoEnumValue(0) SMALL,
                  @ProtoEnumValue(1) LARGE
                }
                """),
            JavaFileObjects.forSourceString("demo.Choice", """
                package demo;
                public sealed interface Choice permits ColorCase, LabelCase {}
                """),
            JavaFileObjects.forSourceString("demo.ColorCase",
                "package demo; public record ColorCase(Color color) implements Choice {}"),
            JavaFileObjects.forSourceString("demo.LabelCase",
                "package demo; public record LabelCase(String label) implements Choice {}"),
            JavaFileObjects.forSourceString("demo.RichModel", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.annotation.ProtoOneof;
                import io.github.rawvoid.protovia.json.annotation.JsonField;
                import java.util.List;
                import java.util.Map;
                import java.util.Set;
                @ProtoMessage
                public class RichModel {
                  @ProtoField(number = 1, name = "user_id") public int userId;
                  @ProtoField(number = 2, name = "raw_name") @JsonField(name = "custom\\"name") public String rawName;
                  @ProtoField(number = 3) public Color primaryColor;
                  @ProtoField(number = 4) public List<Color> extraColors;
                  @ProtoField(number = 5) public Set<String> tags;
                  @ProtoField(number = 6) public int[] counts;
                  @ProtoField(number = 7) public Map<String, Size> sizes;
                  @ProtoOneof({
                    @ProtoOneof.Case(number = 8, of = ColorCase.class),
                    @ProtoOneof.Case(number = 9, of = LabelCase.class)
                  })
                  public Choice choice;
                }
                """));

        JsonMessagePlan plan = plans.get("demo.RichModel");
        assertNotNull(plan);
        assertEquals(ClassName.get("demo", "RichModel"), plan.msgType());
        assertEquals(ClassName.get("demo", "RichModelJsonCodec"), plan.codecType());
        assertEquals(9, plan.slots().size());
        assertEquals(1, plan.oneofCount());
        assertEquals(1, plan.mapFields().size());
        assertEquals(7, plan.mapFields().getFirst().number);

        // collectionFields includes List, Set, and Map, excluding primitive array.
        assertEquals(List.of(4, 5, 7), plan.collectionFields().stream().map(f -> f.number).toList());

        // uniqueEnums deduplicates Color across field, repeated element, and oneof case, and keeps Size.
        assertEquals(List.of("demo.Color", "demo.Size"),
            plan.uniqueEnums().stream().map(e -> e.type.getQualifiedName().toString()).toList());

        // Slot lookup & distinct proto/json names.
        Slot userId = plan.slotByNumber(1);
        assertEquals("user_id", userId.protoName());
        assertEquals("userId", userId.jsonName());
        assertTrue(userId.hasDistinctProtoName());
        assertEquals("\"userId\":", userId.keyJsonLiteral());
        assertEquals("\"user_id\":", userId.keyProtoLiteral());

        Slot custom = plan.slotByNumber(2);
        assertEquals("raw_name", custom.protoName());
        assertEquals("custom\"name", custom.jsonName());
        assertEquals("\"custom\\\"name\":", custom.keyJsonLiteral());
        assertTrue(JsonMessagePlan.isAscii(custom.keyJsonLiteral()));

        Slot oneofColor = plan.slotByNumber(8);
        assertTrue(oneofColor.isOneof());
        assertEquals(0, oneofColor.oneofIndex());

        // Hash buckets are strictly sorted ascending by hash and contain all json + distinct proto entries.
        List<HashBucket> buckets = plan.hashBuckets();
        for (int i = 1; i < buckets.size(); i++) {
            assertTrue(buckets.get(i - 1).hash() < buckets.get(i).hash(), "hash buckets must be strictly sorted");
        }
        int expectedEntries = 0;
        for (Slot slot : plan.slots()) {
            expectedEntries += slot.hasDistinctProtoName() ? 2 : 1;
        }
        int actualEntries = buckets.stream().mapToInt(b -> b.entries().size()).sum();
        assertEquals(expectedEntries, actualEntries);
        for (HashBucket bucket : buckets) {
            for (HashEntry entry : bucket.entries()) {
                assertEquals(bucket.hash(), entry.hash());
                assertEquals(JsonMessagePlan.fnv1a32(entry.name()), entry.hash());
                assertTrue(entry.slotIndex() >= 0 && entry.slotIndex() < plan.slots().size());
                Slot slot = plan.slots().get(entry.slotIndex());
                assertTrue(entry.name().equals(slot.jsonName()) || entry.name().equals(slot.protoName()));
            }
        }
    }

    @Test
    void writeFlagsReflectDefaultInclusionAndPreserveNamesRequirements() {
        Map<String, JsonMessagePlan> plans = compilePlans(
            JavaFileObjects.forSourceString("demo.BoxAdapter", """
                package demo;
                import io.github.rawvoid.protovia.json.JsonAdapter;
                import io.github.rawvoid.protovia.json.io.JsonReader;
                import io.github.rawvoid.protovia.json.io.JsonWriter;
                public final class BoxAdapter implements JsonAdapter<String> {
                  public static final BoxAdapter INSTANCE = new BoxAdapter();
                  public void writeTo(JsonWriter writer, String value) { writer.writeString(value); }
                  public String readFrom(JsonReader reader) { return reader.readString(); }
                }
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
            JavaFileObjects.forSourceString("demo.NoFlagsMsg", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.json.annotation.JsonField;
                import java.util.Optional;
                @ProtoMessage
                public class NoFlagsMsg {
                  @ProtoField(number = 1, optional = true) public Integer id;
                  @ProtoField(number = 2) public Optional<String> tag;
                  @ProtoField(number = 3) public Child child;
                  @ProtoField(number = 4) @JsonField(adapter = BoxAdapter.class) public String note;
                }
                """),
            JavaFileObjects.forSourceString("demo.PresOnlyMsg", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                @ProtoMessage
                public class PresOnlyMsg {
                  @ProtoField(number = 1, name = "user_id", optional = true) public Integer userId;
                }
                """),
            JavaFileObjects.forSourceString("demo.IncOnlyMsg", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                @ProtoMessage
                public class IncOnlyMsg {
                  @ProtoField(number = 1) public int id;
                }
                """));

        WriteFlags none = plans.get("demo.NoFlagsMsg").writeFlags();
        assertFalse(none.needIncDef());
        assertFalse(none.needPresNames());
        assertFalse(none.needOpts());

        WriteFlags presOnly = plans.get("demo.PresOnlyMsg").writeFlags();
        assertFalse(presOnly.needIncDef());
        assertTrue(presOnly.needPresNames());
        assertTrue(presOnly.needOpts());

        WriteFlags incOnly = plans.get("demo.IncOnlyMsg").writeFlags();
        assertTrue(incOnly.needIncDef());
        assertFalse(incOnly.needPresNames());
        assertTrue(incOnly.needOpts());
    }

    @Test
    void splitWriteSplitReadAndChunkingMatchExactThresholds() {
        Map<String, JsonMessagePlan> plans = compilePlans(
            widePojoSource("demo.Pojo80", 80, false),
            widePojoSource("demo.Pojo81", 81, false),
            wideMixedFlagsSource("demo.PojoMixedChunks"),
            wideRecordWithUnknownSource("demo.Record80PlusUnknown", 80),
            repeatedIntListSource("demo.Rep26", 26),
            repeatedIntListSource("demo.Rep27", 27));

        JsonMessagePlan pojo80 = plans.get("demo.Pojo80");
        assertFalse(pojo80.splitWrite());
        assertFalse(pojo80.splitRead());
        assertTrue(pojo80.writeChunks().isEmpty());
        assertTrue(pojo80.readChunks().isEmpty());
        assertFalse(pojo80.speculative()); // 80 slots > SPEC_MAX_SLOTS (64)

        JsonMessagePlan pojo81 = plans.get("demo.Pojo81");
        assertTrue(pojo81.splitWrite());
        assertTrue(pojo81.splitRead());
        assertEquals(List.of(40, 40, 1),
            pojo81.writeChunks().stream().map(c -> c.fields().size()).toList());
        assertEquals(List.of(40, 40, 1),
            pojo81.readChunks().stream().map(List::size).toList());
        assertFalse(pojo81.speculative());

        // Chunk 0 has 40 optional same-name scalars (no flags); chunks 1-2 have snake_case non-optional scalars.
        JsonMessagePlan mixed = plans.get("demo.PojoMixedChunks");
        assertTrue(mixed.splitWrite());
        assertEquals(3, mixed.writeChunks().size());
        WriteChunk firstChunk = mixed.writeChunks().getFirst();
        assertEquals(40, firstChunk.fields().size());
        assertFalse(firstChunk.flags().needIncDef());
        assertFalse(firstChunk.flags().needPresNames());
        WriteChunk secondChunk = mixed.writeChunks().get(1);
        assertTrue(secondChunk.flags().needIncDef());
        assertTrue(secondChunk.flags().needPresNames());

        // 80 scalar fields + 1 @ProtoUnknown record component -> 80 write units (unsplit write),
        // 81 record components (split read).
        JsonMessagePlan rec81 = plans.get("demo.Record80PlusUnknown");
        assertFalse(rec81.splitWrite());
        assertTrue(rec81.splitRead());
        assertTrue(rec81.writeChunks().isEmpty());
        assertEquals(List.of(40, 40), rec81.readChunks().stream().map(List::size).toList());
        assertFalse(rec81.speculative());

        // Dual-loop List<Integer> costs 3 write units: 26*3 = 78 <= 80, 27*3 = 81 > 80.
        JsonMessagePlan rep26 = plans.get("demo.Rep26");
        assertFalse(rep26.splitWrite());
        assertFalse(rep26.splitRead());
        assertTrue(rep26.speculative());

        JsonMessagePlan rep27 = plans.get("demo.Rep27");
        assertTrue(rep27.splitWrite());
        assertTrue(rep27.splitRead());
        assertFalse(rep27.speculative()); // splitRead disables speculation even when slots (27) <= 64
        assertEquals(List.of(13, 13, 1),
            rep27.writeChunks().stream().map(c -> c.fields().size()).toList());
        assertEquals(List.of(27), rep27.readChunks().stream().map(List::size).toList());
    }

    @Test
    void speculativeBoundariesHoldForEmptyRegularAndOneofMessages() {
        JsonMessagePlan emptyPlan = compileEmptyPlan();
        assertFalse(emptyPlan.splitWrite());
        assertFalse(emptyPlan.splitRead());
        assertFalse(emptyPlan.speculative());

        List<JavaFileObject> sources = new ArrayList<>();
        sources.add(widePojoSource("demo.Pojo64", 64, false));
        sources.add(widePojoSource("demo.Pojo65", 65, false));
        sources.addAll(oneofSources("demo.Oneof32", 32));
        sources.addAll(oneofSources("demo.Oneof33", 33));

        Map<String, JsonMessagePlan> plans = compilePlans(sources.toArray(JavaFileObject[]::new));

        assertTrue(plans.get("demo.Pojo64").speculative());
        assertFalse(plans.get("demo.Pojo65").speculative());
        assertFalse(plans.get("demo.Pojo65").splitRead());

        // Oneof case costs 2 speculation units: 32*2 = 64 (speculative), 33*2 = 66 > 64 (not speculative).
        JsonMessagePlan oneof32 = plans.get("demo.Oneof32");
        assertEquals(32, oneof32.slots().size());
        assertFalse(oneof32.splitRead());
        assertTrue(oneof32.speculative());

        JsonMessagePlan oneof33 = plans.get("demo.Oneof33");
        assertEquals(33, oneof33.slots().size());
        assertFalse(oneof33.splitRead());
        assertFalse(oneof33.speculative());
    }

    @Test
    void adapterBindingsResolveAcrossFieldElementMapAndOneofAndExcludeAdaptedEnums() {
        Map<String, JsonMessagePlan> plans = compilePlans(
            JavaFileObjects.forSourceString("demo.Status", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoEnum;
                import io.github.rawvoid.protovia.annotation.ProtoEnumValue;
                @ProtoEnum
                public enum Status {
                  @ProtoEnumValue(0) UNKNOWN,
                  @ProtoEnumValue(1) ACTIVE
                }
                """),
            JavaFileObjects.forSourceString("demo.StatusAdapter", """
                package demo;
                import io.github.rawvoid.protovia.json.JsonStringAdapter;
                public final class StatusAdapter implements JsonStringAdapter<Status> {
                  public static final StatusAdapter INSTANCE = new StatusAdapter();
                  public String toJsonString(Status value) { return value.name(); }
                  public Status fromJsonString(String text) { return Status.valueOf(text); }
                }
                """),
            JavaFileObjects.forSourceString("demo.KeyStrAdapter", """
                package demo;
                import io.github.rawvoid.protovia.json.JsonStringAdapter;
                public final class KeyStrAdapter implements JsonStringAdapter<String> {
                  public static final KeyStrAdapter INSTANCE = new KeyStrAdapter();
                  public String toJsonString(String value) { return value; }
                  public String fromJsonString(String text) { return text; }
                }
                """),
            JavaFileObjects.forSourceString("demo.IntJsonAdapter", """
                package demo;
                import io.github.rawvoid.protovia.json.JsonAdapter;
                import io.github.rawvoid.protovia.json.io.JsonReader;
                import io.github.rawvoid.protovia.json.io.JsonWriter;
                public final class IntJsonAdapter implements JsonAdapter<Integer> {
                  public static final IntJsonAdapter INSTANCE = new IntJsonAdapter();
                  public void writeTo(JsonWriter writer, Integer value) { writer.writeInt32(value); }
                  public Integer readFrom(JsonReader reader) { return reader.readInt32(); }
                }
                """),
            JavaFileObjects.forSourceString("demo.OneofVal", """
                package demo;
                public sealed interface OneofVal permits StatusBranch {}
                """),
            JavaFileObjects.forSourceString("demo.StatusBranch",
                "package demo; public record StatusBranch(Status status) implements OneofVal {}"),
            JavaFileObjects.forSourceString("demo.AdaptedHolder", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.annotation.ProtoOneof;
                import io.github.rawvoid.protovia.json.annotation.JsonField;
                import io.github.rawvoid.protovia.json.annotation.JsonUseAdapters;
                import java.util.List;
                import java.util.Map;
                @ProtoMessage
                @JsonUseAdapters(StatusAdapter.class)
                public class AdaptedHolder {
                  @ProtoField(number = 1) public Status singular;
                  @ProtoField(number = 2) public List<Status> statuses;
                  @ProtoField(number = 3)
                  @JsonField(keyAdapter = KeyStrAdapter.class, valueAdapter = IntJsonAdapter.class)
                  public Map<String, Integer> scores;
                  @ProtoOneof({
                    @ProtoOneof.Case(number = 4, of = StatusBranch.class)
                  })
                  public OneofVal choice;
                  @ProtoField(number = 5) public int plain;
                }
                """));

        JsonMessagePlan plan = plans.get("demo.AdaptedHolder");
        assertNotNull(plan);

        // Status is adapted in every position (singular, repeated, oneof), so no enum helpers are needed.
        assertTrue(plan.uniqueEnums().isEmpty());

        FieldModel singular = plan.slotByNumber(1).field();
        FieldModel repeated = plan.slotByNumber(2).field();
        FieldModel scores = plan.slotByNumber(3).field();
        FieldModel plain = plan.slotByNumber(5).field();

        assertEquals("demo.StatusAdapter",
            plan.fieldAdapter(singular).adapterType().getQualifiedName().toString());
        assertTrue(plan.fieldAdapter(singular).stringAdapter());

        assertEquals("demo.StatusAdapter",
            plan.elementAdapter(repeated).adapterType().getQualifiedName().toString());

        assertEquals("demo.KeyStrAdapter",
            plan.mapKeyAdapter(scores).adapterType().getQualifiedName().toString());
        assertTrue(plan.mapKeyAdapter(scores).stringAdapter());
        assertEquals("demo.IntJsonAdapter",
            plan.mapValueAdapter(scores).adapterType().getQualifiedName().toString());
        assertFalse(plan.mapValueAdapter(scores).stringAdapter());

        assertEquals("demo.StatusAdapter",
            plan.oneofCaseAdapter(plan.slotByNumber(4).oneofCase()).adapterType().getQualifiedName().toString());

        assertNull(plan.fieldAdapter(plain));
    }

    @Test
    void modelsRepeatedListTraversalStrategiesAndPrimitiveBatchOps() {
        Map<String, JsonMessagePlan> plans = compilePlans(
            JavaFileObjects.forSourceString("demo.IntAdapter", """
                package demo;
                import io.github.rawvoid.protovia.json.JsonAdapter;
                import io.github.rawvoid.protovia.json.io.JsonReader;
                import io.github.rawvoid.protovia.json.io.JsonWriter;
                public final class IntAdapter implements JsonAdapter<Integer> {
                  public static final IntAdapter INSTANCE = new IntAdapter();
                  public void writeTo(JsonWriter writer, Integer value) { writer.writeInt32(value); }
                  public Integer readFrom(JsonReader reader) { return reader.readInt32(); }
                }
                """),
            JavaFileObjects.forSourceString("demo.ListsModel", """
                package demo;
                import io.github.rawvoid.protovia.ProtoType;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.collect.BooleanArrayList;
                import io.github.rawvoid.protovia.collect.DoubleArrayList;
                import io.github.rawvoid.protovia.collect.FloatArrayList;
                import io.github.rawvoid.protovia.collect.IntArrayList;
                import io.github.rawvoid.protovia.collect.LongArrayList;
                import io.github.rawvoid.protovia.json.annotation.JsonField;
                import java.util.ArrayList;
                import java.util.Collection;
                import java.util.LinkedList;
                import java.util.List;
                import java.util.Set;
                @ProtoMessage
                public class ListsModel {
                  @ProtoField(number = 1) public int[] intArr;
                  @ProtoField(number = 2, type = ProtoType.UINT32) public IntArrayList uintList;
                  @ProtoField(number = 3) public LongArrayList longList;
                  @ProtoField(number = 4, type = ProtoType.FIXED64) public long[] fixed64Arr;
                  @ProtoField(number = 5) public FloatArrayList floatList;
                  @ProtoField(number = 6) public DoubleArrayList doubleList;
                  @ProtoField(number = 7) public BooleanArrayList boolList;
                  @ProtoField(number = 8) public List<Integer> polyIntList;
                  @ProtoField(number = 9) public List<String> polyStringList;
                  @ProtoField(number = 10) public ArrayList<String> arrayListStrings;
                  @ProtoField(number = 11) public ArrayList<Integer> arrayListInts;
                  @ProtoField(number = 12) public LinkedList<String> linkedStrings;
                  @ProtoField(number = 13) public Set<String> tagSet;
                  @ProtoField(number = 14) public Collection<Double> doubleCol;
                  @ProtoField(number = 15) public String[] strArr;
                  @ProtoField(number = 16) public Integer[] boxedIntArr;
                  @ProtoField(number = 17) @JsonField(adapter = IntAdapter.class) public List<Integer> adaptedList;
                  @ProtoField(number = 18) @JsonField(adapter = IntAdapter.class) public IntArrayList adaptedConcrete;
                  @ProtoField(number = 19) public int scalar;
                }
                """));

        JsonMessagePlan plan = plans.get("demo.ListsModel");
        assertNotNull(plan);

        assertEquals(new RepeatedPlan(ListTraversalStrategy.PRIMITIVE_LIST, PrimitiveBatchOp.INT32, false, false),
            plan.repeatedPlan(plan.slotByNumber(1).field()));
        assertEquals(new RepeatedPlan(ListTraversalStrategy.PRIMITIVE_LIST, PrimitiveBatchOp.UINT32, true, false),
            plan.repeatedPlan(plan.slotByNumber(2).field()));
        assertEquals(new RepeatedPlan(ListTraversalStrategy.PRIMITIVE_LIST, PrimitiveBatchOp.INT64, true, false),
            plan.repeatedPlan(plan.slotByNumber(3).field()));
        assertEquals(new RepeatedPlan(ListTraversalStrategy.PRIMITIVE_LIST, PrimitiveBatchOp.UINT64, false, false),
            plan.repeatedPlan(plan.slotByNumber(4).field()));
        assertEquals(new RepeatedPlan(ListTraversalStrategy.PRIMITIVE_LIST, PrimitiveBatchOp.FLOAT, true, false),
            plan.repeatedPlan(plan.slotByNumber(5).field()));
        assertEquals(new RepeatedPlan(ListTraversalStrategy.PRIMITIVE_LIST, PrimitiveBatchOp.DOUBLE, true, false),
            plan.repeatedPlan(plan.slotByNumber(6).field()));
        assertEquals(new RepeatedPlan(ListTraversalStrategy.PRIMITIVE_LIST, PrimitiveBatchOp.BOOL, true, false),
            plan.repeatedPlan(plan.slotByNumber(7).field()));

        assertEquals(new RepeatedPlan(ListTraversalStrategy.RANDOM_ACCESS_DISPATCH, PrimitiveBatchOp.INT32, false, true),
            plan.repeatedPlan(plan.slotByNumber(8).field()));
        assertEquals(new RepeatedPlan(ListTraversalStrategy.RANDOM_ACCESS_DISPATCH, null, false, true),
            plan.repeatedPlan(plan.slotByNumber(9).field()));
        assertEquals(new RepeatedPlan(ListTraversalStrategy.DIRECT_RANDOM_ACCESS, null, false, false),
            plan.repeatedPlan(plan.slotByNumber(10).field()));
        assertEquals(new RepeatedPlan(ListTraversalStrategy.DIRECT_RANDOM_ACCESS, null, false, false),
            plan.repeatedPlan(plan.slotByNumber(11).field()));
        assertEquals(new RepeatedPlan(ListTraversalStrategy.ITERABLE, null, false, false),
            plan.repeatedPlan(plan.slotByNumber(12).field()));
        assertEquals(new RepeatedPlan(ListTraversalStrategy.ITERABLE, null, false, false),
            plan.repeatedPlan(plan.slotByNumber(13).field()));
        assertEquals(new RepeatedPlan(ListTraversalStrategy.ITERABLE, PrimitiveBatchOp.DOUBLE, false, false),
            plan.repeatedPlan(plan.slotByNumber(14).field()));
        assertEquals(new RepeatedPlan(ListTraversalStrategy.ITERABLE, null, false, false),
            plan.repeatedPlan(plan.slotByNumber(15).field()));
        assertEquals(new RepeatedPlan(ListTraversalStrategy.ITERABLE, null, false, false),
            plan.repeatedPlan(plan.slotByNumber(16).field()));
        assertEquals(new RepeatedPlan(ListTraversalStrategy.RANDOM_ACCESS_DISPATCH, null, false, true),
            plan.repeatedPlan(plan.slotByNumber(17).field()));
        assertEquals(new RepeatedPlan(ListTraversalStrategy.DIRECT_RANDOM_ACCESS, null, false, false),
            plan.repeatedPlan(plan.slotByNumber(18).field()));
        assertEquals(RepeatedPlan.NONE, plan.repeatedPlan(plan.slotByNumber(19).field()));

        assertEquals(List.of(8, 9, 17),
            plan.repeatedFallbackFields().stream().map(f -> f.number).toList());
    }

    @Test
    void enforcesJlsInstanceofSafetyAcrossFinalCustomAndStandardCollections() {
        Map<String, JsonMessagePlan> plans = compilePlans(
            JavaFileObjects.forSourceString("demo.MyFinalSeqList", """
                package demo;
                import java.util.AbstractSequentialList;
                import java.util.LinkedList;
                import java.util.ListIterator;
                public final class MyFinalSeqList<E> extends AbstractSequentialList<E> {
                  private final LinkedList<E> delegate = new LinkedList<>();
                  public MyFinalSeqList() {}
                  @Override public int size() { return delegate.size(); }
                  @Override public ListIterator<E> listIterator(int index) { return delegate.listIterator(index); }
                }
                """),
            JavaFileObjects.forSourceString("demo.MyFinalRaList", """
                package demo;
                import java.util.ArrayList;
                public final class MyFinalRaList<E> extends ArrayList<E> {
                  public MyFinalRaList() {}
                }
                """),
            JavaFileObjects.forSourceString("demo.MyOpenSeqList", """
                package demo;
                import java.util.AbstractSequentialList;
                import java.util.LinkedList;
                import java.util.ListIterator;
                public class MyOpenSeqList<E> extends AbstractSequentialList<E> {
                  private final LinkedList<E> delegate = new LinkedList<>();
                  public MyOpenSeqList() {}
                  @Override public int size() { return delegate.size(); }
                  @Override public ListIterator<E> listIterator(int index) { return delegate.listIterator(index); }
                }
                """),
            JavaFileObjects.forSourceString("demo.JlsCollectionsModel", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import java.util.ArrayList;
                import java.util.Collection;
                import java.util.HashSet;
                import java.util.LinkedHashSet;
                import java.util.LinkedList;
                import java.util.List;
                import java.util.Set;
                import java.util.Vector;
                @ProtoMessage
                public class JlsCollectionsModel {
                  @ProtoField(number = 1) public MyFinalSeqList<Integer> finalSeqInts;
                  @ProtoField(number = 2) public MyFinalSeqList<String> finalSeqStrings;
                  @ProtoField(number = 3) public MyFinalRaList<Integer> finalRaInts;
                  @ProtoField(number = 4) public MyFinalRaList<String> finalRaStrings;
                  @ProtoField(number = 5) public MyOpenSeqList<Integer> openSeqInts;
                  @ProtoField(number = 6) public Set<Integer> intSet;
                  @ProtoField(number = 7) public HashSet<Integer> hashSetInts;
                  @ProtoField(number = 8) public LinkedHashSet<Integer> linkedHashSetInts;
                  @ProtoField(number = 9) public LinkedList<Integer> linkedListInts;
                  @ProtoField(number = 10) public ArrayList<Integer> arrayListInts;
                  @ProtoField(number = 11) public Vector<Integer> vectorInts;
                  @ProtoField(number = 12) public Collection<Integer> collectionInts;
                  @ProtoField(number = 13) public List<Integer> listInts;
                }
                """));

        JsonMessagePlan plan = plans.get("demo.JlsCollectionsModel");
        assertNotNull(plan);

        // Final non-RandomAccess list -> ITERABLE, no batchOp, no fallback helper (avoids illegal instanceof).
        assertEquals(new RepeatedPlan(ListTraversalStrategy.ITERABLE, null, false, false),
            plan.repeatedPlan(plan.slotByNumber(1).field()));
        assertEquals(new RepeatedPlan(ListTraversalStrategy.ITERABLE, null, false, false),
            plan.repeatedPlan(plan.slotByNumber(2).field()));

        // Final RandomAccess list -> DIRECT_RANDOM_ACCESS, no batchOp, no fallback helper.
        assertEquals(new RepeatedPlan(ListTraversalStrategy.DIRECT_RANDOM_ACCESS, null, false, false),
            plan.repeatedPlan(plan.slotByNumber(3).field()));
        assertEquals(new RepeatedPlan(ListTraversalStrategy.DIRECT_RANDOM_ACCESS, null, false, false),
            plan.repeatedPlan(plan.slotByNumber(4).field()));

        // Non-final custom sequential list -> RANDOM_ACCESS_DISPATCH without primitive batchOp.
        assertEquals(new RepeatedPlan(ListTraversalStrategy.RANDOM_ACCESS_DISPATCH, null, false, true),
            plan.repeatedPlan(plan.slotByNumber(5).field()));

        // Set / HashSet / LinkedHashSet / LinkedList -> ITERABLE without primitive batchOp.
        assertEquals(new RepeatedPlan(ListTraversalStrategy.ITERABLE, null, false, false),
            plan.repeatedPlan(plan.slotByNumber(6).field()));
        assertEquals(new RepeatedPlan(ListTraversalStrategy.ITERABLE, null, false, false),
            plan.repeatedPlan(plan.slotByNumber(7).field()));
        assertEquals(new RepeatedPlan(ListTraversalStrategy.ITERABLE, null, false, false),
            plan.repeatedPlan(plan.slotByNumber(8).field()));
        assertEquals(new RepeatedPlan(ListTraversalStrategy.ITERABLE, null, false, false),
            plan.repeatedPlan(plan.slotByNumber(9).field()));

        // ArrayList / Vector -> DIRECT_RANDOM_ACCESS without primitive batchOp.
        assertEquals(new RepeatedPlan(ListTraversalStrategy.DIRECT_RANDOM_ACCESS, null, false, false),
            plan.repeatedPlan(plan.slotByNumber(10).field()));
        assertEquals(new RepeatedPlan(ListTraversalStrategy.DIRECT_RANDOM_ACCESS, null, false, false),
            plan.repeatedPlan(plan.slotByNumber(11).field()));

        // Collection<Integer> / List<Integer> are legal supertypes of IntArrayList -> primitive batchOp kept.
        assertEquals(new RepeatedPlan(ListTraversalStrategy.ITERABLE, PrimitiveBatchOp.INT32, false, false),
            plan.repeatedPlan(plan.slotByNumber(12).field()));
        assertEquals(new RepeatedPlan(ListTraversalStrategy.RANDOM_ACCESS_DISPATCH, PrimitiveBatchOp.INT32, false, true),
            plan.repeatedPlan(plan.slotByNumber(13).field()));

        assertEquals(List.of(5, 13),
            plan.repeatedFallbackFields().stream().map(f -> f.number).toList());
    }

    @Test
    void modelsGroupedCanonicalSpecStepsForPojoRecordCreatorAndBuilderWithInterleavedOneofs() {
        Map<String, JsonMessagePlan> plans = compilePlans(
            JavaFileObjects.forSourceString("demo.ChoiceA", """
                package demo;
                public sealed interface ChoiceA permits CaseA1, CaseA2 {}
                """),
            JavaFileObjects.forSourceString("demo.CaseA1",
                "package demo; public record CaseA1(int x) implements ChoiceA {}"),
            JavaFileObjects.forSourceString("demo.CaseA2",
                "package demo; public record CaseA2(String y) implements ChoiceA {}"),
            JavaFileObjects.forSourceString("demo.ChoiceB", """
                package demo;
                public sealed interface ChoiceB permits CaseB1, CaseB2 {}
                """),
            JavaFileObjects.forSourceString("demo.CaseB1",
                "package demo; public record CaseB1(long p) implements ChoiceB {}"),
            JavaFileObjects.forSourceString("demo.CaseB2",
                "package demo; public record CaseB2(boolean q) implements ChoiceB {}"),
            JavaFileObjects.forSourceString("demo.InterleavedPojo", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.annotation.ProtoOneof;
                @ProtoMessage
                public class InterleavedPojo {
                  @ProtoField(number = 1) public int first;
                  @ProtoOneof({
                    @ProtoOneof.Case(number = 2, of = CaseA1.class),
                    @ProtoOneof.Case(number = 4, of = CaseA2.class)
                  })
                  public ChoiceA choiceA;
                  @ProtoField(number = 3) public String middle;
                  @ProtoOneof({
                    @ProtoOneof.Case(number = 5, of = CaseB1.class),
                    @ProtoOneof.Case(number = 7, of = CaseB2.class)
                  })
                  public ChoiceB choiceB;
                  @ProtoField(number = 6) public boolean tail;
                }
                """),
            JavaFileObjects.forSourceString("demo.InterleavedRecord", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.annotation.ProtoOneof;
                @ProtoMessage
                public record InterleavedRecord(
                  @ProtoField(number = 1) int first,
                  @ProtoOneof({
                    @ProtoOneof.Case(number = 2, of = CaseA1.class),
                    @ProtoOneof.Case(number = 4, of = CaseA2.class)
                  }) ChoiceA choiceA,
                  @ProtoField(number = 3) String middle,
                  @ProtoOneof({
                    @ProtoOneof.Case(number = 5, of = CaseB1.class),
                    @ProtoOneof.Case(number = 7, of = CaseB2.class)
                  }) ChoiceB choiceB,
                  @ProtoField(number = 6) boolean tail
                ) {}
                """),
            JavaFileObjects.forSourceString("demo.InterleavedCreator", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoCreator;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.annotation.ProtoOneof;
                @ProtoMessage
                public final class InterleavedCreator {
                  @ProtoField(number = 1) private final int first;
                  @ProtoOneof({
                    @ProtoOneof.Case(number = 2, of = CaseA1.class),
                    @ProtoOneof.Case(number = 4, of = CaseA2.class)
                  })
                  private final ChoiceA choiceA;
                  @ProtoField(number = 3) private final String middle;
                  @ProtoOneof({
                    @ProtoOneof.Case(number = 5, of = CaseB1.class),
                    @ProtoOneof.Case(number = 7, of = CaseB2.class)
                  })
                  private final ChoiceB choiceB;
                  @ProtoField(number = 6) private final boolean tail;
                  @ProtoCreator
                  public InterleavedCreator(int first, ChoiceA choiceA, String middle, ChoiceB choiceB, boolean tail) {
                    this.first = first;
                    this.choiceA = choiceA;
                    this.middle = middle;
                    this.choiceB = choiceB;
                    this.tail = tail;
                  }
                  public int getFirst() { return first; }
                  public ChoiceA getChoiceA() { return choiceA; }
                  public String getMiddle() { return middle; }
                  public ChoiceB getChoiceB() { return choiceB; }
                  public boolean isTail() { return tail; }
                }
                """),
            JavaFileObjects.forSourceString("demo.InterleavedBuilder", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoBuilder;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.annotation.ProtoOneof;
                @ProtoMessage
                @ProtoBuilder
                public final class InterleavedBuilder {
                  @ProtoField(number = 1) private final int first;
                  @ProtoOneof({
                    @ProtoOneof.Case(number = 2, of = CaseA1.class),
                    @ProtoOneof.Case(number = 4, of = CaseA2.class)
                  })
                  private final ChoiceA choiceA;
                  @ProtoField(number = 3) private final String middle;
                  @ProtoOneof({
                    @ProtoOneof.Case(number = 5, of = CaseB1.class),
                    @ProtoOneof.Case(number = 7, of = CaseB2.class)
                  })
                  private final ChoiceB choiceB;
                  @ProtoField(number = 6) private final boolean tail;
                  private InterleavedBuilder(Builder b) {
                    this.first = b.first;
                    this.choiceA = b.choiceA;
                    this.middle = b.middle;
                    this.choiceB = b.choiceB;
                    this.tail = b.tail;
                  }
                  public int getFirst() { return first; }
                  public ChoiceA getChoiceA() { return choiceA; }
                  public String getMiddle() { return middle; }
                  public ChoiceB getChoiceB() { return choiceB; }
                  public boolean isTail() { return tail; }
                  public static Builder builder() { return new Builder(); }
                  public static final class Builder {
                    private int first;
                    private ChoiceA choiceA;
                    private String middle;
                    private ChoiceB choiceB;
                    private boolean tail;
                    public Builder first(int v) { this.first = v; return this; }
                    public Builder choiceA(ChoiceA v) { this.choiceA = v; return this; }
                    public Builder middle(String v) { this.middle = v; return this; }
                    public Builder choiceB(ChoiceB v) { this.choiceB = v; return this; }
                    public Builder tail(boolean v) { this.tail = v; return this; }
                    public InterleavedBuilder build() { return new InterleavedBuilder(this); }
                  }
                }
                """));

        for (String name : List.of(
            "demo.InterleavedPojo",
            "demo.InterleavedRecord",
            "demo.InterleavedCreator",
            "demo.InterleavedBuilder")) {
            JsonMessagePlan plan = plans.get(name);
            assertNotNull(plan, name);
            assertTrue(plan.speculative(), name);
            assertEquals(7, plan.slots().size(), name);
            assertEquals(2, plan.oneofCount(), name);

            // Canonical emission order: regular fields [1, 3, 6], then grouped oneofs [choiceA(2,4), choiceB(5,7)].
            List<SpecStep> steps = plan.specSteps();
            assertEquals(5, steps.size(), name);

            assertEquals(1, ((SpecStep.SingleField) steps.get(0)).slot().fieldNumber(), name);
            assertEquals(3, ((SpecStep.SingleField) steps.get(1)).slot().fieldNumber(), name);
            assertEquals(6, ((SpecStep.SingleField) steps.get(2)).slot().fieldNumber(), name);

            SpecStep.OneofGroup g0 = (SpecStep.OneofGroup) steps.get(3);
            assertEquals(0, g0.oneofIndex(), name);
            assertEquals(List.of(2, 4), g0.cases().stream().map(Slot::fieldNumber).toList(), name);

            SpecStep.OneofGroup g1 = (SpecStep.OneofGroup) steps.get(4);
            assertEquals(1, g1.oneofIndex(), name);
            assertEquals(List.of(5, 7), g1.cases().stream().map(Slot::fieldNumber).toList(), name);
        }
    }

    @Test
    void enforcesAcyclicDependencyGraphWithinGenJsonAndProcessorPackages() throws Exception {
        String jsonPkg = "io/github/rawvoid/protovia/processor/gen/json/";

        // 1. JsonMessagePlan (and its nested records) must never depend on JsonExprs or any Emitter.
        List<Class<?>> planClasses = List.of(
            JsonMessagePlan.class,
            Slot.class,
            JsonMessagePlan.HashEntry.class,
            HashBucket.class,
            WriteFlags.class,
            WriteChunk.class,
            ListTraversalStrategy.class,
            PrimitiveBatchOp.class,
            RepeatedPlan.class,
            SpecStep.class,
            SpecStep.SingleField.class,
            SpecStep.OneofGroup.class);
        for (Class<?> cls : planClasses) {
            Set<String> refs = referencedClassNames(cls);
            for (String ref : refs) {
                assertFalse(ref.equals(jsonPkg + "JsonExprs"),
                    cls.getSimpleName() + " must not depend on JsonExprs");
                assertFalse(ref.startsWith(jsonPkg) && ref.endsWith("Emitter"),
                    cls.getSimpleName() + " must not depend on emitter " + ref);
            }
        }

        // 2. JsonExprs must never depend on any Emitter.
        for (String ref : referencedClassNames(JsonExprs.class)) {
            assertFalse(ref.startsWith(jsonPkg) && ref.endsWith("Emitter"),
                "JsonExprs must not depend on emitter " + ref);
        }

        // 3. No class in gen.json may depend on parse, proto, or gen.wire.
        List<Class<?>> allJsonClasses = List.of(
            JsonAdapterRef.class,
            JsonAdapterResolver.class,
            JsonBindingResolver.class,
            JsonCodecGenerator.class,
            JsonExprs.class,
            JsonFieldPlacementValidator.class,
            JsonFieldReadEmitter.class,
            JsonGenTypes.class,
            JsonHelperEmitter.class,
            JsonImmutableReadEmitter.class,
            JsonMessagePlan.class,
            JsonNames.class,
            JsonPojoReadEmitter.class,
            JsonReadEmitter.class,
            JsonSizeHintEmitter.class,
            JsonWriteEmitter.class);
        for (Class<?> cls : allJsonClasses) {
            for (String ref : referencedClassNames(cls)) {
                assertFalse(ref.startsWith("io/github/rawvoid/protovia/processor/parse/"),
                    cls.getSimpleName() + " must not depend on parse: " + ref);
                assertFalse(ref.startsWith("io/github/rawvoid/protovia/processor/proto/"),
                    cls.getSimpleName() + " must not depend on proto: " + ref);
                assertFalse(ref.startsWith("io/github/rawvoid/protovia/processor/gen/wire/"),
                    cls.getSimpleName() + " must not depend on gen.wire: " + ref);
            }
        }
    }

    // ---- Test helpers ----

    private static Set<String> referencedClassNames(Class<?> cls) throws IOException {
        String resource = cls.getName().replace('.', '/') + ".class";
        try (InputStream raw = cls.getClassLoader().getResourceAsStream(resource)) {
            assertNotNull(raw, "missing classfile " + resource);
            DataInputStream in = new DataInputStream(raw);
            assertEquals(0xCAFEBABE, in.readInt());
            in.readUnsignedShort(); // minor
            in.readUnsignedShort(); // major
            int cpCount = in.readUnsignedShort();
            Map<Integer, String> utf8 = new HashMap<>();
            List<Integer> classNameIndices = new ArrayList<>();
            for (int i = 1; i < cpCount; i++) {
                int tag = in.readUnsignedByte();
                switch (tag) {
                    case 1 -> utf8.put(i, in.readUTF());
                    case 3, 4 -> in.readInt();
                    case 5, 6 -> {
                        in.readLong();
                        i++;
                    }
                    case 7 -> classNameIndices.add(in.readUnsignedShort());
                    case 8, 16, 19, 20 -> in.readUnsignedShort();
                    case 9, 10, 11, 12, 17, 18 -> {
                        in.readUnsignedShort();
                        in.readUnsignedShort();
                    }
                    case 15 -> {
                        in.readUnsignedByte();
                        in.readUnsignedShort();
                    }
                    default -> throw new IOException("unsupported constant pool tag: " + tag);
                }
            }
            Set<String> names = new LinkedHashSet<>();
            for (int idx : classNameIndices) {
                String name = utf8.get(idx);
                if (name != null) {
                    names.add(name);
                }
            }
            return names;
        }
    }

    private static JsonMessagePlan compileEmptyPlan() {
        JsonMessagePlan[] holder = new JsonMessagePlan[1];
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
                            holder[0] = JsonMessagePlan.of(model);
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

    private static Map<String, JsonMessagePlan> compilePlans(JavaFileObject... sources) {
        Map<String, JsonMessagePlan> plans = new LinkedHashMap<>();
        Compilation compilation = javac()
            .withOptions("--release", "21")
            .withProcessors(new PlanCaptureProcessor(plans))
            .compile(sources);
        assertThat(compilation).succeeded();
        return plans;
    }

    private static JavaFileObject widePojoSource(String fqcn, int fieldCount, boolean optional) {
        int dot = fqcn.lastIndexOf('.');
        String pkg = fqcn.substring(0, dot);
        String name = fqcn.substring(dot + 1);
        StringBuilder sb = new StringBuilder();
        sb.append("package ").append(pkg).append(";\n");
        sb.append("import io.github.rawvoid.protovia.annotation.ProtoField;\n");
        sb.append("import io.github.rawvoid.protovia.annotation.ProtoMessage;\n");
        sb.append("@ProtoMessage\npublic class ").append(name).append(" {\n");
        for (int i = 1; i <= fieldCount; i++) {
            sb.append("  @ProtoField(number = ").append(i);
            if (optional) {
                sb.append(", optional = true) public Integer f").append(i).append(";\n");
            } else {
                sb.append(") public int f").append(i).append(";\n");
            }
        }
        sb.append("}\n");
        return JavaFileObjects.forSourceString(fqcn, sb.toString());
    }

    private static JavaFileObject wideMixedFlagsSource(String fqcn) {
        int dot = fqcn.lastIndexOf('.');
        String pkg = fqcn.substring(0, dot);
        String name = fqcn.substring(dot + 1);
        StringBuilder sb = new StringBuilder();
        sb.append("package ").append(pkg).append(";\n");
        sb.append("import io.github.rawvoid.protovia.annotation.ProtoField;\n");
        sb.append("import io.github.rawvoid.protovia.annotation.ProtoMessage;\n");
        sb.append("@ProtoMessage\npublic class ").append(name).append(" {\n");
        for (int i = 1; i <= 40; i++) {
            sb.append("  @ProtoField(number = ").append(i).append(", optional = true) public Integer f")
                .append(i).append(";\n");
        }
        for (int i = 41; i <= 81; i++) {
            sb.append("  @ProtoField(number = ").append(i).append(", name = \"snake_field_").append(i)
                .append("\") public int snakeField").append(i).append(";\n");
        }
        sb.append("}\n");
        return JavaFileObjects.forSourceString(fqcn, sb.toString());
    }

    private static JavaFileObject wideRecordWithUnknownSource(String fqcn, int fieldCount) {
        int dot = fqcn.lastIndexOf('.');
        String pkg = fqcn.substring(0, dot);
        String name = fqcn.substring(dot + 1);
        StringBuilder sb = new StringBuilder();
        sb.append("package ").append(pkg).append(";\n");
        sb.append("import io.github.rawvoid.protovia.UnknownFields;\n");
        sb.append("import io.github.rawvoid.protovia.annotation.ProtoField;\n");
        sb.append("import io.github.rawvoid.protovia.annotation.ProtoMessage;\n");
        sb.append("import io.github.rawvoid.protovia.annotation.ProtoUnknown;\n");
        sb.append("@ProtoMessage\npublic record ").append(name).append("(\n");
        for (int i = 1; i <= fieldCount; i++) {
            sb.append("  @ProtoField(number = ").append(i).append(") int f").append(i).append(",\n");
        }
        sb.append("  @ProtoUnknown UnknownFields unknown\n) {}\n");
        return JavaFileObjects.forSourceString(fqcn, sb.toString());
    }

    private static JavaFileObject repeatedIntListSource(String fqcn, int fieldCount) {
        int dot = fqcn.lastIndexOf('.');
        String pkg = fqcn.substring(0, dot);
        String name = fqcn.substring(dot + 1);
        StringBuilder sb = new StringBuilder();
        sb.append("package ").append(pkg).append(";\n");
        sb.append("import io.github.rawvoid.protovia.annotation.ProtoField;\n");
        sb.append("import io.github.rawvoid.protovia.annotation.ProtoMessage;\n");
        sb.append("import java.util.List;\n");
        sb.append("@ProtoMessage\npublic class ").append(name).append(" {\n");
        for (int i = 1; i <= fieldCount; i++) {
            sb.append("  @ProtoField(number = ").append(i).append(") public List<Integer> r")
                .append(i).append(";\n");
        }
        sb.append("}\n");
        return JavaFileObjects.forSourceString(fqcn, sb.toString());
    }

    private static List<JavaFileObject> oneofSources(String holderFqcn, int caseCount) {
        int dot = holderFqcn.lastIndexOf('.');
        String pkg = holderFqcn.substring(0, dot);
        String holderName = holderFqcn.substring(dot + 1);
        String ifaceName = holderName + "Choice";

        List<JavaFileObject> out = new ArrayList<>(caseCount + 2);
        StringBuilder permits = new StringBuilder();
        StringBuilder cases = new StringBuilder();
        for (int i = 1; i <= caseCount; i++) {
            String caseName = holderName + "C" + i;
            if (i > 1) {
                permits.append(", ");
                cases.append(",\n");
            }
            permits.append(caseName);
            cases.append("    @ProtoOneof.Case(number = ").append(i).append(", of = ").append(caseName)
                .append(".class)");
            out.add(JavaFileObjects.forSourceString(pkg + "." + caseName,
                "package " + pkg + "; public record " + caseName + "(int v) implements " + ifaceName + " {}"));
        }
        out.add(JavaFileObjects.forSourceString(pkg + "." + ifaceName,
            "package " + pkg + "; public sealed interface " + ifaceName + " permits " + permits + " {}"));
        out.add(JavaFileObjects.forSourceString(holderFqcn, """
            package %s;
            import io.github.rawvoid.protovia.annotation.ProtoMessage;
            import io.github.rawvoid.protovia.annotation.ProtoOneof;
            @ProtoMessage
            public class %s {
              @ProtoOneof({
            %s
              })
              public %s choice;
            }
            """.formatted(pkg, holderName, cases, ifaceName)));
        return out;
    }

    @SupportedAnnotationTypes("io.github.rawvoid.protovia.annotation.ProtoMessage")
    private static final class PlanCaptureProcessor extends AbstractProcessor {

        private final Map<String, JsonMessagePlan> out;

        PlanCaptureProcessor(Map<String, JsonMessagePlan> out) {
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
            Set<String> allAnnotated = new LinkedHashSet<>();
            List<TypeElement> types = new ArrayList<>();
            for (Element e : roundEnv.getElementsAnnotatedWith(ProtoMessage.class)) {
                if (e instanceof TypeElement type) {
                    allAnnotated.add(type.getQualifiedName().toString());
                    types.add(type);
                }
            }
            for (TypeElement type : types) {
                MessageModel model = parser.parseMessage(type, false);
                if (model != null) {
                    JsonMessagePlan plan = JsonBindingResolver.resolve(
                        model,
                        processingEnv.getTypeUtils(),
                        processingEnv.getElementUtils(),
                        processingEnv.getMessager(),
                        allAnnotated);
                    if (plan != null) {
                        out.put(type.getQualifiedName().toString(), plan);
                    }
                }
            }
            return false;
        }
    }
}
