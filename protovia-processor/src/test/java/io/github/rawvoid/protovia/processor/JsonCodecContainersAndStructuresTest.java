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
import io.github.rawvoid.protovia.ProtoException;
import io.github.rawvoid.protovia.ProtoLimits;
import io.github.rawvoid.protovia.UnknownFields;
import io.github.rawvoid.protovia.ProtoCodec;
import io.github.rawvoid.protovia.collect.BooleanArrayList;
import io.github.rawvoid.protovia.collect.DoubleArrayList;
import io.github.rawvoid.protovia.collect.FloatArrayList;
import io.github.rawvoid.protovia.collect.IntArrayList;
import io.github.rawvoid.protovia.collect.LongArrayList;
import io.github.rawvoid.protovia.json.runtime.GeneratedJsonCodec;
import io.github.rawvoid.protovia.json.JsonCodec;
import io.github.rawvoid.protovia.json.JsonOptions;
import io.github.rawvoid.protovia.json.JsonTypeRegistry;
import io.github.rawvoid.protovia.json.io.JsonReader;
import io.github.rawvoid.protovia.wire.WireType;
import io.github.rawvoid.protovia.wkt.BoolValue;
import io.github.rawvoid.protovia.wkt.BytesValue;
import io.github.rawvoid.protovia.wkt.DoubleValue;
import io.github.rawvoid.protovia.wkt.FloatValue;
import io.github.rawvoid.protovia.wkt.Int32Value;
import io.github.rawvoid.protovia.wkt.Int64Value;
import io.github.rawvoid.protovia.wkt.StringValue;
import io.github.rawvoid.protovia.wkt.UInt32Value;
import io.github.rawvoid.protovia.wkt.UInt64Value;
import io.github.rawvoid.protovia.json.io.JsonSpi;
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
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;

import static com.google.testing.compile.CompilationSubject.assertThat;
import static com.google.testing.compile.Compiler.javac;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * End-to-end compile-and-execute tests for generated Proto3 JSON codecs covering repeated fields,
 * maps, oneofs, nested/recursive messages, all 12 well-known types, Java instantiation shapes,
 * inheritance, wide DTO splitting, and FNV-1a 32-bit hash collisions.
 *
 * @author Rawvoid
 */
class JsonCodecContainersAndStructuresTest {

    private static final int HOTSPOT_HUGE_METHOD_LIMIT = 8000;
    private static final List<String> RELEASE_21 = List.of("--release", "21");
    private static final List<String> STRICT_UNCHECKED = List.of("--release", "21", "-Xlint:unchecked", "-Werror");

    // ---- 1. Repeated fields ----

    @Test
    void repeatedAllContainerAndElementShapesRoundtrip() throws Exception {
        LoadedBundle bundle = compileAndLoad(
            ProcessorTestSupport.localDateAdapter(),
            statusEnumSource(),
            plainModeEnumSource(),
            itemMessageSource(),
            src("demo.RepeatedAll", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.annotation.ProtoUseAdapters;
                import io.github.rawvoid.protovia.collect.BooleanArrayList;
                import io.github.rawvoid.protovia.collect.DoubleArrayList;
                import io.github.rawvoid.protovia.collect.FloatArrayList;
                import io.github.rawvoid.protovia.collect.IntArrayList;
                import io.github.rawvoid.protovia.collect.LongArrayList;
                import java.nio.ByteBuffer;
                import java.time.Instant;
                import java.time.LocalDate;
                import java.util.Collection;
                import java.util.LinkedList;
                import java.util.List;
                import java.util.Set;

                @ProtoMessage
                @ProtoUseAdapters(LocalDateEpochDay.class)
                public class RepeatedAll {
                  @ProtoField(number = 1) public List<String> tags;
                  @ProtoField(number = 2) public Set<Integer> uniqueNums;
                  @ProtoField(number = 3) public Collection<Integer> intCollection;
                  @ProtoField(number = 4) public IntArrayList ints;
                  @ProtoField(number = 5) public LongArrayList longs;
                  @ProtoField(number = 6) public FloatArrayList floats;
                  @ProtoField(number = 7) public DoubleArrayList doubles;
                  @ProtoField(number = 8) public BooleanArrayList bools;
                  @ProtoField(number = 9) public LinkedList<Integer> linkedInts;
                  @ProtoField(number = 10) public int[] intArr;
                  @ProtoField(number = 11) public String[] strArr;
                  @ProtoField(number = 12) public byte[][] byteArrs;
                  @ProtoField(number = 13) public List<ByteBuffer> buffers;
                  @ProtoField(number = 14) public List<Item> items;
                  @ProtoField(number = 15) public List<Instant> instants;
                  @ProtoField(number = 16) public List<Status> statuses;
                  @ProtoField(number = 17) public List<PlainMode> modes;
                  @ProtoField(number = 18) public List<LocalDate> dates;
                }
                """));

        JsonCodec<Object> codec = bundle.jsonCodec("demo.RepeatedAllJsonCodec");
        JsonCodec<Object> incDefCodec = codec.withOptions(JsonOptions.builder().includeDefaultValues(true).build());
        JsonCodec<Object> ignoreUnknownCodec = codec.withOptions(JsonOptions.builder().ignoreUnknownFields(true).build());

        // Empty/null omitted by default, printed as [] when includeDefaultValues is true.
        Object empty = bundle.newInstance("demo.RepeatedAll");
        assertEquals("{}", codec.toJson(empty));
        String emptyWithDefaults = incDefCodec.toJson(empty);
        for (String name : List.of(
            "tags", "uniqueNums", "intCollection", "ints", "longs", "floats", "doubles",
            "bools", "linkedInts", "intArr", "strArr", "byteArrs", "buffers", "items",
            "instants", "statuses", "modes", "dates")) {
            assertTrue(emptyWithDefaults.contains("\"" + name + "\":[]"),
                "expected empty array for " + name + " in " + emptyWithDefaults);
        }

        // Null list yields empty list; null array stays null; explicit [] yields zero-length array.
        Object fromNulls = codec.fromJson("{\"tags\":null,\"intArr\":null,\"strArr\":[]}");
        assertEquals(List.of(), getField(fromNulls, "tags"));
        assertNull(getField(fromNulls, "intArr"));
        assertArrayEquals(new String[0], (String[]) getField(fromNulls, "strArr"));
        Object fromEmptyArr = codec.fromJson("{\"intArr\":[]}");
        assertNotNull(getField(fromEmptyArr, "intArr"));
        assertArrayEquals(new int[0], (int[]) getField(fromEmptyArr, "intArr"));

        // Populate all shapes and verify roundtrip.
        Object msg = bundle.newInstance("demo.RepeatedAll");
        setField(msg, "tags", List.of("a", "b"));
        setField(msg, "uniqueNums", Set.of(7, 9));
        setField(msg, "intCollection", new IntArrayList(List.of(10, 20)));
        setField(msg, "ints", new IntArrayList(List.of(1, -2, 3)));
        setField(msg, "longs", new LongArrayList(List.of(4L, -5L)));
        setField(msg, "floats", new FloatArrayList(List.of(1.5F, -2.25F)));
        setField(msg, "doubles", new DoubleArrayList(List.of(3.125D, -4.5D)));
        setField(msg, "bools", new BooleanArrayList(List.of(true, false, true)));
        setField(msg, "linkedInts", new LinkedList<>(List.of(11, 22)));
        setField(msg, "intArr", new int[]{5, 6, 7});
        setField(msg, "strArr", new String[]{"x", "y"});
        setField(msg, "byteArrs", new byte[][]{{1, 2}, {3, 4, 5}});
        setField(msg, "buffers", List.of(
            ByteBuffer.wrap(new byte[]{10, 11}),
            ByteBuffer.wrap(new byte[]{12})));
        setField(msg, "items", List.of(
            bundle.newItem("one", 1),
            bundle.newItem("two", 2)));
        Instant t1 = Instant.parse("2025-01-02T03:04:05Z");
        Instant t2 = Instant.parse("2026-06-07T08:09:10.123Z");
        setField(msg, "instants", List.of(t1, t2));
        Object statusActive = bundle.enumConstant("demo.Status", "ACTIVE");
        Object statusUnknown = bundle.enumConstant("demo.Status", "UNKNOWN");
        Object modeOn = bundle.enumConstant("demo.PlainMode", "ON");
        setField(msg, "statuses", List.of(statusActive, statusUnknown));
        setField(msg, "modes", List.of(modeOn));
        LocalDate d1 = LocalDate.of(2024, 2, 29);
        LocalDate d2 = LocalDate.of(1970, 1, 1);
        setField(msg, "dates", List.of(d1, d2));

        String json = codec.toJson(msg);
        Object decoded = codec.fromJson(json);

        assertEquals(List.of("a", "b"), getField(decoded, "tags"));
        assertEquals(Set.of(7, 9), getField(decoded, "uniqueNums"));
        assertInstanceOf(IntArrayList.class, getField(decoded, "intCollection"));
        assertEquals(List.of(10, 20), getField(decoded, "intCollection"));
        assertInstanceOf(IntArrayList.class, getField(decoded, "ints"));
        assertEquals(new IntArrayList(List.of(1, -2, 3)), getField(decoded, "ints"));
        assertInstanceOf(LongArrayList.class, getField(decoded, "longs"));
        assertEquals(new LongArrayList(List.of(4L, -5L)), getField(decoded, "longs"));
        assertInstanceOf(FloatArrayList.class, getField(decoded, "floats"));
        assertEquals(new FloatArrayList(List.of(1.5F, -2.25F)), getField(decoded, "floats"));
        assertInstanceOf(DoubleArrayList.class, getField(decoded, "doubles"));
        assertEquals(new DoubleArrayList(List.of(3.125D, -4.5D)), getField(decoded, "doubles"));
        assertInstanceOf(BooleanArrayList.class, getField(decoded, "bools"));
        assertEquals(new BooleanArrayList(List.of(true, false, true)), getField(decoded, "bools"));
        assertInstanceOf(LinkedList.class, getField(decoded, "linkedInts"));
        assertEquals(List.of(11, 22), getField(decoded, "linkedInts"));
        assertArrayEquals(new int[]{5, 6, 7}, (int[]) getField(decoded, "intArr"));
        assertArrayEquals(new String[]{"x", "y"}, (String[]) getField(decoded, "strArr"));
        assertTrue(Arrays.deepEquals(new byte[][]{{1, 2}, {3, 4, 5}}, (byte[][]) getField(decoded, "byteArrs")));
        @SuppressWarnings("unchecked")
        List<ByteBuffer> decodedBufs = (List<ByteBuffer>) getField(decoded, "buffers");
        assertEquals(2, decodedBufs.size());
        assertArrayEquals(new byte[]{10, 11}, remainingBytes(decodedBufs.get(0)));
        assertArrayEquals(new byte[]{12}, remainingBytes(decodedBufs.get(1)));
        @SuppressWarnings("unchecked")
        List<Object> decodedItems = (List<Object>) getField(decoded, "items");
        assertEquals(2, decodedItems.size());
        assertEquals("one", getField(decodedItems.get(0), "name"));
        assertEquals(2, getField(decodedItems.get(1), "count"));
        assertEquals(List.of(t1, t2), getField(decoded, "instants"));
        assertEquals(List.of(statusActive, statusUnknown), getField(decoded, "statuses"));
        assertEquals(List.of(modeOn), getField(decoded, "modes"));
        assertEquals(List.of(d1, d2), getField(decoded, "dates"));

        // Unknown enum strings skipped only when ignoreUnknownFields is true; unknown ints always skipped.
        assertProtoError(ProtoException.Kind.DECODE_ERROR, () ->
            codec.fromJson("{\"statuses\":[\"STATUS_ACTIVE\",\"NOPE\"]}"));
        Object skippedEnums = ignoreUnknownCodec.fromJson(
            "{\"statuses\":[\"STATUS_ACTIVE\",\"NOPE\",999],\"modes\":[\"PLAIN_MODE_ON\",\"BAD\",888]}");
        assertEquals(List.of(statusActive), getField(skippedEnums, "statuses"));
        assertEquals(List.of(modeOn), getField(skippedEnums, "modes"));
        Object skippedIntsStrict = codec.fromJson(
            "{\"statuses\":[\"STATUS_ACTIVE\",999],\"modes\":[999,\"PLAIN_MODE_ON\"]}");
        assertEquals(List.of(statusActive), getField(skippedIntsStrict, "statuses"));
        assertEquals(List.of(modeOn), getField(skippedIntsStrict, "modes"));

        // printEnumsAsInts = true on repeated enums.
        JsonCodec<Object> enumIntsCodec = codec.withOptions(JsonOptions.builder().printEnumsAsInts(true).build());
        String enumIntsJson = enumIntsCodec.toJson(msg);
        assertTrue(enumIntsJson.contains("\"statuses\":[1,0]"), enumIntsJson);
        assertTrue(enumIntsJson.contains("\"modes\":[1]"), enumIntsJson);
        Object enumIntsDecoded = enumIntsCodec.fromJson(enumIntsJson);
        assertEquals(List.of(statusActive, statusUnknown), getField(enumIntsDecoded, "statuses"));
        assertEquals(List.of(modeOn), getField(enumIntsDecoded, "modes"));
    }

    @Test
    void repeatedPreInitializedOverwriteAndNullElementRejection() throws Exception {
        LoadedBundle bundle = compileAndLoad(
            nullableDateAdapterSource(),
            src("demo.RepeatedEdge", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.annotation.ProtoUseAdapters;
                import java.time.LocalDate;
                import java.util.ArrayList;
                import java.util.LinkedList;
                import java.util.List;

                @ProtoMessage
                @ProtoUseAdapters(NullableDateAdapter.class)
                public class RepeatedEdge {
                  @ProtoField(number = 1) public List<String> tags = new ArrayList<>(List.of("init"));
                  @ProtoField(number = 2) public LinkedList<Integer> linkedInts;
                  @ProtoField(number = 3) public List<LocalDate> dates;
                  @ProtoField(number = 4) public String[] strArr;
                  @ProtoField(number = 5) public byte[][] byteArrs;
                }
                """));

        JsonCodec<Object> codec = bundle.jsonCodec("demo.RepeatedEdgeJsonCodec");

        // Pre-initialized list is overwritten on present field, cleared on [], preserved on absent {}.
        assertEquals(List.of("b"), getField(codec.fromJson("{\"tags\":[\"b\"]}"), "tags"));
        assertEquals(List.of(), getField(codec.fromJson("{\"tags\":[]}"), "tags"));
        assertEquals(List.of("init"), getField(codec.fromJson("{}"), "tags"));

        // Null element rejected on encode.
        Object nullTag = bundle.newInstance("demo.RepeatedEdge");
        setField(nullTag, "tags", new ArrayList<>(Arrays.asList("a", null)));
        assertProtoError(ProtoException.Kind.ENCODE_ERROR, () -> codec.toJson(nullTag));

        Object nullLinkedInt = bundle.newInstance("demo.RepeatedEdge");
        setField(nullLinkedInt, "linkedInts", new LinkedList<>(Arrays.asList(1, null)));
        assertProtoError(ProtoException.Kind.ENCODE_ERROR, () -> codec.toJson(nullLinkedInt));

        Object nullDate = bundle.newInstance("demo.RepeatedEdge");
        setField(nullDate, "dates", new ArrayList<>(Arrays.asList(LocalDate.of(2020, 1, 1), null)));
        assertProtoError(ProtoException.Kind.ENCODE_ERROR, () -> codec.toJson(nullDate));

        Object nullWireDate = bundle.newInstance("demo.RepeatedEdge");
        setField(nullWireDate, "dates", List.of(LocalDate.of(1900, 1, 1)));
        assertProtoError(ProtoException.Kind.ENCODE_ERROR, () -> codec.toJson(nullWireDate));

        Object nullStrArr = bundle.newInstance("demo.RepeatedEdge");
        setField(nullStrArr, "strArr", new String[]{"ok", null});
        assertProtoError(ProtoException.Kind.ENCODE_ERROR, () -> codec.toJson(nullStrArr));

        Object nullByteArr = bundle.newInstance("demo.RepeatedEdge");
        setField(nullByteArr, "byteArrs", new byte[][]{{1}, null});
        assertProtoError(ProtoException.Kind.ENCODE_ERROR, () -> codec.toJson(nullByteArr));

        // Null element rejected on decode.
        assertProtoError(ProtoException.Kind.DECODE_ERROR, () -> codec.fromJson("{\"tags\":[\"a\",null]}"));
        assertProtoError(ProtoException.Kind.DECODE_ERROR, () -> codec.fromJson("{\"linkedInts\":[1,null]}"));
        assertProtoError(ProtoException.Kind.DECODE_ERROR, () -> codec.fromJson("{\"dates\":[0,null]}"));
        assertProtoError(ProtoException.Kind.DECODE_ERROR, () -> codec.fromJson("{\"strArr\":[\"a\",null]}"));
        assertProtoError(ProtoException.Kind.DECODE_ERROR, () -> codec.fromJson("{\"byteArrs\":[\"AQ==\",null]}"));
    }

    // ---- 2. Maps ----

    @Test
    void mapAllKeyTypesOrderingDefaultsAndOverwrite() throws Exception {
        LoadedBundle bundle = compileAndLoad(
            statusEnumSource(),
            itemMessageSource(),
            src("demo.MapsAll", """
                package demo;
                import io.github.rawvoid.protovia.ProtoType;
                import io.github.rawvoid.protovia.annotation.ProtoDeterministic;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import java.util.LinkedHashMap;
                import java.util.Map;

                @ProtoMessage
                public class MapsAll {
                  @ProtoField(number = 1) public Map<String, Integer> strMap;
                  @ProtoField(number = 2) public Map<Boolean, String> boolMap;
                  @ProtoField(number = 3, keyType = ProtoType.INT32) public Map<Integer, String> int32Map;
                  @ProtoField(number = 4, keyType = ProtoType.SINT32) public Map<Integer, String> sint32Map;
                  @ProtoField(number = 5, keyType = ProtoType.SFIXED32) public Map<Integer, String> sfixed32Map;
                  @ProtoField(number = 6, keyType = ProtoType.UINT32) public Map<Integer, String> uint32Map;
                  @ProtoField(number = 7, keyType = ProtoType.FIXED32) public Map<Integer, String> fixed32Map;
                  @ProtoField(number = 8, keyType = ProtoType.INT64) public Map<Long, String> int64Map;
                  @ProtoField(number = 9, keyType = ProtoType.SINT64) public Map<Long, String> sint64Map;
                  @ProtoField(number = 10, keyType = ProtoType.SFIXED64) public Map<Long, String> sfixed64Map;
                  @ProtoField(number = 11, keyType = ProtoType.UINT64) public Map<Long, String> uint64Map;
                  @ProtoField(number = 12, keyType = ProtoType.FIXED64) public Map<Long, String> fixed64Map;
                  @ProtoField(number = 13) @ProtoDeterministic public Map<String, Integer> detStrMap;
                  @ProtoField(number = 14) public Map<String, Integer> preInit = new LinkedHashMap<>(Map.of("init", 1));
                  @ProtoField(number = 15) public Map<String, Boolean> boolValMap;
                  @ProtoField(number = 16) public Map<String, Status> enumValMap;
                  @ProtoField(number = 17) public Map<String, Item> msgValMap;
                }
                """));

        JsonCodec<Object> codec = bundle.jsonCodec("demo.MapsAllJsonCodec");
        JsonCodec<Object> incDefCodec = codec.withOptions(JsonOptions.builder().includeDefaultValues(true).build());
        JsonCodec<Object> sortedCodec = codec.withOptions(JsonOptions.builder().sortMapKeys(true).build());

        // Empty maps printed as {} with includeDefaultValues, omitted otherwise (preInit still non-empty).
        Object blank = bundle.newInstance("demo.MapsAll");
        setField(blank, "preInit", new LinkedHashMap<>());
        assertEquals("{}", codec.toJson(blank));
        String blankDefaults = incDefCodec.toJson(blank);
        assertTrue(blankDefaults.contains("\"strMap\":{}"));
        assertTrue(blankDefaults.contains("\"uint64Map\":{}"));
        assertTrue(blankDefaults.contains("\"preInit\":{}"));

        // Null map yields empty map.
        Object fromNull = codec.fromJson("{\"strMap\":null}");
        assertEquals(Map.of(), getField(fromNull, "strMap"));

        // Pre-initialized map is overwritten on decode, not merged.
        assertEquals(Map.of("b", 2), getField(codec.fromJson("{\"preInit\":{\"b\":2}}"), "preInit"));
        assertEquals(Map.of(), getField(codec.fromJson("{\"preInit\":{}}"), "preInit"));
        assertEquals(Map.of("init", 1), getField(codec.fromJson("{}"), "preInit"));

        // All 12 key types roundtrip, including unsigned max values.
        Object msg = bundle.newInstance("demo.MapsAll");
        Map<String, Integer> strMap = new LinkedHashMap<>();
        strMap.put("\uD83D\uDE00", 2);
        strMap.put("\uE000", 1);
        strMap.put("a", 0); // default value 0 must still be emitted
        setField(msg, "strMap", strMap);
        setField(msg, "boolMap", new LinkedHashMap<>(Map.of(false, "", true, "yes")));

        Map<Integer, String> signed32 = new LinkedHashMap<>();
        signed32.put(1, "one");
        signed32.put(-1, "neg");
        setField(msg, "int32Map", signed32);
        setField(msg, "sint32Map", signed32);
        setField(msg, "sfixed32Map", signed32);

        Map<Integer, String> unsigned32 = new LinkedHashMap<>();
        unsigned32.put(1, "one");
        unsigned32.put(0xFFFFFFFF, "max");
        setField(msg, "uint32Map", unsigned32);
        setField(msg, "fixed32Map", unsigned32);

        Map<Long, String> signed64 = new LinkedHashMap<>();
        signed64.put(1L, "one");
        signed64.put(-1L, "neg");
        setField(msg, "int64Map", signed64);
        setField(msg, "sint64Map", signed64);
        setField(msg, "sfixed64Map", signed64);

        Map<Long, String> unsigned64 = new LinkedHashMap<>();
        unsigned64.put(1L, "one");
        unsigned64.put(0xFFFFFFFFFFFFFFFFL, "max");
        setField(msg, "uint64Map", unsigned64);
        setField(msg, "fixed64Map", unsigned64);

        // @ProtoDeterministic sorts UTF-8 order even when sortMapKeys == false.
        Map<String, Integer> detMap = new LinkedHashMap<>();
        detMap.put("\uD83D\uDE00", 20);
        detMap.put("\uE000", 10);
        setField(msg, "detStrMap", detMap);

        setField(msg, "boolValMap", Map.of("f", false));
        Object statusActive = bundle.enumConstant("demo.Status", "ACTIVE");
        Object statusUnknown = bundle.enumConstant("demo.Status", "UNKNOWN");
        Map<String, Object> enumValMap = new LinkedHashMap<>();
        enumValMap.put("z", statusUnknown);
        enumValMap.put("a", statusActive);
        setField(msg, "enumValMap", enumValMap);
        setField(msg, "msgValMap", Map.of("e", bundle.newItem("", 0)));

        // Unsorted still emits detStrMap in UTF-8 order (\uE000 before \uD83D\uDE00) and default values.
        String unsortedJson = codec.toJson(msg);
        assertTrue(unsortedJson.contains("\"detStrMap\":{\"\uE000\":10,\"\uD83D\uDE00\":20}"),
            "expected @ProtoDeterministic UTF-8 order in " + unsortedJson);
        assertTrue(unsortedJson.contains("\"a\":0"));
        assertTrue(unsortedJson.contains("\"false\":\"\""));
        assertTrue(unsortedJson.contains("\"f\":false"));
        assertTrue(unsortedJson.contains("\"z\":\"STATUS_UNKNOWN\""));
        assertTrue(unsortedJson.contains("\"a\":\"STATUS_ACTIVE\""));
        assertTrue(unsortedJson.contains("\"e\":{}"));

        // Sorted verifies UTF-8 code-point ordering AND signed vs unsigned numeric key ordering.
        String sortedJson = sortedCodec.toJson(msg);
        assertTrue(sortedJson.contains("\"strMap\":{\"a\":0,\"\uE000\":1,\"\uD83D\uDE00\":2}"),
            "expected UTF-8 code-point key order in " + sortedJson);
        assertTrue(sortedJson.contains("\"int32Map\":{\"-1\":\"neg\",\"1\":\"one\"}"));
        assertTrue(sortedJson.contains("\"sint32Map\":{\"-1\":\"neg\",\"1\":\"one\"}"));
        assertTrue(sortedJson.contains("\"sfixed32Map\":{\"-1\":\"neg\",\"1\":\"one\"}"));
        assertTrue(sortedJson.contains("\"uint32Map\":{\"1\":\"one\",\"4294967295\":\"max\"}"));
        assertTrue(sortedJson.contains("\"fixed32Map\":{\"1\":\"one\",\"4294967295\":\"max\"}"));
        assertTrue(sortedJson.contains("\"int64Map\":{\"-1\":\"neg\",\"1\":\"one\"}"));
        assertTrue(sortedJson.contains("\"sint64Map\":{\"-1\":\"neg\",\"1\":\"one\"}"));
        assertTrue(sortedJson.contains("\"sfixed64Map\":{\"-1\":\"neg\",\"1\":\"one\"}"));
        assertTrue(sortedJson.contains("\"uint64Map\":{\"1\":\"one\",\"18446744073709551615\":\"max\"}"));
        assertTrue(sortedJson.contains("\"fixed64Map\":{\"1\":\"one\",\"18446744073709551615\":\"max\"}"));
        assertTrue(sortedJson.contains("\"boolMap\":{\"false\":\"\",\"true\":\"yes\"}"));

        // printEnumsAsInts = true on map-value enums (both zero and non-zero values).
        JsonCodec<Object> sortedIntEnumsCodec = codec.withOptions(JsonOptions.builder()
            .sortMapKeys(true)
            .printEnumsAsInts(true)
            .build());
        String sortedIntEnumsJson = sortedIntEnumsCodec.toJson(msg);
        assertTrue(sortedIntEnumsJson.contains("\"enumValMap\":{\"a\":1,\"z\":0}"), sortedIntEnumsJson);
        assertEquals(enumValMap, getField(sortedIntEnumsCodec.fromJson(sortedIntEnumsJson), "enumValMap"));

        Object decoded = sortedCodec.fromJson(sortedJson);
        assertEquals(strMap, getField(decoded, "strMap"));
        assertEquals(Map.of(false, "", true, "yes"), getField(decoded, "boolMap"));
        assertEquals(signed32, getField(decoded, "int32Map"));
        assertEquals(signed32, getField(decoded, "sint32Map"));
        assertEquals(signed32, getField(decoded, "sfixed32Map"));
        assertEquals(unsigned32, getField(decoded, "uint32Map"));
        assertEquals(unsigned32, getField(decoded, "fixed32Map"));
        assertEquals(signed64, getField(decoded, "int64Map"));
        assertEquals(signed64, getField(decoded, "sint64Map"));
        assertEquals(signed64, getField(decoded, "sfixed64Map"));
        assertEquals(unsigned64, getField(decoded, "uint64Map"));
        assertEquals(unsigned64, getField(decoded, "fixed64Map"));
        assertEquals(detMap, getField(decoded, "detStrMap"));
        assertEquals(Map.of("f", false), getField(decoded, "boolValMap"));
        assertEquals(enumValMap, getField(decoded, "enumValMap"));
        @SuppressWarnings("unchecked")
        Map<String, Object> decodedMsgs = (Map<String, Object>) getField(decoded, "msgValMap");
        assertNull(getField(decodedMsgs.get("e"), "name"));
        assertEquals(0, getField(decodedMsgs.get("e"), "count"));
    }

    @Test
    void mapSurrogateNullsAdaptedAndNegativeZeroRejection() throws Exception {
        LoadedBundle bundle = compileAndLoad(
            nullableKeyAdapterSource(),
            nullableDateAdapterSource(),
            statusEnumSource(),
            itemMessageSource(),
            src("demo.MapEdge", """
                package demo;
                import io.github.rawvoid.protovia.ProtoType;
                import io.github.rawvoid.protovia.annotation.ProtoDeterministic;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import java.time.LocalDate;
                import java.util.Map;

                @ProtoMessage
                public class MapEdge {
                  @ProtoField(number = 1) public Map<String, Integer> strMap;
                  @ProtoField(number = 2) @ProtoDeterministic public Map<String, Integer> detStrMap;
                  @ProtoField(number = 3, keyAdapter = NullableKeyAdapter.class, valueAdapter = NullableDateAdapter.class)
                  public Map<String, LocalDate> adaptedMap;
                  @ProtoField(number = 4, keyType = ProtoType.INT32) public Map<Integer, String> int32Map;
                  @ProtoField(number = 5, keyType = ProtoType.SINT32) public Map<Integer, String> sint32Map;
                  @ProtoField(number = 6, keyType = ProtoType.SFIXED32) public Map<Integer, String> sfixed32Map;
                  @ProtoField(number = 7, keyType = ProtoType.UINT32) public Map<Integer, String> uint32Map;
                  @ProtoField(number = 8, keyType = ProtoType.FIXED32) public Map<Integer, String> fixed32Map;
                  @ProtoField(number = 9, keyType = ProtoType.INT64) public Map<Long, String> int64Map;
                  @ProtoField(number = 10, keyType = ProtoType.SINT64) public Map<Long, String> sint64Map;
                  @ProtoField(number = 11, keyType = ProtoType.SFIXED64) public Map<Long, String> sfixed64Map;
                  @ProtoField(number = 12, keyType = ProtoType.UINT64) public Map<Long, String> uint64Map;
                  @ProtoField(number = 13, keyType = ProtoType.FIXED64) public Map<Long, String> fixed64Map;
                  @ProtoField(number = 14) public Map<String, Status> enumMap;
                  @ProtoField(number = 15) public Map<String, Item> msgMap;
                }
                """));

        JsonCodec<Object> codec = bundle.jsonCodec("demo.MapEdgeJsonCodec");
        JsonCodec<Object> sortedCodec = codec.withOptions(JsonOptions.builder().sortMapKeys(true).build());

        // Unpaired surrogate keys with sortMapKeys == true throw ENCODE_ERROR (never TimSort IAE).
        Object surrogate = bundle.newInstance("demo.MapEdge");
        Map<String, Integer> surMap = new LinkedHashMap<>();
        surMap.put("a", 1);
        surMap.put("\uE000", 2);
        surMap.put("\uD83D\uDE00", 3);
        surMap.put("\uD800", 4);
        surMap.put("\uDFFF", 5);
        surMap.put("\uFFFF", 6);
        setField(surrogate, "strMap", surMap);
        assertProtoError(ProtoException.Kind.ENCODE_ERROR, () -> sortedCodec.toJson(surrogate));

        // Adapted map roundtrip.
        Object adapted = bundle.newInstance("demo.MapEdge");
        LocalDate d1 = LocalDate.of(2025, 3, 15);
        LocalDate d2 = LocalDate.of(2024, 1, 2);
        setField(adapted, "adaptedMap", new LinkedHashMap<>(Map.of("k2", d2, "k1", d1)));
        String adaptedJson = sortedCodec.toJson(adapted);
        assertEquals("{\"adaptedMap\":{\"w:k1\":" + d1.toEpochDay() + ",\"w:k2\":" + d2.toEpochDay() + "}}", adaptedJson);
        assertEquals(Map.of("k1", d1, "k2", d2), getField(codec.fromJson(adaptedJson), "adaptedMap"));

        // Null adapted key / value rejected on BOTH unsorted and sorted paths.
        Object badAdaptedKey = bundle.newInstance("demo.MapEdge");
        setField(badAdaptedKey, "adaptedMap", Map.of("NULL_KEY", d1));
        assertProtoError(ProtoException.Kind.ENCODE_ERROR, () -> codec.toJson(badAdaptedKey));
        assertProtoError(ProtoException.Kind.ENCODE_ERROR, () -> sortedCodec.toJson(badAdaptedKey));

        Object badAdaptedVal = bundle.newInstance("demo.MapEdge");
        setField(badAdaptedVal, "adaptedMap", Map.of("ok", LocalDate.of(1900, 1, 1)));
        assertProtoError(ProtoException.Kind.ENCODE_ERROR, () -> codec.toJson(badAdaptedVal));
        assertProtoError(ProtoException.Kind.ENCODE_ERROR, () -> sortedCodec.toJson(badAdaptedVal));

        // Null keys and values rejected on BOTH sorted and unsorted paths (including @ProtoDeterministic).
        Map<String, Integer> nullKeyMap = new HashMap<>();
        nullKeyMap.put(null, 1);
        Object nk = bundle.newInstance("demo.MapEdge");
        setField(nk, "strMap", nullKeyMap);
        assertProtoError(ProtoException.Kind.ENCODE_ERROR, () -> codec.toJson(nk));
        assertProtoError(ProtoException.Kind.ENCODE_ERROR, () -> sortedCodec.toJson(nk));
        Object nkDet = bundle.newInstance("demo.MapEdge");
        setField(nkDet, "detStrMap", nullKeyMap);
        assertProtoError(ProtoException.Kind.ENCODE_ERROR, () -> codec.toJson(nkDet));

        Map<String, Integer> nullValMap = new HashMap<>();
        nullValMap.put("a", null);
        Object nv = bundle.newInstance("demo.MapEdge");
        setField(nv, "strMap", nullValMap);
        assertProtoError(ProtoException.Kind.ENCODE_ERROR, () -> codec.toJson(nv));
        assertProtoError(ProtoException.Kind.ENCODE_ERROR, () -> sortedCodec.toJson(nv));
        Object nvDet = bundle.newInstance("demo.MapEdge");
        setField(nvDet, "detStrMap", nullValMap);
        assertProtoError(ProtoException.Kind.ENCODE_ERROR, () -> codec.toJson(nvDet));

        // Null map value rejected on decode.
        assertProtoError(ProtoException.Kind.DECODE_ERROR, () -> codec.fromJson("{\"strMap\":{\"a\":null}}"));
        assertProtoError(ProtoException.Kind.DECODE_ERROR, () -> codec.fromJson("{\"enumMap\":{\"a\":null}}"));
        assertProtoError(ProtoException.Kind.DECODE_ERROR, () -> codec.fromJson("{\"msgMap\":{\"a\":null}}"));

        // "-0" rejected on all signed and unsigned numeric map keys.
        for (String field : List.of(
            "int32Map", "sint32Map", "sfixed32Map", "uint32Map", "fixed32Map",
            "int64Map", "sint64Map", "sfixed64Map", "uint64Map", "fixed64Map")) {
            assertProtoError(ProtoException.Kind.DECODE_ERROR, () ->
                codec.fromJson("{\"" + field + "\":{\"-0\":\"x\"}}"));
        }
    }

    @Test
    void mapDuplicateKeysIncludingAllFourEnumCases() throws Exception {
        LoadedBundle bundle = compileAndLoad(
            statusEnumSource(),
            plainModeEnumSource(),
            src("demo.DupMap", """
                package demo;
                import io.github.rawvoid.protovia.ProtoType;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import java.util.Map;

                @ProtoMessage
                public class DupMap {
                  @ProtoField(number = 1) public Map<String, Integer> strMap;
                  @ProtoField(number = 2, keyType = ProtoType.UINT32) public Map<Integer, String> uint32Map;
                  @ProtoField(number = 3) public Map<String, Status> statusMap;
                  @ProtoField(number = 4) public Map<String, PlainMode> modeMap;
                }
                """));

        JsonCodec<Object> codec = bundle.jsonCodec("demo.DupMapJsonCodec");
        JsonCodec<Object> ignoreUnknown = codec.withOptions(JsonOptions.builder().ignoreUnknownFields(true).build());

        assertProtoError(ProtoException.Kind.DECODE_ERROR, () ->
            codec.fromJson("{\"strMap\":{\"k\":1,\"k\":2}}"));
        assertProtoError(ProtoException.Kind.DECODE_ERROR, () ->
            codec.fromJson("{\"uint32Map\":{\"4294967295\":\"a\",\"4294967295\":\"b\"}}"));

        // Enum WITH @ProtoUnrecognized: all 4 duplicate-key combinations.
        assertProtoError(ProtoException.Kind.DECODE_ERROR, () ->
            codec.fromJson("{\"statusMap\":{\"k\":\"STATUS_ACTIVE\",\"k\":\"STATUS_UNKNOWN\"}}"));
        assertProtoError(ProtoException.Kind.DECODE_ERROR, () ->
            codec.fromJson("{\"statusMap\":{\"k\":\"STATUS_ACTIVE\",\"k\":999}}"));
        assertProtoError(ProtoException.Kind.DECODE_ERROR, () ->
            codec.fromJson("{\"statusMap\":{\"k\":999,\"k\":\"STATUS_ACTIVE\"}}"));
        assertProtoError(ProtoException.Kind.DECODE_ERROR, () ->
            codec.fromJson("{\"statusMap\":{\"k\":999,\"k\":888}}"));
        assertProtoError(ProtoException.Kind.DECODE_ERROR, () ->
            ignoreUnknown.fromJson("{\"statusMap\":{\"k\":\"NOPE\",\"k\":\"NOPE\"}}"));
        assertProtoError(ProtoException.Kind.DECODE_ERROR, () ->
            ignoreUnknown.fromJson("{\"statusMap\":{\"k\":\"STATUS_ACTIVE\",\"k\":\"NOPE\"}}"));
        assertProtoError(ProtoException.Kind.DECODE_ERROR, () ->
            ignoreUnknown.fromJson("{\"statusMap\":{\"k\":\"NOPE\",\"k\":\"STATUS_ACTIVE\"}}"));

        // Enum WITHOUT @ProtoUnrecognized: all 4 duplicate-key combinations.
        assertProtoError(ProtoException.Kind.DECODE_ERROR, () ->
            codec.fromJson("{\"modeMap\":{\"k\":\"PLAIN_MODE_ON\",\"k\":\"PLAIN_MODE_OFF\"}}"));
        assertProtoError(ProtoException.Kind.DECODE_ERROR, () ->
            codec.fromJson("{\"modeMap\":{\"k\":\"PLAIN_MODE_ON\",\"k\":999}}"));
        assertProtoError(ProtoException.Kind.DECODE_ERROR, () ->
            codec.fromJson("{\"modeMap\":{\"k\":999,\"k\":\"PLAIN_MODE_ON\"}}"));
        assertProtoError(ProtoException.Kind.DECODE_ERROR, () ->
            codec.fromJson("{\"modeMap\":{\"k\":999,\"k\":888}}"));
        assertProtoError(ProtoException.Kind.DECODE_ERROR, () ->
            ignoreUnknown.fromJson("{\"modeMap\":{\"k\":\"NOPE\",\"k\":\"NOPE\"}}"));
    }

    @Test
    void mapByteBufferAndAdaptedBytesValuePreserveBufferBounds() throws Exception {
        LoadedBundle bundle = compileAndLoad(
            STRICT_UNCHECKED,
            src("demo.BytesBox", """
                package demo;
                import java.util.Arrays;

                public final class BytesBox {
                  public final byte[] data;
                  public BytesBox(byte[] data) { this.data = data; }
                  @Override public boolean equals(Object o) {
                    return o instanceof BytesBox other && Arrays.equals(data, other.data);
                  }
                  @Override public int hashCode() { return Arrays.hashCode(data); }
                }
                """),
            src("demo.BytesBoxAdapter", """
                package demo;
                import io.github.rawvoid.protovia.ProtoType;
                import io.github.rawvoid.protovia.annotation.ProtoScalar;
                import io.github.rawvoid.protovia.ProtoAdapter;

                @ProtoScalar(ProtoType.BYTES)
                public final class BytesBoxAdapter implements ProtoAdapter<BytesBox, byte[]> {
                  public static final BytesBoxAdapter INSTANCE = new BytesBoxAdapter();
                  private BytesBoxAdapter() {}
                  @Override public byte[] toWire(BytesBox value) {
                    return value.data.length == 0 ? null : value.data;
                  }
                  @Override public BytesBox fromWire(byte[] wire) {
                    return new BytesBox(wire);
                  }
                }
                """),
            src("demo.BytesMaps", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import java.nio.ByteBuffer;
                import java.util.Map;

                @ProtoMessage
                public class BytesMaps {
                  @ProtoField(number = 1) public Map<String, ByteBuffer> bufMap;
                  @ProtoField(number = 2, valueAdapter = BytesBoxAdapter.class)
                  public Map<String, BytesBox> adaptedBytesMap;
                }
                """));

        String genSrc = bundle.generatedSource("demo.BytesMapsJsonCodec");
        assertTrue(genSrc.contains("ByteBuffer.wrap(JsonSpi.readBytesUtf8(reader))"), genSrc);
        assertTrue(genSrc.contains("ByteBuffer.wrap(JsonSpi.readBytesStr(reader))"), genSrc);
        assertTrue(genSrc.contains("JsonSpi.readBytesUtf8(reader)"), genSrc);
        assertTrue(genSrc.contains("JsonSpi.readBytesStr(reader)"), genSrc);

        JsonCodec<Object> codec = bundle.jsonCodec("demo.BytesMapsJsonCodec");
        JsonCodec<Object> sortedCodec = codec.withOptions(JsonOptions.builder().sortMapKeys(true).build());
        Constructor<?> boxCtor = bundle.loadClass("demo.BytesBox").getConstructor(byte[].class);

        byte[] backing = {9, 9, 1, 2, 3, 4, 8, 8};
        ByteBuffer heapSlice = ByteBuffer.wrap(backing, 2, 4);
        ByteBuffer direct = ByteBuffer.allocateDirect(6);
        direct.put((byte) 7).put(new byte[]{5, 6, 7, 8}).put((byte) 8);
        direct.position(1).limit(5);

        Map<String, ByteBuffer> bufMap = new LinkedHashMap<>();
        bufMap.put("heap", heapSlice);
        bufMap.put("direct", direct);

        Object boxA = boxCtor.newInstance((Object) new byte[]{10, 11});
        Object boxB = boxCtor.newInstance((Object) new byte[]{12, 13, 14});
        Map<String, Object> adaptedMap = new LinkedHashMap<>();
        adaptedMap.put("b", boxB);
        adaptedMap.put("a", boxA);

        Object msg = bundle.newInstance("demo.BytesMaps");
        setField(msg, "bufMap", bufMap);
        setField(msg, "adaptedBytesMap", adaptedMap);

        for (JsonCodec<Object> c : List.of(codec, sortedCodec)) {
            String json = c.toJson(msg);
            assertEquals(2, heapSlice.position());
            assertEquals(6, heapSlice.limit());
            assertEquals(1, direct.position());
            assertEquals(5, direct.limit());

            Object decoded = c.fromJson(json);
            @SuppressWarnings("unchecked")
            Map<String, ByteBuffer> decodedBufs = (Map<String, ByteBuffer>) getField(decoded, "bufMap");
            assertEquals(2, decodedBufs.size());
            assertArrayEquals(new byte[]{1, 2, 3, 4}, remainingBytes(decodedBufs.get("heap")));
            assertArrayEquals(new byte[]{5, 6, 7, 8}, remainingBytes(decodedBufs.get("direct")));
            assertEquals(adaptedMap, getField(decoded, "adaptedBytesMap"));
        }

        // Adapted BYTES map value returning null wire throws ENCODE_ERROR on both unsorted and sorted paths.
        Object badAdapted = bundle.newInstance("demo.BytesMaps");
        setField(badAdapted, "adaptedBytesMap", Map.of("bad", boxCtor.newInstance((Object) new byte[0])));
        assertProtoError(ProtoException.Kind.ENCODE_ERROR, () -> codec.toJson(badAdapted));
        assertProtoError(ProtoException.Kind.ENCODE_ERROR, () -> sortedCodec.toJson(badAdapted));
    }

    // ---- 3. Oneofs ----

    @Test
    void oneofAllShapesEnumSkipNullAndConflictRules() throws Exception {
        LoadedBundle bundle = compileAndLoad(
            nullableDateAdapterSource(),
            statusEnumSource(),
            plainModeEnumSource(),
            itemMessageSource(),
            src("demo.OneofHost", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.annotation.ProtoOneof;
                import io.github.rawvoid.protovia.annotation.ProtoUseAdapters;
                import io.github.rawvoid.protovia.wkt.Int32Value;
                import java.nio.ByteBuffer;
                import java.time.Instant;
                import java.time.LocalDate;

                @ProtoMessage
                @ProtoUseAdapters(NullableDateAdapter.class)
                public class OneofHost {
                  public record EmptyCase() {}
                  public record WrappedItem(Item value) {}
                  public record WrappedText(String value) {}
                  public record WrappedDate(LocalDate value) {}
                  public record WrappedMode(PlainMode value) {}
                  public record WrappedStatus(Status value) {}

                  @ProtoOneof({
                    @ProtoOneof.Case(number = 1, of = EmptyCase.class, name = "empty"),
                    @ProtoOneof.Case(number = 2, of = Item.class, name = "self_item"),
                    @ProtoOneof.Case(number = 3, of = WrappedItem.class, name = "wrapped_item"),
                    @ProtoOneof.Case(number = 4, of = Int32Value.class, name = "int_wkt"),
                    @ProtoOneof.Case(number = 5, of = Instant.class, name = "instant_wkt"),
                    @ProtoOneof.Case(number = 6, of = Status.class, name = "enum_case"),
                    @ProtoOneof.Case(number = 7, of = WrappedMode.class, name = "wrapped_enum"),
                    @ProtoOneof.Case(number = 8, of = Integer.class, name = "other"),
                    @ProtoOneof.Case(number = 9, of = WrappedText.class, name = "text"),
                    @ProtoOneof.Case(number = 10, of = byte[].class, name = "raw_bytes"),
                    @ProtoOneof.Case(number = 11, of = ByteBuffer.class, name = "buf_bytes"),
                    @ProtoOneof.Case(number = 12, of = WrappedDate.class, name = "wrapped_date"),
                    @ProtoOneof.Case(number = 13, of = WrappedStatus.class, name = "wrapped_open_enum")
                  })
                  public Object choice;
                }
                """));

        JsonCodec<Object> codec = bundle.jsonCodec("demo.OneofHostJsonCodec");
        JsonCodec<Object> ignoreUnknown = codec.withOptions(JsonOptions.builder().ignoreUnknownFields(true).build());
        JsonCodec<Object> enumIntsCodec = codec.withOptions(JsonOptions.builder().printEnumsAsInts(true).build());
        JsonCodec<Object> snakeCodec = codec.withOptions(JsonOptions.builder().preserveProtoFieldNames(true).build());
        JsonCodec<Object> snakeEnumIntsCodec = codec.withOptions(JsonOptions.builder()
            .preserveProtoFieldNames(true)
            .printEnumsAsInts(true)
            .build());

        // Empty record case.
        Object emptyCase = bundle.newRecord("demo.OneofHost$EmptyCase", new Class<?>[0]);
        Object host = bundle.newInstance("demo.OneofHost");
        setField(host, "choice", emptyCase);
        assertEquals("{\"empty\":{}}", codec.toJson(host));
        assertEquals(emptyCase, getField(codec.fromJson("{\"empty\":{}}"), "choice"));
        assertProtoError(ProtoException.Kind.DECODE_ERROR, () ->
            codec.fromJson("{\"empty\":{\"extra\":1}}"));
        assertEquals(emptyCase, getField(ignoreUnknown.fromJson("{\"empty\":{\"extra\":1}}"), "choice"));

        // selfMessage case (camelCase and preserveProtoFieldNames snake_case).
        Object selfItem = bundle.newItem("self", 42);
        setField(host, "choice", selfItem);
        String selfJson = codec.toJson(host);
        assertEquals("{\"selfItem\":{\"name\":\"self\",\"count\":42}}", selfJson);
        assertEquals("self", getField(getField(codec.fromJson(selfJson), "choice"), "name"));
        String selfSnakeJson = snakeCodec.toJson(host);
        assertEquals("{\"self_item\":{\"name\":\"self\",\"count\":42}}", selfSnakeJson);
        assertEquals("self", getField(getField(snakeCodec.fromJson(selfSnakeJson), "choice"), "name"));

        // Wrapped message case (non-null and null payload omitted on write).
        Object wrappedItem = bundle.newRecord("demo.OneofHost$WrappedItem",
            new Class<?>[]{bundle.loadClass("demo.Item")}, selfItem);
        setField(host, "choice", wrappedItem);
        String wrappedItemJson = codec.toJson(host);
        assertEquals("{\"wrappedItem\":{\"name\":\"self\",\"count\":42}}", wrappedItemJson);
        assertNotNull(getField(codec.fromJson(wrappedItemJson), "choice"));
        setField(host, "choice", bundle.newRecord("demo.OneofHost$WrappedItem",
            new Class<?>[]{bundle.loadClass("demo.Item")}, (Object) null));
        assertEquals("{}", codec.toJson(host));

        // Naked WKT cases.
        setField(host, "choice", new Int32Value(7));
        assertEquals("{\"intWkt\":7}", codec.toJson(host));
        assertEquals(new Int32Value(7), getField(codec.fromJson("{\"intWkt\":7}"), "choice"));

        Instant now = Instant.parse("2026-04-05T06:07:08Z");
        setField(host, "choice", now);
        assertEquals("{\"instantWkt\":\"2026-04-05T06:07:08Z\"}", codec.toJson(host));
        assertEquals(now, getField(codec.fromJson("{\"instantWkt\":\"2026-04-05T06:07:08Z\"}"), "choice"));

        // Naked and wrapped enum cases (verifying H1: unknown enum string skipped does not lock _oneofs).
        assertEquals(1, getField(ignoreUnknown.fromJson("{\"other\":1,\"enumCase\":\"NOPE\"}"), "choice"));
        assertEquals(1, getField(ignoreUnknown.fromJson("{\"enumCase\":\"NOPE\",\"other\":1}"), "choice"));
        assertProtoError(ProtoException.Kind.DECODE_ERROR, () ->
            codec.fromJson("{\"other\":1,\"enumCase\":\"NOPE\"}"));
        assertProtoError(ProtoException.Kind.DECODE_ERROR, () ->
            codec.fromJson("{\"enumCase\":\"NOPE\",\"other\":1}"));

        assertEquals(1, getField(ignoreUnknown.fromJson("{\"other\":1,\"wrappedEnum\":\"NOPE\"}"), "choice"));
        assertEquals(1, getField(ignoreUnknown.fromJson("{\"wrappedEnum\":\"NOPE\",\"other\":1}"), "choice"));
        assertProtoError(ProtoException.Kind.DECODE_ERROR, () ->
            codec.fromJson("{\"other\":1,\"wrappedEnum\":\"NOPE\"}"));
        assertEquals(1, getField(codec.fromJson("{\"other\":1,\"wrappedEnum\":999}"), "choice"));

        // printEnumsAsInts = true and preserveProtoFieldNames = true on naked and wrapped oneof enums.
        Object statusActive = bundle.enumConstant("demo.Status", "ACTIVE");
        Object statusUnrecognized = bundle.enumConstant("demo.Status", "UNRECOGNIZED");
        Object modeOn = bundle.enumConstant("demo.PlainMode", "ON");
        setField(host, "choice", statusActive);
        assertEquals("{\"enumCase\":1}", enumIntsCodec.toJson(host));
        assertEquals("{\"enum_case\":\"STATUS_ACTIVE\"}", snakeCodec.toJson(host));
        assertEquals("{\"enum_case\":1}", snakeEnumIntsCodec.toJson(host));
        assertEquals(statusActive, getField(enumIntsCodec.fromJson("{\"enumCase\":1}"), "choice"));
        assertEquals(statusActive, getField(snakeCodec.fromJson("{\"enum_case\":\"STATUS_ACTIVE\"}"), "choice"));
        setField(host, "choice", bundle.newRecord("demo.OneofHost$WrappedMode",
            new Class<?>[]{bundle.loadClass("demo.PlainMode")}, modeOn));
        assertEquals("{\"wrappedEnum\":1}", enumIntsCodec.toJson(host));
        assertEquals("{\"wrapped_enum\":\"PLAIN_MODE_ON\"}", snakeCodec.toJson(host));
        assertEquals(modeOn, invoke(getField(enumIntsCodec.fromJson("{\"wrappedEnum\":1}"), "choice"), "value", new Class<?>[0]));

        // Open-enum (@ProtoUnrecognized) unknown int32 inside a oneof (naked and wrapped) locks _oneofs.
        Object nakedUnrec = codec.fromJson("{\"enumCase\":999}");
        assertEquals(statusUnrecognized, getField(nakedUnrec, "choice"));
        assertProtoError(ProtoException.Kind.ENCODE_ERROR, () -> codec.toJson(nakedUnrec));
        assertProtoError(ProtoException.Kind.DECODE_ERROR, () ->
            codec.fromJson("{\"other\":1,\"enumCase\":999}"));
        assertProtoError(ProtoException.Kind.DECODE_ERROR, () ->
            codec.fromJson("{\"enumCase\":999,\"other\":1}"));

        Object wrappedUnrec = codec.fromJson("{\"wrappedOpenEnum\":999}");
        assertEquals(statusUnrecognized, invoke(getField(wrappedUnrec, "choice"), "value", new Class<?>[0]));
        assertProtoError(ProtoException.Kind.ENCODE_ERROR, () -> codec.toJson(wrappedUnrec));
        assertProtoError(ProtoException.Kind.DECODE_ERROR, () ->
            codec.fromJson("{\"other\":1,\"wrappedOpenEnum\":999}"));
        assertProtoError(ProtoException.Kind.DECODE_ERROR, () ->
            codec.fromJson("{\"wrappedOpenEnum\":999,\"other\":1}"));

        // Dual-name input on oneof cases works with both camelCase and snake_case options.
        assertEquals(new Int32Value(7), getField(codec.fromJson("{\"int_wkt\":7}"), "choice"));
        assertEquals(new Int32Value(7), getField(snakeCodec.fromJson("{\"intWkt\":7}"), "choice"));

        // Scalar, naked byte[], ByteBuffer, adapted scalar case.
        setField(host, "choice", bundle.newRecord("demo.OneofHost$WrappedText", new Class<?>[]{String.class}, "hi"));
        assertEquals("{\"text\":\"hi\"}", codec.toJson(host));
        assertEquals("hi", invoke(getField(codec.fromJson("{\"text\":\"hi\"}"), "choice"), "value", new Class<?>[0]));

        byte[] raw = {1, 2, 3};
        setField(host, "choice", raw);
        String rawJson = codec.toJson(host);
        assertArrayEquals(raw, (byte[]) getField(codec.fromJson(rawJson), "choice"));

        ByteBuffer buf = ByteBuffer.wrap(new byte[]{4, 5});
        setField(host, "choice", buf);
        String bufJson = codec.toJson(host);
        assertArrayEquals(new byte[]{4, 5}, remainingBytes((ByteBuffer) getField(codec.fromJson(bufJson), "choice")));

        LocalDate date = LocalDate.of(2025, 11, 20);
        setField(host, "choice", bundle.newRecord("demo.OneofHost$WrappedDate",
            new Class<?>[]{LocalDate.class}, date));
        String dateJson = codec.toJson(host);
        assertEquals(date, invoke(getField(codec.fromJson(dateJson), "choice"), "value", new Class<?>[0]));

        // Null wrapped scalar payload & null adapted wire -> ENCODE_ERROR.
        setField(host, "choice", bundle.newRecord("demo.OneofHost$WrappedText",
            new Class<?>[]{String.class}, (Object) null));
        assertProtoError(ProtoException.Kind.ENCODE_ERROR, () -> codec.toJson(host));
        setField(host, "choice", bundle.newRecord("demo.OneofHost$WrappedDate",
            new Class<?>[]{LocalDate.class}, LocalDate.of(1900, 1, 1)));
        assertProtoError(ProtoException.Kind.ENCODE_ERROR, () -> codec.toJson(host));

        // Multiple non-null cases -> WIRE_FORMAT; null + non-null -> allowed; duplicate null + value -> WIRE_FORMAT.
        assertProtoError(ProtoException.Kind.DECODE_ERROR, () ->
            codec.fromJson("{\"other\":1,\"text\":\"x\"}"));
        Object nullThenVal = codec.fromJson("{\"other\":null,\"text\":\"ok\"}");
        assertEquals("ok", invoke(getField(nullThenVal, "choice"), "value", new Class<?>[0]));
        assertProtoError(ProtoException.Kind.DECODE_ERROR, () ->
            codec.fromJson("{\"other\":null,\"other\":1}"));

        // Unexpected runtime type -> TYPE_MISMATCH.
        setField(host, "choice", new StringBuilder("unexpected"));
        assertProtoError(ProtoException.Kind.TYPE_MISMATCH, () -> codec.toJson(host));
    }

    // ---- 4. Nested @ProtoMessage, self-recursion & all 12 WKTs ----

    @Test
    void selfRecursiveTreeRoundtripAndDepthLimit() throws Exception {
        LoadedBundle bundle = compileAndLoad(src("demo.TreeNode", """
            package demo;
            import io.github.rawvoid.protovia.annotation.ProtoField;
            import io.github.rawvoid.protovia.annotation.ProtoMessage;

            @ProtoMessage
            public class TreeNode {
              @ProtoField(number = 1) public String label;
              @ProtoField(number = 2) public TreeNode child;
            }
            """));

        JsonCodec<Object> codec = bundle.jsonCodec("demo.TreeNodeJsonCodec");
        JsonCodec<Object> shallow = codec.withOptions(JsonOptions.builder().limits(ProtoLimits.of(1024 * 1024, 3)).build());

        Object root = bundle.newInstance("demo.TreeNode");
        Object n1 = bundle.newInstance("demo.TreeNode");
        Object n2 = bundle.newInstance("demo.TreeNode");
        Object n3 = bundle.newInstance("demo.TreeNode");
        setField(root, "label", "r0");
        setField(n1, "label", "r1");
        setField(n2, "label", "r2");
        setField(n3, "label", "r3");
        setField(root, "child", n1);
        setField(n1, "child", n2);
        setField(n2, "child", n3);

        String json = codec.toJson(root);
        Object decoded = codec.fromJson(json);
        assertEquals("r3", getField(getField(getField(getField(decoded, "child"), "child"), "child"), "label"));

        assertProtoError(ProtoException.Kind.LIMIT_EXCEEDED, () -> shallow.toJson(root));
        assertProtoError(ProtoException.Kind.LIMIT_EXCEEDED, () -> shallow.fromJson(json));
    }

    @Test
    void allTwelveWellKnownTypesRoundtripAndOmitWhenUnset() throws Exception {
        LoadedBundle bundle = compileAndLoad(
            itemMessageSource(),
            src("demo.AllWkts", """
                package demo;
                import io.github.rawvoid.protovia.ProtoAny;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.wkt.BoolValue;
                import io.github.rawvoid.protovia.wkt.BytesValue;
                import io.github.rawvoid.protovia.wkt.DoubleValue;
                import io.github.rawvoid.protovia.wkt.FloatValue;
                import io.github.rawvoid.protovia.wkt.Int32Value;
                import io.github.rawvoid.protovia.wkt.Int64Value;
                import io.github.rawvoid.protovia.wkt.StringValue;
                import io.github.rawvoid.protovia.wkt.UInt32Value;
                import io.github.rawvoid.protovia.wkt.UInt64Value;
                import java.time.Duration;
                import java.time.Instant;

                @ProtoMessage
                public class AllWkts {
                  @ProtoField(number = 1) public Instant ts;
                  @ProtoField(number = 2) public Duration dur;
                  @ProtoField(number = 3) public ProtoAny any;
                  @ProtoField(number = 4) public DoubleValue dval;
                  @ProtoField(number = 5) public FloatValue fval;
                  @ProtoField(number = 6) public Int64Value i64;
                  @ProtoField(number = 7) public UInt64Value u64;
                  @ProtoField(number = 8) public Int32Value i32;
                  @ProtoField(number = 9) public UInt32Value u32;
                  @ProtoField(number = 10) public BoolValue bval;
                  @ProtoField(number = 11) public StringValue sval;
                  @ProtoField(number = 12) public BytesValue bytesVal;
                }
                """));

        ProtoCodec<Object> itemProto = bundle.protoCodec("demo.ItemProtoCodec");
        JsonCodec<Object> itemJson = bundle.jsonCodec("demo.ItemJsonCodec");
        JsonTypeRegistry registry = JsonTypeRegistry.builder().add(itemProto, itemJson).build();

        JsonCodec<Object> codec = bundle.jsonCodec("demo.AllWktsJsonCodec")
            .withOptions(JsonOptions.builder().typeRegistry(registry).build());
        JsonCodec<Object> incDef = codec.withOptions(JsonOptions.builder()
            .typeRegistry(registry)
            .includeDefaultValues(true)
            .build());

        // Unset WKTs omitted even when includeDefaultValues == true.
        assertEquals("{}", incDef.toJson(bundle.newInstance("demo.AllWkts")));

        Object msg = bundle.newInstance("demo.AllWkts");
        Instant ts = Instant.parse("2026-07-08T09:10:11.000000123Z");
        Duration dur = Duration.ofSeconds(-12, 345_000_000);
        Object packedPayload = bundle.newItem("any-item", 99);
        ProtoAny any = itemProto.pack(packedPayload);

        setField(msg, "ts", ts);
        setField(msg, "dur", dur);
        setField(msg, "any", any);
        setField(msg, "dval", new DoubleValue(0.0D));
        setField(msg, "fval", new FloatValue(0.0F));
        setField(msg, "i64", new Int64Value(0L));
        setField(msg, "u64", new UInt64Value(0xFFFFFFFFFFFFFFFFL));
        setField(msg, "i32", new Int32Value(0));
        setField(msg, "u32", new UInt32Value(0xFFFFFFFF));
        setField(msg, "bval", new BoolValue(false));
        setField(msg, "sval", new StringValue(""));
        setField(msg, "bytesVal", new BytesValue(new byte[0]));

        String json = codec.toJson(msg);
        Object decoded = codec.fromJson(json);

        assertEquals(ts, getField(decoded, "ts"));
        assertEquals(dur, getField(decoded, "dur"));
        ProtoAny decodedAny = (ProtoAny) getField(decoded, "any");
        assertTrue(decodedAny.is(itemProto));
        Object unpacked = decodedAny.unpack(itemProto);
        assertEquals("any-item", getField(unpacked, "name"));
        assertEquals(99, getField(unpacked, "count"));
        assertEquals(new DoubleValue(0.0D), getField(decoded, "dval"));
        assertEquals(new FloatValue(0.0F), getField(decoded, "fval"));
        assertEquals(new Int64Value(0L), getField(decoded, "i64"));
        assertEquals(new UInt64Value(0xFFFFFFFFFFFFFFFFL), getField(decoded, "u64"));
        assertEquals(new Int32Value(0), getField(decoded, "i32"));
        assertEquals(new UInt32Value(0xFFFFFFFF), getField(decoded, "u32"));
        assertEquals(new BoolValue(false), getField(decoded, "bval"));
        assertEquals(new StringValue(""), getField(decoded, "sval"));
        assertEquals(new BytesValue(new byte[0]), getField(decoded, "bytesVal"));

        // Unregistered Any type fails with TYPE_MISMATCH.
        JsonCodec<Object> emptyRegistryCodec = bundle.jsonCodec("demo.AllWktsJsonCodec");
        assertProtoError(ProtoException.Kind.TYPE_MISMATCH, () -> emptyRegistryCodec.toJson(msg));

        // prettyPrint = true on nested message including ProtoAny formats indentation and roundtrips.
        JsonCodec<Object> prettyCodec = codec.withOptions(JsonOptions.builder()
            .typeRegistry(registry)
            .prettyPrint(true)
            .build());
        String prettyJson = prettyCodec.toJson(msg);
        assertTrue(prettyJson.contains(
            "  \"any\": {\n"
                + "    \"@type\": \"type.googleapis.com/demo.Item\",\n"
                + "    \"name\": \"any-item\",\n"
                + "    \"count\": 99\n"
                + "  }"),
            prettyJson);
        Object prettyDecoded = prettyCodec.fromJson(prettyJson);
        ProtoAny prettyAny = (ProtoAny) getField(prettyDecoded, "any");
        assertTrue(prettyAny.is(itemProto));
        Object prettyUnpacked = prettyAny.unpack(itemProto);
        assertEquals("any-item", getField(prettyUnpacked, "name"));
        assertEquals(99, getField(prettyUnpacked, "count"));
        assertEquals(ts, getField(prettyDecoded, "ts"));
        assertEquals(dur, getField(prettyDecoded, "dur"));
    }

    // ---- 5. All Java instantiation shapes ----

    @Test
    void allInstantiationShapesInheritanceUnknownAndNestedStatic() throws Exception {
        // Note: Protovia flattens plain (non-@ProtoMessage) mixin superclasses; there is no @MappedSuperclass annotation.
        LoadedBundle bundle = compileAndLoad(
            src("lib.CrossBase", """
                package lib;
                import io.github.rawvoid.protovia.UnknownFields;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoUnknown;

                public abstract class CrossBase {
                  @ProtoField(number = 1) public String tenant;
                  @ProtoField(number = 2) private int version;
                  @ProtoUnknown public UnknownFields unknown;
                  public int getVersion() { return version; }
                  public void setVersion(int version) { this.version = version; }
                }
                """),
            src("demo.SamePkgBase", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;

                class SamePkgBase {
                  @ProtoField(number = 1) String region;
                }
                """),
            src("demo.InheritedCross", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import lib.CrossBase;

                @ProtoMessage
                public class InheritedCross extends CrossBase {
                  @ProtoField(number = 10) public String name;
                }
                """),
            src("demo.InheritedSame", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;

                @ProtoMessage
                public class InheritedSame extends SamePkgBase {
                  @ProtoField(number = 2) private int code;
                  public int getCode() { return code; }
                  public void setCode(int code) { this.code = code; }
                }
                """),
            src("demo.RecordShape", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import java.util.Optional;

                @ProtoMessage
                public record RecordShape(
                  @ProtoField(number = 1) String id,
                  int extra,
                  Optional<String> extraOpt) {}
                """),
            src("demo.CreatorCtor", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoCreator;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;

                @ProtoMessage
                public class CreatorCtor {
                  @ProtoField(number = 1) private final String label;
                  @ProtoField(number = 2) private final int num;
                  @ProtoCreator
                  public CreatorCtor(int num, String label) {
                    this.num = num;
                    this.label = label;
                  }
                  public String getLabel() { return label; }
                  public int getNum() { return num; }
                }
                """),
            src("demo.CreatorFactory", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoCreator;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;

                @ProtoMessage
                public class CreatorFactory {
                  @ProtoField(number = 1) private final String label;
                  @ProtoField(number = 2) private final int num;
                  private CreatorFactory(String label, int num) {
                    this.label = label;
                    this.num = num;
                  }
                  @ProtoCreator
                  public static CreatorFactory of(int num, String label) {
                    return new CreatorFactory(label, num);
                  }
                  public String getLabel() { return label; }
                  public int getNum() { return num; }
                }
                """),
            src("demo.BuilderFactory", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoBuilder;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;

                @ProtoMessage
                @ProtoBuilder(builderMethod = "create", buildMethod = "finish", setterPrefix = "with")
                public class BuilderFactory {
                  @ProtoField(number = 1) private final String label;
                  @ProtoField(number = 2) private final int num;
                  private BuilderFactory(String label, int num) {
                    this.label = label;
                    this.num = num;
                  }
                  public String getLabel() { return label; }
                  public int getNum() { return num; }
                  public static B create() { return new B(); }
                  public static final class B {
                    private String label;
                    private int num;
                    public B withLabel(String label) { this.label = label; return this; }
                    public B withNum(int num) { this.num = num; return this; }
                    public BuilderFactory finish() { return new BuilderFactory(label, num); }
                  }
                }
                """),
            src("demo.NestedBuilder", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoBuilder;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;

                @ProtoMessage
                @ProtoBuilder(builderMethod = "", builderClass = "Builder")
                public class NestedBuilder {
                  @ProtoField(number = 1) private final String label;
                  @ProtoField(number = 2) private final int num;
                  private NestedBuilder(String label, int num) {
                    this.label = label;
                    this.num = num;
                  }
                  public String getLabel() { return label; }
                  public int getNum() { return num; }
                  public static final class Builder {
                    private String label;
                    private int num;
                    public Builder label(String label) { this.label = label; return this; }
                    public Builder num(int num) { this.num = num; return this; }
                    public NestedBuilder build() { return new NestedBuilder(label, num); }
                  }
                }
                """),
            src("demo.Outer", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;

                public class Outer {
                  @ProtoMessage
                  public static class Inner {
                    @ProtoField(number = 1) public String value;
                  }
                }
                """));

        // Cross-package inheritance with inherited @ProtoUnknown (ignored on write, initialized to EMPTY on read).
        JsonCodec<Object> crossCodec = bundle.jsonCodec("demo.InheritedCrossJsonCodec");
        Object cross = bundle.newInstance("demo.InheritedCross");
        setField(cross, "tenant", "acme");
        invoke(cross, "setVersion", new Class<?>[]{int.class}, 3);
        setField(cross, "name", "alice");
        setField(cross, "unknown", UnknownFields.builder()
            .mergeVarint(WireType.tag(99, WireType.VARINT), 123)
            .build());
        String crossJson = crossCodec.toJson(cross);
        assertFalse(crossJson.contains("unknown"));
        Object crossDecoded = crossCodec.fromJson(crossJson);
        assertEquals("acme", getField(crossDecoded, "tenant"));
        assertEquals(3, invoke(crossDecoded, "getVersion", new Class<?>[0]));
        assertEquals("alice", getField(crossDecoded, "name"));
        assertSame(UnknownFields.EMPTY, getField(crossDecoded, "unknown"));

        // Same-package mixin inheritance (package-private field) + getter/setter POJO field.
        JsonCodec<Object> sameCodec = bundle.jsonCodec("demo.InheritedSameJsonCodec");
        Object same = bundle.newInstance("demo.InheritedSame");
        setField(same, "region", "us-east");
        invoke(same, "setCode", new Class<?>[]{int.class}, 200);
        Object sameDecoded = sameCodec.fromJson(sameCodec.toJson(same));
        assertEquals("us-east", getField(sameDecoded, "region"));
        assertEquals(200, invoke(sameDecoded, "getCode", new Class<?>[0]));

        // Record with non-proto components receiving default values on decode.
        JsonCodec<Object> recordCodec = bundle.jsonCodec("demo.RecordShapeJsonCodec");
        Object rec = bundle.newRecord("demo.RecordShape",
            new Class<?>[]{String.class, int.class, Optional.class}, "r1", 99, Optional.of("skip"));
        String recJson = recordCodec.toJson(rec);
        assertEquals("{\"id\":\"r1\"}", recJson);
        Object recDecoded = recordCodec.fromJson(recJson);
        assertEquals("r1", invoke(recDecoded, "id", new Class<?>[0]));
        assertEquals(0, invoke(recDecoded, "extra", new Class<?>[0]));
        assertEquals(Optional.empty(), invoke(recDecoded, "extraOpt", new Class<?>[0]));

        // @ProtoCreator constructor.
        JsonCodec<Object> ctorCodec = bundle.jsonCodec("demo.CreatorCtorJsonCodec");
        Object ctorObj = bundle.newRecord("demo.CreatorCtor", new Class<?>[]{int.class, String.class}, 5, "cc");
        Object ctorDecoded = ctorCodec.fromJson(ctorCodec.toJson(ctorObj));
        assertEquals("cc", invoke(ctorDecoded, "getLabel", new Class<?>[0]));
        assertEquals(5, invoke(ctorDecoded, "getNum", new Class<?>[0]));

        // @ProtoCreator static factory.
        JsonCodec<Object> factoryCodec = bundle.jsonCodec("demo.CreatorFactoryJsonCodec");
        Object factoryObj = bundle.invokeStatic("demo.CreatorFactory", "of",
            new Class<?>[]{int.class, String.class}, 8, "cf");
        Object factoryDecoded = factoryCodec.fromJson(factoryCodec.toJson(factoryObj));
        assertEquals("cf", invoke(factoryDecoded, "getLabel", new Class<?>[0]));
        assertEquals(8, invoke(factoryDecoded, "getNum", new Class<?>[0]));

        // @ProtoBuilder with factory method.
        JsonCodec<Object> bfCodec = bundle.jsonCodec("demo.BuilderFactoryJsonCodec");
        Object bfBuilder = bundle.invokeStatic("demo.BuilderFactory", "create", new Class<?>[0]);
        invoke(bfBuilder, "withLabel", new Class<?>[]{String.class}, "bf");
        invoke(bfBuilder, "withNum", new Class<?>[]{int.class}, 12);
        Object bfObj = invoke(bfBuilder, "finish", new Class<?>[0]);
        Object bfDecoded = bfCodec.fromJson(bfCodec.toJson(bfObj));
        assertEquals("bf", invoke(bfDecoded, "getLabel", new Class<?>[0]));
        assertEquals(12, invoke(bfDecoded, "getNum", new Class<?>[0]));

        // @ProtoBuilder with nested builder class (builderMethod = "").
        JsonCodec<Object> nbCodec = bundle.jsonCodec("demo.NestedBuilderJsonCodec");
        Object nbBuilder = bundle.newInstance("demo.NestedBuilder$Builder");
        invoke(nbBuilder, "label", new Class<?>[]{String.class}, "nb");
        invoke(nbBuilder, "num", new Class<?>[]{int.class}, 19);
        Object nbObj = invoke(nbBuilder, "build", new Class<?>[0]);
        Object nbDecoded = nbCodec.fromJson(nbCodec.toJson(nbObj));
        assertEquals("nb", invoke(nbDecoded, "getLabel", new Class<?>[0]));
        assertEquals(19, invoke(nbDecoded, "getNum", new Class<?>[0]));

        // Nested static @ProtoMessage (Outer$InnerJsonCodec).
        JsonCodec<Object> innerCodec = bundle.jsonCodec("demo.Outer$InnerJsonCodec");
        Object inner = bundle.newInstance("demo.Outer$Inner");
        setField(inner, "value", "nested");
        assertEquals("nested", getField(innerCodec.fromJson(innerCodec.toJson(inner)), "value"));
    }

    // ---- 6. Wide DTOs (> 80 fields) under --release 21 -Xlint:unchecked -Werror ----

    @Test
    void widePojo100FieldsRoundtripAndHighSlotDuplicate() throws Exception {
        StringBuilder sb = new StringBuilder();
        sb.append("package demo;\n")
            .append("import io.github.rawvoid.protovia.annotation.ProtoField;\n")
            .append("import io.github.rawvoid.protovia.annotation.ProtoMessage;\n")
            .append("import java.util.List;\n")
            .append("import java.util.Map;\n")
            .append("@ProtoMessage\n")
            .append("public class WidePojo {\n");
        for (int i = 1; i <= 98; i++) {
            sb.append("  @ProtoField(number = ").append(i).append(") public int f").append(i).append(";\n");
        }
        sb.append("  @ProtoField(number = 99) public List<String> tags;\n");
        sb.append("  @ProtoField(number = 100) public Map<String, Integer> scores;\n");
        sb.append("}\n");

        LoadedBundle bundle = compileAndLoad(STRICT_UNCHECKED, src("demo.WidePojo", sb.toString()));
        assertAllMethodsUnderLimit(bundle.compilation(), "demo/WidePojoJsonCodec.class");
        String generatedSrc = bundle.generatedSource("demo.WidePojoJsonCodec");
        assertTrue(generatedSrc.contains("long[] _seen"));
        assertTrue(generatedSrc.contains("_matchField_0_utf8("));
        assertTrue(generatedSrc.contains("_matchField_0_str("));
        assertTrue(generatedSrc.contains("_writeTo_0("));
        assertTrue(generatedSrc.contains("_readChunk_0_utf8("));
        assertTrue(generatedSrc.contains("_readChunk_0_str("));

        JsonCodec<Object> codec = bundle.jsonCodec("demo.WidePojoJsonCodec");
        Object msg = bundle.newInstance("demo.WidePojo");
        for (int i = 1; i <= 98; i++) {
            setField(msg, "f" + i, i * 3);
        }
        setField(msg, "tags", List.of("t1", "t2"));
        setField(msg, "scores", Map.of("s1", 7));

        Object decoded = codec.fromJson(codec.toJson(msg));
        for (int i = 1; i <= 98; i++) {
            assertEquals(i * 3, getField(decoded, "f" + i));
        }
        assertEquals(List.of("t1", "t2"), getField(decoded, "tags"));
        assertEquals(Map.of("s1", 7), getField(decoded, "scores"));

        // Duplicate field rejection on slot > 64 (tags is slot 98, scores is slot 99).
        assertProtoError(ProtoException.Kind.DECODE_ERROR, () ->
            codec.fromJson("{\"f98\":1,\"f98\":2}"));
        assertProtoError(ProtoException.Kind.DECODE_ERROR, () ->
            codec.fromJson("{\"scores\":{\"a\":1},\"scores\":{\"b\":2}}"));
    }

    @Test
    void wideRecord100ComponentsRoundtripAndOptionalDefault() throws Exception {
        StringBuilder sb = new StringBuilder();
        sb.append("package demo;\n")
            .append("import io.github.rawvoid.protovia.annotation.ProtoField;\n")
            .append("import io.github.rawvoid.protovia.annotation.ProtoMessage;\n")
            .append("import java.util.Optional;\n")
            .append("@ProtoMessage\n")
            .append("public record WideRecord(\n");
        for (int i = 1; i <= 97; i++) {
            sb.append("  @ProtoField(number = ").append(i).append(") int f").append(i).append(",\n");
        }
        sb.append("  @ProtoField(number = 98) Optional<String> optVal,\n");
        sb.append("  int extra,\n");
        sb.append("  Optional<String> nonProtoOpt) {}\n");

        LoadedBundle bundle = compileAndLoad(STRICT_UNCHECKED, src("demo.WideRecord", sb.toString()));
        String wideRecordSrc = bundle.generatedSource("demo.WideRecordJsonCodec");
        assertTrue(wideRecordSrc.contains("private static final class _ReadState"), wideRecordSrc);
        assertFalse(wideRecordSrc.contains("_JsonReadState"), wideRecordSrc);
        assertAllMethodsUnderLimit(bundle.compilation(), "demo/WideRecordJsonCodec.class");
        assertAllMethodsUnderLimit(bundle.compilation(), "demo/WideRecordJsonCodec$_ReadState.class");
        JsonCodec<Object> codec = bundle.jsonCodec("demo.WideRecordJsonCodec");

        Class<?>[] paramTypes = new Class<?>[100];
        Object[] args = new Object[100];
        for (int i = 0; i < 97; i++) {
            paramTypes[i] = int.class;
            args[i] = i + 10;
        }
        paramTypes[97] = Optional.class;
        args[97] = Optional.of("present");
        paramTypes[98] = int.class;
        args[98] = 777;
        paramTypes[99] = Optional.class;
        args[99] = Optional.of("ignored");

        Object rec = bundle.newRecord("demo.WideRecord", paramTypes, args);
        Object decoded = codec.fromJson(codec.toJson(rec));
        for (int i = 1; i <= 97; i++) {
            assertEquals(i + 9, invoke(decoded, "f" + i, new Class<?>[0]));
        }
        assertEquals(Optional.of("present"), invoke(decoded, "optVal", new Class<?>[0]));
        assertEquals(0, invoke(decoded, "extra", new Class<?>[0]));
        assertEquals(Optional.empty(), invoke(decoded, "nonProtoOpt", new Class<?>[0]));

        // Absent proto Optional<String> defaults to Optional.empty().
        Object emptyDecoded = codec.fromJson("{}");
        assertEquals(Optional.empty(), invoke(emptyDecoded, "optVal", new Class<?>[0]));
        assertEquals(Optional.empty(), invoke(emptyDecoded, "nonProtoOpt", new Class<?>[0]));
        assertProtoError(ProtoException.Kind.DECODE_ERROR, () ->
            codec.fromJson("{\"optVal\":\"a\",\"optVal\":\"b\"}"));
    }

    @Test
    void widePojoWith40EnumOneofsCrossChunkConflict() throws Exception {
        StringBuilder sb = new StringBuilder();
        sb.append("package demo;\n")
            .append("import io.github.rawvoid.protovia.annotation.ProtoField;\n")
            .append("import io.github.rawvoid.protovia.annotation.ProtoMessage;\n")
            .append("import io.github.rawvoid.protovia.annotation.ProtoOneof;\n")
            .append("@ProtoMessage\n")
            .append("public class WideOneofs {\n")
            // Slot 0 shifts o19 to slots 39 (chunk 0) & 40 (chunk 1), and o39 to slots 79 (chunk 1) & 80 (chunk 2).
            .append("  @ProtoField(number = 1) public int marker;\n");
        int num = 2;
        for (int i = 0; i < 40; i++) {
            sb.append("  @ProtoOneof({\n")
                .append("    @ProtoOneof.Case(number = ").append(num++).append(", of = EnumA.class, name = \"o").append(i).append("a\"),\n")
                .append("    @ProtoOneof.Case(number = ").append(num++).append(", of = EnumB.class, name = \"o").append(i).append("b\")\n")
                .append("  })\n")
                .append("  public Object o").append(i).append(";\n");
        }
        sb.append("}\n");

        LoadedBundle bundle = compileAndLoad(
            STRICT_UNCHECKED,
            enumASource(),
            enumBSource(),
            src("demo.WideOneofs", sb.toString()));
        assertAllMethodsUnderLimit(bundle.compilation(), "demo/WideOneofsJsonCodec.class");

        String generatedSrc = bundle.generatedSource("demo.WideOneofsJsonCodec");
        assertTrue(generatedSrc.contains("_oneofs = _readChunk_0_utf8("),
            "expected split _readChunk_0_utf8 returning _oneofs:\n" + generatedSrc);
        assertTrue(generatedSrc.contains("_oneofs = _readChunk_0_str("),
            "expected split _readChunk_0_str returning _oneofs:\n" + generatedSrc);
        assertTrue(generatedSrc.contains("return _oneofs;"));

        JsonCodec<Object> codec = bundle.jsonCodec("demo.WideOneofsJsonCodec");
        JsonCodec<Object> ignoreUnknown = codec.withOptions(JsonOptions.builder().ignoreUnknownFields(true).build());
        Object aOne = bundle.enumConstant("demo.EnumA", "ONE");
        Object bOne = bundle.enumConstant("demo.EnumB", "ONE");

        Object msg = bundle.newInstance("demo.WideOneofs");
        setField(msg, "marker", 55);
        for (int i = 0; i < 40; i++) {
            setField(msg, "o" + i, (i & 1) == 0 ? aOne : bOne);
        }
        Object decoded = codec.fromJson(codec.toJson(msg));
        assertEquals(55, getField(decoded, "marker"));
        for (int i = 0; i < 40; i++) {
            assertEquals((i & 1) == 0 ? aOne : bOne, getField(decoded, "o" + i));
        }

        // Cross-chunk conflict on o19 (chunk 0 vs chunk 1) and o39 (chunk 1 vs chunk 2, high bit 39).
        assertProtoError(ProtoException.Kind.DECODE_ERROR, () ->
            codec.fromJson("{\"o19a\":\"ENUM_A_ONE\",\"o19b\":\"ENUM_B_ONE\"}"));
        assertProtoError(ProtoException.Kind.DECODE_ERROR, () ->
            codec.fromJson("{\"o19b\":\"ENUM_B_ONE\",\"o19a\":\"ENUM_A_ONE\"}"));
        assertProtoError(ProtoException.Kind.DECODE_ERROR, () ->
            codec.fromJson("{\"o39a\":\"ENUM_A_ONE\",\"o39b\":\"ENUM_B_ONE\"}"));
        assertProtoError(ProtoException.Kind.DECODE_ERROR, () ->
            codec.fromJson("{\"o39b\":\"ENUM_B_ONE\",\"o39a\":\"ENUM_A_ONE\"}"));

        // Unknown enum string in chunk 0 must not block valid case in chunk 1 of the same oneof.
        Object crossChunkSkipped = ignoreUnknown.fromJson("{\"o19a\":\"NOPE\",\"o19b\":\"ENUM_B_ONE\"}");
        assertEquals(bOne, getField(crossChunkSkipped, "o19"));
    }

    @Test
    void pojoWith66OneofsUsesLongArrayBitsetAndDetectsHighWordConflict() throws Exception {
        StringBuilder sb = new StringBuilder();
        sb.append("package demo;\n")
            .append("import io.github.rawvoid.protovia.annotation.ProtoMessage;\n")
            .append("import io.github.rawvoid.protovia.annotation.ProtoOneof;\n")
            .append("@ProtoMessage\n")
            .append("public class ManyOneofs {\n");
        int num = 1;
        for (int i = 0; i < 66; i++) {
            sb.append("  @ProtoOneof({\n")
                .append("    @ProtoOneof.Case(number = ").append(num++).append(", of = Integer.class, name = \"o").append(i).append("a\"),\n")
                .append("    @ProtoOneof.Case(number = ").append(num++).append(", of = String.class, name = \"o").append(i).append("b\")\n")
                .append("  })\n")
                .append("  public Object o").append(i).append(";\n");
        }
        sb.append("}\n");

        LoadedBundle bundle = compileAndLoad(STRICT_UNCHECKED, src("demo.ManyOneofs", sb.toString()));
        assertAllMethodsUnderLimit(bundle.compilation(), "demo/ManyOneofsJsonCodec.class");
        String genSrc = bundle.generatedSource("demo.ManyOneofsJsonCodec");
        assertTrue(genSrc.contains("long[] _oneofs = new long[2]"), genSrc);
        assertTrue(genSrc.contains("int _ow = 1;"), genSrc);
        assertTrue(genSrc.contains("long _obit = 1L << 1;"), genSrc);
        assertTrue(genSrc.contains("_readChunk_0_utf8(reader, _slot, msg, _oneofs);"), genSrc);
        assertTrue(genSrc.contains("_readChunk_0_str(reader, _slot, msg, _oneofs);"), genSrc);

        JsonCodec<Object> codec = bundle.jsonCodec("demo.ManyOneofsJsonCodec");
        Object msg = bundle.newInstance("demo.ManyOneofs");
        for (int i = 0; i < 66; i++) {
            setField(msg, "o" + i, (i & 1) == 0 ? i : "v" + i);
        }
        Object decoded = codec.fromJson(codec.toJson(msg));
        for (int i = 0; i < 66; i++) {
            assertEquals((i & 1) == 0 ? i : "v" + i, getField(decoded, "o" + i));
        }

        // Distinct words (0 vs 64, 1 vs 65) must not collide.
        Object crossWord = codec.fromJson("{\"o0a\":10,\"o64b\":\"hi\",\"o1a\":11,\"o65b\":\"yo\"}");
        assertEquals(10, getField(crossWord, "o0"));
        assertEquals("hi", getField(crossWord, "o64"));
        assertEquals(11, getField(crossWord, "o1"));
        assertEquals("yo", getField(crossWord, "o65"));

        // Conflicts on low word (0, 63) and high word (64, 65) in both field orders.
        for (int idx : new int[]{0, 63, 64, 65}) {
            assertProtoError(ProtoException.Kind.DECODE_ERROR, () ->
                codec.fromJson("{\"o" + idx + "a\":1,\"o" + idx + "b\":\"x\"}"));
            assertProtoError(ProtoException.Kind.DECODE_ERROR, () ->
                codec.fromJson("{\"o" + idx + "b\":\"x\",\"o" + idx + "a\":1}"));
        }
    }

    @Test
    void wideRecordLocalsSplitWithCollectionMapAndOneof() throws Exception {
        StringBuilder sb = new StringBuilder();
        sb.append("package demo;\n")
            .append("import io.github.rawvoid.protovia.annotation.ProtoField;\n")
            .append("import io.github.rawvoid.protovia.annotation.ProtoMessage;\n")
            .append("import io.github.rawvoid.protovia.annotation.ProtoOneof;\n")
            .append("import java.util.List;\n")
            .append("import java.util.Map;\n")
            .append("@ProtoMessage\n")
            .append("public record WideRichRecord(\n");
        for (int i = 1; i <= 82; i++) {
            sb.append("  @ProtoField(number = ").append(i).append(") int f").append(i).append(",\n");
        }
        sb.append("  @ProtoField(number = 83) List<String> tags,\n");
        sb.append("  @ProtoField(number = 84) Map<String, Integer> scores,\n");
        sb.append("  @ProtoOneof({\n")
            .append("    @ProtoOneof.Case(number = 85, of = Integer.class, name = \"num_choice\"),\n")
            .append("    @ProtoOneof.Case(number = 86, of = String.class, name = \"text_choice\")\n")
            .append("  }) Object choice) {}\n");

        LoadedBundle bundle = compileAndLoad(STRICT_UNCHECKED, src("demo.WideRichRecord", sb.toString()));
        assertAllMethodsUnderLimit(bundle.compilation(), "demo/WideRichRecordJsonCodec.class");
        String genSrc = bundle.generatedSource("demo.WideRichRecordJsonCodec");
        assertTrue(genSrc.contains("_fillAbsent_0(_s);"), genSrc);
        assertTrue(genSrc.contains("_s._oneofs"), genSrc);

        JsonCodec<Object> codec = bundle.jsonCodec("demo.WideRichRecordJsonCodec");
        Class<?>[] paramTypes = new Class<?>[85];
        Object[] args = new Object[85];
        for (int i = 0; i < 82; i++) {
            paramTypes[i] = int.class;
            args[i] = i + 1;
        }
        paramTypes[82] = List.class;
        args[82] = List.of("a", "b");
        paramTypes[83] = Map.class;
        args[83] = Map.of("k", 9);
        paramTypes[84] = Object.class;
        args[84] = "picked";

        Object rec = bundle.newRecord("demo.WideRichRecord", paramTypes, args);
        Object decoded = codec.fromJson(codec.toJson(rec));
        for (int i = 1; i <= 82; i++) {
            assertEquals(i, invoke(decoded, "f" + i, new Class<?>[0]));
        }
        assertEquals(List.of("a", "b"), invoke(decoded, "tags", new Class<?>[0]));
        assertEquals(Map.of("k", 9), invoke(decoded, "scores", new Class<?>[0]));
        assertEquals("picked", invoke(decoded, "choice", new Class<?>[0]));

        // Absent collection/map filled with empty instances via _fillAbsent_0(_s); oneof stays null.
        Object empty = codec.fromJson("{}");
        assertEquals(List.of(), invoke(empty, "tags", new Class<?>[0]));
        assertEquals(Map.of(), invoke(empty, "scores", new Class<?>[0]));
        assertNull(invoke(empty, "choice", new Class<?>[0]));

        assertProtoError(ProtoException.Kind.DECODE_ERROR, () ->
            codec.fromJson("{\"numChoice\":1,\"textChoice\":\"x\"}"));
    }

    @Test
    void widePackedListsImplicitEnumsAndAdaptedListsStayUnderBytecodeLimit() throws Exception {
        StringBuilder packedSb = new StringBuilder();
        packedSb.append("package demo;\n")
            .append("import io.github.rawvoid.protovia.annotation.ProtoField;\n")
            .append("import io.github.rawvoid.protovia.annotation.ProtoMessage;\n")
            .append("import java.util.List;\n")
            .append("@ProtoMessage\n")
            .append("public class AllPackedListsPojo {\n");
        for (int i = 1; i <= 80; i++) {
            packedSb.append("  @ProtoField(number = ").append(i).append(") public List<Double> d").append(i).append(";\n");
        }
        packedSb.append("}\n");

        StringBuilder enumSb = new StringBuilder();
        enumSb.append("package demo;\n")
            .append("import io.github.rawvoid.protovia.annotation.ProtoField;\n")
            .append("import io.github.rawvoid.protovia.annotation.ProtoMessage;\n")
            .append("@ProtoMessage\n")
            .append("public class AllImplicitEnumsPojo {\n");
        for (int i = 1; i <= 80; i++) {
            enumSb.append("  @ProtoField(number = ").append(i).append(") public Status e").append(i).append(";\n");
        }
        enumSb.append("}\n");

        StringBuilder adaptedSb = new StringBuilder();
        adaptedSb.append("package demo;\n")
            .append("import io.github.rawvoid.protovia.annotation.ProtoField;\n")
            .append("import io.github.rawvoid.protovia.annotation.ProtoMessage;\n")
            .append("import io.github.rawvoid.protovia.annotation.ProtoUseAdapters;\n")
            .append("import java.time.LocalDate;\n")
            .append("import java.util.List;\n")
            .append("@ProtoMessage\n")
            .append("@ProtoUseAdapters(LocalDateEpochDay.class)\n")
            .append("public class AllAdaptedListsPojo {\n");
        for (int i = 1; i <= 80; i++) {
            adaptedSb.append("  @ProtoField(number = ").append(i).append(") public List<LocalDate> dt").append(i).append(";\n");
        }
        adaptedSb.append("}\n");

        LoadedBundle bundle = compileAndLoad(
            STRICT_UNCHECKED,
            ProcessorTestSupport.localDateAdapter(),
            statusEnumSource(),
            src("demo.AllPackedListsPojo", packedSb.toString()),
            src("demo.AllImplicitEnumsPojo", enumSb.toString()),
            src("demo.AllAdaptedListsPojo", adaptedSb.toString()));

        assertAllMethodsUnderLimit(bundle.compilation(), "demo/AllPackedListsPojoJsonCodec.class");
        assertAllMethodsUnderLimit(bundle.compilation(), "demo/AllImplicitEnumsPojoJsonCodec.class");
        assertAllMethodsUnderLimit(bundle.compilation(), "demo/AllAdaptedListsPojoJsonCodec.class");

        // Implicit-only enum codec uses reference comparison instead of calling _enumNumber_ per field.
        String enumGenSrc = bundle.generatedSource("demo.AllImplicitEnumsPojoJsonCodec");
        assertEquals(0, countOccurrences(enumGenSrc, "_enumNumber_demo_Status(f_"), enumGenSrc);
        assertEquals(80, countOccurrences(enumGenSrc, "_writeEnum_demo_Status(writer, "), enumGenSrc);

        JsonCodec<Object> packedCodec = bundle.jsonCodec("demo.AllPackedListsPojoJsonCodec");
        Object packedMsg = bundle.newInstance("demo.AllPackedListsPojo");
        setField(packedMsg, "d1", new DoubleArrayList(List.of(1.25D, -2.5D)));
        setField(packedMsg, "d80", List.of(3.5D));
        Object packedDecoded = packedCodec.fromJson(packedCodec.toJson(packedMsg));
        assertEquals(new DoubleArrayList(List.of(1.25D, -2.5D)), getField(packedDecoded, "d1"));
        assertEquals(List.of(3.5D), getField(packedDecoded, "d80"));

        JsonCodec<Object> enumCodec = bundle.jsonCodec("demo.AllImplicitEnumsPojoJsonCodec");
        JsonCodec<Object> enumIntCodec = enumCodec.withOptions(JsonOptions.builder()
            .includeDefaultValues(true)
            .printEnumsAsInts(true)
            .build());
        Object active = bundle.enumConstant("demo.Status", "ACTIVE");
        Object enumMsg = bundle.newInstance("demo.AllImplicitEnumsPojo");
        setField(enumMsg, "e1", active);
        setField(enumMsg, "e80", active);
        String enumJson = enumIntCodec.toJson(enumMsg);
        assertTrue(enumJson.contains("\"e1\":1"), enumJson);
        assertTrue(enumJson.contains("\"e2\":0"), enumJson);
        assertTrue(enumJson.contains("\"e80\":1"), enumJson);
        Object enumDecoded = enumCodec.fromJson(enumCodec.toJson(enumMsg));
        assertEquals(active, getField(enumDecoded, "e1"));
        assertNull(getField(enumDecoded, "e2"));
        assertEquals(active, getField(enumDecoded, "e80"));

        JsonCodec<Object> adaptedCodec = bundle.jsonCodec("demo.AllAdaptedListsPojoJsonCodec");
        LocalDate d1 = LocalDate.of(2025, 1, 2);
        LocalDate d80 = LocalDate.of(2026, 12, 31);
        Object adaptedMsg = bundle.newInstance("demo.AllAdaptedListsPojo");
        setField(adaptedMsg, "dt1", List.of(d1));
        setField(adaptedMsg, "dt80", List.of(d80));
        Object adaptedDecoded = adaptedCodec.fromJson(adaptedCodec.toJson(adaptedMsg));
        assertEquals(List.of(d1), getField(adaptedDecoded, "dt1"));
        assertEquals(List.of(d80), getField(adaptedDecoded, "dt80"));
    }

    @Test
    void extraArraysAndConcreteCollectionsRoundtrip() throws Exception {
        LoadedBundle bundle = compileAndLoad(
            STRICT_UNCHECKED,
            statusEnumSource(),
            src("demo.ExtraContainers", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import java.nio.ByteBuffer;
                import java.util.TreeMap;
                import java.util.TreeSet;
                import java.util.concurrent.ConcurrentHashMap;

                @ProtoMessage
                public class ExtraContainers {
                  @ProtoField(number = 1) public Integer[] boxedIntArr;
                  @ProtoField(number = 2) public Status[] statusArr;
                  @ProtoField(number = 3) public ByteBuffer[] bufArr;
                  @ProtoField(number = 4) public TreeSet<Integer> treeSet;
                  @ProtoField(number = 5) public TreeMap<String, Integer> treeMap;
                  @ProtoField(number = 6) public ConcurrentHashMap<String, Integer> concurrentMap;
                }
                """));

        JsonCodec<Object> codec = bundle.jsonCodec("demo.ExtraContainersJsonCodec");
        JsonCodec<Object> incDefCodec = codec.withOptions(JsonOptions.builder().includeDefaultValues(true).build());
        JsonCodec<Object> enumIntsCodec = codec.withOptions(JsonOptions.builder().printEnumsAsInts(true).build());

        Object empty = bundle.newInstance("demo.ExtraContainers");
        assertEquals("{}", codec.toJson(empty));
        assertEquals(
            "{\"boxedIntArr\":[],\"statusArr\":[],\"bufArr\":[],\"treeSet\":[],\"treeMap\":{},\"concurrentMap\":{}}",
            incDefCodec.toJson(empty));

        Object fromEmpty = codec.fromJson("{}");
        assertNull(getField(fromEmpty, "boxedIntArr"));
        assertNull(getField(fromEmpty, "statusArr"));
        assertNull(getField(fromEmpty, "bufArr"));
        assertInstanceOf(TreeSet.class, getField(fromEmpty, "treeSet"));
        assertInstanceOf(TreeMap.class, getField(fromEmpty, "treeMap"));
        assertInstanceOf(ConcurrentHashMap.class, getField(fromEmpty, "concurrentMap"));

        Object statusActive = bundle.enumConstant("demo.Status", "ACTIVE");
        Object statusUnknown = bundle.enumConstant("demo.Status", "UNKNOWN");
        byte[] backing = {0, 10, 20, 30, 0};
        ByteBuffer slice = ByteBuffer.wrap(backing, 1, 3);
        ByteBuffer direct = ByteBuffer.allocateDirect(4);
        direct.put((byte) 9).put(new byte[]{40, 50}).put((byte) 9);
        direct.position(1).limit(3);

        Object msg = bundle.newInstance("demo.ExtraContainers");
        setField(msg, "boxedIntArr", new Integer[]{3, -1, 2});
        setField(msg, "statusArr", (Object) java.lang.reflect.Array.newInstance(bundle.loadClass("demo.Status"), 2));
        Object[] statuses = (Object[]) getField(msg, "statusArr");
        statuses[0] = statusActive;
        statuses[1] = statusUnknown;
        setField(msg, "bufArr", new ByteBuffer[]{slice, direct});
        setField(msg, "treeSet", new TreeSet<>(List.of(30, 10, 20)));
        TreeMap<String, Integer> treeMap = new TreeMap<>(Map.of("b", 2, "a", 1));
        setField(msg, "treeMap", treeMap);
        ConcurrentHashMap<String, Integer> concurrentMap = new ConcurrentHashMap<>(Map.of("x", 9, "y", 8));
        setField(msg, "concurrentMap", concurrentMap);

        String json = codec.toJson(msg);
        assertEquals(1, slice.position());
        assertEquals(4, slice.limit());
        assertEquals(1, direct.position());
        assertEquals(3, direct.limit());
        assertTrue(enumIntsCodec.toJson(msg).contains("\"statusArr\":[1,0]"));

        Object decoded = codec.fromJson(json);
        assertArrayEquals(new Integer[]{3, -1, 2}, (Integer[]) getField(decoded, "boxedIntArr"));
        assertArrayEquals(new Object[]{statusActive, statusUnknown}, (Object[]) getField(decoded, "statusArr"));
        ByteBuffer[] decodedBufs = (ByteBuffer[]) getField(decoded, "bufArr");
        assertEquals(2, decodedBufs.length);
        assertArrayEquals(new byte[]{10, 20, 30}, remainingBytes(decodedBufs[0]));
        assertArrayEquals(new byte[]{40, 50}, remainingBytes(decodedBufs[1]));
        assertInstanceOf(TreeSet.class, getField(decoded, "treeSet"));
        assertEquals(new TreeSet<>(List.of(10, 20, 30)), getField(decoded, "treeSet"));
        assertInstanceOf(TreeMap.class, getField(decoded, "treeMap"));
        assertEquals(treeMap, getField(decoded, "treeMap"));
        assertInstanceOf(ConcurrentHashMap.class, getField(decoded, "concurrentMap"));
        assertEquals(concurrentMap, getField(decoded, "concurrentMap"));

        // Null array elements rejected on encode and decode.
        Object nullInt = bundle.newInstance("demo.ExtraContainers");
        setField(nullInt, "boxedIntArr", new Integer[]{1, null});
        assertProtoError(ProtoException.Kind.ENCODE_ERROR, () -> codec.toJson(nullInt));
        Object nullBuf = bundle.newInstance("demo.ExtraContainers");
        setField(nullBuf, "bufArr", new ByteBuffer[]{slice, null});
        assertProtoError(ProtoException.Kind.ENCODE_ERROR, () -> codec.toJson(nullBuf));
        assertProtoError(ProtoException.Kind.DECODE_ERROR, () -> codec.fromJson("{\"boxedIntArr\":[1,null]}"));
        assertProtoError(ProtoException.Kind.DECODE_ERROR, () -> codec.fromJson("{\"bufArr\":[\"AQ==\",null]}"));
    }

    // ---- 7. FNV-1a 32-bit hash collision ----

    @Test
    void fnv1a32HashCollisionRoundtripAndDistinction() throws Exception {
        assertEquals(JsonSpi.hashFieldName("glbvs"), JsonSpi.hashFieldName("yacxa"));

        LoadedBundle bundle = compileAndLoad(
            STRICT_UNCHECKED,
            src("demo.HashCollision", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;

                @ProtoMessage
                public class HashCollision {
                  @ProtoField(number = 1) public String glbvs;
                  @ProtoField(number = 2) public int yacxa;
                }
                """));

        JsonCodec<Object> codec = bundle.jsonCodec("demo.HashCollisionJsonCodec");
        Object both = bundle.newInstance("demo.HashCollision");
        setField(both, "glbvs", "alpha");
        setField(both, "yacxa", 123);
        Object bothDecoded = codec.fromJson(codec.toJson(both));
        assertEquals("alpha", getField(bothDecoded, "glbvs"));
        assertEquals(123, getField(bothDecoded, "yacxa"));

        Object onlyFirst = codec.fromJson("{\"glbvs\":\"only\"}");
        assertEquals("only", getField(onlyFirst, "glbvs"));
        assertEquals(0, getField(onlyFirst, "yacxa"));

        Object onlySecond = codec.fromJson("{\"yacxa\":9}");
        assertNull(getField(onlySecond, "glbvs"));
        assertEquals(9, getField(onlySecond, "yacxa"));

        assertProtoError(ProtoException.Kind.DECODE_ERROR, () ->
            codec.fromJson("{\"glbvs\":\"a\",\"glbvs\":\"b\"}"));
    }

    // ---- 8. estimateJsonSize & pure-ASCII fast path ----

    @Test
    void estimateJsonSizeMixedTypesPresentEmptyAndHugeString() throws Exception {
        LoadedBundle bundle = compileAndLoad(
            STRICT_UNCHECKED,
            nullableKeyAdapterSource(),
            src("demo.RawTag", """
                package demo;
                import java.util.Arrays;

                public final class RawTag {
                  public final byte[] data;
                  public RawTag(byte[] data) { this.data = data; }
                  @Override public boolean equals(Object o) {
                    return o instanceof RawTag other && Arrays.equals(data, other.data);
                  }
                  @Override public int hashCode() { return Arrays.hashCode(data); }
                }
                """),
            src("demo.RawTagAdapter", """
                package demo;
                import io.github.rawvoid.protovia.ProtoType;
                import io.github.rawvoid.protovia.annotation.ProtoScalar;
                import io.github.rawvoid.protovia.ProtoAdapter;

                @ProtoScalar(ProtoType.BYTES)
                public final class RawTagAdapter implements ProtoAdapter<RawTag, byte[]> {
                  public static final RawTagAdapter INSTANCE = new RawTagAdapter();
                  private RawTagAdapter() {}
                  @Override public byte[] toWire(RawTag value) { return value.data; }
                  @Override public RawTag fromWire(byte[] wire) { return new RawTag(wire); }
                }
                """),
            src("demo.SizedAllTypes", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.annotation.ProtoOneof;
                import io.github.rawvoid.protovia.collect.IntArrayList;
                import io.github.rawvoid.protovia.wkt.BytesValue;
                import io.github.rawvoid.protovia.wkt.Int32Value;
                import io.github.rawvoid.protovia.wkt.StringValue;
                import java.nio.ByteBuffer;
                import java.time.Duration;
                import java.time.Instant;
                import java.util.List;
                import java.util.Map;
                import java.util.Optional;

                @ProtoMessage
                public class SizedAllTypes {
                  @ProtoField(number = 1) public Optional<String> optStr;
                  @ProtoField(number = 2) public Optional<byte[]> optBytes;
                  @ProtoField(number = 3) public Optional<ByteBuffer> optBuf;
                  @ProtoField(number = 4, adapter = NullableKeyAdapter.class) public String adaptedStr;
                  @ProtoField(number = 5, adapter = RawTagAdapter.class) public RawTag adaptedBytes;
                  @ProtoField(number = 6) public ByteBuffer buf;
                  @ProtoField(number = 7) public byte[] raw;
                  @ProtoField(number = 8) public IntArrayList primInts;
                  @ProtoField(number = 9) public List<Integer> boxedInts;
                  @ProtoField(number = 10) public Map<String, Integer> scores;
                  @ProtoField(number = 11) public Instant ts;
                  @ProtoField(number = 12) public Duration dur;
                  @ProtoField(number = 13) public StringValue strWkt;
                  @ProtoField(number = 14) public Int32Value intWkt;
                  @ProtoField(number = 15) public BytesValue bytesWkt;
                  @ProtoOneof({
                    @ProtoOneof.Case(number = 16, of = Integer.class, name = "num_choice"),
                    @ProtoOneof.Case(number = 17, of = String.class, name = "text_choice")
                  })
                  public Object choice;
                }
                """));

        assertAllMethodsUnderLimit(bundle.compilation(), "demo/SizedAllTypesJsonCodec.class");
        JsonCodec<Object> codec = bundle.jsonCodec("demo.SizedAllTypesJsonCodec");
        JsonCodec<Object> incDefCodec = codec.withOptions(JsonOptions.builder().includeDefaultValues(true).build());
        Method estimateMethod = GeneratedJsonCodec.class.getDeclaredMethod("estimateJsonSize", Object.class, int.class);
        estimateMethod.setAccessible(true);
        Constructor<?> tagCtor = bundle.loadClass("demo.RawTag").getConstructor(byte[].class);

        // 1. All empty / null values.
        Object empty = bundle.newInstance("demo.SizedAllTypes");
        int emptyEst = (int) estimateMethod.invoke(codec, empty, 0);
        assertTrue(emptyEst >= 0 && emptyEst <= 262_144, "unexpected empty estimate: " + emptyEst);
        String emptyJson = codec.toJson(empty);
        byte[] emptyBytes = codec.toBytes(empty);
        assertEquals("{}", emptyJson);
        assertEquals(emptyJson, new String(emptyBytes, StandardCharsets.UTF_8));
        Object emptyDecoded = codec.fromJson(emptyJson);
        assertNull(getField(emptyDecoded, "optStr"));
        assertNull(getField(emptyDecoded, "optBytes"));
        assertNull(getField(emptyDecoded, "optBuf"));
        assertNull(getField(emptyDecoded, "adaptedStr"));
        assertNull(getField(emptyDecoded, "adaptedBytes"));
        assertNull(getField(emptyDecoded, "buf"));
        assertNull(getField(emptyDecoded, "raw"));
        assertEquals(new IntArrayList(), getField(emptyDecoded, "primInts"));
        assertEquals(List.of(), getField(emptyDecoded, "boxedInts"));
        assertEquals(Map.of(), getField(emptyDecoded, "scores"));
        assertNull(getField(emptyDecoded, "ts"));
        assertNull(getField(emptyDecoded, "dur"));
        assertNull(getField(emptyDecoded, "strWkt"));
        assertNull(getField(emptyDecoded, "intWkt"));
        assertNull(getField(emptyDecoded, "bytesWkt"));
        assertNull(getField(emptyDecoded, "choice"));

        // Optional.empty(), empty strings, empty byte[]/ByteBuffer roundtrip cleanly.
        Object empties = bundle.newInstance("demo.SizedAllTypes");
        setField(empties, "optStr", Optional.empty());
        setField(empties, "optBytes", Optional.empty());
        setField(empties, "optBuf", Optional.empty());
        setField(empties, "buf", ByteBuffer.allocate(0));
        setField(empties, "raw", new byte[0]);
        setField(empties, "primInts", new IntArrayList());
        setField(empties, "boxedInts", List.of());
        setField(empties, "scores", Map.of());
        int emptiesEst = (int) estimateMethod.invoke(codec, empties, 0);
        assertTrue(emptiesEst >= 0 && emptiesEst <= 262_144, "unexpected empties estimate: " + emptiesEst);
        assertEquals("{}", codec.toJson(empties));
        assertTrue(incDefCodec.toJson(empties).contains("\"raw\":\"\""));
        assertEquals(incDefCodec.toJson(empties), new String(incDefCodec.toBytes(empties), StandardCharsets.UTF_8));

        // 2. All fields populated.
        byte[] backing = {9, 1, 2, 3, 4, 9};
        ByteBuffer optBuf = ByteBuffer.wrap(backing, 1, 4);
        ByteBuffer directBuf = ByteBuffer.allocateDirect(5);
        directBuf.put((byte) 7).put(new byte[]{5, 6, 7}).put((byte) 8);
        directBuf.position(1).limit(4);

        Object full = bundle.newInstance("demo.SizedAllTypes");
        setField(full, "optStr", Optional.of("hello-你好-😀"));
        setField(full, "optBytes", Optional.of(new byte[]{10, 20, 30}));
        setField(full, "optBuf", Optional.of(optBuf));
        setField(full, "adaptedStr", "tag");
        setField(full, "adaptedBytes", tagCtor.newInstance((Object) new byte[]{11, 12}));
        setField(full, "buf", directBuf);
        setField(full, "raw", new byte[]{13, 14, 15});
        setField(full, "primInts", new IntArrayList(List.of(1, -2, 3)));
        setField(full, "boxedInts", List.of(4, 5));
        setField(full, "scores", Map.of("alpha", 10, "beta", 20));
        Instant ts = Instant.parse("2025-05-06T07:08:09.123Z");
        Duration dur = Duration.ofSeconds(42, 500_000_000);
        setField(full, "ts", ts);
        setField(full, "dur", dur);
        setField(full, "strWkt", new StringValue("wrapped-é"));
        setField(full, "intWkt", new Int32Value(99));
        setField(full, "bytesWkt", new BytesValue(new byte[]{21, 22}));
        setField(full, "choice", "picked");

        int fullEst = (int) estimateMethod.invoke(codec, full, 0);
        assertTrue(fullEst > emptyEst && fullEst <= 262_144, "unexpected full estimate: " + fullEst);
        String fullJson = codec.toJson(full);
        byte[] fullBytes = codec.toBytes(full);
        assertEquals(fullJson, new String(fullBytes, StandardCharsets.UTF_8));
        assertEquals(1, optBuf.position());
        assertEquals(5, optBuf.limit());
        assertEquals(1, directBuf.position());
        assertEquals(4, directBuf.limit());

        for (Object decoded : List.of(codec.fromJson(fullJson), codec.fromBytes(fullBytes))) {
            assertEquals(Optional.of("hello-你好-😀"), getField(decoded, "optStr"));
            @SuppressWarnings("unchecked")
            Optional<byte[]> decodedOptBytes = (Optional<byte[]>) getField(decoded, "optBytes");
            assertArrayEquals(new byte[]{10, 20, 30}, decodedOptBytes.orElseThrow());
            @SuppressWarnings("unchecked")
            Optional<ByteBuffer> decodedOptBuf = (Optional<ByteBuffer>) getField(decoded, "optBuf");
            assertArrayEquals(new byte[]{1, 2, 3, 4}, remainingBytes(decodedOptBuf.orElseThrow()));
            assertEquals("tag", getField(decoded, "adaptedStr"));
            assertEquals(tagCtor.newInstance((Object) new byte[]{11, 12}), getField(decoded, "adaptedBytes"));
            assertArrayEquals(new byte[]{5, 6, 7}, remainingBytes((ByteBuffer) getField(decoded, "buf")));
            assertArrayEquals(new byte[]{13, 14, 15}, (byte[]) getField(decoded, "raw"));
            assertEquals(new IntArrayList(List.of(1, -2, 3)), getField(decoded, "primInts"));
            assertEquals(List.of(4, 5), getField(decoded, "boxedInts"));
            assertEquals(Map.of("alpha", 10, "beta", 20), getField(decoded, "scores"));
            assertEquals(ts, getField(decoded, "ts"));
            assertEquals(dur, getField(decoded, "dur"));
            assertEquals(new StringValue("wrapped-é"), getField(decoded, "strWkt"));
            assertEquals(new Int32Value(99), getField(decoded, "intWkt"));
            assertArrayEquals(new byte[]{21, 22}, ((BytesValue) getField(decoded, "bytesWkt")).value());
            assertEquals("picked", getField(decoded, "choice"));
        }

        // 3. Huge String (both ASCII and multi-byte leading char): estimate never overflows negative or throws.
        Object hugeAscii = bundle.newInstance("demo.SizedAllTypes");
        String bigAscii = "a".repeat(300_000);
        setField(hugeAscii, "optStr", Optional.of(bigAscii));
        int hugeAsciiEst = (int) estimateMethod.invoke(codec, hugeAscii, 0);
        assertEquals(262_144, hugeAsciiEst);
        String hugeAsciiJson = codec.toJson(hugeAscii);
        byte[] hugeAsciiBytes = codec.toBytes(hugeAscii);
        assertEquals(hugeAsciiJson, new String(hugeAsciiBytes, StandardCharsets.UTF_8));
        assertEquals(Optional.of(bigAscii), getField(codec.fromJson(hugeAsciiJson), "optStr"));
        assertEquals(Optional.of(bigAscii), getField(codec.fromBytes(hugeAsciiBytes), "optStr"));

        Object hugeCjk = bundle.newInstance("demo.SizedAllTypes");
        String bigCjk = "你".repeat(100_000);
        setField(hugeCjk, "optStr", Optional.of(bigCjk));
        int hugeCjkEst = (int) estimateMethod.invoke(codec, hugeCjk, 0);
        assertEquals(262_144, hugeCjkEst);
        String hugeCjkJson = codec.toJson(hugeCjk);
        byte[] hugeCjkBytes = codec.toBytes(hugeCjk);
        assertEquals(hugeCjkJson, new String(hugeCjkBytes, StandardCharsets.UTF_8));
        assertEquals(Optional.of(bigCjk), getField(codec.fromBytes(hugeCjkBytes), "optStr"));
    }

    @Test
    void eightyStringAndOptionalStringUnsplitAndSplitWriteBytecodeLimits() throws Exception {
        StringBuilder eightyStrSb = new StringBuilder();
        eightyStrSb.append("package demo;\n")
            .append("import io.github.rawvoid.protovia.annotation.ProtoField;\n")
            .append("import io.github.rawvoid.protovia.annotation.ProtoMessage;\n")
            .append("@ProtoMessage\n")
            .append("public class EightyStrings {\n");
        for (int i = 1; i <= 80; i++) {
            eightyStrSb.append("  @ProtoField(number = ").append(i).append(") public String s").append(i).append(";\n");
        }
        eightyStrSb.append("}\n");

        StringBuilder eightyOptSb = new StringBuilder();
        eightyOptSb.append("package demo;\n")
            .append("import io.github.rawvoid.protovia.annotation.ProtoField;\n")
            .append("import io.github.rawvoid.protovia.annotation.ProtoMessage;\n")
            .append("import java.util.Optional;\n")
            .append("@ProtoMessage\n")
            .append("public class EightyOptionalStrings {\n");
        for (int i = 1; i <= 80; i++) {
            eightyOptSb.append("  @ProtoField(number = ").append(i).append(") public Optional<String> o").append(i).append(";\n");
        }
        eightyOptSb.append("}\n");

        StringBuilder splitSb = new StringBuilder();
        splitSb.append("package demo;\n")
            .append("import io.github.rawvoid.protovia.annotation.ProtoField;\n")
            .append("import io.github.rawvoid.protovia.annotation.ProtoMessage;\n")
            .append("@ProtoMessage\n")
            .append("public class SplitStrings {\n");
        for (int i = 1; i <= 85; i++) {
            splitSb.append("  @ProtoField(number = ").append(i).append(") public String s").append(i).append(";\n");
        }
        splitSb.append("}\n");

        LoadedBundle bundle = compileAndLoad(
            STRICT_UNCHECKED,
            src("demo.EightyStrings", eightyStrSb.toString()),
            src("demo.EightyOptionalStrings", eightyOptSb.toString()),
            src("demo.SplitStrings", splitSb.toString()));

        // Verify unsplit 80-String and 80-Optional<String> codecs stay below HotSpot HugeMethodLimit (8000 B).
        for (String simple : List.of("EightyStrings", "EightyOptionalStrings")) {
            String codecFqcn = "demo." + simple + "JsonCodec";
            String classPath = "demo/" + simple + "JsonCodec.class";
            String genSrc = bundle.generatedSource(codecFqcn);
            assertFalse(genSrc.contains("_writeTo_0"), simple + " should stay unsplit:\n" + genSrc);

            Map<String, Integer> lengths = assertAllMethodsUnderLimit(bundle.compilation(), classPath);
            assertMethodPresentAndUnderLimit(lengths, classPath, "estimateJsonSize(", HOTSPOT_HUGE_METHOD_LIMIT);
            assertMethodPresentAndUnderLimit(lengths, classPath, "writeTo(", HOTSPOT_HUGE_METHOD_LIMIT);
            assertMethodPresentAndUnderLimit(lengths, classPath, "readFrom(", HOTSPOT_HUGE_METHOD_LIMIT);
            assertMethodPresentAndUnderLimit(lengths, classPath, "readFromUtf8(", HOTSPOT_HUGE_METHOD_LIMIT);
            assertMethodPresentAndUnderLimit(lengths, classPath, "readFromStr(", HOTSPOT_HUGE_METHOD_LIMIT);
        }

        // Verify wide DTO where shouldSplitWrite == true keeps estimateJsonSize tiny (< 100 bytes).
        String splitSrc = bundle.generatedSource("demo.SplitStringsJsonCodec");
        assertTrue(splitSrc.contains("_writeTo_0"), "SplitStrings should split write:\n" + splitSrc);
        Map<String, Integer> splitLengths = assertAllMethodsUnderLimit(
            bundle.compilation(), "demo/SplitStringsJsonCodec.class");
        assertMethodPresentAndUnderLimit(splitLengths, "demo/SplitStringsJsonCodec.class", "estimateJsonSize(", 100);
        assertMethodPresentAndUnderLimit(splitLengths, "demo/SplitStringsJsonCodec.class", "writeTo(", HOTSPOT_HUGE_METHOD_LIMIT);
        assertMethodPresentAndUnderLimit(splitLengths, "demo/SplitStringsJsonCodec.class", "readFrom(", HOTSPOT_HUGE_METHOD_LIMIT);
        assertMethodPresentAndUnderLimit(splitLengths, "demo/SplitStringsJsonCodec.class", "readFromUtf8(", HOTSPOT_HUGE_METHOD_LIMIT);
        assertMethodPresentAndUnderLimit(splitLengths, "demo/SplitStringsJsonCodec.class", "readFromStr(", HOTSPOT_HUGE_METHOD_LIMIT);

        // Runtime round-trip sanity on all three codecs.
        JsonCodec<Object> eightyStrCodec = bundle.jsonCodec("demo.EightyStringsJsonCodec");
        Object eightyStr = bundle.newInstance("demo.EightyStrings");
        setField(eightyStr, "s1", "first-é");
        setField(eightyStr, "s80", "last-😀");
        Object eightyStrDecoded = eightyStrCodec.fromBytes(eightyStrCodec.toBytes(eightyStr));
        assertEquals("first-é", getField(eightyStrDecoded, "s1"));
        assertNull(getField(eightyStrDecoded, "s2"));
        assertEquals("last-😀", getField(eightyStrDecoded, "s80"));

        JsonCodec<Object> eightyOptCodec = bundle.jsonCodec("demo.EightyOptionalStringsJsonCodec");
        Object eightyOpt = bundle.newInstance("demo.EightyOptionalStrings");
        setField(eightyOpt, "o1", Optional.of("opt-你好"));
        setField(eightyOpt, "o80", Optional.of("opt-end"));
        Object eightyOptDecoded = eightyOptCodec.fromJson(eightyOptCodec.toJson(eightyOpt));
        assertEquals(Optional.of("opt-你好"), getField(eightyOptDecoded, "o1"));
        assertNull(getField(eightyOptDecoded, "o2"));
        assertEquals(Optional.of("opt-end"), getField(eightyOptDecoded, "o80"));

        JsonCodec<Object> splitCodec = bundle.jsonCodec("demo.SplitStringsJsonCodec");
        Object splitMsg = bundle.newInstance("demo.SplitStrings");
        setField(splitMsg, "s1", "a");
        setField(splitMsg, "s85", "z-你好");
        Object splitDecoded = splitCodec.fromBytes(splitCodec.toBytes(splitMsg));
        assertEquals("a", getField(splitDecoded, "s1"));
        assertEquals("z-你好", getField(splitDecoded, "s85"));
    }

    @Test
    void pureAsciiGeneratedCodecToJsonMatchesUtf8BytesAcrossUnicodeRanges() throws Exception {
        LoadedBundle bundle = compileAndLoad(
            STRICT_UNCHECKED,
            src("demo.PureAsciiMsg", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;

                @ProtoMessage
                public class PureAsciiMsg {
                  @ProtoField(number = 1) public String ascii;
                  @ProtoField(number = 2) public String twoByte;
                  @ProtoField(number = 3) public String cjk;
                  @ProtoField(number = 4) public String emoji;
                  @ProtoField(number = 5, name = "family_emoji") public String family;
                  @ProtoField(number = 6) public int count;
                }
                """));

        String genSrc = bundle.generatedSource("demo.PureAsciiMsgJsonCodec");
        assertTrue(genSrc.contains("writeRawAsciiFieldName("), genSrc);
        assertFalse(genSrc.contains("writeRawFieldName("), genSrc);

        JsonCodec<Object> codec = bundle.jsonCodec("demo.PureAsciiMsgJsonCodec");
        JsonCodec<Object> prettyCodec = codec.withOptions(JsonOptions.builder().prettyPrint(true).build());
        JsonCodec<Object> presNamesCodec = codec.withOptions(JsonOptions.builder().preserveProtoFieldNames(true).build());

        Object msg = bundle.newInstance("demo.PureAsciiMsg");
        setField(msg, "ascii", "hello \"world\" \\ \n\t\u0001");
        setField(msg, "twoByte", "é");
        setField(msg, "cjk", "你好世界");
        setField(msg, "emoji", "😀");
        setField(msg, "family", "👨‍👩‍👧‍👦");
        setField(msg, "count", 7);

        for (JsonCodec<Object> c : List.of(codec, prettyCodec, presNamesCodec)) {
            String json = c.toJson(msg);
            byte[] utf8 = c.toBytes(msg);
            assertEquals(new String(utf8, StandardCharsets.UTF_8), json);
            Object fromJson = c.fromJson(json);
            Object fromUtf8 = c.fromBytes(utf8);
            for (String field : List.of("ascii", "twoByte", "cjk", "emoji", "family", "count")) {
                assertEquals(getField(msg, field), getField(fromJson, field), field);
                assertEquals(getField(msg, field), getField(fromUtf8, field), field);
            }
        }
    }

    @Test
    void estimateJsonSizeQualifiesShadowedJavaLangMathAndString() throws Exception {
        LoadedBundle bundle = compileAndLoad(
            STRICT_UNCHECKED,
            src("demo.shadowmath.Math", """
                package demo.shadowmath;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;

                @ProtoMessage
                public class Math {
                  @ProtoField(number = 1) public String text;
                }
                """),
            src("demo.shadowstring.String", """
                package demo.shadowstring;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import java.util.Optional;

                @ProtoMessage
                public class String {
                  @ProtoField(number = 1) public Optional<java.lang.String> optText;
                }
                """),
            src("demo.shadowint.Integer", """
                package demo.shadowint;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;

                @ProtoMessage
                public class Integer {
                  @ProtoField(number = 1) public String text;
                  @ProtoField(number = 2) public Integer child;
                }
                """));

        String mathSrc = bundle.generatedSource("demo.shadowmath.MathJsonCodec");
        assertTrue(mathSrc.contains("java.lang.Math.min(_est, 262144L)"), mathSrc);

        String stringSrc = bundle.generatedSource("demo.shadowstring.StringJsonCodec");
        assertTrue(stringSrc.contains("java.lang.String _s = f_optText.orElse(null)"), stringSrc);

        String intSrc = bundle.generatedSource("demo.shadowint.IntegerJsonCodec");
        assertTrue(intSrc.contains("java.lang.Integer.compareUnsigned("), intSrc);

        JsonCodec<Object> mathCodec = bundle.jsonCodec("demo.shadowmath.MathJsonCodec");
        Object mathMsg = bundle.newInstance("demo.shadowmath.Math");
        setField(mathMsg, "text", "hello-你好");
        String mathJson = mathCodec.toJson(mathMsg);
        assertEquals("{\"text\":\"hello-你好\"}", mathJson);
        assertEquals("hello-你好", getField(mathCodec.fromJson(mathJson), "text"));
        assertEquals("hello-你好", getField(mathCodec.fromBytes(mathCodec.toBytes(mathMsg)), "text"));

        JsonCodec<Object> stringCodec = bundle.jsonCodec("demo.shadowstring.StringJsonCodec");
        Object stringMsg = bundle.newInstance("demo.shadowstring.String");
        setField(stringMsg, "optText", Optional.of("world-😀"));
        String stringJson = stringCodec.toJson(stringMsg);
        assertEquals("{\"optText\":\"world-😀\"}", stringJson);
        assertEquals(Optional.of("world-😀"), getField(stringCodec.fromJson(stringJson), "optText"));
        assertEquals(Optional.of("world-😀"), getField(stringCodec.fromBytes(stringCodec.toBytes(stringMsg)), "optText"));

        JsonCodec<Object> intCodec = bundle.jsonCodec("demo.shadowint.IntegerJsonCodec");
        Object intChild = bundle.newInstance("demo.shadowint.Integer");
        setField(intChild, "text", "leaf");
        Object intMsg = bundle.newInstance("demo.shadowint.Integer");
        setField(intMsg, "text", "root");
        setField(intMsg, "child", intChild);
        String intJson = intCodec.toJson(intMsg);
        assertEquals("{\"text\":\"root\",\"child\":{\"text\":\"leaf\"}}", intJson);
        assertEquals("leaf", getField(getField(intCodec.fromJson(intJson), "child"), "text"));
        assertEquals("leaf", getField(getField(intCodec.fromBytes(intCodec.toBytes(intMsg)), "child"), "text"));
    }

    @Test
    void crossPackageNestedEstimateJsonSizeUsesBridge() throws Exception {
        LoadedBundle bundle = compileAndLoad(
            STRICT_UNCHECKED,
            src("pkgb.Inner", """
                package pkgb;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;

                @ProtoMessage
                public class Inner {
                  @ProtoField(number = 1) public int id;
                  @ProtoField(number = 2) public String payload;
                }
                """),
            src("pkga.Outer", """
                package pkga;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import java.util.List;
                import pkgb.Inner;

                @ProtoMessage
                public class Outer {
                  @ProtoField(number = 1) public Inner single;
                  @ProtoField(number = 2) public List<Inner> items;
                }
                """));

        String genSrc = bundle.generatedSource("pkga.OuterJsonCodec");
        assertTrue(genSrc.contains("((GeneratedJsonCodec<"), genSrc);
        assertTrue(genSrc.contains(").estimateJsonSize("), genSrc);

        JsonCodec<Object> codec = bundle.jsonCodec("pkga.OuterJsonCodec");
        Method estimate2 = GeneratedJsonCodec.class.getDeclaredMethod("estimateJsonSize", Object.class, int.class);
        estimate2.setAccessible(true);

        Object emptyOuter = bundle.newInstance("pkga.Outer");
        int emptyEst = (int) estimate2.invoke(codec, emptyOuter, 0);
        assertTrue(emptyEst >= 0 && emptyEst < 256, "emptyEst=" + emptyEst);

        Object largeInner = bundle.newInstance("pkgb.Inner");
        setField(largeInner, "id", 7);
        setField(largeInner, "payload", "x".repeat(2000));

        Object singleOuter = bundle.newInstance("pkga.Outer");
        setField(singleOuter, "single", largeInner);
        int singleEst = (int) estimate2.invoke(codec, singleOuter, 0);
        assertTrue(singleEst > 256 && singleEst <= 262_144, "singleEst=" + singleEst);

        Object listOuter = bundle.newInstance("pkga.Outer");
        setField(listOuter, "items", List.of(largeInner, largeInner));
        int listEst = (int) estimate2.invoke(codec, listOuter, 0);
        assertTrue(listEst > singleEst && listEst <= 262_144, "listEst=" + listEst);

        Object fullOuter = bundle.newInstance("pkga.Outer");
        setField(fullOuter, "single", largeInner);
        setField(fullOuter, "items", List.of(largeInner));
        String json = codec.toJson(fullOuter);
        byte[] bytes = codec.toBytes(fullOuter);
        assertEquals(json, new String(bytes, StandardCharsets.UTF_8));
        for (Object decoded : List.of(codec.fromJson(json), codec.fromBytes(bytes))) {
            assertEquals("x".repeat(2000), getField(getField(decoded, "single"), "payload"));
            @SuppressWarnings("unchecked")
            List<Object> decodedItems = (List<Object>) getField(decoded, "items");
            assertEquals(1, decodedItems.size());
            assertEquals(7, getField(decodedItems.get(0), "id"));
        }
    }

    @Test
    void cyclicSelfRecursiveEstimateJsonSizeTerminatesAtMaxDepth() throws Exception {
        LoadedBundle bundle = compileAndLoad(
            STRICT_UNCHECKED,
            src("demo.Node", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import java.util.List;

                @ProtoMessage
                public class Node {
                  @ProtoField(number = 1) public String name;
                  @ProtoField(number = 2) public Node next;
                  @ProtoField(number = 3) public List<Node> children;
                }
                """));

        JsonCodec<Object> codec = bundle.jsonCodec("demo.NodeJsonCodec");
        Method estimate2 = GeneratedJsonCodec.class.getDeclaredMethod("estimateJsonSize", Object.class, int.class);
        estimate2.setAccessible(true);

        // Self-cycle through both singular and repeated fields terminates cleanly.
        Object cyclic = bundle.newInstance("demo.Node");
        setField(cyclic, "name", "self-loop");
        setField(cyclic, "next", cyclic);
        setField(cyclic, "children", List.of(cyclic));
        int cyclicEst = (int) estimate2.invoke(codec, cyclic, 0);
        assertTrue(cyclicEst > 0 && cyclicEst <= 262_144, "cyclicEst=" + cyclicEst);

        // Negative depths are rejected as >= MAX_ESTIMATE_DEPTH via Integer.compareUnsigned(depth, 3) < 0.
        int cyclicEstAtLimit = (int) estimate2.invoke(codec, cyclic, 3);
        int cyclicEstNegOne = (int) estimate2.invoke(codec, cyclic, -1);
        int cyclicEstMinValue = (int) estimate2.invoke(codec, cyclic, Integer.MIN_VALUE);
        assertTrue(cyclicEstAtLimit > 0 && cyclicEstAtLimit < cyclicEst,
            "cyclicEstAtLimit=" + cyclicEstAtLimit + " cyclicEst=" + cyclicEst);
        assertEquals(cyclicEstAtLimit, cyclicEstNegOne);
        assertEquals(cyclicEstAtLimit, cyclicEstMinValue);

        // Deep acyclic chain of length 20 terminates in estimateJsonSize and round-trips cleanly.
        Object head = null;
        for (int i = 19; i >= 0; i--) {
            Object n = bundle.newInstance("demo.Node");
            setField(n, "name", "n" + i);
            setField(n, "next", head);
            head = n;
        }
        int chainEst = (int) estimate2.invoke(codec, head, 0);
        assertTrue(chainEst > 0 && chainEst <= 262_144, "chainEst=" + chainEst);
        Object decoded = codec.fromJson(codec.toJson(head));
        Object cur = decoded;
        for (int i = 0; i < 20; i++) {
            assertEquals("n" + i, getField(cur, "name"));
            cur = getField(cur, "next");
        }
        assertNull(cur);
    }

    @Test
    void repeatedSubMessageWithNullElementDoesNotNpeInEstimate() throws Exception {
        LoadedBundle bundle = compileAndLoad(
            STRICT_UNCHECKED,
            src("demo.SubItem", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;

                @ProtoMessage
                public class SubItem {
                  @ProtoField(number = 1) public String value;
                }
                """),
            src("demo.SubHolder", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import java.util.List;

                @ProtoMessage
                public class SubHolder {
                  @ProtoField(number = 1) public List<SubItem> items;
                  @ProtoField(number = 2) public SubItem[] itemArr;
                }
                """));

        JsonCodec<Object> codec = bundle.jsonCodec("demo.SubHolderJsonCodec");
        Method estimate = GeneratedJsonCodec.class.getDeclaredMethod("estimateJsonSize", Object.class, int.class);
        estimate.setAccessible(true);

        Object nullListHolder = bundle.newInstance("demo.SubHolder");
        setField(nullListHolder, "items", new ArrayList<>(Arrays.asList((Object) null)));
        int listEst = (int) estimate.invoke(codec, nullListHolder, 0);
        assertTrue(listEst > 0 && listEst <= 262_144, "listEst=" + listEst);
        assertProtoError(ProtoException.Kind.ENCODE_ERROR, () -> codec.toJson(nullListHolder));
        assertProtoError(ProtoException.Kind.ENCODE_ERROR, () -> codec.toBytes(nullListHolder));

        Object nullArrHolder = bundle.newInstance("demo.SubHolder");
        Object arr = java.lang.reflect.Array.newInstance(bundle.loadClass("demo.SubItem"), 1);
        setField(nullArrHolder, "itemArr", arr);
        int arrEst = (int) estimate.invoke(codec, nullArrHolder, 0);
        assertTrue(arrEst > 0 && arrEst <= 262_144, "arrEst=" + arrEst);
        assertProtoError(ProtoException.Kind.ENCODE_ERROR, () -> codec.toJson(nullArrHolder));
        assertProtoError(ProtoException.Kind.ENCODE_ERROR, () -> codec.toBytes(nullArrHolder));
    }

    @Test
    void optionalSubMessageEstimateAndRoundTrip() throws Exception {
        LoadedBundle bundle = compileAndLoad(
            STRICT_UNCHECKED,
            src("demo.OptSub", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;

                @ProtoMessage
                public class OptSub {
                  @ProtoField(number = 1) public String body;
                }
                """),
            src("demo.OptHolder", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import java.util.Optional;

                @ProtoMessage
                public class OptHolder {
                  @ProtoField(number = 1) public Optional<OptSub> optSub;
                }
                """));

        JsonCodec<Object> codec = bundle.jsonCodec("demo.OptHolderJsonCodec");
        Method estimate = GeneratedJsonCodec.class.getDeclaredMethod("estimateJsonSize", Object.class, int.class);
        estimate.setAccessible(true);

        Object emptyHolder = bundle.newInstance("demo.OptHolder");
        setField(emptyHolder, "optSub", Optional.empty());
        int emptyEst = (int) estimate.invoke(codec, emptyHolder, 0);
        assertEquals("{}", codec.toJson(emptyHolder));
        assertNull(getField(codec.fromJson("{}"), "optSub"));

        Object nullHolder = bundle.newInstance("demo.OptHolder");
        assertEquals("{}", codec.toJson(nullHolder));
        assertEquals(emptyEst, (int) estimate.invoke(codec, nullHolder, 0));

        Object largeSub = bundle.newInstance("demo.OptSub");
        setField(largeSub, "body", "z".repeat(1500));
        Object presentHolder = bundle.newInstance("demo.OptHolder");
        setField(presentHolder, "optSub", Optional.of(largeSub));
        int presentEst = (int) estimate.invoke(codec, presentHolder, 0);
        assertTrue(presentEst > 256 && presentEst > emptyEst && presentEst <= 262_144,
            "presentEst=" + presentEst + ", emptyEst=" + emptyEst);

        String json = codec.toJson(presentHolder);
        byte[] bytes = codec.toBytes(presentHolder);
        assertEquals(json, new String(bytes, StandardCharsets.UTF_8));
        for (Object decoded : List.of(codec.fromJson(json), codec.fromBytes(bytes))) {
            @SuppressWarnings("unchecked")
            Optional<Object> decodedOpt = (Optional<Object>) getField(decoded, "optSub");
            assertTrue(decodedOpt.isPresent());
            assertEquals("z".repeat(1500), getField(decodedOpt.get(), "body"));
        }
    }

    @Test
    void eightyMessagesAndFortyRepeatedMessagesUnsplitBytecodeLimits() throws Exception {
        StringBuilder subSb = new StringBuilder("""
            package demo;
            import io.github.rawvoid.protovia.annotation.ProtoField;
            import io.github.rawvoid.protovia.annotation.ProtoMessage;

            @ProtoMessage
            public class SubMessage {
              @ProtoField(number = 1) public String name;
            }
            """);

        StringBuilder eightyMsgSb = new StringBuilder();
        eightyMsgSb.append("package demo;\n")
            .append("import io.github.rawvoid.protovia.annotation.ProtoField;\n")
            .append("import io.github.rawvoid.protovia.annotation.ProtoMessage;\n")
            .append("@ProtoMessage\n")
            .append("public class EightyMessages {\n");
        for (int i = 1; i <= 80; i++) {
            eightyMsgSb.append("  @ProtoField(number = ").append(i).append(") public SubMessage m").append(i).append(";\n");
        }
        eightyMsgSb.append("}\n");

        StringBuilder fortyRepSb = new StringBuilder();
        fortyRepSb.append("package demo;\n")
            .append("import io.github.rawvoid.protovia.annotation.ProtoField;\n")
            .append("import io.github.rawvoid.protovia.annotation.ProtoMessage;\n")
            .append("import java.util.List;\n")
            .append("@ProtoMessage\n")
            .append("public class FortyRepeatedMessages {\n");
        for (int i = 1; i <= 40; i++) {
            fortyRepSb.append("  @ProtoField(number = ").append(i).append(") public List<SubMessage> r").append(i).append(";\n");
        }
        fortyRepSb.append("}\n");

        LoadedBundle bundle = compileAndLoad(
            STRICT_UNCHECKED,
            src("demo.SubMessage", subSb.toString()),
            src("demo.EightyMessages", eightyMsgSb.toString()),
            src("demo.FortyRepeatedMessages", fortyRepSb.toString()));

        for (String simple : List.of("EightyMessages", "FortyRepeatedMessages")) {
            String codecFqcn = "demo." + simple + "JsonCodec";
            String classPath = "demo/" + simple + "JsonCodec.class";
            String genSrc = bundle.generatedSource(codecFqcn);
            assertFalse(genSrc.contains("_writeTo_0"), simple + " should stay unsplit:\n" + genSrc);

            Map<String, Integer> lengths = assertAllMethodsUnderLimit(bundle.compilation(), classPath);
            assertMethodPresentAndUnderLimit(lengths, classPath, "estimateJsonSize(", HOTSPOT_HUGE_METHOD_LIMIT);
            assertMethodPresentAndUnderLimit(lengths, classPath, "writeTo(", HOTSPOT_HUGE_METHOD_LIMIT);
            assertMethodPresentAndUnderLimit(lengths, classPath, "readFrom(", HOTSPOT_HUGE_METHOD_LIMIT);
            assertMethodPresentAndUnderLimit(lengths, classPath, "readFromUtf8(", HOTSPOT_HUGE_METHOD_LIMIT);
            assertMethodPresentAndUnderLimit(lengths, classPath, "readFromStr(", HOTSPOT_HUGE_METHOD_LIMIT);
        }

        Object subFirst = bundle.newInstance("demo.SubMessage");
        setField(subFirst, "name", "first");
        Object subLast = bundle.newInstance("demo.SubMessage");
        setField(subLast, "name", "last");

        JsonCodec<Object> eightyCodec = bundle.jsonCodec("demo.EightyMessagesJsonCodec");
        Object eighty = bundle.newInstance("demo.EightyMessages");
        setField(eighty, "m1", subFirst);
        setField(eighty, "m80", subLast);
        Object eightyDecoded = eightyCodec.fromBytes(eightyCodec.toBytes(eighty));
        assertEquals("first", getField(getField(eightyDecoded, "m1"), "name"));
        assertNull(getField(eightyDecoded, "m2"));
        assertEquals("last", getField(getField(eightyDecoded, "m80"), "name"));

        JsonCodec<Object> fortyCodec = bundle.jsonCodec("demo.FortyRepeatedMessagesJsonCodec");
        Object forty = bundle.newInstance("demo.FortyRepeatedMessages");
        setField(forty, "r1", List.of(subFirst));
        setField(forty, "r40", List.of(subLast));
        Object fortyDecoded = fortyCodec.fromBytes(fortyCodec.toBytes(forty));
        @SuppressWarnings("unchecked")
        List<Object> r1 = (List<Object>) getField(fortyDecoded, "r1");
        @SuppressWarnings("unchecked")
        List<Object> r40 = (List<Object>) getField(fortyDecoded, "r40");
        assertEquals("first", getField(r1.get(0), "name"));
        assertEquals(List.of(), getField(fortyDecoded, "r2"));
        assertEquals("last", getField(r40.get(0), "name"));
    }

    @Test
    void estimateJsonCharSizeNestedUnwrappingInt32SamplingAndOverflowGuard() throws Exception {
        LoadedBundle bundle = compileAndLoad(
            STRICT_UNCHECKED,
            src("demo.Leaf", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import java.util.List;

                @ProtoMessage
                public class Leaf {
                  @ProtoField(number = 1) public String text;
                  @ProtoField(number = 2) public List<String> tags;
                }
                """),
            src("demo.Container", """
                package demo;
                import io.github.rawvoid.protovia.ProtoType;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.collect.IntArrayList;
                import java.util.List;
                import java.util.Optional;

                @ProtoMessage
                public class Container {
                  @ProtoField(number = 1) public Leaf primary;
                  @ProtoField(number = 2) public Optional<Leaf> secondary = Optional.empty();
                  @ProtoField(number = 3) public List<Leaf> children;
                  @ProtoField(number = 4) public Leaf[] childArray;
                  @ProtoField(number = 5) public IntArrayList ints;
                  @ProtoField(number = 6, type = ProtoType.UINT32) public IntArrayList uints;
                  @ProtoField(number = 7) public List<Integer> polyInts;
                  @ProtoField(number = 8) public int[] intArr;
                }
                """));

        JsonCodec<Object> leafCodec = bundle.jsonCodec("demo.LeafJsonCodec");
        JsonCodec<Object> containerCodec = bundle.jsonCodec("demo.ContainerJsonCodec");
        Method estUtf8 = GeneratedJsonCodec.class.getDeclaredMethod("estimateJsonSize", Object.class, int.class);
        Method estChar = GeneratedJsonCodec.class.getDeclaredMethod("estimateJsonCharSize", Object.class, int.class);
        estUtf8.setAccessible(true);
        estChar.setAccessible(true);

        // 1. CJK Leaf: estimateJsonCharSize returns negative ~est without x3 UTF-8 blowup.
        Object cjkLeaf = bundle.newInstance("demo.Leaf");
        setField(cjkLeaf, "text", "你好世界".repeat(50)); // 200 chars -> 600 UTF-8 bytes
        int leafUtf8 = (int) estUtf8.invoke(leafCodec, cjkLeaf, 0);
        int leafCharRaw = (int) estChar.invoke(leafCodec, cjkLeaf, 0);
        assertTrue(leafCharRaw < 0, "CJK leaf must signal non-Latin-1 via negative ~est, got " + leafCharRaw);
        int leafChar = ~leafCharRaw;
        assertTrue(leafChar >= 200 && leafChar < 300, "char estimate must not x3 CJK: " + leafChar);
        assertTrue(leafUtf8 > leafChar + 300, "UTF-8 estimate must still account for 3B/char: utf8=" + leafUtf8 + ", char=" + leafChar);

        // 2. Mid-string non-Latin-1 (>= 32 chars) detected via hasNonLatin1Sample, and repeated String sampling.
        Object midLeaf = bundle.newInstance("demo.Leaf");
        setField(midLeaf, "text", "prefix-ascii-0123456789-".repeat(2) + "中文🚀" + "-tail");
        assertTrue((int) estChar.invoke(leafCodec, midLeaf, 0) < 0, "mid-string non-Latin-1 must return negative");

        Object tagCjkLeaf = bundle.newInstance("demo.Leaf");
        setField(tagCjkLeaf, "tags", List.of("标签", "普通"));
        assertTrue((int) estChar.invoke(leafCodec, tagCjkLeaf, 0) < 0, "repeated String CJK must return negative");

        Object asciiLeaf = bundle.newInstance("demo.Leaf");
        setField(asciiLeaf, "text", "café-ascii");
        setField(asciiLeaf, "tags", List.of("t1", "t2"));
        assertTrue((int) estChar.invoke(leafCodec, asciiLeaf, 0) > 0, "Latin-1 leaf must return positive");

        // 3. Nested message, Optional<Leaf>, List<Leaf>, and Leaf[] unwrap negative child hints before arithmetic.
        Object nestedOnly = bundle.newInstance("demo.Container");
        setField(nestedOnly, "primary", cjkLeaf);
        int nestedRaw = (int) estChar.invoke(containerCodec, nestedOnly, 0);
        assertTrue(nestedRaw < 0, "nested CJK child must propagate non-Latin-1");
        assertTrue(~nestedRaw > leafChar, "parent must unwrap ~child before adding: parent=" + ~nestedRaw + ", child=" + leafChar);

        Object optNested = bundle.newInstance("demo.Container");
        setField(optNested, "secondary", Optional.of(cjkLeaf));
        int optRaw = (int) estChar.invoke(containerCodec, optNested, 0);
        assertTrue(optRaw < 0, "Optional<Leaf> CJK child must propagate non-Latin-1");
        assertTrue(~optRaw > leafChar, "Optional<Leaf> must unwrap ~child before adding");

        Object repeatedNested = bundle.newInstance("demo.Container");
        List<Object> tenLeaves = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            tenLeaves.add(cjkLeaf);
        }
        setField(repeatedNested, "children", tenLeaves);
        int repRaw = (int) estChar.invoke(containerCodec, repeatedNested, 0);
        assertTrue(repRaw < 0, "List<Leaf> CJK child must propagate non-Latin-1");
        assertTrue(~repRaw >= 2000, "List<Leaf> must multiply unwrapped positive child estimate by 10, got " + ~repRaw);

        Object arrayNested = bundle.newInstance("demo.Container");
        Object leafArr = java.lang.reflect.Array.newInstance(cjkLeaf.getClass(), 5);
        for (int i = 0; i < 5; i++) {
            java.lang.reflect.Array.set(leafArr, i, cjkLeaf);
        }
        setField(arrayNested, "childArray", leafArr);
        int arrRaw = (int) estChar.invoke(containerCodec, arrayNested, 0);
        assertTrue(arrRaw < 0, "Leaf[] CJK child must propagate non-Latin-1");
        assertTrue(~arrRaw >= 1000, "Leaf[] must multiply unwrapped positive child estimate by 5, got " + ~arrRaw);

        // 4. Huge UTF-16 estimate clamps cleanly to 262_144 before bitwise inversion (~262_144 == -262_145).
        Object hugeLeaf = bundle.newInstance("demo.Leaf");
        setField(hugeLeaf, "text", "中".repeat(400_000));
        int hugeRaw = (int) estChar.invoke(leafCodec, hugeLeaf, 0);
        assertEquals(~262_144, hugeRaw, "huge UTF-16 hint must clamp before inverting without overflow");

        Object hugeRepContainer = bundle.newInstance("demo.Container");
        List<Object> manyHuge = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            manyHuge.add(hugeLeaf);
        }
        setField(hugeRepContainer, "children", manyHuge);
        assertEquals(~262_144, (int) estChar.invoke(containerCodec, hugeRepContainer, 0));

        // 5. IntArrayList / int[] / List<Integer> signed & unsigned sampling with Integer.MIN_VALUE boundary.
        Object smallIntsMsg = bundle.newInstance("demo.Container");
        IntArrayList smallInts = new IntArrayList(100);
        IntArrayList smallUints = new IntArrayList(100);
        IntArrayList smallPoly = new IntArrayList(100);
        int[] smallArr = new int[100];
        for (int i = 0; i < 100; i++) {
            smallInts.addInt(i == 0 ? -999 : 999);
            smallUints.addInt(i == 0 ? 0 : 999);
            smallPoly.addInt(i);
            smallArr[i] = i - 50;
        }
        setField(smallIntsMsg, "ints", smallInts);
        setField(smallIntsMsg, "uints", smallUints);
        setField(smallIntsMsg, "polyInts", smallPoly);
        setField(smallIntsMsg, "intArr", smallArr);

        Object extremeIntsMsg = bundle.newInstance("demo.Container");
        IntArrayList minValInts = new IntArrayList(100);
        IntArrayList maxUints = new IntArrayList(100);
        IntArrayList extremePoly = new IntArrayList(100);
        int[] extremeArr = new int[100];
        for (int i = 0; i < 100; i++) {
            minValInts.addInt(i == 0 ? Integer.MIN_VALUE : (i == 99 ? -1000 : 0));
            maxUints.addInt(i == 0 ? -1 : 1000); // unsigned -1 == 4294967295
            extremePoly.addInt(i == 99 ? Integer.MAX_VALUE : 0);
            extremeArr[i] = i == 0 ? Integer.MIN_VALUE : 1000;
        }
        setField(extremeIntsMsg, "ints", minValInts);
        setField(extremeIntsMsg, "uints", maxUints);
        setField(extremeIntsMsg, "polyInts", extremePoly);
        setField(extremeIntsMsg, "intArr", extremeArr);

        int smallEst = (int) estChar.invoke(containerCodec, smallIntsMsg, 0);
        int extremeEst = (int) estChar.invoke(containerCodec, extremeIntsMsg, 0);
        assertTrue(smallEst > 0 && extremeEst > 0);
        // 400 ints * (5 - 4) = 400 char difference (+6.25% top-level margin).
        assertTrue(extremeEst >= smallEst + 400,
            "extreme/MIN_VALUE int32 lists must use 5L vs small 4L: small=" + smallEst + ", extreme=" + extremeEst);
        // UTF-8 estimateJsonSize retains +12.5% (>>> 3) top-level headroom while estimateJsonCharSize uses +6.25% (>>> 4).
        int smallUtf8Est = (int) estUtf8.invoke(containerCodec, smallIntsMsg, 0);
        assertTrue(smallUtf8Est > smallEst,
            "UTF-8 top-level headroom (>>> 3) must exceed char headroom (>>> 4): utf8=" + smallUtf8Est + ", char=" + smallEst);

        // End-to-end JSON round-trip & UTF-8 parity on all constructed containers.
        for (Object msg : List.of(nestedOnly, optNested, repeatedNested, arrayNested, smallIntsMsg, extremeIntsMsg)) {
            String json = containerCodec.toJson(msg);
            byte[] utf8 = containerCodec.toBytes(msg);
            assertEquals(json, new String(utf8, StandardCharsets.UTF_8));
            assertEquals(json, containerCodec.toJson(containerCodec.fromJson(json)));
        }
    }

    @Test
    void speculativeOrderedReadFallbackOneofEnumAnd64SlotBoundary() throws Exception {
        StringBuilder sixtyFourSb = new StringBuilder();
        sixtyFourSb.append("package demo;\n")
            .append("import io.github.rawvoid.protovia.annotation.ProtoField;\n")
            .append("import io.github.rawvoid.protovia.annotation.ProtoMessage;\n")
            .append("@ProtoMessage\n")
            .append("public class SixtyFourFields {\n");
        for (int i = 1; i <= 64; i++) {
            sixtyFourSb.append("  @ProtoField(number = ").append(i).append(") public int f").append(i).append(";\n");
        }
        sixtyFourSb.append("}\n");

        LoadedBundle bundle = compileAndLoad(
            STRICT_UNCHECKED,
            statusEnumSource(),
            src("demo.SpecMsg", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.annotation.ProtoOneof;
                import io.github.rawvoid.protovia.json.annotation.JsonField;
                import java.util.List;

                @ProtoMessage
                public class SpecMsg {
                  public sealed interface Choice permits TextChoice, NumChoice, StatusChoice {}
                  public record TextChoice(String value) implements Choice {}
                  public record NumChoice(int value) implements Choice {}
                  public record StatusChoice(Status value) implements Choice {}

                  @ProtoField(number = 1) public int myCount;
                  @ProtoField(number = 2) @JsonField(name = "标签") public String label;
                  @ProtoField(number = 3) public Status status;
                  @ProtoField(number = 4) public List<String> tags;
                  @ProtoOneof({
                    @ProtoOneof.Case(number = 5, of = TextChoice.class, name = "text_choice"),
                    @ProtoOneof.Case(number = 6, of = NumChoice.class, name = "num_choice"),
                    @ProtoOneof.Case(number = 7, of = StatusChoice.class, name = "status_choice")
                  })
                  public Choice choice;
                }
                """),
            src("demo.SpecRec", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import java.util.List;

                @ProtoMessage
                public record SpecRec(
                    @ProtoField(number = 1) int firstNum,
                    @ProtoField(number = 2) String title,
                    @ProtoField(number = 3) Status status,
                    @ProtoField(number = 4) List<String> items) {}
                """),
            src("demo.SixtyFourFields", sixtyFourSb.toString()));

        // Verify speculative path + outlined _readFallback + _readRepeated helpers + bytecode budgets.
        String specMsgSrc = bundle.generatedSource("demo.SpecMsgJsonCodec");
        assertTrue(specMsgSrc.contains("JsonSpi.tryMatchFieldUtf8("), specMsgSrc);
        assertTrue(specMsgSrc.contains("JsonSpi.tryMatchFieldStr("), specMsgSrc);
        assertTrue(specMsgSrc.contains("_readFallbackUtf8("), specMsgSrc);
        assertTrue(specMsgSrc.contains("_readFallbackStr("), specMsgSrc);
        assertTrue(specMsgSrc.contains("_readRepeated_4_utf8("), specMsgSrc);
        assertTrue(specMsgSrc.contains("_readRepeated_4_str("), specMsgSrc);
        assertTrue(specMsgSrc.contains("JsonSpi.tryReadStringSliceUtf8(reader)"), specMsgSrc);
        assertTrue(specMsgSrc.contains("JsonSpi.tryReadStringSliceStr(reader)"), specMsgSrc);

        String sixtyFourSrc = bundle.generatedSource("demo.SixtyFourFieldsJsonCodec");
        assertTrue(sixtyFourSrc.contains("tryMatchFieldUtf8("), sixtyFourSrc);
        assertTrue(sixtyFourSrc.contains("tryMatchFieldStr("), sixtyFourSrc);
        assertTrue(sixtyFourSrc.contains("_seen |= 1L << 63;"), sixtyFourSrc);
        Map<String, Integer> sixtyFourLengths = assertAllMethodsUnderLimit(
            bundle.compilation(), "demo/SixtyFourFieldsJsonCodec.class");
        assertMethodPresentAndUnderLimit(sixtyFourLengths, "demo/SixtyFourFieldsJsonCodec.class", "readFrom(", HOTSPOT_HUGE_METHOD_LIMIT);
        assertMethodPresentAndUnderLimit(sixtyFourLengths, "demo/SixtyFourFieldsJsonCodec.class", "readFromUtf8(", HOTSPOT_HUGE_METHOD_LIMIT);
        assertMethodPresentAndUnderLimit(sixtyFourLengths, "demo/SixtyFourFieldsJsonCodec.class", "readFromStr(", HOTSPOT_HUGE_METHOD_LIMIT);
        assertMethodPresentAndUnderLimit(sixtyFourLengths, "demo/SixtyFourFieldsJsonCodec.class", "_readFallbackUtf8(", HOTSPOT_HUGE_METHOD_LIMIT);
        assertMethodPresentAndUnderLimit(sixtyFourLengths, "demo/SixtyFourFieldsJsonCodec.class", "_readFallbackStr(", HOTSPOT_HUGE_METHOD_LIMIT);

        JsonCodec<Object> msgCodec = bundle.jsonCodec("demo.SpecMsgJsonCodec");
        JsonCodec<Object> msgIgnoreUnknown = msgCodec.withOptions(
            JsonOptions.DEFAULT.withIgnoreUnknownFields(true));
        JsonCodec<Object> msgPretty = msgCodec.withOptions(
            JsonOptions.DEFAULT.withPrettyPrint(true).withIncludeDefaultValues(true));
        JsonCodec<Object> msgProtoNames = msgCodec.withOptions(
            JsonOptions.DEFAULT.withPreserveProtoFieldNames(true).withIncludeDefaultValues(true));
        Object statusActive = bundle.enumConstant("demo.Status", "ACTIVE");
        Object statusUnrec = bundle.enumConstant("demo.Status", "UNRECOGNIZED");
        Class<?> numChoiceClass = bundle.loadClass("demo.SpecMsg$NumChoice");
        Class<?> textChoiceClass = bundle.loadClass("demo.SpecMsg$TextChoice");

        // 1. Canonical in-order, pretty-printed, proto-name, out-of-order, escaped key, and empty {}.
        Object sample = bundle.newInstance("demo.SpecMsg");
        setField(sample, "myCount", 7);
        setField(sample, "label", "你好");
        setField(sample, "status", statusActive);
        setField(sample, "tags", List.of("a", "b"));
        setField(sample, "choice", textChoiceClass.getDeclaredConstructor(String.class).newInstance("hi"));

        for (String json : List.of(
            msgCodec.toJson(sample),
            msgPretty.toJson(sample),
            msgProtoNames.toJson(sample),
            "{\"tags\":[\"a\",\"b\"],\"textChoice\":\"hi\",\"status\":\"STATUS_\\u0041CTIVE\",\"\\u6807\\u7B7E\":\"你好\",\"myCount\":7}",
            "{\"myCount\":7,\"标签\":\"你好\",\"status\":1,\"tags\":[\"a\",\"b\"],\"textChoice\":\"hi\"}"
        )) {
            for (boolean utf8Mode : new boolean[]{false, true}) {
                Object decoded = utf8Mode
                    ? msgCodec.fromBytes(json.getBytes(StandardCharsets.UTF_8))
                    : msgCodec.fromJson(json);
                assertEquals(7, getField(decoded, "myCount"), json);
                assertEquals("你好", getField(decoded, "label"), json);
                assertEquals(statusActive, getField(decoded, "status"), json);
                assertEquals(List.of("a", "b"), getField(decoded, "tags"), json);
                assertEquals(getField(sample, "choice"), getField(decoded, "choice"), json);
            }
        }

        // Empty {} via speculative tryEndObject().
        for (boolean utf8Mode : new boolean[]{false, true}) {
            Object empty = utf8Mode
                ? msgCodec.fromBytes("{}".getBytes(StandardCharsets.UTF_8))
                : msgCodec.fromJson("{}");
            assertEquals(0, getField(empty, "myCount"));
            assertEquals(List.of(), getField(empty, "tags"));
            assertNull(getField(empty, "choice"));
        }

        // 2. Speculative null + duplicate detection across speculative and fallback boundaries.
        for (boolean utf8Mode : new boolean[]{false, true}) {
            java.util.function.Function<String, Object> decode = j -> utf8Mode
                ? msgCodec.fromBytes(j.getBytes(StandardCharsets.UTF_8))
                : msgCodec.fromJson(j);
            java.util.function.Function<String, Object> decodeLenient = j -> utf8Mode
                ? msgIgnoreUnknown.fromBytes(j.getBytes(StandardCharsets.UTF_8))
                : msgIgnoreUnknown.fromJson(j);

            // Explicit null on speculative path followed by another field.
            Object withNull = decode.apply("{\"myCount\":null,\"标签\":null,\"status\":\"STATUS_ACTIVE\"}");
            assertEquals(0, getField(withNull, "myCount"));
            assertNull(getField(withNull, "label"));
            assertEquals(statusActive, getField(withNull, "status"));

            // Duplicate after speculative match, after speculative null, and camelCase + snake_case.
            assertProtoError(ProtoException.Kind.DECODE_ERROR, () -> decode.apply("{\"myCount\":1,\"myCount\":2}"));
            assertProtoError(ProtoException.Kind.DECODE_ERROR, () -> decode.apply("{\"myCount\":null,\"myCount\":2}"));
            assertProtoError(ProtoException.Kind.DECODE_ERROR, () -> decode.apply("{\"myCount\":1,\"my_count\":2}"));

            // Unknown fields before, middle, and after speculative prefix.
            assertProtoError(ProtoException.Kind.DECODE_ERROR, () -> decode.apply("{\"myCount\":1,\"extra\":9}"));
            Object ignored = decodeLenient.apply("{\"myCount\":1,\"extra\":9,\"tags\":[\"x\"],\"tail\":true}");
            assertEquals(1, getField(ignored, "myCount"));
            assertEquals(List.of("x"), getField(ignored, "tags"));

            // Oneof: null case + active case allowed; unknown enum case (lenient) + active case allowed;
            // conflicting in-order and out-of-order cases rejected.
            Object nullThenActive = decode.apply("{\"myCount\":1,\"textChoice\":null,\"numChoice\":9}");
            assertEquals(numChoiceClass.getDeclaredConstructor(int.class).newInstance(9),
                getField(nullThenActive, "choice"));
            Object unknownEnumOneof = decodeLenient.apply("{\"statusChoice\":\"NO_SUCH\",\"numChoice\":5}");
            assertEquals(numChoiceClass.getDeclaredConstructor(int.class).newInstance(5),
                getField(unknownEnumOneof, "choice"));
            assertProtoError(ProtoException.Kind.DECODE_ERROR,
                () -> decode.apply("{\"textChoice\":\"a\",\"numChoice\":1}"));
            assertProtoError(ProtoException.Kind.DECODE_ERROR,
                () -> decode.apply("{\"numChoice\":1,\"textChoice\":\"a\"}"));

            // Enum: numeric unknown -> UNRECOGNIZED; unknown string -> WIRE_FORMAT / lenient null; invalid token -> WIRE_FORMAT.
            Object numUnrec = decode.apply("{\"myCount\":1,\"status\":99}");
            assertEquals(statusUnrec, getField(numUnrec, "status"));
            assertProtoError(ProtoException.Kind.DECODE_ERROR,
                () -> decode.apply("{\"myCount\":1,\"status\":\"BOGUS\"}"));
            Object strUnknownLenient = decodeLenient.apply("{\"myCount\":1,\"status\":\"BOGUS\"}");
            assertNull(getField(strUnknownLenient, "status"));
            assertProtoError(ProtoException.Kind.DECODE_ERROR,
                () -> decode.apply("{\"myCount\":1,\"status\":true}"));
        }

        // 3. Immutable record speculative path (canonical, null, out-of-order, duplicate).
        JsonCodec<Object> recCodec = bundle.jsonCodec("demo.SpecRecJsonCodec");
        String recCanonical = "{\"firstNum\":3,\"title\":\"rec\",\"status\":\"STATUS_ACTIVE\",\"items\":[\"k\"]}";
        for (boolean utf8Mode : new boolean[]{false, true}) {
            Object rec = utf8Mode
                ? recCodec.fromBytes(recCanonical.getBytes(StandardCharsets.UTF_8))
                : recCodec.fromJson(recCanonical);
            assertEquals(3, invoke(rec, "firstNum", new Class<?>[0]));
            assertEquals("rec", invoke(rec, "title", new Class<?>[0]));
            assertEquals(statusActive, invoke(rec, "status", new Class<?>[0]));
            assertEquals(List.of("k"), invoke(rec, "items", new Class<?>[0]));

            String recRev = "{\"items\":[\"z\"],\"firstNum\":4}";
            Object rev = utf8Mode
                ? recCodec.fromBytes(recRev.getBytes(StandardCharsets.UTF_8))
                : recCodec.fromJson(recRev);
            assertEquals(4, invoke(rev, "firstNum", new Class<?>[0]));
            assertEquals(List.of("z"), invoke(rev, "items", new Class<?>[0]));

            assertProtoError(ProtoException.Kind.DECODE_ERROR, () -> {
                String dup = "{\"firstNum\":1,\"title\":\"a\",\"firstNum\":2}";
                if (utf8Mode) {
                    recCodec.fromBytes(dup.getBytes(StandardCharsets.UTF_8));
                } else {
                    recCodec.fromJson(dup);
                }
            });
        }

        // 4. 64-slot boundary: all 64 fields match speculatively and trailing duplicate on slot 63 (f64) throws.
        JsonCodec<Object> sixtyFourCodec = bundle.jsonCodec("demo.SixtyFourFieldsJsonCodec");
        StringBuilder all64 = new StringBuilder("{");
        for (int i = 1; i <= 64; i++) {
            if (i > 1) {
                all64.append(',');
            }
            all64.append("\"f").append(i).append("\":").append(i);
        }
        String all64Ok = all64 + "}";
        String all64DupLast = all64 + ",\"f64\":999}";
        String all64DupFirst = all64 + ",\"f1\":999}";
        for (boolean utf8Mode : new boolean[]{false, true}) {
            Object decoded64 = utf8Mode
                ? sixtyFourCodec.fromBytes(all64Ok.getBytes(StandardCharsets.UTF_8))
                : sixtyFourCodec.fromJson(all64Ok);
            assertEquals(1, getField(decoded64, "f1"));
            assertEquals(64, getField(decoded64, "f64"));

            assertProtoError(ProtoException.Kind.DECODE_ERROR, () -> {
                if (utf8Mode) {
                    sixtyFourCodec.fromBytes(all64DupLast.getBytes(StandardCharsets.UTF_8));
                } else {
                    sixtyFourCodec.fromJson(all64DupLast);
                }
            });
            assertProtoError(ProtoException.Kind.DECODE_ERROR, () -> {
                if (utf8Mode) {
                    sixtyFourCodec.fromBytes(all64DupFirst.getBytes(StandardCharsets.UTF_8));
                } else {
                    sixtyFourCodec.fromJson(all64DupFirst);
                }
            });
        }
    }

    @Test
    void speculativeRecordOneofAdapterBuilderEscapedKeyAndAnyIntegration() throws Exception {
        LoadedBundle bundle = compileAndLoad(
            STRICT_UNCHECKED,
            statusEnumSource(),
            src("demo.PrefixJsonAdapter", """
                package demo;
                import io.github.rawvoid.protovia.json.JsonAdapter;
                import io.github.rawvoid.protovia.json.io.JsonReader;
                import io.github.rawvoid.protovia.json.io.JsonWriter;

                public final class PrefixJsonAdapter implements JsonAdapter<String> {
                  public static final PrefixJsonAdapter INSTANCE = new PrefixJsonAdapter();
                  private PrefixJsonAdapter() {}
                  @Override public void writeTo(JsonWriter writer, String value) {
                    writer.writeString("p:" + value);
                  }
                  @Override public String readFrom(JsonReader reader) {
                    String s = reader.readString();
                    return s.startsWith("p:") ? s.substring(2) : s;
                  }
                }
                """),
            src("demo.SpecRecFull", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.annotation.ProtoOneof;
                import io.github.rawvoid.protovia.json.annotation.JsonField;

                @ProtoMessage
                public record SpecRecFull(
                    @ProtoField(number = 1) @JsonField(name = "a\\\"b\\\\c") String escapedKey,
                    @ProtoField(number = 2) @JsonField(adapter = PrefixJsonAdapter.class) String adapted,
                    @ProtoOneof({
                      @ProtoOneof.Case(number = 3, of = StrOpt.class, name = "str_opt"),
                      @ProtoOneof.Case(number = 4, of = IntOpt.class, name = "int_opt")
                    }) Choice choice) {
                  public sealed interface Choice permits StrOpt, IntOpt {}
                  public record StrOpt(String value) implements Choice {}
                  public record IntOpt(int value) implements Choice {}
                }
                """),
            src("demo.SpecBuilderMsg", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;

                @ProtoMessage
                public final class SpecBuilderMsg {
                  private final int id;
                  private final String note;

                  private SpecBuilderMsg(int id, String note) {
                    this.id = id;
                    this.note = note;
                  }

                  @ProtoField(number = 1) public int getId() { return id; }
                  @ProtoField(number = 2) public String getNote() { return note; }

                  public static Builder newBuilder() { return new Builder(); }

                  public static final class Builder {
                    private int id;
                    private String note;
                    public Builder setId(int id) { this.id = id; return this; }
                    public Builder setNote(String note) { this.note = note; return this; }
                    public SpecBuilderMsg build() { return new SpecBuilderMsg(id, note); }
                  }
                }
                """),
            src("demo.AnyHost", """
                package demo;
                import io.github.rawvoid.protovia.ProtoAny;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;

                @ProtoMessage
                public class AnyHost {
                  @ProtoField(number = 1) public String tag;
                  @ProtoField(number = 2) public ProtoAny payload;
                }
                """),
            src("demo.AnyInner", """
                package demo;
                import io.github.rawvoid.protovia.ProtoAny;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;

                @ProtoMessage
                public class AnyInner {
                  @ProtoField(number = 1) public int code;
                  @ProtoField(number = 2) public String name;
                  @ProtoField(number = 3) public ProtoAny nested;
                }
                """));

        // Verify speculative path generated for Record, Builder, and Any-bearing POJOs.
        for (String fqcn : List.of(
            "demo.SpecRecFullJsonCodec",
            "demo.SpecBuilderMsgJsonCodec",
            "demo.AnyHostJsonCodec",
            "demo.AnyInnerJsonCodec")) {
            String src = bundle.generatedSource(fqcn);
            assertTrue(src.contains("tryMatchFieldUtf8("), fqcn);
            assertTrue(src.contains("tryMatchFieldStr("), fqcn);
        }

        JsonCodec<Object> recCodec = bundle.jsonCodec("demo.SpecRecFullJsonCodec");
        Class<?> strOptClass = bundle.loadClass("demo.SpecRecFull$StrOpt");
        Class<?> intOptClass = bundle.loadClass("demo.SpecRecFull$IntOpt");
        Object strOptVal = strOptClass.getDeclaredConstructor(String.class).newInstance("hello");
        Object intOptVal = intOptClass.getDeclaredConstructor(int.class).newInstance(42);

        for (boolean utf8Mode : new boolean[]{false, true}) {
            java.util.function.Function<String, Object> decRec = j -> utf8Mode
                ? recCodec.fromBytes(j.getBytes(StandardCharsets.UTF_8))
                : recCodec.fromJson(j);

            // 1. Escaped custom @JsonField(name = "a\"b\\c") on compact speculative path AND \u0022/\u005C fallback.
            String compactSpec = "{\"a\\\"b\\\\c\":\"v1\",\"adapted\":\"p:raw\",\"strOpt\":\"hello\"}";
            String unicodeEscFallback = "{\"a\\u0022b\\u005Cc\":\"v1\",\"adapted\":\"p:raw\",\"strOpt\":\"hello\"}";
            for (String json : List.of(compactSpec, unicodeEscFallback)) {
                Object decoded = decRec.apply(json);
                assertEquals("v1", invoke(decoded, "escapedKey", new Class<?>[0]), json);
                assertEquals("raw", invoke(decoded, "adapted", new Class<?>[0]), json);
                assertEquals(strOptVal, invoke(decoded, "choice", new Class<?>[0]), json);
            }

            // Record oneof: null case + active case allowed; in-order and out-of-order conflicts rejected.
            Object nullThenInt = decRec.apply("{\"a\\\"b\\\\c\":\"v\",\"adapted\":\"p:x\",\"strOpt\":null,\"intOpt\":42}");
            assertEquals(intOptVal, invoke(nullThenInt, "choice", new Class<?>[0]));
            assertProtoError(ProtoException.Kind.DECODE_ERROR,
                () -> decRec.apply("{\"a\\\"b\\\\c\":\"v\",\"adapted\":\"p:x\",\"strOpt\":\"s\",\"intOpt\":1}"));
            assertProtoError(ProtoException.Kind.DECODE_ERROR,
                () -> decRec.apply("{\"intOpt\":1,\"strOpt\":\"s\"}"));
            assertProtoError(ProtoException.Kind.DECODE_ERROR,
                () -> decRec.apply("{\"a\\\"b\\\\c\":\"v\",\"a\\u0022b\\u005Cc\":\"dup\"}"));
        }

        // 2. Builder-instantiated speculative message (canonical in-order, out-of-order, null, duplicate).
        JsonCodec<Object> builderCodec = bundle.jsonCodec("demo.SpecBuilderMsgJsonCodec");
        for (boolean utf8Mode : new boolean[]{false, true}) {
            java.util.function.Function<String, Object> decBuilder = j -> utf8Mode
                ? builderCodec.fromBytes(j.getBytes(StandardCharsets.UTF_8))
                : builderCodec.fromJson(j);

            Object ordered = decBuilder.apply("{\"id\":11,\"note\":\"ok\"}");
            assertEquals(11, invoke(ordered, "getId", new Class<?>[0]));
            assertEquals("ok", invoke(ordered, "getNote", new Class<?>[0]));

            Object reversed = decBuilder.apply("{\"note\":\"rev\",\"id\":12}");
            assertEquals(12, invoke(reversed, "getId", new Class<?>[0]));
            assertEquals("rev", invoke(reversed, "getNote", new Class<?>[0]));

            Object withNull = decBuilder.apply("{\"id\":null,\"note\":\"n\"}");
            assertEquals(0, invoke(withNull, "getId", new Class<?>[0]));
            assertEquals("n", invoke(withNull, "getNote", new Class<?>[0]));

            assertProtoError(ProtoException.Kind.DECODE_ERROR,
                () -> decBuilder.apply("{\"id\":1,\"note\":\"ok\",\"id\":2}"));
        }

        // 3. End-to-end AnyJsonCodec wrapping speculative-enabled generated codecs (@type first, @type last, nested Any).
        ProtoCodec<Object> innerProto = bundle.protoCodec("demo.AnyInnerProtoCodec");
        JsonCodec<Object> innerJson = bundle.jsonCodec("demo.AnyInnerJsonCodec");
        JsonTypeRegistry registry = JsonTypeRegistry.builder().add(innerProto, innerJson).build();
        JsonOptions anyOpts = JsonOptions.builder().typeRegistry(registry).build();
        JsonCodec<Object> hostCodec = bundle.jsonCodec("demo.AnyHostJsonCodec").withOptions(anyOpts);

        String typeUrl = "type.googleapis.com/demo.AnyInner";
        String anyTypeFirst = "{\"tag\":\"t1\",\"payload\":{\"@type\":\"" + typeUrl
            + "\",\"code\":7,\"name\":\"outer\",\"nested\":{\"@type\":\"" + typeUrl
            + "\",\"code\":9,\"name\":\"leaf\"}}}";
        String anyTypeLast = "{\"tag\":\"t1\",\"payload\":{\"code\":7,\"name\":\"outer\",\"nested\":{"
            + "\"code\":9,\"name\":\"leaf\",\"@type\":\"" + typeUrl + "\"},\"@type\":\"" + typeUrl + "\"}}";
        String anyDupType = "{\"tag\":\"t1\",\"payload\":{\"@type\":\"" + typeUrl
            + "\",\"code\":7,\"@type\":\"" + typeUrl + "\"}}";

        for (boolean utf8Mode : new boolean[]{false, true}) {
            java.util.function.Function<String, Object> decHost = j -> utf8Mode
                ? hostCodec.fromBytes(j.getBytes(StandardCharsets.UTF_8))
                : hostCodec.fromJson(j);

            for (String json : List.of(anyTypeFirst, anyTypeLast)) {
                Object host = decHost.apply(json);
                assertEquals("t1", getField(host, "tag"), json);
                ProtoAny outerAny = (ProtoAny) getField(host, "payload");
                assertNotNull(outerAny);
                Object outerInner = innerProto.unpack(outerAny);
                assertEquals(7, getField(outerInner, "code"), json);
                assertEquals("outer", getField(outerInner, "name"), json);
                ProtoAny nestedAny = (ProtoAny) getField(outerInner, "nested");
                assertNotNull(nestedAny);
                Object leaf = innerProto.unpack(nestedAny);
                assertEquals(9, getField(leaf, "code"), json);
                assertEquals("leaf", getField(leaf, "name"), json);
            }

            assertProtoError(ProtoException.Kind.DECODE_ERROR, () -> decHost.apply(anyDupType));
        }
    }

    // ---- Shared source fixtures ----

    private static JavaFileObject src(String fqcn, String source) {
        return JavaFileObjects.forSourceString(fqcn, source);
    }

    private static JavaFileObject statusEnumSource() {
        return src("demo.Status", """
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
            """);
    }

    private static JavaFileObject plainModeEnumSource() {
        return src("demo.PlainMode", """
            package demo;
            import io.github.rawvoid.protovia.annotation.ProtoEnum;
            import io.github.rawvoid.protovia.annotation.ProtoEnumValue;

            @ProtoEnum
            public enum PlainMode {
              @ProtoEnumValue(0) OFF,
              @ProtoEnumValue(1) ON
            }
            """);
    }

    private static JavaFileObject enumASource() {
        return src("demo.EnumA", """
            package demo;
            import io.github.rawvoid.protovia.annotation.ProtoEnum;
            import io.github.rawvoid.protovia.annotation.ProtoEnumValue;

            @ProtoEnum
            public enum EnumA {
              @ProtoEnumValue(0) ZERO,
              @ProtoEnumValue(1) ONE
            }
            """);
    }

    private static JavaFileObject enumBSource() {
        return src("demo.EnumB", """
            package demo;
            import io.github.rawvoid.protovia.annotation.ProtoEnum;
            import io.github.rawvoid.protovia.annotation.ProtoEnumValue;

            @ProtoEnum
            public enum EnumB {
              @ProtoEnumValue(0) ZERO,
              @ProtoEnumValue(1) ONE
            }
            """);
    }

    private static JavaFileObject itemMessageSource() {
        return src("demo.Item", """
            package demo;
            import io.github.rawvoid.protovia.annotation.ProtoField;
            import io.github.rawvoid.protovia.annotation.ProtoMessage;

            @ProtoMessage
            public class Item {
              @ProtoField(number = 1) public String name;
              @ProtoField(number = 2) public int count;
            }
            """);
    }

    private static JavaFileObject nullableDateAdapterSource() {
        return src("demo.NullableDateAdapter", """
            package demo;
            import io.github.rawvoid.protovia.ProtoType;
            import io.github.rawvoid.protovia.annotation.ProtoScalar;
            import io.github.rawvoid.protovia.ProtoAdapter;
            import java.time.LocalDate;

            @ProtoScalar(ProtoType.INT32)
            public final class NullableDateAdapter implements ProtoAdapter<LocalDate, Integer> {
              public static final NullableDateAdapter INSTANCE = new NullableDateAdapter();
              private static final LocalDate SENTINEL_NULL = LocalDate.of(1900, 1, 1);
              private NullableDateAdapter() {}
              public Integer toWire(LocalDate value) {
                return SENTINEL_NULL.equals(value) ? null : (int) value.toEpochDay();
              }
              public LocalDate fromWire(Integer wire) {
                return LocalDate.ofEpochDay(wire);
              }
            }
            """);
    }

    private static JavaFileObject nullableKeyAdapterSource() {
        return src("demo.NullableKeyAdapter", """
            package demo;
            import io.github.rawvoid.protovia.ProtoType;
            import io.github.rawvoid.protovia.annotation.ProtoScalar;
            import io.github.rawvoid.protovia.ProtoAdapter;

            @ProtoScalar(ProtoType.STRING)
            public final class NullableKeyAdapter implements ProtoAdapter<String, String> {
              public static final NullableKeyAdapter INSTANCE = new NullableKeyAdapter();
              private NullableKeyAdapter() {}
              public String toWire(String value) {
                return "NULL_KEY".equals(value) ? null : "w:" + value;
              }
              public String fromWire(String wire) {
                return wire.startsWith("w:") ? wire.substring(2) : wire;
              }
            }
            """);
    }

    // ---- Compile & load helper ----

    private static LoadedBundle compileAndLoad(JavaFileObject... files) throws IOException {
        return compileAndLoad(RELEASE_21, files);
    }

    private static LoadedBundle compileAndLoad(List<String> options, JavaFileObject... files) throws IOException {
        Compilation compilation = javac()
            .withOptions(options)
            .withProcessors(new ProtoviaProcessor())
            .compile(files);
        assertThat(compilation).succeeded();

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
        ClassLoader loader = new ByteArrayClassLoader(JsonCodecContainersAndStructuresTest.class.getClassLoader(), classBytes);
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

        Object newItem(String name, int count) throws Exception {
            Object item = newInstance("demo.Item");
            setField(item, "name", name);
            setField(item, "count", count);
            return item;
        }

        Object enumConstant(String fqcn, String name) throws Exception {
            for (Object c : loadClass(fqcn).getEnumConstants()) {
                if (((Enum<?>) c).name().equals(name)) {
                    return c;
                }
            }
            throw new IllegalArgumentException("no enum constant " + name + " in " + fqcn);
        }

        Object invokeStatic(String fqcn, String methodName, Class<?>[] paramTypes, Object... args) throws Exception {
            Method m = loadClass(fqcn).getDeclaredMethod(methodName, paramTypes);
            m.setAccessible(true);
            return m.invoke(null, args);
        }

        String generatedSource(String fqcn) throws IOException {
            return compilation.generatedSourceFile(fqcn).orElseThrow().getCharContent(false).toString();
        }
    }

    private static Object getField(Object target, String name) throws Exception {
        Field f = findField(target.getClass(), name);
        f.setAccessible(true);
        return f.get(target);
    }

    private static void setField(Object target, String name, Object value) throws Exception {
        Field f = findField(target.getClass(), name);
        f.setAccessible(true);
        f.set(target, value);
    }

    private static Field findField(Class<?> type, String name) throws NoSuchFieldException {
        for (Class<?> c = type; c != null; c = c.getSuperclass()) {
            try {
                return c.getDeclaredField(name);
            } catch (NoSuchFieldException ignored) {
                // continue searching superclasses
            }
        }
        throw new NoSuchFieldException(type.getName() + "." + name);
    }

    private static Object invoke(Object target, String methodName, Class<?>[] paramTypes, Object... args) throws Exception {
        for (Class<?> c = target.getClass(); c != null; c = c.getSuperclass()) {
            try {
                Method m = c.getDeclaredMethod(methodName, paramTypes);
                m.setAccessible(true);
                return m.invoke(target, args);
            } catch (NoSuchMethodException ignored) {
                // continue searching superclasses
            }
        }
        throw new NoSuchMethodException(target.getClass().getName() + "." + methodName);
    }

    private static byte[] remainingBytes(ByteBuffer buf) {
        ByteBuffer copy = buf.duplicate();
        byte[] out = new byte[copy.remaining()];
        copy.get(out);
        return out;
    }

    private static Map<String, Integer> assertAllMethodsUnderLimit(Compilation compilation, String classPath) throws IOException {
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
        return codeLengths;
    }

    private static void assertMethodPresentAndUnderLimit(
        Map<String, Integer> codeLengths, String classPath, String methodPrefix, int limit) {
        List<Map.Entry<String, Integer>> matches = codeLengths.entrySet().stream()
            .filter(e -> e.getKey().startsWith(methodPrefix))
            .toList();
        assertFalse(matches.isEmpty(), "missing method " + methodPrefix + " in " + classPath + ": " + codeLengths.keySet());
        for (Map.Entry<String, Integer> entry : matches) {
            assertTrue(entry.getValue() < limit,
                () -> classPath + "#" + entry.getKey() + " bytecode length " + entry.getValue() + " >= " + limit);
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

    private static int countOccurrences(String text, String needle) {
        int count = 0;
        int idx = 0;
        while ((idx = text.indexOf(needle, idx)) >= 0) {
            count++;
            idx += needle.length();
        }
        return count;
    }

    private static void assertProtoError(ProtoException.Kind expected, Runnable action) {
        ProtoException ex = assertThrows(ProtoException.class, action::run);
        assertEquals(expected, ex.kind(), () -> "expected " + expected + " but got " + ex.kind() + ": " + ex.getMessage());
    }
}
