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
import io.github.rawvoid.protovia.ProtoAny;
import io.github.rawvoid.protovia.ProtoCodec;
import io.github.rawvoid.protovia.ProtoException;
import io.github.rawvoid.protovia.collect.BooleanArrayList;
import io.github.rawvoid.protovia.collect.DoubleArrayList;
import io.github.rawvoid.protovia.collect.FloatArrayList;
import io.github.rawvoid.protovia.collect.IntArrayList;
import io.github.rawvoid.protovia.collect.LongArrayList;
import io.github.rawvoid.protovia.json.JsonCodec;
import io.github.rawvoid.protovia.json.JsonOptions;
import io.github.rawvoid.protovia.json.JsonTypeRegistry;
import io.github.rawvoid.protovia.json.io.JsonReader;
import org.junit.jupiter.api.Test;

import javax.tools.JavaFileObject;
import javax.tools.StandardLocation;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import static com.google.testing.compile.CompilationSubject.assertThat;
import static com.google.testing.compile.Compiler.javac;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Compile-time and runtime verification for JSON read-side codegen optimizations:
 * grouped {@code @ProtoOneof} speculative matching, bounded skip-omitted speculation,
 * POJO exact-class empty-collection reuse, primitive list batch read SPI,
 * wide POJO {@code _readSlot} outlining, and
 * {@code SPEC_MAX_SLOTS} bytecode safety in {@code LOCALS} immutable read mode.
 *
 * @author Rawvoid
 */
class JsonReadOptimizationTest {

    private static final List<String> STRICT_UNCHECKED = List.of("--release", "21", "-Xlint:unchecked", "-Werror");
    private static final int HOTSPOT_HUGE_METHOD_LIMIT = 8000;

    @Test
    void interleavedOneofSpeculativeReadAcrossPojoRecordCreatorAndBuilder() throws Exception {
        LoadedBundle bundle = compileAndLoad(
            STRICT_UNCHECKED,
            src("demo.Color", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoEnum;
                import io.github.rawvoid.protovia.annotation.ProtoEnumValue;
                @ProtoEnum
                public enum Color {
                  @ProtoEnumValue(0) UNKNOWN,
                  @ProtoEnumValue(1) RED,
                  @ProtoEnumValue(2) BLUE
                }
                """),
            src("demo.Leaf", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import java.util.Objects;
                @ProtoMessage
                public class Leaf {
                  @ProtoField(number = 1) public String key;
                  public Leaf() {}
                  public Leaf(String key) { this.key = key; }
                  @Override public boolean equals(Object o) {
                    return o instanceof Leaf other && Objects.equals(key, other.key);
                  }
                  @Override public int hashCode() { return Objects.hashCode(key); }
                }
                """),
            src("demo.ChoiceA", """
                package demo;
                public sealed interface ChoiceA permits AFirst, AMiddle, ALast {}
                """),
            src("demo.AFirst", "package demo; public record AFirst(int firstVal) implements ChoiceA {}"),
            src("demo.AMiddle", "package demo; public record AMiddle(String midVal) implements ChoiceA {}"),
            src("demo.ALast", "package demo; public record ALast(Color colorVal) implements ChoiceA {}"),
            src("demo.ChoiceB", """
                package demo;
                public sealed interface ChoiceB permits BLeaf, BEmpty {}
                """),
            src("demo.BLeaf", "package demo; public record BLeaf(Leaf leaf) implements ChoiceB {}"),
            src("demo.BEmpty", "package demo; public record BEmpty() implements ChoiceB {}"),
            src("demo.OneofPojo", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.annotation.ProtoOneof;
                @ProtoMessage
                public class OneofPojo {
                  @ProtoField(number = 1) public int head;
                  @ProtoOneof({
                    @ProtoOneof.Case(number = 2, name = "a_first", of = AFirst.class),
                    @ProtoOneof.Case(number = 4, name = "a_middle", of = AMiddle.class),
                    @ProtoOneof.Case(number = 6, name = "a_last", of = ALast.class)
                  })
                  public ChoiceA choiceA;
                  @ProtoField(number = 3) public String middle;
                  @ProtoOneof({
                    @ProtoOneof.Case(number = 5, name = "b_leaf", of = BLeaf.class),
                    @ProtoOneof.Case(number = 7, name = "b_empty", of = BEmpty.class)
                  })
                  public ChoiceB choiceB;
                  @ProtoField(number = 8) public boolean tail;
                }
                """),
            src("demo.OneofRecord", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.annotation.ProtoOneof;
                @ProtoMessage
                public record OneofRecord(
                    @ProtoField(number = 1) int head,
                    @ProtoOneof({
                      @ProtoOneof.Case(number = 2, name = "a_first", of = AFirst.class),
                      @ProtoOneof.Case(number = 4, name = "a_middle", of = AMiddle.class),
                      @ProtoOneof.Case(number = 6, name = "a_last", of = ALast.class)
                    }) ChoiceA choiceA,
                    @ProtoField(number = 3) String middle,
                    @ProtoOneof({
                      @ProtoOneof.Case(number = 5, name = "b_leaf", of = BLeaf.class),
                      @ProtoOneof.Case(number = 7, name = "b_empty", of = BEmpty.class)
                    }) ChoiceB choiceB,
                    @ProtoField(number = 8) boolean tail) {}
                """),
            src("demo.OneofCreator", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoCreator;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.annotation.ProtoOneof;
                @ProtoMessage
                public final class OneofCreator {
                  @ProtoField(number = 1) private final int head;
                  @ProtoOneof({
                    @ProtoOneof.Case(number = 2, name = "a_first", of = AFirst.class),
                    @ProtoOneof.Case(number = 4, name = "a_middle", of = AMiddle.class),
                    @ProtoOneof.Case(number = 6, name = "a_last", of = ALast.class)
                  })
                  private final ChoiceA choiceA;
                  @ProtoField(number = 3) private final String middle;
                  @ProtoOneof({
                    @ProtoOneof.Case(number = 5, name = "b_leaf", of = BLeaf.class),
                    @ProtoOneof.Case(number = 7, name = "b_empty", of = BEmpty.class)
                  })
                  private final ChoiceB choiceB;
                  @ProtoField(number = 8) private final boolean tail;
                  @ProtoCreator
                  public OneofCreator(int head, ChoiceA choiceA, String middle, ChoiceB choiceB, boolean tail) {
                    this.head = head;
                    this.choiceA = choiceA;
                    this.middle = middle;
                    this.choiceB = choiceB;
                    this.tail = tail;
                  }
                  public int getHead() { return head; }
                  public ChoiceA getChoiceA() { return choiceA; }
                  public String getMiddle() { return middle; }
                  public ChoiceB getChoiceB() { return choiceB; }
                  public boolean isTail() { return tail; }
                }
                """),
            src("demo.OneofBuilder", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoBuilder;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.annotation.ProtoOneof;
                @ProtoMessage
                @ProtoBuilder
                public final class OneofBuilder {
                  @ProtoField(number = 1) private final int head;
                  @ProtoOneof({
                    @ProtoOneof.Case(number = 2, name = "a_first", of = AFirst.class),
                    @ProtoOneof.Case(number = 4, name = "a_middle", of = AMiddle.class),
                    @ProtoOneof.Case(number = 6, name = "a_last", of = ALast.class)
                  })
                  private final ChoiceA choiceA;
                  @ProtoField(number = 3) private final String middle;
                  @ProtoOneof({
                    @ProtoOneof.Case(number = 5, name = "b_leaf", of = BLeaf.class),
                    @ProtoOneof.Case(number = 7, name = "b_empty", of = BEmpty.class)
                  })
                  private final ChoiceB choiceB;
                  @ProtoField(number = 8) private final boolean tail;
                  private OneofBuilder(Builder b) {
                    this.head = b.head;
                    this.choiceA = b.choiceA;
                    this.middle = b.middle;
                    this.choiceB = b.choiceB;
                    this.tail = b.tail;
                  }
                  public int getHead() { return head; }
                  public ChoiceA getChoiceA() { return choiceA; }
                  public String getMiddle() { return middle; }
                  public ChoiceB getChoiceB() { return choiceB; }
                  public boolean isTail() { return tail; }
                  public static Builder builder() { return new Builder(); }
                  public static final class Builder {
                    private int head;
                    private ChoiceA choiceA;
                    private String middle;
                    private ChoiceB choiceB;
                    private boolean tail;
                    public Builder head(int v) { this.head = v; return this; }
                    public Builder choiceA(ChoiceA v) { this.choiceA = v; return this; }
                    public Builder middle(String v) { this.middle = v; return this; }
                    public Builder choiceB(ChoiceB v) { this.choiceB = v; return this; }
                    public Builder tail(boolean v) { this.tail = v; return this; }
                    public OneofBuilder build() { return new OneofBuilder(this); }
                  }
                }
                """));

        Object aFirst = bundle.newRecord("demo.AFirst", new Class<?>[]{int.class}, 11);
        Object aMiddle = bundle.newRecord("demo.AMiddle", new Class<?>[]{String.class}, "mid");
        Object colorRed = bundle.enumConstant("demo.Color", "RED");
        Object aLast = bundle.newRecord("demo.ALast", new Class<?>[]{bundle.loadClass("demo.Color")}, colorRed);
        Object leaf = bundle.newRecord("demo.Leaf", new Class<?>[]{String.class}, "leaf-k");
        Object bLeaf = bundle.newRecord("demo.BLeaf", new Class<?>[]{bundle.loadClass("demo.Leaf")}, leaf);
        Object bEmpty = bundle.newRecord("demo.BEmpty", new Class<?>[0]);

        for (String model : List.of("OneofPojo", "OneofRecord", "OneofCreator", "OneofBuilder")) {
            String codecFqcn = "demo." + model + "JsonCodec";
            String genSrc = bundle.generatedSource(codecFqcn);
            assertTrue(genSrc.contains("else if ((_m = JsonSpi.tryMatchFieldUtf8(reader, KEY_4_JSON)) >= 0)"),
                model + " must chain grouped oneof UTF-8 alternatives:\n" + genSrc);
            assertTrue(genSrc.contains("else if ((_m = JsonSpi.tryMatchFieldStr(reader, \"\\\"aMiddle\\\":\")) >= 0)"),
                model + " must chain grouped oneof Str alternatives:\n" + genSrc);
            assertTrue(genSrc.contains("else if ((_m = JsonSpi.tryMatchFieldUtf8(reader, KEY_6_JSON)) >= 0)"),
                model + " must chain third oneof UTF-8 case:\n" + genSrc);
            assertTrue(genSrc.contains("else if ((_m = JsonSpi.tryMatchFieldStr(reader, \"\\\"aLast\\\":\")) >= 0)"),
                model + " must chain third oneof Str case:\n" + genSrc);
            assertTrue(genSrc.contains("_oneofs |= 1L;"), model + " must mark oneof 0 bit in _spec");
            assertTrue(genSrc.contains("_oneofs |= 1L << 1;"), model + " must mark oneof 1 bit in _spec");

            JsonCodec<Object> codec = bundle.jsonCodec(codecFqcn);
            JsonCodec<Object> lenient = codec.withOptions(JsonOptions.DEFAULT.withIgnoreUnknownFields(true));

            for (boolean utf8 : new boolean[]{false, true}) {
                Function<String, Object> dec = j -> utf8
                    ? codec.fromBytes(j.getBytes(StandardCharsets.UTF_8))
                    : codec.fromJson(j);
                Function<String, Object> decLenient = j -> utf8
                    ? lenient.fromBytes(j.getBytes(StandardCharsets.UTF_8))
                    : lenient.fromJson(j);

                // First case + first case of second oneof
                Object d1 = dec.apply("{\"head\":1,\"middle\":\"m\",\"tail\":true,\"aFirst\":11,\"bLeaf\":{\"key\":\"leaf-k\"}}");
                assertOneofDecoded(model, d1, 1, "m", true, aFirst, bLeaf);

                // Middle case + last (empty) case
                Object d2 = dec.apply("{\"head\":2,\"middle\":\"m2\",\"tail\":true,\"aMiddle\":\"mid\",\"bEmpty\":{}}");
                assertOneofDecoded(model, d2, 2, "m2", true, aMiddle, bEmpty);

                // Last enum case + omitted second oneof + omitted middle field (skip-omitted)
                Object d3 = dec.apply("{\"head\":3,\"tail\":true,\"aLast\":\"COLOR_RED\"}");
                assertOneofDecoded(model, d3, 3, null, true, aLast, null);

                // First oneof omitted, second oneof active
                Object d4 = dec.apply("{\"head\":4,\"middle\":\"ok\",\"tail\":true,\"bEmpty\":{}}");
                assertOneofDecoded(model, d4, 4, "ok", true, null, bEmpty);

                // Both oneofs omitted
                Object d5 = dec.apply("{\"head\":5,\"middle\":\"none\"}");
                assertOneofDecoded(model, d5, 5, "none", false, null, null);

                // Empty object {}
                Object d6 = dec.apply("{}");
                assertOneofDecoded(model, d6, 0, null, false, null, null);

                // Null oneof case followed by active case in same oneof (legal in Proto3 JSON)
                Object d7 = dec.apply("{\"head\":7,\"aFirst\":null,\"aMiddle\":\"mid\"}");
                assertOneofDecoded(model, d7, 7, null, false, aMiddle, null);

                // Unknown enum oneof case (lenient) followed by active case in same oneof
                Object d8 = decLenient.apply("{\"head\":8,\"aLast\":\"NO_SUCH_COLOR\",\"aFirst\":11}");
                assertOneofDecoded(model, d8, 8, null, false, aFirst, null);

                // Duplicate oneof cases must fail: canonical order, reversed order, and across speculative->fallback
                assertProtoError(ProtoException.Kind.DECODE_ERROR,
                    () -> dec.apply("{\"head\":1,\"middle\":\"m\",\"tail\":true,\"aFirst\":11,\"aMiddle\":\"mid\"}"));
                assertProtoError(ProtoException.Kind.DECODE_ERROR,
                    () -> dec.apply("{\"aMiddle\":\"mid\",\"aFirst\":11}"));
                assertProtoError(ProtoException.Kind.DECODE_ERROR,
                    () -> dec.apply("{\"head\":1,\"aLast\":\"COLOR_RED\",\"aFirst\":11}"));
                assertProtoError(ProtoException.Kind.DECODE_ERROR,
                    () -> dec.apply("{\"bLeaf\":{\"key\":\"k\"},\"bEmpty\":{}}"));

                // Duplicate exact oneof key (after value and after null) must fail
                assertProtoError(ProtoException.Kind.DECODE_ERROR,
                    () -> dec.apply("{\"aFirst\":11,\"aFirst\":12}"));
                assertProtoError(ProtoException.Kind.DECODE_ERROR,
                    () -> dec.apply("{\"aFirst\":null,\"aFirst\":12}"));
                assertProtoError(ProtoException.Kind.DECODE_ERROR,
                    () -> dec.apply("{\"aFirst\":11,\"a_first\":12}"));
            }
        }
    }

    @Test
    void skipOmittedSparseOutOfOrderEscapedPrettyPreserveNamesAndAny() throws Exception {
        LoadedBundle bundle = compileAndLoad(
            STRICT_UNCHECKED,
            src("demo.SparseMsg", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                @ProtoMessage
                public class SparseMsg {
                  @ProtoField(number = 1, name = "field_a") public String fieldA;
                  @ProtoField(number = 2, name = "field_b") public int fieldB;
                  @ProtoField(number = 3, name = "field_c") public String fieldC;
                  @ProtoField(number = 4, name = "field_d") public int fieldD;
                  @ProtoField(number = 5, name = "field_e") public String fieldE;
                  @ProtoField(number = 6, name = "field_f") public boolean fieldF;
                  @ProtoField(number = 7, name = "field_g") public String fieldG;
                  @ProtoField(number = 8, name = "field_h") public int fieldH;
                }
                """),
            src("demo.AnyEnvelope", """
                package demo;
                import io.github.rawvoid.protovia.ProtoAny;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                @ProtoMessage
                public class AnyEnvelope {
                  @ProtoField(number = 1) public String id;
                  @ProtoField(number = 2) public ProtoAny payload;
                }
                """));

        JsonCodec<Object> codec = bundle.jsonCodec("demo.SparseMsgJsonCodec");
        JsonCodec<Object> lenient = codec.withOptions(JsonOptions.DEFAULT.withIgnoreUnknownFields(true));
        JsonCodec<Object> pretty = codec.withOptions(JsonOptions.DEFAULT.withPrettyPrint(true));
        JsonCodec<Object> protoNames = codec.withOptions(JsonOptions.DEFAULT.withPreserveProtoFieldNames(true));

        Object sample = bundle.newInstance("demo.SparseMsg");
        setField(sample, "fieldA", "alpha");
        setField(sample, "fieldC", "gamma");
        setField(sample, "fieldF", true);
        setField(sample, "fieldH", 88);

        List<String> validInputs = List.of(
            // Single-field gaps and multi-field gaps (tests both skip-omitted hit and budget exit -> fallback)
            codec.toJson(sample),
            // Pretty-printed
            pretty.toJson(sample),
            // preserveProtoFieldNames (snake_case)
            protoNames.toJson(sample),
            // Out-of-order reversed
            "{\"fieldH\":88,\"fieldF\":true,\"fieldC\":\"gamma\",\"fieldA\":\"alpha\"}",
            // Leading unicode escape key (\u0066 = 'f') and mid-key unicode escape
            "{\"\\u0066ieldA\":\"alpha\",\"fiel\\u0064C\":\"gamma\",\"fieldF\":true,\"fieldH\":88}",
            // Explicit nulls interleaved with values
            "{\"fieldA\":\"alpha\",\"fieldB\":null,\"fieldC\":\"gamma\",\"fieldD\":null,\"fieldE\":null,\"fieldF\":true,\"fieldG\":null,\"fieldH\":88}"
        );

        for (String json : validInputs) {
            for (boolean utf8 : new boolean[]{false, true}) {
                Object d = utf8
                    ? codec.fromBytes(json.getBytes(StandardCharsets.UTF_8))
                    : codec.fromJson(json);
                assertEquals("alpha", getField(d, "fieldA"), json);
                assertEquals(0, getField(d, "fieldB"), json);
                assertEquals("gamma", getField(d, "fieldC"), json);
                assertEquals(0, getField(d, "fieldD"), json);
                assertNull(getField(d, "fieldE"), json);
                assertEquals(true, getField(d, "fieldF"), json);
                assertNull(getField(d, "fieldG"), json);
                assertEquals(88, getField(d, "fieldH"), json);
            }
        }

        for (boolean utf8 : new boolean[]{false, true}) {
            Function<String, Object> dec = j -> utf8
                ? codec.fromBytes(j.getBytes(StandardCharsets.UTF_8))
                : codec.fromJson(j);
            Function<String, Object> decLenient = j -> utf8
                ? lenient.fromBytes(j.getBytes(StandardCharsets.UTF_8))
                : lenient.fromJson(j);

            // All fields omitted
            Object empty = dec.apply("{}");
            assertNull(getField(empty, "fieldA"));
            assertEquals(0, getField(empty, "fieldH"));

            // Trailing / middle unknown fields
            assertProtoError(ProtoException.Kind.DECODE_ERROR,
                () -> dec.apply("{\"fieldA\":\"a\",\"fieldC\":\"c\",\"unknownTail\":123}"));
            assertProtoError(ProtoException.Kind.DECODE_ERROR,
                () -> dec.apply("{\"fieldA\":\"a\",\"unknownMid\":true,\"fieldC\":\"c\"}"));
            Object ignored = decLenient.apply("{\"fieldA\":\"a\",\"unknownMid\":{\"k\":1},\"fieldC\":\"c\",\"unknownTail\":[1,2]}");
            assertEquals("a", getField(ignored, "fieldA"));
            assertEquals("c", getField(ignored, "fieldC"));

            // Duplicate keys across omitted gaps, aliases, and after null
            assertProtoError(ProtoException.Kind.DECODE_ERROR,
                () -> dec.apply("{\"fieldA\":\"a\",\"fieldC\":\"c\",\"fieldA\":\"dup\"}"));
            assertProtoError(ProtoException.Kind.DECODE_ERROR,
                () -> dec.apply("{\"fieldA\":\"a\",\"fieldC\":\"c\",\"field_c\":\"dup\"}"));
            assertProtoError(ProtoException.Kind.DECODE_ERROR,
                () -> dec.apply("{\"fieldB\":null,\"fieldC\":\"c\",\"fieldB\":2}"));
        }

        // @type in google.protobuf.Any (both @type-first fast path and @type-last rewind path)
        ProtoCodec<Object> protoCodec = bundle.protoCodec("demo.SparseMsgProtoCodec");
        JsonTypeRegistry registry = JsonTypeRegistry.builder().add(protoCodec, codec).build();
        JsonCodec<Object> envCodec = bundle.jsonCodec("demo.AnyEnvelopeJsonCodec")
            .withOptions(JsonOptions.DEFAULT.withTypeRegistry(registry));
        String anyFirst = "{\"id\":\"env1\",\"payload\":{\"@type\":\"type.googleapis.com/demo.SparseMsg\",\"fieldA\":\"alpha\",\"fieldC\":\"gamma\",\"fieldH\":88}}";
        String anyLast = "{\"id\":\"env1\",\"payload\":{\"fieldA\":\"alpha\",\"fieldH\":88,\"@type\":\"type.googleapis.com/demo.SparseMsg\"}}";
        for (String json : List.of(anyFirst, anyLast)) {
            for (boolean utf8 : new boolean[]{false, true}) {
                Object env = utf8
                    ? envCodec.fromBytes(json.getBytes(StandardCharsets.UTF_8))
                    : envCodec.fromJson(json);
                assertEquals("env1", getField(env, "id"));
                ProtoAny any = (ProtoAny) getField(env, "payload");
                assertEquals("type.googleapis.com/demo.SparseMsg", any.typeUrl());
                Object unpacked = protoCodec.fromBytes(any.value());
                assertEquals("alpha", getField(unpacked, "fieldA"));
                assertEquals(88, getField(unpacked, "fieldH"));
            }
        }
    }

    @Test
    void pojoEmptyCollectionReuseAndSafetyBoundaries() throws Exception {
        StringBuilder splitSb = new StringBuilder();
        splitSb.append("package demo;\n")
            .append("import io.github.rawvoid.protovia.annotation.ProtoField;\n")
            .append("import io.github.rawvoid.protovia.annotation.ProtoMessage;\n")
            .append("import io.github.rawvoid.protovia.collect.IntArrayList;\n")
            .append("import java.util.*;\n")
            .append("@ProtoMessage\npublic class SplitReusePojo {\n")
            .append("  @ProtoField(number = 1) public List<String> tags = new ArrayList<>();\n")
            .append("  @ProtoField(number = 2) public Set<String> labels = new LinkedHashSet<>();\n")
            .append("  @ProtoField(number = 3) public Map<String, Integer> scores = new LinkedHashMap<>();\n")
            .append("  @ProtoField(number = 4) public List<Integer> nums = new IntArrayList();\n")
            .append("  public final List<String> initTags = tags;\n")
            .append("  public final Set<String> initLabels = labels;\n")
            .append("  public final Map<String, Integer> initScores = scores;\n")
            .append("  public final List<Integer> initNums = nums;\n");
        for (int i = 5; i <= 85; i++) {
            splitSb.append("  @ProtoField(number = ").append(i).append(") public int s").append(i).append(";\n");
        }
        splitSb.append("}\n");

        LoadedBundle bundle = compileAndLoad(
            STRICT_UNCHECKED,
            src("demo.MyArrayList", """
                package demo;
                import java.util.ArrayList;
                public class MyArrayList<E> extends ArrayList<E> {
                  public boolean mutated;
                  @Override public boolean add(E e) { mutated = true; return super.add(e); }
                }
                """),
            src("demo.MyLinkedHashSet", """
                package demo;
                import java.util.LinkedHashSet;
                public class MyLinkedHashSet<E> extends LinkedHashSet<E> {
                  public boolean mutated;
                  @Override public boolean add(E e) { mutated = true; return super.add(e); }
                }
                """),
            src("demo.MyLinkedHashMap", """
                package demo;
                import java.util.LinkedHashMap;
                public class MyLinkedHashMap<K, V> extends LinkedHashMap<K, V> {
                  public boolean mutated;
                  @Override public V put(K k, V v) { mutated = true; return super.put(k, v); }
                }
                """),
            src("demo.ReusePojo", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.collect.BooleanArrayList;
                import io.github.rawvoid.protovia.collect.DoubleArrayList;
                import io.github.rawvoid.protovia.collect.FloatArrayList;
                import io.github.rawvoid.protovia.collect.IntArrayList;
                import io.github.rawvoid.protovia.collect.LongArrayList;
                import java.util.*;
                @ProtoMessage
                public class ReusePojo {
                  @ProtoField(number = 1) public List<String> tags = new ArrayList<>();
                  @ProtoField(number = 2) public ArrayList<String> concreteList = new ArrayList<>();
                  @ProtoField(number = 3) public Set<String> labels = new LinkedHashSet<>();
                  @ProtoField(number = 4) public LinkedHashSet<String> concreteSet = new LinkedHashSet<>();
                  @ProtoField(number = 5) public Map<String, Integer> scores = new LinkedHashMap<>();
                  @ProtoField(number = 6) public LinkedHashMap<String, Integer> concreteMap = new LinkedHashMap<>();
                  @ProtoField(number = 7) public List<Integer> polyInts = new IntArrayList();
                  @ProtoField(number = 8) public IntArrayList concreteInts = new IntArrayList();
                  @ProtoField(number = 9) public LongArrayList concreteLongs = new LongArrayList();
                  @ProtoField(number = 10) public FloatArrayList concreteFloats = new FloatArrayList();
                  @ProtoField(number = 11) public DoubleArrayList concreteDoubles = new DoubleArrayList();
                  @ProtoField(number = 12) public BooleanArrayList concreteBools = new BooleanArrayList();

                  public final List<String> initTags = tags;
                  public final ArrayList<String> initConcreteList = concreteList;
                  public final Set<String> initLabels = labels;
                  public final LinkedHashSet<String> initConcreteSet = concreteSet;
                  public final Map<String, Integer> initScores = scores;
                  public final LinkedHashMap<String, Integer> initConcreteMap = concreteMap;
                  public final List<Integer> initPolyInts = polyInts;
                  public final IntArrayList initConcreteInts = concreteInts;
                  public final LongArrayList initConcreteLongs = concreteLongs;
                  public final FloatArrayList initConcreteFloats = concreteFloats;
                  public final DoubleArrayList initConcreteDoubles = concreteDoubles;
                  public final BooleanArrayList initConcreteBools = concreteBools;
                }
                """),
            src("demo.SafetyPojo", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.collect.IntArrayList;
                import java.util.*;
                @ProtoMessage
                public class SafetyPojo {
                  @ProtoField(number = 1) public List<String> subList = new MyArrayList<>();
                  @ProtoField(number = 2) public Set<String> subSet = new MyLinkedHashSet<>();
                  @ProtoField(number = 3) public Map<String, Integer> subMap = new MyLinkedHashMap<>();
                  @ProtoField(number = 4) public List<String> immList = List.of();
                  @ProtoField(number = 5) public Set<String> immSet = Set.of();
                  @ProtoField(number = 6) public Map<String, Integer> immMap = Map.of();
                  @ProtoField(number = 7) public List<String> unmodList = Collections.emptyList();
                  @ProtoField(number = 8) public List<String> preList = new ArrayList<>(List.of("seed"));
                  @ProtoField(number = 9) public Set<String> preSet = new LinkedHashSet<>(Set.of("seed"));
                  @ProtoField(number = 10) public Map<String, Integer> preMap = new LinkedHashMap<>(Map.of("seed", 99));
                  @ProtoField(number = 11) public List<Integer> preInts = new IntArrayList(List.of(77));
                  @ProtoField(number = 12) public List<Integer> defaultArrayListForInts = new ArrayList<>();

                  public final List<String> initSubList = subList;
                  public final Set<String> initSubSet = subSet;
                  public final Map<String, Integer> initSubMap = subMap;
                  public final List<String> initPreList = preList;
                  public final Set<String> initPreSet = preSet;
                  public final Map<String, Integer> initPreMap = preMap;
                  public final List<Integer> initPreInts = preInts;
                  public final List<Integer> initDefaultArrayListForInts = defaultArrayListForInts;
                }
                """),
            src("demo.AccessorReusePojo", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.collect.IntArrayList;
                import java.util.*;
                @ProtoMessage
                public class AccessorReusePojo {
                  @ProtoField(number = 1) private List<String> tags = new ArrayList<>();
                  @ProtoField(number = 2) private Map<String, Integer> scores = new LinkedHashMap<>();
                  @ProtoField(number = 3) private List<Integer> nums = new IntArrayList();
                  public final List<String> initTags = tags;
                  public final Map<String, Integer> initScores = scores;
                  public final List<Integer> initNums = nums;
                  public int getTagsCalls;
                  public int getScoresCalls;
                  public int getNumsCalls;
                  public int setNumsCalls;
                  public List<String> getTags() { getTagsCalls++; return tags; }
                  public void setTags(List<String> tags) { this.tags = tags; }
                  public Map<String, Integer> getScores() { getScoresCalls++; return scores; }
                  public void setScores(Map<String, Integer> scores) { this.scores = scores; }
                  public List<Integer> getNums() { getNumsCalls++; return nums; }
                  public void setNums(List<Integer> nums) { setNumsCalls++; this.nums = nums; }
                }
                """),
            src("demo.SplitReusePojo", splitSb.toString()));

        // Verify exact-class equality check in generated codec (never instanceof for collection reuse),
        // and verify POJO map reuse emits ONLY the 2-arg _readMap_<n>(JsonReader, <MapType>) helper.
        String reuseSrc = bundle.generatedSource("demo.ReusePojoJsonCodec");
        String reuseNorm = reuseSrc.replaceAll("\\s+", " ");
        assertTrue(reuseSrc.contains("_target.getClass() == ArrayList.class && _target.isEmpty()"), reuseSrc);
        assertTrue(reuseSrc.contains("_target.getClass() == LinkedHashSet.class && _target.isEmpty()"), reuseSrc);
        assertTrue(reuseSrc.contains("_target.getClass() == LinkedHashMap.class && _target.isEmpty()"), reuseSrc);
        assertTrue(reuseSrc.contains("_cur.getClass() == IntArrayList.class && _cur.isEmpty()"), reuseSrc);
        assertTrue(reuseNorm.contains("_readMap_5_utf8(JsonReader reader, Map<String, Integer> _target)"), reuseSrc);
        assertTrue(reuseNorm.contains("_readMap_5_str(JsonReader reader, Map<String, Integer> _target)"), reuseSrc);
        assertFalse(reuseNorm.contains("_readMap_5_utf8(JsonReader reader)"), reuseSrc);
        assertFalse(reuseNorm.contains("_readMap_5_str(JsonReader reader)"), reuseSrc);
        assertTrue(reuseNorm.contains("_readMap_6_utf8(JsonReader reader, LinkedHashMap<String, Integer> _target)"), reuseSrc);
        assertTrue(reuseNorm.contains("_readMap_6_str(JsonReader reader, LinkedHashMap<String, Integer> _target)"), reuseSrc);
        assertFalse(reuseNorm.contains("_readMap_6_utf8(JsonReader reader)"), reuseSrc);
        assertFalse(reuseNorm.contains("_readMap_6_str(JsonReader reader)"), reuseSrc);
        assertFalse(reuseSrc.contains("instanceof ArrayList"), reuseSrc);
        assertFalse(reuseSrc.contains("instanceof LinkedHashSet"), reuseSrc);
        assertFalse(reuseSrc.contains("instanceof LinkedHashMap"), reuseSrc);

        String splitReuseSrc = bundle.generatedSource("demo.SplitReusePojoJsonCodec");
        String splitReuseNorm = splitReuseSrc.replaceAll("\\s+", " ");
        assertTrue(splitReuseNorm.contains("_readMap_3_utf8(JsonReader reader, Map<String, Integer> _target)"), splitReuseSrc);
        assertTrue(splitReuseNorm.contains("_readMap_3_str(JsonReader reader, Map<String, Integer> _target)"), splitReuseSrc);
        assertFalse(splitReuseNorm.contains("_readMap_3_utf8(JsonReader reader)"), splitReuseSrc);
        assertFalse(splitReuseNorm.contains("_readMap_3_str(JsonReader reader)"), splitReuseSrc);

        JsonCodec<Object> reuseCodec = bundle.jsonCodec("demo.ReusePojoJsonCodec");
        String fullReuseJson = """
            {"tags":["a","b"],"concreteList":["c"],"labels":["x","y"],"concreteSet":["z"],\
            "scores":{"k1":1,"k2":2},"concreteMap":{"m1":9},\
            "polyInts":[1,2,3],"concreteInts":[4,5],"concreteLongs":["10","20"],\
            "concreteFloats":[1.5],"concreteDoubles":[2.5],"concreteBools":[true,false]}""";
        String emptyReuseJson = """
            {"tags":[],"concreteList":[],"labels":[],"concreteSet":[],\
            "scores":{},"concreteMap":{},\
            "polyInts":[],"concreteInts":[],"concreteLongs":[],\
            "concreteFloats":[],"concreteDoubles":[],"concreteBools":[]}""";
        // Out-of-order JSON exercises _readFallback reuse path as well!
        String fallbackReuseJson = """
            {"concreteBools":[true],"concreteDoubles":[3.5],"concreteFloats":[2.5],\
            "concreteLongs":["30"],"concreteInts":[6],"polyInts":[7],\
            "concreteMap":{"m2":8},"scores":{"k3":3},"concreteSet":["w"],\
            "labels":["q"],"concreteList":["d"],"tags":["t"]}""";

        for (String json : List.of(fullReuseJson, emptyReuseJson, fallbackReuseJson)) {
            for (boolean utf8 : new boolean[]{false, true}) {
                Object d = utf8
                    ? reuseCodec.fromBytes(json.getBytes(StandardCharsets.UTF_8))
                    : reuseCodec.fromJson(json);
                assertSame(getField(d, "initTags"), getField(d, "tags"), "ArrayList identity: " + json);
                assertSame(getField(d, "initConcreteList"), getField(d, "concreteList"), "Concrete ArrayList: " + json);
                assertSame(getField(d, "initLabels"), getField(d, "labels"), "LinkedHashSet identity: " + json);
                assertSame(getField(d, "initConcreteSet"), getField(d, "concreteSet"), "Concrete LinkedHashSet: " + json);
                assertSame(getField(d, "initScores"), getField(d, "scores"), "LinkedHashMap identity: " + json);
                assertSame(getField(d, "initConcreteMap"), getField(d, "concreteMap"), "Concrete LinkedHashMap: " + json);
                assertSame(getField(d, "initPolyInts"), getField(d, "polyInts"), "Poly IntArrayList: " + json);
                assertSame(getField(d, "initConcreteInts"), getField(d, "concreteInts"), "Concrete IntArrayList: " + json);
                assertSame(getField(d, "initConcreteLongs"), getField(d, "concreteLongs"), "Concrete LongArrayList: " + json);
                assertSame(getField(d, "initConcreteFloats"), getField(d, "concreteFloats"), "Concrete FloatArrayList: " + json);
                assertSame(getField(d, "initConcreteDoubles"), getField(d, "concreteDoubles"), "Concrete DoubleArrayList: " + json);
                assertSame(getField(d, "initConcreteBools"), getField(d, "concreteBools"), "Concrete BooleanArrayList: " + json);
            }
        }

        // Verify null JSON values keep defaults untouched and duplicate keys are still rejected.
        for (boolean utf8 : new boolean[]{false, true}) {
            Function<String, Object> dec = j -> utf8
                ? reuseCodec.fromBytes(j.getBytes(StandardCharsets.UTF_8))
                : reuseCodec.fromJson(j);
            Object withNulls = dec.apply("{\"tags\":null,\"scores\":null,\"polyInts\":null}");
            assertSame(getField(withNulls, "initTags"), getField(withNulls, "tags"));
            assertSame(getField(withNulls, "initScores"), getField(withNulls, "scores"));
            assertSame(getField(withNulls, "initPolyInts"), getField(withNulls, "polyInts"));

            assertProtoError(ProtoException.Kind.DECODE_ERROR,
                () -> dec.apply("{\"tags\":[\"a\"],\"tags\":[\"b\"]}"));
            assertProtoError(ProtoException.Kind.DECODE_ERROR,
                () -> dec.apply("{\"scores\":{\"a\":1,\"a\":2}}"));
            assertProtoError(ProtoException.Kind.DECODE_ERROR,
                () -> dec.apply("{\"scores\":{\"a\":1},\"scores\":{\"b\":2}}"));
            assertProtoError(ProtoException.Kind.DECODE_ERROR,
                () -> dec.apply("{\"polyInts\":[1],\"polyInts\":[2]}"));
        }

        // Safety boundaries: custom subclasses, immutable/unmodifiable, pre-populated defaults, ArrayList-for-IntArrayList.
        JsonCodec<Object> safetyCodec = bundle.jsonCodec("demo.SafetyPojoJsonCodec");
        String safetyJson = """
            {"subList":["s"],"subSet":["s"],"subMap":{"s":1},\
            "immList":["i"],"immSet":["i"],"immMap":{"i":2},"unmodList":["u"],\
            "preList":["fresh"],"preSet":["fresh"],"preMap":{"fresh":5},\
            "preInts":[10],"defaultArrayListForInts":[11,12]}""";
        for (boolean utf8 : new boolean[]{false, true}) {
            Object d = utf8
                ? safetyCodec.fromBytes(safetyJson.getBytes(StandardCharsets.UTF_8))
                : safetyCodec.fromJson(safetyJson);

            Object initSubList = getField(d, "initSubList");
            assertNotSame(initSubList, getField(d, "subList"));
            assertEquals(false, getField(initSubList, "mutated"));
            assertEquals(List.of("s"), getField(d, "subList"));

            Object initSubSet = getField(d, "initSubSet");
            assertNotSame(initSubSet, getField(d, "subSet"));
            assertEquals(false, getField(initSubSet, "mutated"));
            assertEquals(Set.of("s"), getField(d, "subSet"));

            Object initSubMap = getField(d, "initSubMap");
            assertNotSame(initSubMap, getField(d, "subMap"));
            assertEquals(false, getField(initSubMap, "mutated"));
            assertEquals(Map.of("s", 1), getField(d, "subMap"));

            assertEquals(List.of("i"), getField(d, "immList"));
            assertEquals(Set.of("i"), getField(d, "immSet"));
            assertEquals(Map.of("i", 2), getField(d, "immMap"));
            assertEquals(List.of("u"), getField(d, "unmodList"));

            // Pre-populated defaults must be replaced, NOT appended to
            assertNotSame(getField(d, "initPreList"), getField(d, "preList"));
            assertEquals(List.of("fresh"), getField(d, "preList"));
            assertNotSame(getField(d, "initPreSet"), getField(d, "preSet"));
            assertEquals(Set.of("fresh"), getField(d, "preSet"));
            assertNotSame(getField(d, "initPreMap"), getField(d, "preMap"));
            assertEquals(Map.of("fresh", 5), getField(d, "preMap"));
            assertNotSame(getField(d, "initPreInts"), getField(d, "preInts"));
            assertEquals(List.of(10), getField(d, "preInts"));

            // Default ArrayList on List<Integer> must upgrade to fresh IntArrayList (exact class check)
            assertNotSame(getField(d, "initDefaultArrayListForInts"), getField(d, "defaultArrayListForInts"));
            assertEquals(IntArrayList.class, getField(d, "defaultArrayListForInts").getClass());
            assertEquals(List.of(11, 12), getField(d, "defaultArrayListForInts"));

            // Explicit empty []/{} replaces pre-populated defaults cleanly
            String clearJson = "{\"preList\":[],\"preSet\":[],\"preMap\":{},\"preInts\":[]}";
            Object cleared = utf8
                ? safetyCodec.fromBytes(clearJson.getBytes(StandardCharsets.UTF_8))
                : safetyCodec.fromJson(clearJson);
            assertNotSame(getField(cleared, "initPreList"), getField(cleared, "preList"));
            assertEquals(List.of(), getField(cleared, "preList"));
            assertEquals(Set.of(), getField(cleared, "preSet"));
            assertEquals(Map.of(), getField(cleared, "preMap"));
            assertEquals(List.of(), getField(cleared, "preInts"));
        }

        // Getter/setter POJO evaluates getters cleanly once and preserves identity
        JsonCodec<Object> accessorCodec = bundle.jsonCodec("demo.AccessorReusePojoJsonCodec");
        String accJson = "{\"tags\":[\"x\"],\"scores\":{\"k\":7},\"nums\":[1,2]}";
        for (boolean utf8 : new boolean[]{false, true}) {
            Object d = utf8
                ? accessorCodec.fromBytes(accJson.getBytes(StandardCharsets.UTF_8))
                : accessorCodec.fromJson(accJson);
            assertSame(getField(d, "initTags"), getField(d, "tags"));
            assertSame(getField(d, "initScores"), getField(d, "scores"));
            assertSame(getField(d, "initNums"), getField(d, "nums"));
            assertEquals(List.of("x"), getField(d, "tags"));
            assertEquals(Map.of("k", 7), getField(d, "scores"));
            assertEquals(List.of(1, 2), getField(d, "nums"));
            // 1 call during decode + 1 call during final null-check loop = 2 max (never repeated per check)
            assertEquals(2, getField(d, "getNumsCalls"));
            assertEquals(1, getField(d, "setNumsCalls"));
        }

        // Split POJO (> 80 fields) also reuses empty collections cleanly
        JsonCodec<Object> splitCodec = bundle.jsonCodec("demo.SplitReusePojoJsonCodec");
        String splitJson = "{\"tags\":[\"a\"],\"labels\":[\"b\"],\"scores\":{\"k\":1},\"nums\":[42],\"s85\":85}";
        for (boolean utf8 : new boolean[]{false, true}) {
            Object d = utf8
                ? splitCodec.fromBytes(splitJson.getBytes(StandardCharsets.UTF_8))
                : splitCodec.fromJson(splitJson);
            assertSame(getField(d, "initTags"), getField(d, "tags"));
            assertSame(getField(d, "initLabels"), getField(d, "labels"));
            assertSame(getField(d, "initScores"), getField(d, "scores"));
            assertSame(getField(d, "initNums"), getField(d, "nums"));
            assertEquals(List.of("a"), getField(d, "tags"));
            assertEquals(Set.of("b"), getField(d, "labels"));
            assertEquals(Map.of("k", 1), getField(d, "scores"));
            assertEquals(List.of(42), getField(d, "nums"));
            assertEquals(85, getField(d, "s85"));
        }
    }

    @Test
    void primitiveListBatchReadAcrossAllSevenOpsPojoAndImmutable() throws Exception {
        LoadedBundle bundle = compileAndLoad(
            STRICT_UNCHECKED,
            src("demo.PrimPojo", """
                package demo;
                import io.github.rawvoid.protovia.ProtoType;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.collect.BooleanArrayList;
                import io.github.rawvoid.protovia.collect.DoubleArrayList;
                import io.github.rawvoid.protovia.collect.FloatArrayList;
                import io.github.rawvoid.protovia.collect.IntArrayList;
                import io.github.rawvoid.protovia.collect.LongArrayList;
                import java.util.Collection;
                import java.util.List;
                @ProtoMessage
                public class PrimPojo {
                  @ProtoField(number = 1) public List<Integer> int32s;
                  @ProtoField(number = 2, type = ProtoType.UINT32) public IntArrayList uint32s;
                  @ProtoField(number = 3) public List<Long> int64s;
                  @ProtoField(number = 4, type = ProtoType.UINT64) public LongArrayList uint64s;
                  @ProtoField(number = 5) public FloatArrayList floats;
                  @ProtoField(number = 6) public Collection<Double> doubles;
                  @ProtoField(number = 7) public BooleanArrayList bools;
                  @ProtoField(number = 8) public int[] intArr;
                  @ProtoField(number = 9, type = ProtoType.FIXED64) public long[] uint64Arr;
                  @ProtoField(number = 10) public float[] floatArr;
                  @ProtoField(number = 11) public double[] doubleArr;
                  @ProtoField(number = 12) public boolean[] boolArr;
                }
                """),
            src("demo.PrimRecord", """
                package demo;
                import io.github.rawvoid.protovia.ProtoType;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.collect.BooleanArrayList;
                import io.github.rawvoid.protovia.collect.DoubleArrayList;
                import io.github.rawvoid.protovia.collect.FloatArrayList;
                import io.github.rawvoid.protovia.collect.IntArrayList;
                import io.github.rawvoid.protovia.collect.LongArrayList;
                import java.util.List;
                @ProtoMessage
                public record PrimRecord(
                    @ProtoField(number = 1) List<Integer> int32s,
                    @ProtoField(number = 2, type = ProtoType.UINT32) IntArrayList uint32s,
                    @ProtoField(number = 3) List<Long> int64s,
                    @ProtoField(number = 4, type = ProtoType.UINT64) LongArrayList uint64s,
                    @ProtoField(number = 5) FloatArrayList floats,
                    @ProtoField(number = 6) DoubleArrayList doubles,
                    @ProtoField(number = 7) BooleanArrayList bools,
                    @ProtoField(number = 8) int[] intArr) {}
                """));

        for (String fqcn : List.of("demo.PrimPojoJsonCodec", "demo.PrimRecordJsonCodec")) {
            String src = bundle.generatedSource(fqcn);
            assertTrue(src.contains("JsonSpi.readInt32List("), fqcn);
            assertTrue(src.contains("JsonSpi.readUInt32List("), fqcn);
            assertTrue(src.contains("JsonSpi.readInt64List("), fqcn);
            assertTrue(src.contains("JsonSpi.readUInt64List("), fqcn);
            assertTrue(src.contains("JsonSpi.readFloatList("), fqcn);
            assertTrue(src.contains("JsonSpi.readDoubleList("), fqcn);
            assertTrue(src.contains("JsonSpi.readBoolList("), fqcn);
            assertFalse(src.contains("_readRepeated_"), fqcn + " should not emit wrapper helpers for batch primitive lists");
        }

        String pojoJson = """
            {"int32s":[-2147483648,"0",42,"2147483647"],\
            "uint32s":[0,"4294967295",2147483648],\
            "int64s":["-9223372036854775808",0,"9223372036854775807",123456],\
            "uint64s":["0","18446744073709551615",9223372036854775807],\
            "floats":[-0.0,"1.5","NaN","Infinity","-Infinity",3.25e2],\
            "doubles":[-0.0,"2.75","NaN","Infinity","-Infinity",1.25e-3],\
            "bools":[true,false,true],\
            "intArr":[-1,0,1],\
            "uint64Arr":["18446744073709551615","42"],\
            "floatArr":["NaN",1.25],\
            "doubleArr":["-Infinity",4.5],\
            "boolArr":[false,true]}""";

        JsonCodec<Object> pojoCodec = bundle.jsonCodec("demo.PrimPojoJsonCodec");
        for (boolean utf8 : new boolean[]{false, true}) {
            Object d = utf8
                ? pojoCodec.fromBytes(pojoJson.getBytes(StandardCharsets.UTF_8))
                : pojoCodec.fromJson(pojoJson);
            assertEquals(List.of(Integer.MIN_VALUE, 0, 42, Integer.MAX_VALUE), getField(d, "int32s"));
            assertEquals(List.of(0, -1, Integer.MIN_VALUE), getField(d, "uint32s"));
            assertEquals(List.of(Long.MIN_VALUE, 0L, Long.MAX_VALUE, 123456L), getField(d, "int64s"));
            assertEquals(List.of(0L, -1L, Long.MAX_VALUE), getField(d, "uint64s"));

            FloatArrayList fl = (FloatArrayList) getField(d, "floats");
            assertEquals(6, fl.size());
            assertEquals(Float.floatToRawIntBits(-0.0f), Float.floatToRawIntBits(fl.getFloat(0)));
            assertEquals(1.5f, fl.getFloat(1));
            assertTrue(Float.isNaN(fl.getFloat(2)));
            assertEquals(Float.POSITIVE_INFINITY, fl.getFloat(3));
            assertEquals(Float.NEGATIVE_INFINITY, fl.getFloat(4));
            assertEquals(325.0f, fl.getFloat(5));

            DoubleArrayList dl = (DoubleArrayList) getField(d, "doubles");
            assertEquals(6, dl.size());
            assertEquals(Double.doubleToRawLongBits(-0.0d), Double.doubleToRawLongBits(dl.getDouble(0)));
            assertEquals(2.75d, dl.getDouble(1));
            assertTrue(Double.isNaN(dl.getDouble(2)));
            assertEquals(Double.POSITIVE_INFINITY, dl.getDouble(3));
            assertEquals(Double.NEGATIVE_INFINITY, dl.getDouble(4));
            assertEquals(1.25e-3d, dl.getDouble(5));

            assertEquals(List.of(true, false, true), getField(d, "bools"));
            assertArrayEquals(new int[]{-1, 0, 1}, (int[]) getField(d, "intArr"));
            assertArrayEquals(new long[]{-1L, 42L}, (long[]) getField(d, "uint64Arr"));
            float[] farr = (float[]) getField(d, "floatArr");
            assertTrue(Float.isNaN(farr[0]));
            assertEquals(1.25f, farr[1]);
            assertArrayEquals(new double[]{Double.NEGATIVE_INFINITY, 4.5d}, (double[]) getField(d, "doubleArr"));
            assertArrayEquals(new boolean[]{false, true}, (boolean[]) getField(d, "boolArr"));

            // Empty & null handling + rejecting null elements inside array
            Object emptyNull = utf8
                ? pojoCodec.fromBytes("{\"int32s\":[],\"uint32s\":null,\"bools\":[]}".getBytes(StandardCharsets.UTF_8))
                : pojoCodec.fromJson("{\"int32s\":[],\"uint32s\":null,\"bools\":[]}");
            assertEquals(List.of(), getField(emptyNull, "int32s"));
            assertEquals(List.of(), getField(emptyNull, "uint32s"));
            assertEquals(List.of(), getField(emptyNull, "bools"));

            assertProtoError(ProtoException.Kind.DECODE_ERROR, () -> {
                String bad = "{\"int32s\":[1,null,3]}";
                if (utf8) {
                    pojoCodec.fromBytes(bad.getBytes(StandardCharsets.UTF_8));
                } else {
                    pojoCodec.fromJson(bad);
                }
            });
        }

        // Immutable record round-trip (speculative + out-of-order fallback + nulls)
        JsonCodec<Object> recCodec = bundle.jsonCodec("demo.PrimRecordJsonCodec");
        String recCanon = """
            {"int32s":[-5,"10"],"uint32s":["4294967295"],"int64s":["-100",200],\
            "uint64s":["18446744073709551615"],"floats":["NaN",2.5],\
            "doubles":["Infinity",-3.5],"bools":[false,true],"intArr":[7,8]}""";
        String recRev = """
            {"intArr":[7,8],"bools":[false,true],"doubles":["Infinity",-3.5],\
            "floats":["NaN",2.5],"uint64s":["18446744073709551615"],\
            "int64s":["-100",200],"uint32s":["4294967295"],"int32s":[-5,"10"]}""";
        for (String json : List.of(recCanon, recRev)) {
            for (boolean utf8 : new boolean[]{false, true}) {
                Object r = utf8
                    ? recCodec.fromBytes(json.getBytes(StandardCharsets.UTF_8))
                    : recCodec.fromJson(json);
                assertEquals(List.of(-5, 10), invoke(r, "int32s"));
                assertEquals(List.of(-1), invoke(r, "uint32s"));
                assertEquals(List.of(-100L, 200L), invoke(r, "int64s"));
                assertEquals(List.of(-1L), invoke(r, "uint64s"));
                FloatArrayList fl = (FloatArrayList) invoke(r, "floats");
                assertTrue(Float.isNaN(fl.getFloat(0)));
                assertEquals(2.5f, fl.getFloat(1));
                DoubleArrayList dl = (DoubleArrayList) invoke(r, "doubles");
                assertEquals(Double.POSITIVE_INFINITY, dl.getDouble(0));
                assertEquals(-3.5d, dl.getDouble(1));
                assertEquals(List.of(false, true), invoke(r, "bools"));
                assertArrayEquals(new int[]{7, 8}, (int[]) invoke(r, "intArr"));
            }
        }
    }

    @Test
    void localsSpecMaxSlots64AdversarialShapesStayBelowHugeMethodLimit() throws Exception {
        StringBuilder optMsgBuilder = new StringBuilder();
        optMsgBuilder.append("package demo;\n")
            .append("import io.github.rawvoid.protovia.annotation.*;\n")
            .append("import java.util.Optional;\n")
            .append("@ProtoMessage @ProtoBuilder public final class OptChild64Builder {\n");
        for (int i = 1; i <= 64; i++) {
            optMsgBuilder.append("  @ProtoField(number = ").append(i)
                .append(") private final Optional<Child> f").append(i).append(";\n")
                .append("  public Optional<Child> getF").append(i).append("() { return f").append(i).append("; }\n");
        }
        optMsgBuilder.append("  private OptChild64Builder(Builder b) {\n");
        for (int i = 1; i <= 64; i++) {
            optMsgBuilder.append("    this.f").append(i).append(" = b.f").append(i).append(";\n");
        }
        optMsgBuilder.append("  }\n  public static Builder builder() { return new Builder(); }\n")
            .append("  public static final class Builder {\n");
        for (int i = 1; i <= 64; i++) {
            optMsgBuilder.append("    private Optional<Child> f").append(i).append(";\n")
                .append("    public Builder f").append(i).append("(Optional<Child> v) { this.f").append(i).append(" = v; return this; }\n");
        }
        optMsgBuilder.append("    public OptChild64Builder build() { return new OptChild64Builder(this); }\n  }\n}\n");

        StringBuilder scalarRec64 = new StringBuilder();
        scalarRec64.append("package demo;\n")
            .append("import io.github.rawvoid.protovia.annotation.*;\n")
            .append("@ProtoMessage public record ScalarRec64(\n");
        for (int i = 1; i <= 64; i++) {
            scalarRec64.append("  @ProtoField(number = ").append(i).append(") int f").append(i)
                .append(i < 64 ? ",\n" : ") {}\n");
        }

        StringBuilder perm = new StringBuilder();
        List<JavaFileObject> sources = new java.util.ArrayList<>();
        sources.add(src("demo.Child", """
            package demo;
            import io.github.rawvoid.protovia.annotation.*;
            @ProtoMessage public class Child { @ProtoField(number = 1) public int x; }
            """));
        for (int i = 1; i <= 32; i++) {
            if (i > 1) {
                perm.append(", ");
            }
            perm.append("E").append(i);
            sources.add(src("demo.E" + i, "package demo; public record E" + i + "() implements EmptyChoice {}"));
        }
        sources.add(src("demo.EmptyChoice", "package demo; public sealed interface EmptyChoice permits " + perm + " {}"));
        StringBuilder emptyOneofRec = new StringBuilder();
        emptyOneofRec.append("package demo;\n")
            .append("import io.github.rawvoid.protovia.annotation.*;\n")
            .append("@ProtoMessage public record EmptyOneof32Record(\n");
        for (int i = 1; i <= 16; i++) {
            emptyOneofRec.append("  @ProtoOneof({@ProtoOneof.Case(number = ").append(i * 2 - 1)
                .append(", of = E").append(i * 2 - 1).append(".class), @ProtoOneof.Case(number = ").append(i * 2)
                .append(", of = E").append(i * 2).append(".class)}) EmptyChoice c").append(i)
                .append(i < 16 ? ",\n" : ") {}\n");
        }
        sources.add(src("demo.OptChild64Builder", optMsgBuilder.toString()));
        sources.add(src("demo.ScalarRec64", scalarRec64.toString()));
        sources.add(src("demo.EmptyOneof32Record", emptyOneofRec.toString()));

        LoadedBundle bundle = compileAndLoad(STRICT_UNCHECKED, sources.toArray(JavaFileObject[]::new));

        for (String name : List.of("OptChild64Builder", "ScalarRec64", "EmptyOneof32Record")) {
            String src = bundle.generatedSource("demo." + name + "JsonCodec");
            assertTrue(src.contains("JsonSpi.tryMatchFieldUtf8("), name + " should stay speculative (UTF-8) at 64-unit cap");
            assertTrue(src.contains("JsonSpi.tryMatchFieldStr("), name + " should stay speculative (Str) at 64-unit cap");
            assertAllMethodsUnderLimit(bundle.compilation(), "demo/" + name + "JsonCodec.class");
        }

        // Verify 64-slot record decodes bit 0 and bit 63 and rejects trailing duplicates on both
        JsonCodec<Object> rec64 = bundle.jsonCodec("demo.ScalarRec64JsonCodec");
        StringBuilder all64 = new StringBuilder("{");
        for (int i = 1; i <= 64; i++) {
            if (i > 1) {
                all64.append(',');
            }
            all64.append("\"f").append(i).append("\":").append(i);
        }
        String ok = all64 + "}";
        String dupLast = all64 + ",\"f64\":999}";
        String dupFirst = all64 + ",\"f1\":999}";
        for (boolean utf8 : new boolean[]{false, true}) {
            Object d = utf8 ? rec64.fromBytes(ok.getBytes(StandardCharsets.UTF_8)) : rec64.fromJson(ok);
            assertEquals(1, invoke(d, "f1"));
            assertEquals(64, invoke(d, "f64"));
            assertProtoError(ProtoException.Kind.DECODE_ERROR, () -> {
                if (utf8) {
                    rec64.fromBytes(dupLast.getBytes(StandardCharsets.UTF_8));
                } else {
                    rec64.fromJson(dupLast);
                }
            });
            assertProtoError(ProtoException.Kind.DECODE_ERROR, () -> {
                if (utf8) {
                    rec64.fromBytes(dupFirst.getBytes(StandardCharsets.UTF_8));
                } else {
                    rec64.fromJson(dupFirst);
                }
            });
        }
    }

    // ---- Test helpers ----

    private static void assertOneofDecoded(
        String model, Object msg, int head, String middle, boolean tail, Object choiceA, Object choiceB)
        throws Exception {
        if ("OneofPojo".equals(model)) {
            assertEquals(head, getField(msg, "head"), model);
            assertEquals(middle, getField(msg, "middle"), model);
            assertEquals(tail, getField(msg, "tail"), model);
            assertEquals(choiceA, getField(msg, "choiceA"), model);
            assertEquals(choiceB, getField(msg, "choiceB"), model);
        } else if ("OneofRecord".equals(model)) {
            assertEquals(head, invoke(msg, "head"), model);
            assertEquals(middle, invoke(msg, "middle"), model);
            assertEquals(tail, invoke(msg, "tail"), model);
            assertEquals(choiceA, invoke(msg, "choiceA"), model);
            assertEquals(choiceB, invoke(msg, "choiceB"), model);
        } else {
            assertEquals(head, invoke(msg, "getHead"), model);
            assertEquals(middle, invoke(msg, "getMiddle"), model);
            assertEquals(tail, invoke(msg, "isTail"), model);
            assertEquals(choiceA, invoke(msg, "getChoiceA"), model);
            assertEquals(choiceB, invoke(msg, "getChoiceB"), model);
        }
    }

    private static JavaFileObject src(String fqcn, String source) {
        return JavaFileObjects.forSourceString(fqcn, source);
    }

    private static LoadedBundle compileAndLoad(List<String> options, JavaFileObject... files) throws IOException {
        Compilation compilation = javac()
            .withOptions(options)
            .withProcessors(new ProtoviaProcessor())
            .compile(files);
        assertThat(compilation).succeededWithoutWarnings();

        Map<String, byte[]> classBytes = new LinkedHashMap<>();
        for (JavaFileObject file : compilation.generatedFiles()) {
            if (file.getKind() != JavaFileObject.Kind.CLASS) {
                continue;
            }
            String path = file.toUri().getPath();
            String marker = "/" + StandardLocation.CLASS_OUTPUT.getName() + "/";
            int idx = path.indexOf(marker);
            String rel = idx >= 0 ? path.substring(idx + marker.length()) : path;
            if (rel.startsWith("/")) {
                rel = rel.substring(1);
            }
            if (!rel.endsWith(".class")) {
                continue;
            }
            String binaryName = rel.substring(0, rel.length() - ".class".length()).replace('/', '.');
            try (InputStream in = file.openInputStream()) {
                classBytes.put(binaryName, in.readAllBytes());
            }
        }
        ClassLoader loader = new ByteArrayClassLoader(JsonReadOptimizationTest.class.getClassLoader(), classBytes);
        return new LoadedBundle(loader, compilation);
    }

    private static final class ByteArrayClassLoader extends ClassLoader {
        private final Map<String, byte[]> classBytes;

        ByteArrayClassLoader(ClassLoader parent, Map<String, byte[]> classBytes) {
            super(parent);
            this.classBytes = classBytes;
        }

        @Override
        protected Class<?> findClass(String name) throws ClassNotFoundException {
            byte[] bytes = classBytes.get(name);
            if (bytes == null) {
                throw new ClassNotFoundException(name);
            }
            return defineClass(name, bytes, 0, bytes.length);
        }
    }

    private record LoadedBundle(ClassLoader loader, Compilation compilation) {

        Class<?> loadClass(String fqcn) throws ClassNotFoundException {
            return loader.loadClass(fqcn);
        }

        @SuppressWarnings("unchecked")
        JsonCodec<Object> jsonCodec(String fqcn) throws Exception {
            Field instance = loadClass(fqcn).getField("INSTANCE");
            return (JsonCodec<Object>) instance.get(null);
        }

        @SuppressWarnings("unchecked")
        ProtoCodec<Object> protoCodec(String fqcn) throws Exception {
            Field instance = loadClass(fqcn).getField("INSTANCE");
            return (ProtoCodec<Object>) instance.get(null);
        }

        Object newInstance(String fqcn) throws Exception {
            Constructor<?> ctor = loadClass(fqcn).getDeclaredConstructor();
            ctor.setAccessible(true);
            return ctor.newInstance();
        }

        Object newRecord(String fqcn, Class<?>[] paramTypes, Object... args) throws Exception {
            Constructor<?> ctor = loadClass(fqcn).getDeclaredConstructor(paramTypes);
            ctor.setAccessible(true);
            return ctor.newInstance(args);
        }

        Object enumConstant(String fqcn, String name) throws Exception {
            for (Object c : loadClass(fqcn).getEnumConstants()) {
                if (((Enum<?>) c).name().equals(name)) {
                    return c;
                }
            }
            throw new IllegalArgumentException("no enum constant " + name + " in " + fqcn);
        }

        String generatedSource(String fqcn) throws IOException {
            return compilation.generatedSourceFile(fqcn).orElseThrow().getCharContent(false).toString();
        }
    }

    private static Object getField(Object target, String name) throws Exception {
        Field f = target.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(target);
    }

    private static void setField(Object target, String name, Object value) throws Exception {
        Field f = target.getClass().getDeclaredField(name);
        f.setAccessible(true);
        f.set(target, value);
    }

    private static Object invoke(Object target, String methodName) throws Exception {
        Method m = target.getClass().getDeclaredMethod(methodName);
        m.setAccessible(true);
        return m.invoke(target);
    }

    private static Map<String, Integer> methodCodeLengths(Compilation compilation, String classPath) throws IOException {
        JavaFileObject classFile = compilation.generatedFile(StandardLocation.CLASS_OUTPUT, classPath)
            .orElseThrow(() -> new AssertionError("missing generated class file: " + classPath));
        byte[] bytes;
        try (InputStream in = classFile.openInputStream()) {
            bytes = in.readAllBytes();
        }
        Map<String, Integer> codeLengths = parseMethodCodeLengths(bytes);
        assertFalse(codeLengths.isEmpty(), "expected methods in " + classPath);
        return codeLengths;
    }

    private static int singleMethodCodeLength(Map<String, Integer> codeLengths, String methodName) {
        String prefix = methodName + "(";
        Integer found = null;
        for (Map.Entry<String, Integer> entry : codeLengths.entrySet()) {
            if (entry.getKey().startsWith(prefix)) {
                assertNull(found, "expected single method matching " + prefix + " in " + codeLengths.keySet());
                found = entry.getValue();
            }
        }
        assertTrue(found != null, "missing method " + prefix + " in " + codeLengths.keySet());
        return found;
    }

    private static void assertAllMethodsUnderLimit(Compilation compilation, String classPath) throws IOException {
        Map<String, Integer> codeLengths = methodCodeLengths(compilation, classPath);
        for (Map.Entry<String, Integer> entry : codeLengths.entrySet()) {
            assertTrue(entry.getValue() < HOTSPOT_HUGE_METHOD_LIMIT,
                () -> classPath + "#" + entry.getKey() + " bytecode length "
                    + entry.getValue() + " >= " + HOTSPOT_HUGE_METHOD_LIMIT);
        }
    }

    private static Map<String, Integer> parseMethodCodeLengths(byte[] classBytes) throws IOException {
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(classBytes));
        if (in.readInt() != 0xCAFEBABE) {
            throw new IllegalArgumentException("not a class file");
        }
        in.readUnsignedShort();
        in.readUnsignedShort();
        int cpCount = in.readUnsignedShort();
        String[] utf8 = new String[cpCount];
        for (int i = 1; i < cpCount; i++) {
            int tag = in.readUnsignedByte();
            switch (tag) {
                case 1 -> {
                    int len = in.readUnsignedShort();
                    utf8[i] = new String(in.readNBytes(len), StandardCharsets.UTF_8);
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
        in.skipNBytes(6);
        in.skipNBytes(in.readUnsignedShort() * 2L);
        int fieldsCount = in.readUnsignedShort();
        for (int i = 0; i < fieldsCount; i++) {
            in.skipNBytes(6);
            skipAttributes(in);
        }
        Map<String, Integer> lengths = new LinkedHashMap<>();
        int methodsCount = in.readUnsignedShort();
        for (int i = 0; i < methodsCount; i++) {
            in.readUnsignedShort();
            int nameIdx = in.readUnsignedShort();
            int descIdx = in.readUnsignedShort();
            int attrCount = in.readUnsignedShort();
            for (int a = 0; a < attrCount; a++) {
                int attrNameIdx = in.readUnsignedShort();
                long attrLen = Integer.toUnsignedLong(in.readInt());
                if ("Code".equals(utf8[attrNameIdx])) {
                    in.readUnsignedShort();
                    in.readUnsignedShort();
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
            in.readUnsignedShort();
            in.skipNBytes(Integer.toUnsignedLong(in.readInt()));
        }
    }

    private static void assertProtoError(ProtoException.Kind expected, Runnable action) {
        ProtoException ex = assertThrows(ProtoException.class, action::run);
        assertEquals(expected, ex.kind(),
            () -> "expected " + expected + " but got " + ex.kind() + ": " + ex.getMessage());
    }

    @Test
    void nonAsciiEscapedJsonFieldAndUtf16CrossCoderMatching() throws Exception {
        LoadedBundle bundle = compileAndLoad(
            STRICT_UNCHECKED,
            src("demo.ItemStatus", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoEnum;
                import io.github.rawvoid.protovia.annotation.ProtoEnumValue;
                @ProtoEnum
                public enum ItemStatus {
                  @ProtoEnumValue(0) UNKNOWN,
                  @ProtoEnumValue(1) ACTIVE,
                  @ProtoEnumValue(2) PAUSED
                }
                """),
            src("demo.SpecialKeyPojo", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.json.annotation.JsonField;
                @ProtoMessage
                public class SpecialKeyPojo {
                  @ProtoField(number = 1, name = "full_name") @JsonField(name = "姓名") public String fullName;
                  @ProtoField(number = 2, name = "quoted_key") @JsonField(name = "a\\"b") public String quotedKey;
                  @ProtoField(number = 3, name = "slash_key") @JsonField(name = "a\\\\b") public String slashKey;
                  @ProtoField(number = 4) public String note;
                  @ProtoField(number = 5) public ItemStatus status;
                  @ProtoField(number = 6) public int foo;
                }
                """),
            src("demo.SpecialKeyRecord", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.json.annotation.JsonField;
                @ProtoMessage
                public record SpecialKeyRecord(
                    @ProtoField(number = 1, name = "full_name") @JsonField(name = "姓名") String fullName,
                    @ProtoField(number = 2, name = "quoted_key") @JsonField(name = "a\\"b") String quotedKey,
                    @ProtoField(number = 3, name = "slash_key") @JsonField(name = "a\\\\b") String slashKey,
                    @ProtoField(number = 4) String note,
                    @ProtoField(number = 5) ItemStatus status,
                    @ProtoField(number = 6) int foo) {}
                """));

        Object statusActive = bundle.enumConstant("demo.ItemStatus", "ACTIVE");
        Object statusPaused = bundle.enumConstant("demo.ItemStatus", "PAUSED");

        for (String model : List.of("SpecialKeyPojo", "SpecialKeyRecord")) {
            String codecFqcn = "demo." + model + "JsonCodec";
            String genSrc = bundle.generatedSource(codecFqcn);

            // Mode-specialized tryMatchField + fieldNameEqualsUtf8/fieldNameEqualsStr + _matchFieldUtf8/_matchFieldStr + UTF-8/Str enum matching,
            // with zero additional static String fields.
            assertTrue(genSrc.contains("JsonSpi.tryMatchFieldUtf8(reader, KEY_1_JSON)"), genSrc);
            assertTrue(genSrc.contains("JsonSpi.tryMatchFieldUtf8(reader, KEY_2_JSON)"), genSrc);
            assertTrue(genSrc.contains("JsonSpi.tryMatchFieldUtf8(reader, KEY_3_JSON)"), genSrc);
            assertTrue(genSrc.contains("JsonSpi.tryMatchFieldStr(reader, \"\\\"姓名\\\":\")"), genSrc);
            assertTrue(genSrc.contains("JsonSpi.tryMatchFieldStr(reader, \"\\\"a\\\\\\\"b\\\":\")"), genSrc);
            assertTrue(genSrc.contains("JsonSpi.tryMatchFieldStr(reader, \"\\\"a\\\\\\\\b\\\":\")"), genSrc);
            assertTrue(genSrc.contains("JsonSpi.fieldNameEqualsUtf8(reader, NAME_1_JSON)"), genSrc);
            assertTrue(genSrc.contains("JsonSpi.fieldNameEqualsUtf8(reader, NAME_2_JSON)"), genSrc);
            assertTrue(genSrc.contains("JsonSpi.fieldNameEqualsUtf8(reader, NAME_3_JSON)"), genSrc);
            assertTrue(genSrc.contains("JsonSpi.fieldNameEqualsStr(reader, NAME_1_JSON, \"姓名\")"), genSrc);
            assertTrue(genSrc.contains("JsonSpi.fieldNameEqualsStr(reader, NAME_2_JSON, \"a\\\"b\")"), genSrc);
            assertTrue(genSrc.contains("JsonSpi.fieldNameEqualsStr(reader, NAME_3_JSON, \"a\\\\b\")"), genSrc);
            assertTrue(genSrc.contains("_matchFieldUtf8("), genSrc);
            assertTrue(genSrc.contains("_matchFieldStr("), genSrc);
            assertTrue(genSrc.contains("JsonSpi.stringSliceEqualsQuoted(reader, ENUM_demo_ItemStatus_ACTIVE)"), genSrc);
            assertTrue(genSrc.contains("JsonSpi.stringSliceEquals(reader, ENUM_demo_ItemStatus_ACTIVE, \"ITEM_STATUS_ACTIVE\")"), genSrc);
            assertFalse(genSrc.contains("private static final String "),
                model + " must not declare additional static String fields:\n" + genSrc);

            JsonCodec<Object> codec = bundle.jsonCodec(codecFqcn);
            for (boolean utf8 : new boolean[]{false, true}) {
                Function<String, Object> dec = j -> utf8
                    ? codec.fromBytes(j.getBytes(StandardCharsets.UTF_8))
                    : codec.fromJson(j);

                // 1. Canonical in-order compact JSON (speculative path + UTF-16 CJK payload + Latin-1 field/enum names)
                Object inOrder = dec.apply(
                    "{\"姓名\":\"张三\",\"a\\\"b\":\"val-quote\",\"a\\\\b\":\"val-slash\","
                        + "\"note\":\"中文🚀日本語\",\"status\":\"ITEM_STATUS_ACTIVE\",\"foo\":99}");
                assertSpecialKeyDecoded(model, inOrder, "张三", "val-quote", "val-slash", "中文🚀日本語", statusActive, 99);

                // 2. Out-of-order JSON (fallback _matchField + fieldNameEquals + stringSliceEquals)
                Object outOfOrder = dec.apply(
                    "{\"foo\":42,\"status\":\"ITEM_STATUS_PAUSED\",\"note\":\"日本語テスト\","
                        + "\"a\\\\b\":\"bs-2\",\"a\\\"b\":\"q-2\",\"姓名\":\"李四\"}");
                assertSpecialKeyDecoded(model, outOfOrder, "李四", "q-2", "bs-2", "日本語テスト", statusPaused, 42);

                // 3. Space before colon on both non-ASCII and ASCII keys triggers MATCH_EXIT -> fallback succeeds
                Object spacedColon = dec.apply(
                    "{\"姓名\" : \"王五\",\"a\\\"b\":\"q-3\",\"a\\\\b\":\"bs-3\","
                        + "\"note\":\"中文\",\"status\":\"ITEM_STATUS_ACTIVE\",\"foo\" : 7}");
                assertSpecialKeyDecoded(model, spacedColon, "王五", "q-3", "bs-3", "中文", statusActive, 7);

                // 4. Unicode-escaped keys trigger MATCH_EXIT -> fallback unescapes and matches
                Object escapedKeys = dec.apply(
                    "{\"\\u59d3\\u540d\":\"赵六\",\"a\\u0022b\":\"q-4\",\"a\\u005cb\":\"bs-4\","
                        + "\"note\":\"中文\",\"status\":\"ITEM_STATUS_PAUSED\",\"\\u0066oo\":12}");
                assertSpecialKeyDecoded(model, escapedKeys, "赵六", "q-4", "bs-4", "中文", statusPaused, 12);

                // 5. Proto-name fallback alongside UTF-16 payload
                Object protoNames = dec.apply(
                    "{\"full_name\":\"proto-n\",\"quoted_key\":\"proto-q\",\"slash_key\":\"proto-s\","
                        + "\"note\":\"中文\",\"status\":\"ITEM_STATUS_ACTIVE\",\"foo\":5}");
                assertSpecialKeyDecoded(model, protoNames, "proto-n", "proto-q", "proto-s", "中文", statusActive, 5);
            }
        }
    }

    private static void assertSpecialKeyDecoded(
        String model,
        Object decoded,
        String expectedFullName,
        String expectedQuotedKey,
        String expectedSlashKey,
        String expectedNote,
        Object expectedStatus,
        int expectedFoo) throws Exception {
        if ("SpecialKeyPojo".equals(model)) {
            assertEquals(expectedFullName, decoded.getClass().getField("fullName").get(decoded));
            assertEquals(expectedQuotedKey, decoded.getClass().getField("quotedKey").get(decoded));
            assertEquals(expectedSlashKey, decoded.getClass().getField("slashKey").get(decoded));
            assertEquals(expectedNote, decoded.getClass().getField("note").get(decoded));
            assertEquals(expectedStatus, decoded.getClass().getField("status").get(decoded));
            assertEquals(expectedFoo, decoded.getClass().getField("foo").get(decoded));
        } else {
            assertEquals(expectedFullName, decoded.getClass().getMethod("fullName").invoke(decoded));
            assertEquals(expectedQuotedKey, decoded.getClass().getMethod("quotedKey").invoke(decoded));
            assertEquals(expectedSlashKey, decoded.getClass().getMethod("slashKey").invoke(decoded));
            assertEquals(expectedNote, decoded.getClass().getMethod("note").invoke(decoded));
            assertEquals(expectedStatus, decoded.getClass().getMethod("status").invoke(decoded));
            assertEquals(expectedFoo, decoded.getClass().getMethod("foo").invoke(decoded));
        }
    }

    @Test
    void widePojoSlotOutlineThresholdAndFallbackCollectionReuse() throws Exception {
        StringBuilder pojo24 = new StringBuilder();
        pojo24.append("package demo;\n")
            .append("import io.github.rawvoid.protovia.annotation.*;\n")
            .append("import java.util.*;\n")
            .append("@ProtoMessage\npublic class Slots24Pojo {\n")
            .append("  @ProtoField(number = 1) public String label;\n")
            .append("  @ProtoField(number = 2) public Tier tier;\n")
            .append("  @ProtoField(number = 3) public List<String> tags = new ArrayList<>();\n")
            .append("  @ProtoField(number = 4) public Map<String, Integer> scores = new LinkedHashMap<>();\n");
        for (int i = 5; i <= 24; i++) {
            pojo24.append("  @ProtoField(number = ").append(i).append(") public int f").append(i).append(";\n");
        }
        pojo24.append("}\n");

        StringBuilder pojo25 = new StringBuilder();
        pojo25.append("package demo;\n")
            .append("import io.github.rawvoid.protovia.annotation.*;\n")
            .append("import io.github.rawvoid.protovia.collect.IntArrayList;\n")
            .append("import java.util.*;\n")
            .append("@ProtoMessage\npublic class Slots25Pojo {\n")
            .append("  @ProtoField(number = 1) public String label;\n")
            .append("  @ProtoField(number = 2) public Tier tier;\n")
            .append("  @ProtoField(number = 3) public List<String> tags = new ArrayList<>();\n")
            .append("  @ProtoField(number = 4) public Map<String, Integer> scores = new LinkedHashMap<>();\n")
            .append("  @ProtoField(number = 5) public List<Integer> nums = new IntArrayList();\n")
            .append("  @ProtoField(number = 6) public List<String> subTags = new TrackedArrayList<>();\n")
            .append("  @ProtoField(number = 7) public Map<String, Integer> subScores = new TrackedLinkedHashMap<>();\n")
            .append("  public final List<String> initTags = tags;\n")
            .append("  public final Map<String, Integer> initScores = scores;\n")
            .append("  public final List<Integer> initNums = nums;\n")
            .append("  public final List<String> initSubTags = subTags;\n")
            .append("  public final Map<String, Integer> initSubScores = subScores;\n");
        for (int i = 8; i <= 25; i++) {
            pojo25.append("  @ProtoField(number = ").append(i).append(") public int f").append(i).append(";\n");
        }
        pojo25.append("}\n");

        StringBuilder minScalar25 = new StringBuilder();
        minScalar25.append("package demo;\n")
            .append("import io.github.rawvoid.protovia.annotation.*;\n")
            .append("@ProtoMessage\npublic class MinScalar25Pojo {\n");
        for (int i = 1; i <= 25; i++) {
            minScalar25.append("  @ProtoField(number = ").append(i).append(") public int f").append(i).append(";\n");
        }
        minScalar25.append("}\n");

        LoadedBundle bundle = compileAndLoad(
            STRICT_UNCHECKED,
            src("demo.Tier", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoEnum;
                import io.github.rawvoid.protovia.annotation.ProtoEnumValue;
                @ProtoEnum
                public enum Tier {
                  @ProtoEnumValue(0) UNKNOWN,
                  @ProtoEnumValue(1) GOLD,
                  @ProtoEnumValue(2) PLATINUM
                }
                """),
            src("demo.TrackedArrayList", """
                package demo;
                import java.util.ArrayList;
                public class TrackedArrayList<E> extends ArrayList<E> {
                  public boolean mutated;
                  @Override public boolean add(E e) { mutated = true; return super.add(e); }
                }
                """),
            src("demo.TrackedLinkedHashMap", """
                package demo;
                import java.util.LinkedHashMap;
                public class TrackedLinkedHashMap<K, V> extends LinkedHashMap<K, V> {
                  public boolean mutated;
                  @Override public V put(K k, V v) { mutated = true; return super.put(k, v); }
                }
                """),
            src("demo.Slots24Pojo", pojo24.toString()),
            src("demo.Slots25Pojo", pojo25.toString()),
            src("demo.MinScalar25Pojo", minScalar25.toString()));

        // Exact threshold: 24 slots keeps switch inline in _readFallback{Utf8,Str}; 25 slots outlines _readSlot{Utf8,Str}.
        String src24 = bundle.generatedSource("demo.Slots24PojoJsonCodec");
        assertTrue(src24.contains("_readFallbackUtf8("), src24);
        assertTrue(src24.contains("_readFallbackStr("), src24);
        assertFalse(src24.contains("_readSlot"), "24-slot POJO must not outline _readSlot:\n" + src24);
        assertFalse(src24.contains("_readChunk_0"), src24);

        for (String name : List.of("Slots25Pojo", "MinScalar25Pojo")) {
            String genSrc = bundle.generatedSource("demo." + name + "JsonCodec");
            String norm = genSrc.replaceAll("\\s+", " ");
            assertTrue(genSrc.contains("_readFallbackUtf8("), name + " must keep _readFallbackUtf8");
            assertTrue(genSrc.contains("_readFallbackStr("), name + " must keep _readFallbackStr");
            assertTrue(norm.contains("private static void _readSlotUtf8(JsonReader reader, int _slot, " + name + " msg)"),
                name + " must emit void _readSlotUtf8:\n" + genSrc);
            assertTrue(norm.contains("private static void _readSlotStr(JsonReader reader, int _slot, " + name + " msg)"),
                name + " must emit void _readSlotStr:\n" + genSrc);
            assertTrue(genSrc.contains("_readSlotUtf8(reader, _slot, msg);"), name + " must call _readSlotUtf8");
            assertTrue(genSrc.contains("_readSlotStr(reader, _slot, msg);"), name + " must call _readSlotStr");
            assertFalse(genSrc.contains("_readChunk_0"), name + " must not emit _readChunk_0");

            Map<String, Integer> lengths = methodCodeLengths(bundle.compilation(), "demo/" + name + "JsonCodec.class");
            for (String suffix : List.of("Utf8", "Str")) {
                int fallbackBytes = singleMethodCodeLength(lengths, "_readFallback" + suffix);
                int slotBytes = singleMethodCodeLength(lengths, "_readSlot" + suffix);
                assertTrue(fallbackBytes > 0 && fallbackBytes < 200,
                    name + "._readFallback" + suffix + " bytecode expected < 200 B, got " + fallbackBytes);
                assertTrue(slotBytes > 325 && slotBytes < HOTSPOT_HUGE_METHOD_LIMIT,
                    name + "._readSlot" + suffix + " bytecode expected in (325, 8000), got " + slotBytes);
            }
            assertAllMethodsUnderLimit(bundle.compilation(), "demo/" + name + "JsonCodec.class");
        }

        Object tierGold = bundle.enumConstant("demo.Tier", "GOLD");
        Object tierPlatinum = bundle.enumConstant("demo.Tier", "PLATINUM");

        // 24-slot POJO runtime check in reversed order (fallback without _readSlot).
        JsonCodec<Object> codec24 = bundle.jsonCodec("demo.Slots24PojoJsonCodec");
        String rev24 = "{\"f24\":24,\"f5\":5,\"scores\":{\"a\":1},\"tags\":[\"t1\"],\"tier\":\"TIER_GOLD\",\"label\":\"ok24\"}";
        for (boolean utf8 : new boolean[]{false, true}) {
            Object d = utf8 ? codec24.fromBytes(rev24.getBytes(StandardCharsets.UTF_8)) : codec24.fromJson(rev24);
            assertEquals("ok24", getField(d, "label"));
            assertEquals(tierGold, getField(d, "tier"));
            assertEquals(List.of("t1"), getField(d, "tags"));
            assertEquals(Map.of("a", 1), getField(d, "scores"));
            assertEquals(5, getField(d, "f5"));
            assertEquals(24, getField(d, "f24"));
        }

        // 25-slot POJO runtime check: canonical (_spec) AND reversed (_readFallback -> _readSlot),
        // including exact-class empty-collection reuse and custom-subclass non-mutation.
        JsonCodec<Object> codec25 = bundle.jsonCodec("demo.Slots25PojoJsonCodec");
        String canon25 = """
            {"label":"in-order","tier":"TIER_PLATINUM","tags":["a","b"],"scores":{"k":7},\
            "nums":[10,20],"subTags":["s1"],"subScores":{"sk":3},"f8":8,"f25":25}""";
        String rev25 = """
            {"f25":25,"f8":8,"subScores":{"sk":3},"subTags":["s1"],"nums":[10,20],\
            "scores":{"k":7},"tags":["a","b"],"tier":"TIER_PLATINUM","label":"in-order"}""";
        for (String json : List.of(canon25, rev25)) {
            for (boolean utf8 : new boolean[]{false, true}) {
                Object d = utf8 ? codec25.fromBytes(json.getBytes(StandardCharsets.UTF_8)) : codec25.fromJson(json);
                assertEquals("in-order", getField(d, "label"), json);
                assertEquals(tierPlatinum, getField(d, "tier"), json);
                assertEquals(List.of("a", "b"), getField(d, "tags"), json);
                assertEquals(Map.of("k", 7), getField(d, "scores"), json);
                assertEquals(List.of(10, 20), getField(d, "nums"), json);
                assertEquals(List.of("s1"), getField(d, "subTags"), json);
                assertEquals(Map.of("sk", 3), getField(d, "subScores"), json);
                assertEquals(8, getField(d, "f8"), json);
                assertEquals(25, getField(d, "f25"), json);

                assertSame(getField(d, "initTags"), getField(d, "tags"), "ArrayList reused: " + json);
                assertSame(getField(d, "initScores"), getField(d, "scores"), "LinkedHashMap reused: " + json);
                assertSame(getField(d, "initNums"), getField(d, "nums"), "IntArrayList reused: " + json);

                Object initSubTags = getField(d, "initSubTags");
                assertNotSame(initSubTags, getField(d, "subTags"), "custom List subclass not reused: " + json);
                assertEquals(false, getField(initSubTags, "mutated"), "custom List subclass not mutated: " + json);

                Object initSubScores = getField(d, "initSubScores");
                assertNotSame(initSubScores, getField(d, "subScores"), "custom Map subclass not reused: " + json);
                assertEquals(false, getField(initSubScores, "mutated"), "custom Map subclass not mutated: " + json);
            }
        }

        // Null values in reversed fallback path preserve empty pre-initialized collections; duplicate fails.
        String nullRev25 = "{\"f25\":25,\"nums\":null,\"scores\":null,\"tags\":null}";
        String dupRev25 = "{\"f25\":25,\"tags\":[\"x\"],\"tags\":[\"y\"]}";
        for (boolean utf8 : new boolean[]{false, true}) {
            Object d = utf8 ? codec25.fromBytes(nullRev25.getBytes(StandardCharsets.UTF_8)) : codec25.fromJson(nullRev25);
            assertEquals(25, getField(d, "f25"));
            assertSame(getField(d, "initTags"), getField(d, "tags"));
            assertSame(getField(d, "initScores"), getField(d, "scores"));
            assertSame(getField(d, "initNums"), getField(d, "nums"));
            assertProtoError(ProtoException.Kind.DECODE_ERROR, () -> {
                if (utf8) {
                    codec25.fromBytes(dupRev25.getBytes(StandardCharsets.UTF_8));
                } else {
                    codec25.fromJson(dupRev25);
                }
            });
        }
    }

    @Test
    void widePojoSpeculativeWithOneofsExercisesOutlinedReadSlot() throws Exception {
        StringBuilder sb = new StringBuilder();
        sb.append("package demo;\n")
            .append("import io.github.rawvoid.protovia.annotation.*;\n")
            .append("import java.util.List;\n")
            .append("@ProtoMessage\npublic class WideOneofPojo {\n")
            .append("  @ProtoField(number = 1, name = \"field_1\") public int field1;\n")
            .append("  @ProtoOneof({\n")
            .append("    @ProtoOneof.Case(number = 2, name = \"a_int\", of = WideAInt.class),\n")
            .append("    @ProtoOneof.Case(number = 3, name = \"a_str\", of = WideAStr.class),\n")
            .append("    @ProtoOneof.Case(number = 4, name = \"a_enum\", of = WideAEnum.class)\n")
            .append("  })\n")
            .append("  public WideChoiceA choiceA;\n");
        for (int i = 2; i <= 20; i++) {
            sb.append("  @ProtoField(number = ").append(i + 3).append(", name = \"field_").append(i)
                .append("\") public int field").append(i).append(";\n");
        }
        sb.append("  @ProtoField(number = 24, name = \"label_text\") public String labelText;\n")
            .append("  @ProtoField(number = 25, name = \"tags_list\") public List<String> tagsList;\n")
            .append("  @ProtoOneof({\n")
            .append("    @ProtoOneof.Case(number = 26, name = \"b_str\", of = WideBStr.class),\n")
            .append("    @ProtoOneof.Case(number = 27, name = \"b_empty\", of = WideBEmpty.class)\n")
            .append("  })\n")
            .append("  public WideChoiceB choiceB;\n")
            .append("}\n");

        LoadedBundle bundle = compileAndLoad(
            STRICT_UNCHECKED,
            src("demo.WideColor", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoEnum;
                import io.github.rawvoid.protovia.annotation.ProtoEnumValue;
                @ProtoEnum
                public enum WideColor {
                  @ProtoEnumValue(0) UNKNOWN,
                  @ProtoEnumValue(1) RED,
                  @ProtoEnumValue(2) GREEN
                }
                """),
            src("demo.WideChoiceA", "package demo; public sealed interface WideChoiceA permits WideAInt, WideAStr, WideAEnum {}"),
            src("demo.WideAInt", "package demo; public record WideAInt(int v) implements WideChoiceA {}"),
            src("demo.WideAStr", "package demo; public record WideAStr(String v) implements WideChoiceA {}"),
            src("demo.WideAEnum", "package demo; public record WideAEnum(WideColor v) implements WideChoiceA {}"),
            src("demo.WideChoiceB", "package demo; public sealed interface WideChoiceB permits WideBStr, WideBEmpty {}"),
            src("demo.WideBStr", "package demo; public record WideBStr(String v) implements WideChoiceB {}"),
            src("demo.WideBEmpty", "package demo; public record WideBEmpty() implements WideChoiceB {}"),
            src("demo.WideOneofPojo", sb.toString()));

        String genSrc = bundle.generatedSource("demo.WideOneofPojoJsonCodec");
        String norm = genSrc.replaceAll("\\s+", " ");
        assertTrue(genSrc.contains("JsonSpi.tryMatchFieldUtf8("), "must stay speculative (UTF-8)");
        assertTrue(genSrc.contains("JsonSpi.tryMatchFieldStr("), "must stay speculative (Str)");
        assertTrue(genSrc.contains("_readFallbackUtf8("), "must emit _readFallbackUtf8");
        assertTrue(genSrc.contains("_readFallbackStr("), "must emit _readFallbackStr");
        assertTrue(norm.contains("private static long _readSlotUtf8(JsonReader reader, int _slot, WideOneofPojo msg, long _oneofs)"),
            "1..64 oneofs must emit long _readSlotUtf8(..., long _oneofs):\n" + genSrc);
        assertTrue(norm.contains("private static long _readSlotStr(JsonReader reader, int _slot, WideOneofPojo msg, long _oneofs)"),
            "1..64 oneofs must emit long _readSlotStr(..., long _oneofs):\n" + genSrc);
        assertTrue(genSrc.contains("_oneofs = _readSlotUtf8(reader, _slot, msg, _oneofs);"), genSrc);
        assertTrue(genSrc.contains("_oneofs = _readSlotStr(reader, _slot, msg, _oneofs);"), genSrc);
        assertTrue(genSrc.contains("_readRepeated_25_utf8("), "speculative POJO must reuse _readRepeated UTF-8 helpers");
        assertTrue(genSrc.contains("_readRepeated_25_str("), "speculative POJO must reuse _readRepeated Str helpers");
        assertFalse(genSrc.contains("_readChunk_0"), genSrc);

        Map<String, Integer> lengths = methodCodeLengths(bundle.compilation(), "demo/WideOneofPojoJsonCodec.class");
        for (String suffix : List.of("Utf8", "Str")) {
            int fallbackBytes = singleMethodCodeLength(lengths, "_readFallback" + suffix);
            int slotBytes = singleMethodCodeLength(lengths, "_readSlot" + suffix);
            assertTrue(fallbackBytes > 0 && fallbackBytes < 200,
                "_readFallback" + suffix + " expected < 200 B, got " + fallbackBytes);
            assertTrue(slotBytes > 325 && slotBytes < HOTSPOT_HUGE_METHOD_LIMIT,
                "_readSlot" + suffix + " expected in (325, 8000), got " + slotBytes);
        }
        assertAllMethodsUnderLimit(bundle.compilation(), "demo/WideOneofPojoJsonCodec.class");

        Object red = bundle.enumConstant("demo.WideColor", "RED");
        Object green = bundle.enumConstant("demo.WideColor", "GREEN");
        Object aInt10 = bundle.newRecord("demo.WideAInt", new Class<?>[]{int.class}, 10);
        Object aInt77 = bundle.newRecord("demo.WideAInt", new Class<?>[]{int.class}, 77);
        Object aStrHi = bundle.newRecord("demo.WideAStr", new Class<?>[]{String.class}, "hi");
        Object aEnumRed = bundle.newRecord("demo.WideAEnum", new Class<?>[]{bundle.loadClass("demo.WideColor")}, red);
        Object aEnumGreen = bundle.newRecord("demo.WideAEnum", new Class<?>[]{bundle.loadClass("demo.WideColor")}, green);
        Object bStrOk = bundle.newRecord("demo.WideBStr", new Class<?>[]{String.class}, "ok");
        Object bEmpty = bundle.newRecord("demo.WideBEmpty", new Class<?>[0]);

        JsonCodec<Object> codec = bundle.jsonCodec("demo.WideOneofPojoJsonCodec");
        JsonCodec<Object> lenient = codec.withOptions(JsonOptions.DEFAULT.withIgnoreUnknownFields(true));

        String canonicalJson = "{\"field1\":1,\"aInt\":10,\"field2\":2,\"field3\":3,\"field4\":4,\"field5\":5,"
            + "\"field6\":6,\"field7\":7,\"field8\":8,\"field9\":9,\"field10\":10,"
            + "\"field11\":11,\"field12\":12,\"field13\":13,\"field14\":14,\"field15\":15,"
            + "\"field16\":16,\"field17\":17,\"field18\":18,\"field19\":19,\"field20\":20,"
            + "\"labelText\":\"lbl\",\"tagsList\":[\"x\",\"y\"],\"bStr\":\"ok\"}";
        String reversedJson = "{\"bEmpty\":{},\"tagsList\":[\"r\"],\"labelText\":\"rev\",\"field20\":20,"
            + "\"field10\":10,\"aEnum\":\"WIDE_COLOR_RED\",\"field1\":1}";
        String sparseJson = "{\"field1\":1,\"field15\":15,\"aStr\":\"hi\",\"bEmpty\":{}}";
        String prettyJson = "{\n  \"field1\": 1,\n  \"aEnum\": \"WIDE_COLOR_GREEN\",\n  \"field20\": 20,\n  \"bStr\": \"ok\"\n}";
        String protoNamesJson = "{\"field_1\":1,\"a_str\":\"hi\",\"field_20\":20,\"label_text\":\"sn\",\"tags_list\":[\"s\"],\"b_empty\":{}}";

        for (boolean utf8 : new boolean[]{false, true}) {
            Function<String, Object> dec = j -> utf8
                ? codec.fromBytes(j.getBytes(StandardCharsets.UTF_8))
                : codec.fromJson(j);
            Function<String, Object> decLenient = j -> utf8
                ? lenient.fromBytes(j.getBytes(StandardCharsets.UTF_8))
                : lenient.fromJson(j);

            // 1. Canonical in-order (_spec)
            Object c = dec.apply(canonicalJson);
            assertEquals(1, getField(c, "field1"));
            assertEquals(20, getField(c, "field20"));
            assertEquals("lbl", getField(c, "labelText"));
            assertEquals(List.of("x", "y"), getField(c, "tagsList"));
            assertEquals(aInt10, getField(c, "choiceA"));
            assertEquals(bStrOk, getField(c, "choiceB"));

            // 2. Reversed (_readFallback -> _readSlot)
            Object r = dec.apply(reversedJson);
            assertEquals(1, getField(r, "field1"));
            assertEquals(10, getField(r, "field10"));
            assertEquals(20, getField(r, "field20"));
            assertEquals("rev", getField(r, "labelText"));
            assertEquals(List.of("r"), getField(r, "tagsList"));
            assertEquals(aEnumRed, getField(r, "choiceA"));
            assertEquals(bEmpty, getField(r, "choiceB"));

            // 3. Sparse (_spec miss budget -> _readFallback -> _readSlot)
            Object sp = dec.apply(sparseJson);
            assertEquals(1, getField(sp, "field1"));
            assertEquals(15, getField(sp, "field15"));
            assertEquals(aStrHi, getField(sp, "choiceA"));
            assertEquals(bEmpty, getField(sp, "choiceB"));

            // 4. Pretty-printed (_readFallback -> _readSlot)
            Object pr = dec.apply(prettyJson);
            assertEquals(1, getField(pr, "field1"));
            assertEquals(20, getField(pr, "field20"));
            assertEquals(aEnumGreen, getField(pr, "choiceA"));
            assertEquals(bStrOk, getField(pr, "choiceB"));

            // 5. PreserveProtoNames / snake_case (_readFallback -> _readSlot)
            Object pn = dec.apply(protoNamesJson);
            assertEquals(1, getField(pn, "field1"));
            assertEquals(20, getField(pn, "field20"));
            assertEquals("sn", getField(pn, "labelText"));
            assertEquals(List.of("s"), getField(pn, "tagsList"));
            assertEquals(aStrHi, getField(pn, "choiceA"));
            assertEquals(bEmpty, getField(pn, "choiceB"));

            // 6. Null oneof case followed by active case in same oneof (both in _spec and inside _readFallback->_readSlot)
            Object nullInSpec = dec.apply("{\"field1\":1,\"aInt\":null,\"aStr\":\"hi\"}");
            assertEquals(aStrHi, getField(nullInSpec, "choiceA"));
            Object nullInFallback = dec.apply("{\"field20\":20,\"aInt\":null,\"aStr\":\"hi\",\"bStr\":null,\"bEmpty\":{}}");
            assertEquals(20, getField(nullInFallback, "field20"));
            assertEquals(aStrHi, getField(nullInFallback, "choiceA"));
            assertEquals(bEmpty, getField(nullInFallback, "choiceB"));

            // 7. Unknown enum (lenient) followed by valid case in same oneof inside _readFallback -> _readSlot
            Object unkEnumLenient = decLenient.apply("{\"field20\":20,\"aEnum\":\"NO_SUCH_COLOR\",\"aInt\":77}");
            assertEquals(20, getField(unkEnumLenient, "field20"));
            assertEquals(aInt77, getField(unkEnumLenient, "choiceA"));
            assertProtoError(ProtoException.Kind.DECODE_ERROR,
                () -> dec.apply("{\"field20\":20,\"aEnum\":\"NO_SUCH_COLOR\",\"aInt\":77}"));

            // 8. Duplicate oneof across _spec -> _readFallback -> _readSlot must fail with DECODE_ERROR
            // field1 & aInt match in _spec (_oneofs |= 1L), field20 breaks _spec, aStr runs in _readSlot!
            assertProtoError(ProtoException.Kind.DECODE_ERROR,
                () -> dec.apply("{\"field1\":1,\"aInt\":10,\"field20\":20,\"aStr\":\"dup\"}"));
            assertProtoError(ProtoException.Kind.DECODE_ERROR,
                () -> dec.apply("{\"field1\":1,\"aInt\":10,\"field20\":20,\"aEnum\":\"WIDE_COLOR_RED\"}"));

            // 9. Duplicate oneof twice inside _readSlot (both oneof index 0 and oneof index 1) must fail
            assertProtoError(ProtoException.Kind.DECODE_ERROR,
                () -> dec.apply("{\"field20\":20,\"aStr\":\"hi\",\"aInt\":10}"));
            assertProtoError(ProtoException.Kind.DECODE_ERROR,
                () -> dec.apply("{\"field20\":20,\"bEmpty\":{},\"bStr\":\"ok\"}"));

            // 10. Duplicate regular fields (cross-boundary, in fallback, snake_case alias, after null) must fail
            assertProtoError(ProtoException.Kind.DECODE_ERROR,
                () -> dec.apply("{\"field1\":1,\"field20\":20,\"field1\":2}"));
            assertProtoError(ProtoException.Kind.DECODE_ERROR,
                () -> dec.apply("{\"field20\":20,\"field15\":15,\"field20\":21}"));
            assertProtoError(ProtoException.Kind.DECODE_ERROR,
                () -> dec.apply("{\"field20\":20,\"field_20\":21}"));
            assertProtoError(ProtoException.Kind.DECODE_ERROR,
                () -> dec.apply("{\"field20\":20,\"labelText\":null,\"labelText\":\"x\"}"));

            // 11. Unknown field rejected in strict mode and skipped in lenient mode
            String withUnknown = "{\"field20\":20,\"extraUnknown\":{\"k\":[1,2]},\"aInt\":10,\"bEmpty\":{}}";
            assertProtoError(ProtoException.Kind.DECODE_ERROR, () -> dec.apply(withUnknown));
            Object skipped = decLenient.apply(withUnknown);
            assertEquals(20, getField(skipped, "field20"));
            assertEquals(aInt10, getField(skipped, "choiceA"));
            assertEquals(bEmpty, getField(skipped, "choiceB"));
        }
    }

    @Test
    void nonSpeculativeUnsplitWidePojoOutlinesReadSlot() throws Exception {
        // 66 slots, 68 write units (<= 80): !splitRead && !speculative && outlineSlot, oneofCount == 0.
        StringBuilder sb66 = new StringBuilder();
        sb66.append("package demo;\n")
            .append("import io.github.rawvoid.protovia.annotation.*;\n")
            .append("import io.github.rawvoid.protovia.collect.IntArrayList;\n")
            .append("import java.util.*;\n")
            .append("@ProtoMessage\npublic class NonSpec66Pojo {\n")
            .append("  @ProtoField(number = 1) public List<String> tags = new ArrayList<>();\n")
            .append("  @ProtoField(number = 2) public Map<String, Integer> scores = new LinkedHashMap<>();\n")
            .append("  @ProtoField(number = 3) public IntArrayList nums = new IntArrayList();\n")
            .append("  public final List<String> initTags = tags;\n")
            .append("  public final Map<String, Integer> initScores = scores;\n")
            .append("  public final IntArrayList initNums = nums;\n");
        for (int i = 4; i <= 66; i++) {
            sb66.append("  @ProtoField(number = ").append(i).append(") public int f").append(i).append(";\n");
        }
        sb66.append("}\n");

        // Also cover 66-slot non-speculative unsplit POJO with 1 <= oneofCount <= 64 (2 two-case oneofs).
        StringBuilder sb66Oneof = new StringBuilder();
        sb66Oneof.append("package demo;\n")
            .append("import io.github.rawvoid.protovia.annotation.*;\n")
            .append("@ProtoMessage\npublic class NonSpec66OneofPojo {\n")
            .append("  @ProtoOneof({\n")
            .append("    @ProtoOneof.Case(number = 1, name = \"c1_a\", of = Integer.class),\n")
            .append("    @ProtoOneof.Case(number = 2, name = \"c1_b\", of = String.class)\n")
            .append("  })\n")
            .append("  public Object o1;\n")
            .append("  @ProtoOneof({\n")
            .append("    @ProtoOneof.Case(number = 3, name = \"c2_a\", of = Integer.class),\n")
            .append("    @ProtoOneof.Case(number = 4, name = \"c2_b\", of = String.class)\n")
            .append("  })\n")
            .append("  public Object o2;\n");
        for (int i = 5; i <= 66; i++) {
            sb66Oneof.append("  @ProtoField(number = ").append(i).append(") public int f").append(i).append(";\n");
        }
        sb66Oneof.append("}\n");

        LoadedBundle bundle = compileAndLoad(
            STRICT_UNCHECKED,
            src("demo.NonSpec66Pojo", sb66.toString()),
            src("demo.NonSpec66OneofPojo", sb66Oneof.toString()));

        String src66 = bundle.generatedSource("demo.NonSpec66PojoJsonCodec");
        String norm66 = src66.replaceAll("\\s+", " ");
        assertFalse(src66.contains("tryMatchField"), "66-slot POJO must not be speculative:\n" + src66);
        assertFalse(src66.contains("_readFallback"), "non-speculative POJO must not emit _readFallback");
        assertFalse(src66.contains("_readChunk_0"), "66-slot POJO must not split chunks");
        assertFalse(src66.contains("_readRepeated_"), "non-speculative POJO must inline repeated decoding");
        assertTrue(norm66.contains("private static void _readSlotUtf8(JsonReader reader, int _slot, NonSpec66Pojo msg)"),
            "non-speculative 66-slot POJO must emit void _readSlotUtf8:\n" + src66);
        assertTrue(norm66.contains("private static void _readSlotStr(JsonReader reader, int _slot, NonSpec66Pojo msg)"),
            "non-speculative 66-slot POJO must emit void _readSlotStr:\n" + src66);
        assertTrue(src66.contains("_readSlotUtf8(reader, _slot, msg);"), src66);
        assertTrue(src66.contains("_readSlotStr(reader, _slot, msg);"), src66);

        Map<String, Integer> lengths66 = methodCodeLengths(bundle.compilation(), "demo/NonSpec66PojoJsonCodec.class");
        assertTrue(singleMethodCodeLength(lengths66, "_readSlotUtf8") > 325);
        assertTrue(singleMethodCodeLength(lengths66, "_readSlotStr") > 325);
        assertAllMethodsUnderLimit(bundle.compilation(), "demo/NonSpec66PojoJsonCodec.class");

        String src66Oneof = bundle.generatedSource("demo.NonSpec66OneofPojoJsonCodec");
        String norm66Oneof = src66Oneof.replaceAll("\\s+", " ");
        assertFalse(src66Oneof.contains("tryMatchField"));
        assertFalse(src66Oneof.contains("_readFallback"));
        assertFalse(src66Oneof.contains("_readChunk_0"));
        assertTrue(norm66Oneof.contains(
            "private static long _readSlotUtf8(JsonReader reader, int _slot, NonSpec66OneofPojo msg, long _oneofs)"),
            src66Oneof);
        assertTrue(norm66Oneof.contains(
            "private static long _readSlotStr(JsonReader reader, int _slot, NonSpec66OneofPojo msg, long _oneofs)"),
            src66Oneof);
        assertTrue(src66Oneof.contains("_oneofs = _readSlotUtf8(reader, _slot, msg, _oneofs);"), src66Oneof);
        assertTrue(src66Oneof.contains("_oneofs = _readSlotStr(reader, _slot, msg, _oneofs);"), src66Oneof);
        assertAllMethodsUnderLimit(bundle.compilation(), "demo/NonSpec66OneofPojoJsonCodec.class");

        // Build independent full 66-field JSON payload covering every slot (including word-0/word-1 boundary).
        StringBuilder fullJson = new StringBuilder();
        fullJson.append("{\"tags\":[\"t1\",\"t2\"],\"scores\":{\"k1\":11,\"k2\":22},\"nums\":[3,5,8]");
        for (int i = 4; i <= 66; i++) {
            fullJson.append(",\"f").append(i).append("\":").append(i * 10);
        }
        fullJson.append("}");
        String full = fullJson.toString();

        JsonCodec<Object> codec66 = bundle.jsonCodec("demo.NonSpec66PojoJsonCodec");
        JsonCodec<Object> lenient66 = codec66.withOptions(JsonOptions.DEFAULT.withIgnoreUnknownFields(true));
        for (boolean utf8 : new boolean[]{false, true}) {
            Function<String, Object> dec = j -> utf8
                ? codec66.fromBytes(j.getBytes(StandardCharsets.UTF_8))
                : codec66.fromJson(j);
            Function<String, Object> decLenient = j -> utf8
                ? lenient66.fromBytes(j.getBytes(StandardCharsets.UTF_8))
                : lenient66.fromJson(j);

            Object d = dec.apply(full);
            assertEquals(List.of("t1", "t2"), getField(d, "tags"));
            assertEquals(Map.of("k1", 11, "k2", 22), getField(d, "scores"));
            assertEquals(List.of(3, 5, 8), getField(d, "nums"));
            assertSame(getField(d, "initTags"), getField(d, "tags"));
            assertSame(getField(d, "initScores"), getField(d, "scores"));
            assertSame(getField(d, "initNums"), getField(d, "nums"));
            for (int i = 4; i <= 66; i++) {
                assertEquals(i * 10, getField(d, "f" + i), "field f" + i);
            }

            // Duplicate keys across both long[] _seen words (slot 0, slot 63=f64, slot 64=f65, slot 65=f66)
            assertProtoError(ProtoException.Kind.DECODE_ERROR,
                () -> dec.apply("{\"tags\":[\"a\"],\"tags\":[\"b\"]}"));
            assertProtoError(ProtoException.Kind.DECODE_ERROR,
                () -> dec.apply("{\"f64\":1,\"f64\":2}"));
            assertProtoError(ProtoException.Kind.DECODE_ERROR,
                () -> dec.apply("{\"f65\":1,\"f65\":2}"));
            assertProtoError(ProtoException.Kind.DECODE_ERROR,
                () -> dec.apply("{\"f66\":1,\"f66\":2}"));

            // Unknown field strict vs lenient
            assertProtoError(ProtoException.Kind.DECODE_ERROR,
                () -> dec.apply("{\"f66\":9,\"unknownKey\":1}"));
            Object skipped = decLenient.apply("{\"f66\":9,\"unknownKey\":1,\"f4\":null}");
            assertEquals(9, getField(skipped, "f66"));
            assertEquals(0, getField(skipped, "f4"));
        }

        // Verify 66-slot non-speculative oneof POJO updates long _oneofs properly across _readSlot calls.
        JsonCodec<Object> codec66Oneof = bundle.jsonCodec("demo.NonSpec66OneofPojoJsonCodec");
        for (boolean utf8 : new boolean[]{false, true}) {
            Function<String, Object> dec = j -> utf8
                ? codec66Oneof.fromBytes(j.getBytes(StandardCharsets.UTF_8))
                : codec66Oneof.fromJson(j);
            Object ok = dec.apply("{\"f66\":66,\"c1A\":11,\"c2B\":\"two\"}");
            assertEquals(66, getField(ok, "f66"));
            assertEquals(11, getField(ok, "o1"));
            assertEquals("two", getField(ok, "o2"));
            assertProtoError(ProtoException.Kind.DECODE_ERROR,
                () -> dec.apply("{\"c1A\":11,\"c1B\":\"dup\"}"));
            assertProtoError(ProtoException.Kind.DECODE_ERROR,
                () -> dec.apply("{\"c2B\":\"two\",\"c2A\":22}"));
        }
    }

    @Test
    void nonSpeculativeUnsplitPojoWithMoreThan64OneofsUsesLongArrayOneofs() throws Exception {
        // 66 oneofs: o1 (2 cases) + o2..o65 (1 case each) + o66 (2 cases) = 68 slots, 68 units (<= 80).
        // Triggers !splitRead && !speculative && outlineSlot && oneofCount > 64 (long[] _oneofs).
        StringBuilder sb = new StringBuilder();
        sb.append("package demo;\n")
            .append("import io.github.rawvoid.protovia.annotation.*;\n")
            .append("@ProtoMessage\npublic class Oneof66Pojo {\n")
            .append("  @ProtoOneof({\n")
            .append("    @ProtoOneof.Case(number = 1, name = \"c1_a\", of = Integer.class),\n")
            .append("    @ProtoOneof.Case(number = 2, name = \"c1_b\", of = String.class)\n")
            .append("  })\n")
            .append("  public Object o1;\n");
        int num = 3;
        for (int i = 2; i <= 65; i++) {
            sb.append("  @ProtoOneof({@ProtoOneof.Case(number = ").append(num++)
                .append(", name = \"c").append(i).append("\", of = Integer.class)})\n")
                .append("  public Object o").append(i).append(";\n");
        }
        sb.append("  @ProtoOneof({\n")
            .append("    @ProtoOneof.Case(number = ").append(num++).append(", name = \"c66_a\", of = Integer.class),\n")
            .append("    @ProtoOneof.Case(number = ").append(num).append(", name = \"c66_b\", of = String.class)\n")
            .append("  })\n")
            .append("  public Object o66;\n")
            .append("}\n");

        LoadedBundle bundle = compileAndLoad(
            STRICT_UNCHECKED,
            src("demo.Oneof66Pojo", sb.toString()));

        String genSrc = bundle.generatedSource("demo.Oneof66PojoJsonCodec");
        String norm = genSrc.replaceAll("\\s+", " ");
        assertFalse(genSrc.contains("tryMatchField"), "66-oneof POJO must not be speculative");
        assertFalse(genSrc.contains("_readFallback"), "non-speculative POJO must not emit _readFallback");
        assertFalse(genSrc.contains("_readChunk_0"), "68-slot/68-unit POJO must not split chunks");
        assertTrue(norm.contains(
            "private static void _readSlotUtf8(JsonReader reader, int _slot, Oneof66Pojo msg, long[] _oneofs)"),
            "oneofCount > 64 must emit void _readSlotUtf8(..., long[] _oneofs):\n" + genSrc);
        assertTrue(norm.contains(
            "private static void _readSlotStr(JsonReader reader, int _slot, Oneof66Pojo msg, long[] _oneofs)"),
            "oneofCount > 64 must emit void _readSlotStr(..., long[] _oneofs):\n" + genSrc);
        assertTrue(genSrc.contains("_readSlotUtf8(reader, _slot, msg, _oneofs);"), genSrc);
        assertTrue(genSrc.contains("_readSlotStr(reader, _slot, msg, _oneofs);"), genSrc);
        assertAllMethodsUnderLimit(bundle.compilation(), "demo/Oneof66PojoJsonCodec.class");

        JsonCodec<Object> codec = bundle.jsonCodec("demo.Oneof66PojoJsonCodec");
        String valid = "{\"c1A\":101,\"c64\":640,\"c65\":650,\"c66B\":\"tail-66\"}";
        String nullThenValid = "{\"c66A\":null,\"c66B\":\"after-null\"}";
        for (boolean utf8 : new boolean[]{false, true}) {
            Function<String, Object> dec = j -> utf8
                ? codec.fromBytes(j.getBytes(StandardCharsets.UTF_8))
                : codec.fromJson(j);

            Object d = dec.apply(valid);
            assertEquals(101, getField(d, "o1"));
            assertEquals(640, getField(d, "o64"));
            assertEquals(650, getField(d, "o65"));
            assertEquals("tail-66", getField(d, "o66"));
            assertNull(getField(d, "o2"));

            Object dNull = dec.apply(nullThenValid);
            assertEquals("after-null", getField(dNull, "o66"));

            // Duplicate oneof on word 0 (o1, oneofIndex=0) and word 1 (o66, oneofIndex=65)
            assertProtoError(ProtoException.Kind.DECODE_ERROR,
                () -> dec.apply("{\"c1A\":1,\"c1B\":\"dup\"}"));
            assertProtoError(ProtoException.Kind.DECODE_ERROR,
                () -> dec.apply("{\"c66A\":1,\"c66B\":\"dup\"}"));
            // Duplicate exact key on word 0 (slot 0) and word 1 (slot 67)
            assertProtoError(ProtoException.Kind.DECODE_ERROR,
                () -> dec.apply("{\"c1A\":1,\"c1A\":2}"));
            assertProtoError(ProtoException.Kind.DECODE_ERROR,
                () -> dec.apply("{\"c66B\":\"a\",\"c66B\":\"b\"}"));
        }
    }

    @Test
    void modeSpecializedReadPathsCrossPackageRecursiveEscapedStrAndZeroLeakedDispatchers() throws Exception {
        LoadedBundle bundle = compileAndLoad(
            STRICT_UNCHECKED,
            src("pkgb.RemoteChild", """
                package pkgb;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                @ProtoMessage
                public class RemoteChild {
                  @ProtoField(number = 1) public int code;
                  @ProtoField(number = 2) public String title;
                }
                """),
            src("pkga.Kind", """
                package pkga;
                import io.github.rawvoid.protovia.annotation.ProtoEnum;
                import io.github.rawvoid.protovia.annotation.ProtoEnumValue;
                import io.github.rawvoid.protovia.annotation.ProtoUnrecognized;
                @ProtoEnum
                public enum Kind {
                  @ProtoEnumValue(0) UNKNOWN,
                  @ProtoEnumValue(1) ACTIVE,
                  @ProtoEnumValue(2) PAUSED,
                  @ProtoUnrecognized UNRECOGNIZED
                }
                """),
            src("pkga.Choice", """
                package pkga;
                public sealed interface Choice permits EmptyOpt, RemoteOpt {}
                """),
            src("pkga.EmptyOpt", """
                package pkga;
                public record EmptyOpt() implements Choice {}
                """),
            src("pkga.RemoteOpt", """
                package pkga;
                import pkgb.RemoteChild;
                public record RemoteOpt(RemoteChild child) implements Choice {}
                """),
            src("pkga.TreeNode", """
                package pkga;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import java.util.List;
                @ProtoMessage
                public class TreeNode {
                  @ProtoField(number = 1) public String label;
                  @ProtoField(number = 2) public TreeNode next;
                  @ProtoField(number = 3) public List<TreeNode> children;
                }
                """),
            src("pkga.Parent", """
                package pkga;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.annotation.ProtoOneof;
                import io.github.rawvoid.protovia.json.annotation.JsonField;
                import io.github.rawvoid.protovia.wkt.Int32Value;
                import pkgb.RemoteChild;
                import java.time.Duration;
                import java.time.Instant;
                import java.util.List;
                import java.util.Map;
                @ProtoMessage
                public class Parent {
                  @ProtoField(number = 1) @JsonField(name = "姓名") public String displayName;
                  @ProtoField(number = 2) public Kind kind;
                  @ProtoField(number = 3) public RemoteChild primary;
                  @ProtoField(number = 4) public List<RemoteChild> extras;
                  @ProtoField(number = 5) public Map<String, RemoteChild> byKey;
                  @ProtoField(number = 6) public TreeNode tree;
                  @ProtoField(number = 7) public Instant createdAt;
                  @ProtoField(number = 8) public Duration ttl;
                  @ProtoField(number = 9) public Int32Value limit;
                  @ProtoOneof({
                    @ProtoOneof.Case(number = 10, name = "empty_opt", of = EmptyOpt.class),
                    @ProtoOneof.Case(number = 11, name = "remote_opt", of = RemoteOpt.class)
                  })
                  public Choice choice;
                }
                """));

        List<String> leakedDualDispatchers = List.of(
            "reader.beginObject(",
            "reader.endObject(",
            "reader.nextField(",
            "reader.beginArray(",
            "reader.nextElement(",
            "reader.endArray(",
            "reader.tryConsumeNull(",
            "reader.peek(",
            "reader.readInt32(",
            "reader.readUInt32(",
            "reader.readInt64(",
            "reader.readUInt64(",
            "reader.readFloat(",
            "reader.readDouble(",
            "reader.readBool(",
            "reader.readString(",
            "reader.readBytes(",
            "reader.readByteBuffer(",
            "reader.fieldName(",
            "JsonSpi.tryMatchField(",
            "JsonSpi.tryEndObject(",
            "JsonSpi.tryReadStringSlice(",
            "JsonSpi.fieldNameEquals(");

        for (String fqcn : List.of("pkgb.RemoteChildJsonCodec", "pkga.TreeNodeJsonCodec", "pkga.ParentJsonCodec")) {
            String genSrc = bundle.generatedSource(fqcn);
            String classPath = fqcn.replace('.', '/') + ".class";

            assertTrue(genSrc.contains("return JsonSpi.isUtf8(reader) ? readFromUtf8(reader) : readFromStr(reader);"),
                fqcn + " must emit monomorphic readFrom dispatch:\n" + genSrc);
            assertTrue(genSrc.contains("public " + fqcn.substring(fqcn.lastIndexOf('.') + 1, fqcn.length() - "JsonCodec".length()) + " readFromUtf8(JsonReader reader)"),
                fqcn + " must emit readFromUtf8");
            assertTrue(genSrc.contains("public " + fqcn.substring(fqcn.lastIndexOf('.') + 1, fqcn.length() - "JsonCodec".length()) + " readFromStr(JsonReader reader)"),
                fqcn + " must emit readFromStr");
            for (String leaked : leakedDualDispatchers) {
                assertFalse(genSrc.contains(leaked), fqcn + " leaked dual-mode call " + leaked + ":\n" + genSrc);
            }
            String modelBinary = fqcn.substring(0, fqcn.length() - "JsonCodec".length()).replace('.', '/');
            Map<String, Integer> lengths = methodCodeLengths(bundle.compilation(), classPath);
            int readFromLen = lengths.get("readFrom(Lio/github/rawvoid/protovia/json/io/JsonReader;)L" + modelBinary + ";");
            int utf8Len = lengths.get("readFromUtf8(Lio/github/rawvoid/protovia/json/io/JsonReader;)L" + modelBinary + ";");
            int strLen = lengths.get("readFromStr(Lio/github/rawvoid/protovia/json/io/JsonReader;)L" + modelBinary + ";");
            assertTrue(readFromLen > 0 && readFromLen < 40, fqcn + ".readFrom expected tiny dispatcher, got " + readFromLen);
            assertTrue(utf8Len > 0 && utf8Len < HOTSPOT_HUGE_METHOD_LIMIT, fqcn + ".readFromUtf8=" + utf8Len);
            assertTrue(strLen > 0 && strLen < HOTSPOT_HUGE_METHOD_LIMIT, fqcn + ".readFromStr=" + strLen);
            int matchUtf8Len = singleMethodCodeLength(lengths, "_matchFieldUtf8");
            int matchStrLen = singleMethodCodeLength(lengths, "_matchFieldStr");
            assertTrue(matchUtf8Len > 0 && matchUtf8Len < HOTSPOT_HUGE_METHOD_LIMIT, fqcn + "._matchFieldUtf8=" + matchUtf8Len);
            assertTrue(matchStrLen > 0 && matchStrLen < HOTSPOT_HUGE_METHOD_LIMIT, fqcn + "._matchFieldStr=" + matchStrLen);
            assertAllMethodsUnderLimit(bundle.compilation(), classPath);
        }

        // Cross-package & recursive nested non-WKT codecs use GeneratedJsonCodec.readFrom{Utf8,Str};
        // WKT codecs retain .readFrom(reader).
        String parentSrc = bundle.generatedSource("pkga.ParentJsonCodec");
        assertTrue(parentSrc.contains("((GeneratedJsonCodec<RemoteChild>) RemoteChildJsonCodec.INSTANCE).readFromUtf8(reader)"), parentSrc);
        assertTrue(parentSrc.contains("((GeneratedJsonCodec<RemoteChild>) RemoteChildJsonCodec.INSTANCE).readFromStr(reader)"), parentSrc);
        assertTrue(parentSrc.contains("((GeneratedJsonCodec<TreeNode>) TreeNodeJsonCodec.INSTANCE).readFromUtf8(reader)"), parentSrc);
        assertTrue(parentSrc.contains("((GeneratedJsonCodec<TreeNode>) TreeNodeJsonCodec.INSTANCE).readFromStr(reader)"), parentSrc);
        assertTrue(parentSrc.contains("TimestampJsonCodec.INSTANCE.readFrom(reader)"), parentSrc);
        assertTrue(parentSrc.contains("DurationJsonCodec.INSTANCE.readFrom(reader)"), parentSrc);
        assertTrue(parentSrc.contains("WrapperJsonCodecs.INT32.readFrom(reader)"), parentSrc);
        assertTrue(parentSrc.contains("JsonSpi.stringSliceEqualsQuoted(reader, ENUM_pkga_Kind_ACTIVE)"), parentSrc);
        assertTrue(parentSrc.contains("JsonSpi.stringSliceEquals(reader, ENUM_pkga_Kind_ACTIVE, \"KIND_ACTIVE\")"), parentSrc);
        assertTrue(parentSrc.contains("JsonSpi.fieldNameUtf8(reader)"), parentSrc);
        assertTrue(parentSrc.contains("JsonSpi.fieldNameStr(reader)"), parentSrc);
        assertTrue(parentSrc.contains("JsonSpi.fieldNameEqualsUtf8(reader, NAME_1_JSON)"), parentSrc);
        assertTrue(parentSrc.contains("JsonSpi.fieldNameEqualsStr(reader, NAME_1_JSON, \"姓名\")"), parentSrc);

        String treeSrc = bundle.generatedSource("pkga.TreeNodeJsonCodec");
        assertTrue(treeSrc.contains("((GeneratedJsonCodec<TreeNode>) TreeNodeJsonCodec.INSTANCE).readFromUtf8(reader)"), treeSrc);
        assertTrue(treeSrc.contains("((GeneratedJsonCodec<TreeNode>) TreeNodeJsonCodec.INSTANCE).readFromStr(reader)"), treeSrc);

        // Runtime verification: interleaved UTF-8 & String modes, direct readFrom(JsonReader),
        // cross-package + recursive nesting, empty oneof, WKT, AND unicode-escaped non-ASCII keys & enum values in String mode.
        JsonCodec<Object> parentCodec = bundle.jsonCodec("pkga.ParentJsonCodec");
        Object kindActive = bundle.enumConstant("pkga.Kind", "ACTIVE");
        Object kindPaused = bundle.enumConstant("pkga.Kind", "PAUSED");

        String canonical = """
            {"姓名":"Alice","kind":"KIND_ACTIVE","primary":{"code":1,"title":"p1"},\
            "extras":[{"code":2,"title":"e2"}],"byKey":{"k":{"code":3,"title":"m3"}},\
            "tree":{"label":"root","next":{"label":"n1"},"children":[{"label":"c1"}]},\
            "createdAt":"2026-04-05T06:07:08Z","ttl":"9.500s","limit":42,"emptyOpt":{}}""";

        // Pitfall 1 regression: String mode with unicode-escaped non-ASCII field name ("姓名"),
        // escaped ASCII field name ("kind"), escaped enum string ("KIND_PAUSED"), and escaped/non-ASCII map keys.
        String escapedStrJson = """
            {"\\u006bind":"\\u004bIND_PAUSED","\\u59d3\\u540d":"Bob","primary":{"\\u0063ode":7,"title":"esc"},\
            "byKey":{"\\u006b1":{"code":9,"title":"ek"},"中文键":{"code":10,"title":"ck"}},\
            "remoteOpt":{"code":8,"title":"ro"},"createdAt":"\\u0032026-04-05T06:07:08Z","ttl":"9.500\\u0073"}""";

        for (int iter = 0; iter < 4; iter++) {
            for (Object decoded : List.of(
                parentCodec.fromBytes(canonical.getBytes(StandardCharsets.UTF_8)),
                parentCodec.fromJson(canonical),
                parentCodec.readFrom(JsonReader.of(canonical.getBytes(StandardCharsets.UTF_8))),
                parentCodec.readFrom(JsonReader.of(canonical)))) {
                assertEquals("Alice", getField(decoded, "displayName"));
                assertEquals(kindActive, getField(decoded, "kind"));
                assertEquals(1, getField(getField(decoded, "primary"), "code"));
                assertEquals("p1", getField(getField(decoded, "primary"), "title"));
                List<?> extras = (List<?>) getField(decoded, "extras");
                assertEquals(1, extras.size());
                assertEquals(2, getField(extras.getFirst(), "code"));
                Map<?, ?> byKey = (Map<?, ?>) getField(decoded, "byKey");
                assertEquals(3, getField(byKey.get("k"), "code"));
                Object tree = getField(decoded, "tree");
                assertEquals("root", getField(tree, "label"));
                assertEquals("n1", getField(getField(tree, "next"), "label"));
                assertEquals("c1", getField(((List<?>) getField(tree, "children")).getFirst(), "label"));
                assertEquals(java.time.Instant.parse("2026-04-05T06:07:08Z"), getField(decoded, "createdAt"));
                assertEquals(java.time.Duration.ofSeconds(9, 500_000_000), getField(decoded, "ttl"));
                assertEquals(new io.github.rawvoid.protovia.wkt.Int32Value(42), getField(decoded, "limit"));
                assertEquals("pkga.EmptyOpt", getField(decoded, "choice").getClass().getName());
            }

            for (Object escapedDecoded : List.of(
                parentCodec.fromJson(escapedStrJson),
                parentCodec.fromBytes(escapedStrJson.getBytes(StandardCharsets.UTF_8)))) {
                assertEquals("Bob", getField(escapedDecoded, "displayName"));
                assertEquals(kindPaused, getField(escapedDecoded, "kind"));
                assertEquals(7, getField(getField(escapedDecoded, "primary"), "code"));
                assertEquals("esc", getField(getField(escapedDecoded, "primary"), "title"));
                Map<?, ?> escapedMap = (Map<?, ?>) getField(escapedDecoded, "byKey");
                assertEquals(2, escapedMap.size());
                assertEquals(9, getField(escapedMap.get("k1"), "code"));
                assertEquals("ek", getField(escapedMap.get("k1"), "title"));
                assertEquals(10, getField(escapedMap.get("中文键"), "code"));
                assertEquals("ck", getField(escapedMap.get("中文键"), "title"));
                Object choice = getField(escapedDecoded, "choice");
                assertEquals("pkga.RemoteOpt", choice.getClass().getName());
                Object optChild = invoke(choice, "child");
                assertEquals(8, getField(optChild, "code"));
                assertEquals("ro", getField(optChild, "title"));
                assertEquals(java.time.Instant.parse("2026-04-05T06:07:08Z"), getField(escapedDecoded, "createdAt"));
                assertEquals(java.time.Duration.ofSeconds(9, 500_000_000), getField(escapedDecoded, "ttl"));
            }
        }
    }
}
