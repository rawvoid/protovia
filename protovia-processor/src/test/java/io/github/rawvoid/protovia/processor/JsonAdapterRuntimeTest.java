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
import io.github.rawvoid.protovia.ProtoCodec;
import io.github.rawvoid.protovia.collect.IntArrayList;
import io.github.rawvoid.protovia.json.JsonCodec;
import io.github.rawvoid.protovia.json.JsonOptions;
import io.github.rawvoid.protovia.json.JsonTypeRegistry;
import io.github.rawvoid.protovia.json.wkt.AnyJsonCodec;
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
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static com.google.testing.compile.CompilationSubject.assertThat;
import static com.google.testing.compile.Compiler.javac;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * End-to-end compile-and-execute runtime tests for {@code JsonAdapter}, {@code JsonStringAdapter},
 * {@code @JsonField}, and {@code @JsonUseAdapters} under strict {@code -Xlint:unchecked -Werror}.
 *
 * @author Rawvoid
 */
class JsonAdapterRuntimeTest {

    private static final int HOTSPOT_HUGE_METHOD_LIMIT = 8000;
    private static final List<String> STRICT_UNCHECKED = List.of("--release", "21", "-Xlint:unchecked", "-Werror");

    // ---- 1. Coexistence (ProtoAdapter + JsonAdapter) ----

    @Test
    void coexistenceProtoAndJsonAdaptersAndMessageOverride() throws Exception {
        LoadedBundle bundle = compileAndLoad(
            ProcessorTestSupport.localDateAdapter(),
            ProcessorTestSupport.uuidAdapter(),
            isoDateJsonAdapterSource(),
            upperUuidJsonAdapterSource(),
            bigDecimalDollarJsonAdapterSource(),
            moneyMessageSource(),
            moneyJsonAdapterSource(),
            src("demo.Order", """
                package demo;
                import io.github.rawvoid.protovia.adapter.BigDecimalStringAdapter;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.annotation.ProtoUseAdapters;
                import io.github.rawvoid.protovia.json.annotation.JsonUseAdapters;
                import java.math.BigDecimal;
                import java.time.LocalDate;
                import java.util.UUID;

                @ProtoMessage
                @ProtoUseAdapters({LocalDateEpochDay.class, UuidString.class, BigDecimalStringAdapter.class})
                @JsonUseAdapters({
                  IsoDateJsonAdapter.class,
                  UpperUuidJsonAdapter.class,
                  BigDecimalDollarJsonAdapter.class,
                  MoneyJsonAdapter.class
                })
                public class Order {
                  @ProtoField(number = 1) public LocalDate orderDate;
                  @ProtoField(number = 2) public UUID orderId;
                  @ProtoField(number = 3) public BigDecimal total;
                  @ProtoField(number = 4) public Money price;
                }
                """));

        String orderJsonSrc = bundle.generatedSource("demo.OrderJsonCodec");
        assertFalse(orderJsonSrc.contains("MoneyJsonCodec"),
            "expected MoneyJsonAdapter to override MoneyJsonCodec:\n" + orderJsonSrc);

        ProtoCodec<Object> protoCodec = bundle.protoCodec("demo.OrderProtoCodec");
        JsonCodec<Object> jsonCodec = bundle.jsonCodec("demo.OrderJsonCodec");

        LocalDate epoch = LocalDate.ofEpochDay(0);
        UUID id = UUID.fromString("550e8400-e29b-41d4-a716-446655440000");
        BigDecimal total = new BigDecimal("12.99");
        Object price = bundle.newMoney("12.99", "USD");

        Object order = bundle.newInstance("demo.Order");
        setField(order, "orderDate", epoch);
        setField(order, "orderId", id);
        setField(order, "total", total);
        setField(order, "price", price);

        // Binary wire uses compact ProtoAdapter encodings (not JSON strings).
        byte[] wire = protoCodec.toBytes(order);
        String wireAsText = new String(wire, StandardCharsets.ISO_8859_1);
        assertFalse(wireAsText.contains("1970-01-01"), "binary wire should store epoch day, not ISO date");
        assertFalse(wireAsText.contains("550E8400"), "binary wire should use UuidString, not uppercase JSON format");
        assertFalse(wireAsText.contains("$12.99"), "binary wire should use BigDecimalStringAdapter, not JSON format");
        Object fromWire = protoCodec.fromBytes(wire);
        assertEquals(epoch, getField(fromWire, "orderDate"));
        assertEquals(id, getField(fromWire, "orderId"));
        assertEquals(total, getField(fromWire, "total"));
        assertEquals(price, getField(fromWire, "price"));

        // JSON uses custom JsonStringAdapter / JsonAdapter encodings including @ProtoMessage override.
        String json = jsonCodec.toJson(order);
        assertEquals(
            "{\"orderDate\":\"1970-01-01\","
                + "\"orderId\":\"550E8400-E29B-41D4-A716-446655440000\","
                + "\"total\":\"$12.99\","
                + "\"price\":{\"amount\":\"12.99\",\"ccy\":\"USD\"}}",
            json);
        Object fromJson = jsonCodec.fromJson(json);
        assertEquals(epoch, getField(fromJson, "orderDate"));
        assertEquals(id, getField(fromJson, "orderId"));
        assertEquals(total, getField(fromJson, "total"));
        assertEquals(price, getField(fromJson, "price"));

        // Non-epoch date also roundtrips cleanly across both codecs.
        LocalDate later = LocalDate.of(2025, 6, 15);
        setField(order, "orderDate", later);
        byte[] laterWire = protoCodec.toBytes(order);
        assertFalse(new String(laterWire, StandardCharsets.ISO_8859_1).contains("2025-06-15"));
        assertEquals(later, getField(protoCodec.fromBytes(laterWire), "orderDate"));
        String laterJson = jsonCodec.toJson(order);
        assertTrue(laterJson.contains("\"orderDate\":\"2025-06-15\""), laterJson);
        assertEquals(later, getField(jsonCodec.fromJson(laterJson), "orderDate"));
    }

    // ---- 2. All field positions ----

    @Test
    void allFieldPositionsIncludingBytesAndPrimitiveListBypass() throws Exception {
        LoadedBundle bundle = compileAndLoad(
            ProcessorTestSupport.localDateAdapter(),
            isoDateJsonAdapterSource(),
            hexBytesJsonAdapterSource(),
            intStringJsonAdapterSource(),
            src("demo.FieldPositions", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.annotation.ProtoOneof;
                import io.github.rawvoid.protovia.annotation.ProtoUseAdapters;
                import io.github.rawvoid.protovia.collect.IntArrayList;
                import io.github.rawvoid.protovia.json.annotation.JsonField;
                import io.github.rawvoid.protovia.json.annotation.JsonUseAdapters;
                import java.time.LocalDate;
                import java.util.List;
                import java.util.Map;
                import java.util.Optional;
                import java.util.Set;

                @ProtoMessage
                @ProtoUseAdapters(LocalDateEpochDay.class)
                @JsonUseAdapters({IsoDateJsonAdapter.class, HexBytesJsonAdapter.class})
                public class FieldPositions {
                  @ProtoField(number = 1) public LocalDate singular;
                  @ProtoField(number = 2, optional = true) public LocalDate optionalDate;
                  @ProtoField(number = 3) public Optional<LocalDate> javaOptDate;
                  @ProtoField(number = 4) public List<LocalDate> dateList;
                  @ProtoField(number = 5) public Set<LocalDate> dateSet;
                  @ProtoField(number = 6) public LocalDate[] dateArr;
                  @ProtoField(number = 7) public byte[] rawBytes;
                  @ProtoField(number = 8) public byte[][] rawBytesArr;
                  @ProtoField(number = 9) public Map<String, byte[]> bytesMap;

                  @ProtoOneof({
                    @ProtoOneof.Case(number = 10, of = byte[].class, name = "raw_choice"),
                    @ProtoOneof.Case(number = 11, of = String.class, name = "text_choice")
                  })
                  public Object payload;

                  @ProtoField(number = 12)
                  @JsonField(adapter = IntStringJsonAdapter.class)
                  public List<Integer> adaptedIntList;

                  @ProtoField(number = 13)
                  @JsonField(adapter = IntStringJsonAdapter.class)
                  public IntArrayList adaptedIntArrayList;

                  @ProtoField(number = 14, name = "int_arr")
                  @JsonField(name = "nums")
                  public int[] intArr;
                }
                """));

        JsonCodec<Object> codec = bundle.jsonCodec("demo.FieldPositionsJsonCodec");
        JsonCodec<Object> incDefCodec = codec.withOptions(JsonOptions.builder().includingDefaultValues(true).build());

        LocalDate d1 = LocalDate.of(2024, 2, 29);
        LocalDate d2 = LocalDate.of(2025, 12, 31);
        LocalDate d3 = LocalDate.of(1970, 1, 1);

        Object msg = bundle.newInstance("demo.FieldPositions");
        setField(msg, "singular", d1);
        setField(msg, "optionalDate", d2);
        setField(msg, "javaOptDate", Optional.of(d3));
        setField(msg, "dateList", List.of(d1, d2));
        setField(msg, "dateSet", new LinkedHashSet<>(List.of(d2, d3)));
        setField(msg, "dateArr", new LocalDate[]{d1, d3});
        setField(msg, "rawBytes", new byte[]{0x0A, (byte) 0xFF});
        setField(msg, "rawBytesArr", new byte[][]{{0x01, 0x02}, {(byte) 0xDE, (byte) 0xAD}});
        Map<String, byte[]> bytesMap = new LinkedHashMap<>();
        bytesMap.put("a", new byte[]{(byte) 0xCA, (byte) 0xFE});
        bytesMap.put("empty", new byte[0]);
        setField(msg, "bytesMap", bytesMap);
        setField(msg, "payload", new byte[]{(byte) 0xBE, (byte) 0xEF});
        setField(msg, "adaptedIntList", List.of(1, -2));
        setField(msg, "adaptedIntArrayList", new IntArrayList(List.of(10, 20)));
        setField(msg, "intArr", new int[]{3, 4, 5});

        String json = codec.toJson(msg);
        assertTrue(json.contains("\"singular\":\"2024-02-29\""), json);
        assertTrue(json.contains("\"optionalDate\":\"2025-12-31\""), json);
        assertTrue(json.contains("\"javaOptDate\":\"1970-01-01\""), json);
        assertTrue(json.contains("\"dateList\":[\"2024-02-29\",\"2025-12-31\"]"), json);
        assertTrue(json.contains("\"dateSet\":[\"2025-12-31\",\"1970-01-01\"]"), json);
        assertTrue(json.contains("\"dateArr\":[\"2024-02-29\",\"1970-01-01\"]"), json);
        assertTrue(json.contains("\"rawBytes\":\"0aff\""), json);
        assertTrue(json.contains("\"rawBytesArr\":[\"0102\",\"dead\"]"), json);
        assertTrue(json.contains("\"bytesMap\":{\"a\":\"cafe\",\"empty\":\"\"}"), json);
        assertTrue(json.contains("\"rawChoice\":\"beef\""), json);
        assertTrue(json.contains("\"adaptedIntList\":[\"#1\",\"#-2\"]"), json);
        assertTrue(json.contains("\"adaptedIntArrayList\":[\"#10\",\"#20\"]"), json);
        assertTrue(json.contains("\"nums\":[3,4,5]"), json);

        Object decoded = codec.fromJson(json);
        assertEquals(d1, getField(decoded, "singular"));
        assertEquals(d2, getField(decoded, "optionalDate"));
        assertEquals(Optional.of(d3), getField(decoded, "javaOptDate"));
        assertEquals(List.of(d1, d2), getField(decoded, "dateList"));
        assertEquals(Set.of(d2, d3), getField(decoded, "dateSet"));
        assertArrayEquals(new LocalDate[]{d1, d3}, (LocalDate[]) getField(decoded, "dateArr"));
        assertArrayEquals(new byte[]{0x0A, (byte) 0xFF}, (byte[]) getField(decoded, "rawBytes"));
        assertTrue(Arrays.deepEquals(
            new byte[][]{{0x01, 0x02}, {(byte) 0xDE, (byte) 0xAD}},
            (byte[][]) getField(decoded, "rawBytesArr")));
        @SuppressWarnings("unchecked")
        Map<String, byte[]> decodedBytesMap = (Map<String, byte[]>) getField(decoded, "bytesMap");
        assertEquals(2, decodedBytesMap.size());
        assertArrayEquals(new byte[]{(byte) 0xCA, (byte) 0xFE}, decodedBytesMap.get("a"));
        assertArrayEquals(new byte[0], decodedBytesMap.get("empty"));
        assertArrayEquals(new byte[]{(byte) 0xBE, (byte) 0xEF}, (byte[]) getField(decoded, "payload"));
        assertEquals(List.of(1, -2), getField(decoded, "adaptedIntList"));
        Object decodedPrimList = getField(decoded, "adaptedIntArrayList");
        assertInstanceOf(IntArrayList.class, decodedPrimList);
        assertEquals(List.of(10, 20), decodedPrimList);
        assertArrayEquals(new int[]{3, 4, 5}, (int[]) getField(decoded, "intArr"));

        // int[] custom name accepts protoName and rejects discarded camelCase.
        assertArrayEquals(new int[]{7, 8}, (int[]) getField(codec.fromJson("{\"int_arr\":[7,8]}"), "intArr"));
        assertProtoError(ProtoException.Kind.WIRE_FORMAT, () -> codec.fromJson("{\"intArr\":[7,8]}"));

        // Optional<T>: Optional.empty() and null Optional are omitted even with includingDefaultValues(true).
        Object optEmpty = bundle.newInstance("demo.FieldPositions");
        setField(optEmpty, "javaOptDate", Optional.empty());
        assertFalse(incDefCodec.toJson(optEmpty).contains("javaOptDate"));
        Object optNull = bundle.newInstance("demo.FieldPositions");
        setField(optNull, "javaOptDate", null);
        assertFalse(incDefCodec.toJson(optNull).contains("javaOptDate"));

        // Null elements rejected on encode (ENCODE_ERROR).
        Object nullDateList = bundle.newInstance("demo.FieldPositions");
        setField(nullDateList, "dateList", new ArrayList<>(Arrays.asList(d1, null)));
        assertProtoError(ProtoException.Kind.ENCODE_ERROR, () -> codec.toJson(nullDateList));

        Object nullDateArr = bundle.newInstance("demo.FieldPositions");
        setField(nullDateArr, "dateArr", new LocalDate[]{d1, null});
        assertProtoError(ProtoException.Kind.ENCODE_ERROR, () -> codec.toJson(nullDateArr));

        Object nullBytesArr = bundle.newInstance("demo.FieldPositions");
        setField(nullBytesArr, "rawBytesArr", new byte[][]{{1}, null});
        assertProtoError(ProtoException.Kind.ENCODE_ERROR, () -> codec.toJson(nullBytesArr));

        Object nullAdaptedInt = bundle.newInstance("demo.FieldPositions");
        setField(nullAdaptedInt, "adaptedIntList", new ArrayList<>(Arrays.asList(1, null)));
        assertProtoError(ProtoException.Kind.ENCODE_ERROR, () -> codec.toJson(nullAdaptedInt));

        // Null elements rejected on decode (WIRE_FORMAT).
        assertProtoError(ProtoException.Kind.WIRE_FORMAT, () ->
            codec.fromJson("{\"dateList\":[\"2024-02-29\",null]}"));
        assertProtoError(ProtoException.Kind.WIRE_FORMAT, () ->
            codec.fromJson("{\"dateArr\":[null]}"));
        assertProtoError(ProtoException.Kind.WIRE_FORMAT, () ->
            codec.fromJson("{\"rawBytesArr\":[\"0102\",null]}"));
        assertProtoError(ProtoException.Kind.WIRE_FORMAT, () ->
            codec.fromJson("{\"adaptedIntList\":[\"#1\",null]}"));
        assertProtoError(ProtoException.Kind.WIRE_FORMAT, () ->
            codec.fromJson("{\"adaptedIntArrayList\":[\"#10\",null]}"));
    }

    // ---- 3. Maps ----

    @Test
    void adaptedMapOrderingDuplicatesNullsAndHelperSuppression() throws Exception {
        LoadedBundle bundle = compileAndLoad(
            statusEnumSource(),
            statusCodeJsonAdapterSource(),
            codePointKeyAdapterSource(),
            src("demo.AdaptedMapMsg", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoDeterministic;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.json.annotation.JsonField;
                import java.util.Map;
                import java.util.TreeMap;
                import java.util.concurrent.ConcurrentHashMap;

                @ProtoMessage
                public class AdaptedMapMsg {
                  @ProtoField(number = 1)
                  @JsonField(keyAdapter = CodePointKeyAdapter.class, valueAdapter = StatusCodeJsonAdapter.class)
                  public Map<Integer, Status> statusById;

                  @ProtoField(number = 2)
                  @ProtoDeterministic
                  @JsonField(keyAdapter = CodePointKeyAdapter.class, valueAdapter = StatusCodeJsonAdapter.class)
                  public Map<Integer, Status> detStatusById;

                  @ProtoField(number = 3)
                  @JsonField(keyAdapter = CodePointKeyAdapter.class, valueAdapter = StatusCodeJsonAdapter.class)
                  public TreeMap<Integer, Status> treeStatusMap;

                  @ProtoField(number = 4)
                  @JsonField(keyAdapter = CodePointKeyAdapter.class, valueAdapter = StatusCodeJsonAdapter.class)
                  public ConcurrentHashMap<Integer, Status> concurrentStatusMap;
                }
                """));

        String genSrc = bundle.generatedSource("demo.AdaptedMapMsgJsonCodec");
        assertTrue(genSrc.contains("JsonSpi.UTF8_COMPARATOR"), "expected JsonSpi.UTF8_COMPARATOR:\n" + genSrc);
        assertFalse(genSrc.contains("_compareUtf8"), "must not emit duplicate _compareUtf8:\n" + genSrc);
        assertFalse(genSrc.contains("ENUM_"), "expected no ENUM_ constants when Status is adapted:\n" + genSrc);
        assertFalse(genSrc.contains("_skipped"), "expected no _skipped tracking when Status is adapted:\n" + genSrc);
        assertFalse(genSrc.contains("_enumNumber_"), "expected no _enumNumber_ helper:\n" + genSrc);
        assertFalse(genSrc.contains("_writeEnum_"), "expected no _writeEnum_ helper:\n" + genSrc);
        assertFalse(genSrc.contains("_readEnum_"), "expected no _readEnum_ helper:\n" + genSrc);

        JsonCodec<Object> codec = bundle.jsonCodec("demo.AdaptedMapMsgJsonCodec");
        JsonCodec<Object> sortedCodec = codec.withOptions(JsonOptions.builder().sortingMapKeys(true).build());

        Object active = bundle.enumConstant("demo.Status", "ACTIVE");
        Object unknown = bundle.enumConstant("demo.Status", "UNKNOWN");

        Map<Integer, Object> entries = new LinkedHashMap<>();
        entries.put(1, active);  // "\uD83D\uDE00" (UTF-8 F0 9F 98 80)
        entries.put(2, unknown); // "\uE000" (UTF-8 EE 80 80)
        entries.put(3, active);  // "a" (UTF-8 61)

        Object msg = bundle.newInstance("demo.AdaptedMapMsg");
        setField(msg, "statusById", entries);
        setField(msg, "detStatusById", entries);
        setField(msg, "treeStatusMap", new TreeMap<>(entries));
        setField(msg, "concurrentStatusMap", new ConcurrentHashMap<>(entries));

        String expectedSorted = "{\"a\":\"s:a\",\"\uE000\":\"s:u\",\"\uD83D\uDE00\":\"s:a\"}";
        String expectedUnsorted = "{\"\uD83D\uDE00\":\"s:a\",\"\uE000\":\"s:u\",\"a\":\"s:a\"}";

        // Unsorted preserves statusById insertion order while @ProtoDeterministic sorts UTF-8 order.
        String unsortedJson = codec.toJson(msg);
        assertTrue(unsortedJson.contains("\"statusById\":" + expectedUnsorted), unsortedJson);
        assertTrue(unsortedJson.contains("\"detStatusById\":" + expectedSorted), unsortedJson);

        // sortingMapKeys(true) sorts all maps by unsigned UTF-8 / code-point order (\uE000 before \uD83D\uDE00).
        String sortedJson = sortedCodec.toJson(msg);
        assertTrue(sortedJson.contains("\"statusById\":" + expectedSorted), sortedJson);
        assertTrue(sortedJson.contains("\"detStatusById\":" + expectedSorted), sortedJson);
        assertTrue(sortedJson.contains("\"treeStatusMap\":" + expectedSorted), sortedJson);
        assertTrue(sortedJson.contains("\"concurrentStatusMap\":" + expectedSorted), sortedJson);

        Object decoded = sortedCodec.fromJson(sortedJson);
        assertEquals(entries, getField(decoded, "statusById"));
        assertEquals(entries, getField(decoded, "detStatusById"));
        assertInstanceOf(TreeMap.class, getField(decoded, "treeStatusMap"));
        assertEquals(entries, getField(decoded, "treeStatusMap"));
        assertInstanceOf(ConcurrentHashMap.class, getField(decoded, "concurrentStatusMap"));
        assertEquals(entries, getField(decoded, "concurrentStatusMap"));

        // Duplicate adapted keys (exact and distinct strings mapping to same Integer) rejected on decode.
        assertProtoError(ProtoException.Kind.WIRE_FORMAT, () ->
            codec.fromJson("{\"statusById\":{\"a\":\"s:a\",\"a\":\"s:u\"}}"));
        assertProtoError(ProtoException.Kind.WIRE_FORMAT, () ->
            codec.fromJson("{\"statusById\":{\"\uD83D\uDE00\":\"s:a\",\"k1\":\"s:u\"}}"));

        // Null key / null value / toJsonString returning null -> ENCODE_ERROR on both unsorted and sorted paths.
        Map<Integer, Object> nullKey = new HashMap<>();
        nullKey.put(null, active);
        Object nkMsg = bundle.newInstance("demo.AdaptedMapMsg");
        setField(nkMsg, "statusById", nullKey);
        assertProtoError(ProtoException.Kind.ENCODE_ERROR, () -> codec.toJson(nkMsg));
        assertProtoError(ProtoException.Kind.ENCODE_ERROR, () -> sortedCodec.toJson(nkMsg));

        Map<Integer, Object> nullVal = new HashMap<>();
        nullVal.put(3, null);
        Object nvMsg = bundle.newInstance("demo.AdaptedMapMsg");
        setField(nvMsg, "statusById", nullVal);
        assertProtoError(ProtoException.Kind.ENCODE_ERROR, () -> codec.toJson(nvMsg));
        assertProtoError(ProtoException.Kind.ENCODE_ERROR, () -> sortedCodec.toJson(nvMsg));

        Object nullAdaptedKeyMsg = bundle.newInstance("demo.AdaptedMapMsg");
        setField(nullAdaptedKeyMsg, "statusById", Map.of(Integer.MIN_VALUE, active));
        assertProtoError(ProtoException.Kind.ENCODE_ERROR, () -> codec.toJson(nullAdaptedKeyMsg));
        assertProtoError(ProtoException.Kind.ENCODE_ERROR, () -> sortedCodec.toJson(nullAdaptedKeyMsg));

        Object nullAdaptedKeyDet = bundle.newInstance("demo.AdaptedMapMsg");
        setField(nullAdaptedKeyDet, "detStatusById", Map.of(Integer.MIN_VALUE, active));
        assertProtoError(ProtoException.Kind.ENCODE_ERROR, () -> codec.toJson(nullAdaptedKeyDet));

        // fromJsonString / readFrom returning null -> WIRE_FORMAT (no NPE on TreeMap / ConcurrentHashMap).
        for (String field : List.of("statusById", "treeStatusMap", "concurrentStatusMap")) {
            assertProtoError(ProtoException.Kind.WIRE_FORMAT, () ->
                codec.fromJson("{\"" + field + "\":{\"NULL\":\"s:a\"}}"));
            assertProtoError(ProtoException.Kind.WIRE_FORMAT, () ->
                codec.fromJson("{\"" + field + "\":{\"a\":\"s:null\"}}"));
        }
    }

    // ---- 4. Oneofs via @JsonUseAdapters ----

    @Test
    void oneofsViaJsonUseAdaptersNullContractsConflictAndEnumHelperSuppression() throws Exception {
        LoadedBundle bundle = compileAndLoad(
            ProcessorTestSupport.localDateAdapter(),
            statusEnumSource(),
            moneyMessageSource(),
            isoDateJsonAdapterSource(),
            instantEpochMilliJsonAdapterSource(),
            statusCodeJsonAdapterSource(),
            moneyJsonAdapterSource(),
            src("demo.OneofAdapted", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.annotation.ProtoOneof;
                import io.github.rawvoid.protovia.annotation.ProtoUseAdapters;
                import io.github.rawvoid.protovia.json.annotation.JsonUseAdapters;
                import java.time.Instant;
                import java.time.LocalDate;

                @ProtoMessage
                @ProtoUseAdapters(LocalDateEpochDay.class)
                @JsonUseAdapters({
                  IsoDateJsonAdapter.class,
                  InstantEpochMilliJsonAdapter.class,
                  StatusCodeJsonAdapter.class,
                  MoneyJsonAdapter.class
                })
                public class OneofAdapted {
                  public record Birthday(LocalDate d) {}
                  public record WrappedStatus(Status status) {}
                  public record WrappedMoney(Money money) {}

                  @ProtoOneof({
                    @ProtoOneof.Case(number = 1, of = LocalDate.class, name = "date"),
                    @ProtoOneof.Case(number = 2, of = Birthday.class, name = "birthday"),
                    @ProtoOneof.Case(number = 3, of = Instant.class, name = "instant"),
                    @ProtoOneof.Case(number = 4, of = WrappedStatus.class, name = "wrapped_status"),
                    @ProtoOneof.Case(number = 5, of = WrappedMoney.class, name = "wrapped_money"),
                    @ProtoOneof.Case(number = 6, of = Status.class, name = "status")
                  })
                  public Object choice;
                }
                """));

        String genSrc = bundle.generatedSource("demo.OneofAdaptedJsonCodec");
        assertFalse(genSrc.contains("ENUM_"), genSrc);
        assertFalse(genSrc.contains("_enumNumber_"), genSrc);
        assertFalse(genSrc.contains("_writeEnum_"), genSrc);
        assertFalse(genSrc.contains("_readEnum_"), genSrc);
        assertFalse(genSrc.contains("MoneyJsonCodec"), genSrc);
        assertFalse(genSrc.contains("TimestampJsonCodec"), genSrc);

        JsonCodec<Object> codec = bundle.jsonCodec("demo.OneofAdaptedJsonCodec");
        Class<?> statusClass = bundle.loadClass("demo.Status");
        Class<?> moneyClass = bundle.loadClass("demo.Money");
        Object active = bundle.enumConstant("demo.Status", "ACTIVE");
        Object money = bundle.newMoney("9.50", "EUR");

        // Naked LocalDate.
        LocalDate d = LocalDate.of(2025, 3, 14);
        Object host = bundle.newInstance("demo.OneofAdapted");
        setField(host, "choice", d);
        assertEquals("{\"date\":\"2025-03-14\"}", codec.toJson(host));
        assertEquals(d, getField(codec.fromJson("{\"date\":\"2025-03-14\"}"), "choice"));

        // Wrapped record Birthday(LocalDate d).
        Object birthday = bundle.newRecord("demo.OneofAdapted$Birthday", new Class<?>[]{LocalDate.class}, d);
        setField(host, "choice", birthday);
        assertEquals("{\"birthday\":\"2025-03-14\"}", codec.toJson(host));
        assertEquals(birthday, getField(codec.fromJson("{\"birthday\":\"2025-03-14\"}"), "choice"));

        // Naked WKT Instant overridden to epoch millis string.
        Instant inst = Instant.ofEpochMilli(1735689600123L);
        setField(host, "choice", inst);
        assertEquals("{\"instant\":\"1735689600123\"}", codec.toJson(host));
        assertEquals(inst, getField(codec.fromJson("{\"instant\":\"1735689600123\"}"), "choice"));

        // Wrapped ENUM and MESSAGE with non-null payloads roundtrip; null payloads are omitted.
        Object wrappedStatus = bundle.newRecord("demo.OneofAdapted$WrappedStatus", new Class<?>[]{statusClass}, active);
        setField(host, "choice", wrappedStatus);
        assertEquals("{\"wrappedStatus\":\"s:a\"}", codec.toJson(host));
        assertEquals(wrappedStatus, getField(codec.fromJson("{\"wrappedStatus\":\"s:a\"}"), "choice"));

        Object wrappedStatusNull = bundle.newRecord(
            "demo.OneofAdapted$WrappedStatus", new Class<?>[]{statusClass}, new Object[]{null});
        setField(host, "choice", wrappedStatusNull);
        assertEquals("{}", codec.toJson(host));

        Object wrappedMoney = bundle.newRecord("demo.OneofAdapted$WrappedMoney", new Class<?>[]{moneyClass}, money);
        setField(host, "choice", wrappedMoney);
        assertEquals("{\"wrappedMoney\":{\"amount\":\"9.50\",\"ccy\":\"EUR\"}}", codec.toJson(host));
        assertEquals(wrappedMoney,
            getField(codec.fromJson("{\"wrappedMoney\":{\"amount\":\"9.50\",\"ccy\":\"EUR\"}}"), "choice"));

        Object wrappedMoneyNull = bundle.newRecord(
            "demo.OneofAdapted$WrappedMoney", new Class<?>[]{moneyClass}, new Object[]{null});
        setField(host, "choice", wrappedMoneyNull);
        assertEquals("{}", codec.toJson(host));

        // Wrapped SCALAR null payload -> ENCODE_ERROR.
        Object birthdayNull = bundle.newRecord(
            "demo.OneofAdapted$Birthday", new Class<?>[]{LocalDate.class}, new Object[]{null});
        setField(host, "choice", birthdayNull);
        assertProtoError(ProtoException.Kind.ENCODE_ERROR, () -> codec.toJson(host));

        // Multiple non-null cases conflict -> WIRE_FORMAT.
        assertProtoError(ProtoException.Kind.WIRE_FORMAT, () ->
            codec.fromJson("{\"date\":\"2025-03-14\",\"birthday\":\"2025-03-15\"}"));
    }

    // ---- 5. Discovery precedence ----

    @Test
    void discoveryPrecedencePackageMixinLeafField() throws Exception {
        LoadedBundle bundle = compileAndLoad(
            ProcessorTestSupport.localDateAdapter(),
            src("pkgprec.package-info", """
                @io.github.rawvoid.protovia.json.annotation.JsonUseAdapters(pkgprec.PkgDateAdapter.class)
                package pkgprec;
                """),
            prefixDateAdapterSource("pkgprec", "PkgDateAdapter", "PKG:"),
            prefixDateAdapterSource("pkgprec", "GrandMixinDateAdapter", "GRAND:"),
            prefixDateAdapterSource("pkgprec", "MixinDateAdapter", "MIXIN:"),
            prefixDateAdapterSource("pkgprec", "LeafDateAdapter", "LEAF:"),
            prefixDateAdapterSource("pkgprec", "FieldDateAdapter", "FIELD:"),
            src("pkgprec.PkgOnly", """
                package pkgprec;
                import demo.LocalDateEpochDay;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.annotation.ProtoUseAdapters;
                import java.time.LocalDate;

                @ProtoMessage
                @ProtoUseAdapters(LocalDateEpochDay.class)
                public class PkgOnly {
                  @ProtoField(number = 1) public LocalDate d;
                }
                """),
            src("pkgprec.GrandBase", """
                package pkgprec;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.json.annotation.JsonUseAdapters;
                import java.time.LocalDate;

                @JsonUseAdapters(GrandMixinDateAdapter.class)
                public abstract class GrandBase {
                  @ProtoField(number = 1) public LocalDate fromGrand;
                }
                """),
            src("pkgprec.NearBase", """
                package pkgprec;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.json.annotation.JsonUseAdapters;
                import java.time.LocalDate;

                @JsonUseAdapters(MixinDateAdapter.class)
                public abstract class NearBase extends GrandBase {
                  @ProtoField(number = 2) public LocalDate fromNear;
                }
                """),
            src("pkgprec.GrandWins", """
                package pkgprec;
                import demo.LocalDateEpochDay;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.annotation.ProtoUseAdapters;

                @ProtoMessage
                @ProtoUseAdapters(LocalDateEpochDay.class)
                public class GrandWins extends GrandBase {}
                """),
            src("pkgprec.MixinWins", """
                package pkgprec;
                import demo.LocalDateEpochDay;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.annotation.ProtoUseAdapters;

                @ProtoMessage
                @ProtoUseAdapters(LocalDateEpochDay.class)
                public class MixinWins extends NearBase {}
                """),
            src("pkgprec.LeafAndFieldWins", """
                package pkgprec;
                import demo.LocalDateEpochDay;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.annotation.ProtoUseAdapters;
                import io.github.rawvoid.protovia.json.annotation.JsonField;
                import io.github.rawvoid.protovia.json.annotation.JsonUseAdapters;
                import java.time.LocalDate;

                @ProtoMessage
                @ProtoUseAdapters(LocalDateEpochDay.class)
                @JsonUseAdapters(LeafDateAdapter.class)
                public class LeafAndFieldWins extends NearBase {
                  @ProtoField(number = 3) public LocalDate leafDate;
                  @ProtoField(number = 4)
                  @JsonField(adapter = FieldDateAdapter.class)
                  public LocalDate fieldDate;
                }
                """));

        LocalDate date = LocalDate.of(2025, 4, 5);

        // Level 1: package-info.java.
        JsonCodec<Object> pkgCodec = bundle.jsonCodec("pkgprec.PkgOnlyJsonCodec");
        Object pkgMsg = bundle.newInstance("pkgprec.PkgOnly");
        setField(pkgMsg, "d", date);
        assertEquals("{\"d\":\"PKG:2025-04-05\"}", pkgCodec.toJson(pkgMsg));
        assertEquals(date, getField(pkgCodec.fromJson("{\"d\":\"PKG:2025-04-05\"}"), "d"));

        // Level 2a: far mixin overrides package-info.
        JsonCodec<Object> grandCodec = bundle.jsonCodec("pkgprec.GrandWinsJsonCodec");
        Object grandMsg = bundle.newInstance("pkgprec.GrandWins");
        setField(grandMsg, "fromGrand", date);
        assertEquals("{\"fromGrand\":\"GRAND:2025-04-05\"}", grandCodec.toJson(grandMsg));
        assertEquals(date, getField(grandCodec.fromJson("{\"fromGrand\":\"GRAND:2025-04-05\"}"), "fromGrand"));

        // Level 2b: near mixin overrides far mixin and package-info.
        JsonCodec<Object> mixinCodec = bundle.jsonCodec("pkgprec.MixinWinsJsonCodec");
        Object mixinMsg = bundle.newInstance("pkgprec.MixinWins");
        setField(mixinMsg, "fromGrand", date);
        setField(mixinMsg, "fromNear", date);
        assertEquals(
            "{\"fromGrand\":\"MIXIN:2025-04-05\",\"fromNear\":\"MIXIN:2025-04-05\"}",
            mixinCodec.toJson(mixinMsg));
        Object mixinDecoded = mixinCodec.fromJson(mixinCodec.toJson(mixinMsg));
        assertEquals(date, getField(mixinDecoded, "fromGrand"));
        assertEquals(date, getField(mixinDecoded, "fromNear"));

        // Level 3 & 4: leaf overrides mixins; @JsonField overrides leaf on that field only.
        JsonCodec<Object> leafFieldCodec = bundle.jsonCodec("pkgprec.LeafAndFieldWinsJsonCodec");
        Object lfMsg = bundle.newInstance("pkgprec.LeafAndFieldWins");
        setField(lfMsg, "fromGrand", date);
        setField(lfMsg, "fromNear", date);
        setField(lfMsg, "leafDate", date);
        setField(lfMsg, "fieldDate", date);
        String lfJson = leafFieldCodec.toJson(lfMsg);
        assertEquals(
            "{\"fromGrand\":\"LEAF:2025-04-05\","
                + "\"fromNear\":\"LEAF:2025-04-05\","
                + "\"leafDate\":\"LEAF:2025-04-05\","
                + "\"fieldDate\":\"FIELD:2025-04-05\"}",
            lfJson);
        Object lfDecoded = leafFieldCodec.fromJson(lfJson);
        assertEquals(date, getField(lfDecoded, "fromGrand"));
        assertEquals(date, getField(lfDecoded, "fromNear"));
        assertEquals(date, getField(lfDecoded, "leafDate"));
        assertEquals(date, getField(lfDecoded, "fieldDate"));
    }

    // ---- 6. @JsonField(name) ----

    @Test
    void customJsonFieldNameEscapingNonAsciiAliasesAndUtf8Helper() throws Exception {
        LoadedBundle bundle = compileAndLoad(
            src("demo.AsciiCustomNames", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.json.annotation.JsonField;

                @ProtoMessage
                public class AsciiCustomNames {
                  @ProtoField(number = 1, name = "user_id")
                  @JsonField(name = "user-id")
                  public int userId;

                  @ProtoField(number = 2)
                  @JsonField(name = "a\\\"b\\\\c")
                  public String escaped;
                }
                """),
            src("demo.UnicodeCustomNames", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.json.annotation.JsonField;

                @ProtoMessage
                public class UnicodeCustomNames {
                  @ProtoField(number = 1, name = "user_id")
                  @JsonField(name = "user-id")
                  public int userId;

                  @ProtoField(number = 2)
                  @JsonField(name = "a\\\"b\\\\c")
                  public String escaped;

                  @ProtoField(number = 3)
                  @JsonField(name = "名称")
                  public String cjk;

                  @ProtoField(number = 4)
                  @JsonField(name = "🌍")
                  public String globe;
                }
                """));

        String asciiSrc = bundle.generatedSource("demo.AsciiCustomNamesJsonCodec");
        String unicodeSrc = bundle.generatedSource("demo.UnicodeCustomNamesJsonCodec");
        assertFalse(asciiSrc.contains("JsonSpi.utf8("), "pure ASCII names must not call JsonSpi.utf8:\n" + asciiSrc);
        assertTrue(asciiSrc.contains("JsonSpi.ascii("), "pure ASCII names must call JsonSpi.ascii:\n" + asciiSrc);
        assertFalse(asciiSrc.contains("private static byte[] _ascii"),
            "must not emit _ascii boilerplate:\n" + asciiSrc);
        assertTrue(unicodeSrc.contains("JsonSpi.utf8("), "non-ASCII names must call JsonSpi.utf8:\n" + unicodeSrc);
        assertFalse(unicodeSrc.contains("private static byte[] _utf8"),
            "must not emit _utf8 boilerplate:\n" + unicodeSrc);

        JsonCodec<Object> codec = bundle.jsonCodec("demo.UnicodeCustomNamesJsonCodec");
        JsonCodec<Object> presProtoCodec = codec.withOptions(
            JsonOptions.builder().preservingProtoFieldNames(true).build());
        JsonCodec<Object> prettyCodec = codec.withOptions(
            JsonOptions.builder().prettyPrint(true).build());
        JsonCodec<Object> prettyPresProtoCodec = codec.withOptions(
            JsonOptions.builder().prettyPrint(true).preservingProtoFieldNames(true).build());

        Object msg = bundle.newInstance("demo.UnicodeCustomNames");
        setField(msg, "userId", 42);
        setField(msg, "escaped", "v");
        setField(msg, "cjk", "中文");
        setField(msg, "globe", "earth");

        String compact = codec.toJson(msg);
        assertEquals("{\"user-id\":42,\"a\\\"b\\\\c\":\"v\",\"名称\":\"中文\",\"🌍\":\"earth\"}", compact);
        Object fromCompact = codec.fromJson(compact);
        assertEquals(42, getField(fromCompact, "userId"));
        assertEquals("v", getField(fromCompact, "escaped"));
        assertEquals("中文", getField(fromCompact, "cjk"));
        assertEquals("earth", getField(fromCompact, "globe"));

        String pretty = prettyCodec.toJson(msg);
        assertTrue(pretty.contains("\"user-id\": 42"), pretty);
        assertTrue(pretty.contains("\"a\\\"b\\\\c\": \"v\""), pretty);
        assertTrue(pretty.contains("\"名称\": \"中文\""), pretty);
        assertTrue(pretty.contains("\"🌍\": \"earth\""), pretty);
        Object fromPretty = prettyCodec.fromJson(pretty);
        assertEquals(42, getField(fromPretty, "userId"));
        assertEquals("v", getField(fromPretty, "escaped"));
        assertEquals("中文", getField(fromPretty, "cjk"));
        assertEquals("earth", getField(fromPretty, "globe"));

        // preservingProtoFieldNames(true) writes protoName.
        String presProto = presProtoCodec.toJson(msg);
        assertEquals("{\"user_id\":42,\"escaped\":\"v\",\"cjk\":\"中文\",\"globe\":\"earth\"}", presProto);
        String prettyPresProto = prettyPresProtoCodec.toJson(msg);
        assertTrue(prettyPresProto.contains("\"user_id\": 42"), prettyPresProto);

        // Read accepts both custom name and protoName, rejects discarded camelCase and alias duplicate.
        assertEquals(1, getField(codec.fromJson("{\"user-id\":1}"), "userId"));
        assertEquals(2, getField(codec.fromJson("{\"user_id\":2}"), "userId"));
        assertProtoError(ProtoException.Kind.WIRE_FORMAT, () -> codec.fromJson("{\"userId\":3}"));
        assertProtoError(ProtoException.Kind.WIRE_FORMAT, () ->
            codec.fromJson("{\"user-id\":1,\"user_id\":2}"));
    }

    @Test
    void mixedAsciiProtoNameAndNonAsciiOrEscapedJsonNameUtf8Parity() throws Exception {
        LoadedBundle bundle = compileAndLoad(
            src("demo.MixedFieldNames", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.json.annotation.JsonField;

                @ProtoMessage
                public class MixedFieldNames {
                  @ProtoField(number = 1, name = "full_name")
                  @JsonField(name = "姓名")
                  public String fullName;

                  @ProtoField(number = 2, name = "escaped_key")
                  @JsonField(name = "a\\\"b\\\\c")
                  public String escapedKey;

                  @ProtoField(number = 3, name = "emoji_key")
                  @JsonField(name = "🏷️")
                  public String emojiKey;

                  @ProtoField(number = 4, name = "plain_ascii")
                  @JsonField(name = "plainAscii")
                  public String plainAscii;
                }
                """));

        String genSrc = bundle.generatedSource("demo.MixedFieldNamesJsonCodec");
        assertTrue(genSrc.contains("writeRawAsciiFieldName("), genSrc);
        assertTrue(genSrc.contains("writeRawFieldName("), genSrc);

        JsonCodec<Object> jsonNameCodec = bundle.jsonCodec("demo.MixedFieldNamesJsonCodec");
        JsonCodec<Object> protoNameCodec = jsonNameCodec.withOptions(
            JsonOptions.builder().preservingProtoFieldNames(true).build());

        Object msg = bundle.newInstance("demo.MixedFieldNames");
        setField(msg, "fullName", "张三-é");
        setField(msg, "escapedKey", "val-\"quoted\"");
        setField(msg, "emojiKey", "你好-😀");
        setField(msg, "plainAscii", "ascii-👨‍👩‍👧‍👦");

        // preservingProtoFieldNames = false (writes non-ASCII @JsonField names via writeRawFieldName).
        String json = jsonNameCodec.toJson(msg);
        byte[] utf8 = jsonNameCodec.toUtf8Bytes(msg);
        assertEquals(new String(utf8, StandardCharsets.UTF_8), json);
        assertEquals(
            "{\"姓名\":\"张三-é\",\"a\\\"b\\\\c\":\"val-\\\"quoted\\\"\",\"🏷️\":\"你好-😀\",\"plainAscii\":\"ascii-👨‍👩‍👧‍👦\"}",
            json);
        for (Object decoded : List.of(jsonNameCodec.fromJson(json), jsonNameCodec.fromUtf8Bytes(utf8))) {
            assertEquals("张三-é", getField(decoded, "fullName"));
            assertEquals("val-\"quoted\"", getField(decoded, "escapedKey"));
            assertEquals("你好-😀", getField(decoded, "emojiKey"));
            assertEquals("ascii-👨‍👩‍👧‍👦", getField(decoded, "plainAscii"));
        }

        // preservingProtoFieldNames = true (writes pure-ASCII protoName via writeRawAsciiFieldName).
        String protoJson = protoNameCodec.toJson(msg);
        byte[] protoUtf8 = protoNameCodec.toUtf8Bytes(msg);
        assertEquals(new String(protoUtf8, StandardCharsets.UTF_8), protoJson);
        assertEquals(
            "{\"full_name\":\"张三-é\",\"escaped_key\":\"val-\\\"quoted\\\"\",\"emoji_key\":\"你好-😀\",\"plain_ascii\":\"ascii-👨‍👩‍👧‍👦\"}",
            protoJson);
        for (Object decoded : List.of(protoNameCodec.fromJson(protoJson), protoNameCodec.fromUtf8Bytes(protoUtf8))) {
            assertEquals("张三-é", getField(decoded, "fullName"));
            assertEquals("val-\"quoted\"", getField(decoded, "escapedKey"));
            assertEquals("你好-😀", getField(decoded, "emojiKey"));
            assertEquals("ascii-👨‍👩‍👧‍👦", getField(decoded, "plainAscii"));
        }
    }

    @Test
    void jsonAdapterOnStringAndBytesCompilesStrictlyAndEstimatesSafely() throws Exception {
        LoadedBundle bundle = compileAndLoad(
            hexBytesJsonAdapterSource(),
            src("demo.PrefixedStringJsonAdapter", """
                package demo;
                import io.github.rawvoid.protovia.ProtoException;
                import io.github.rawvoid.protovia.json.JsonAdapter;
                import io.github.rawvoid.protovia.json.io.JsonReader;
                import io.github.rawvoid.protovia.json.io.JsonWriter;

                public final class PrefixedStringJsonAdapter implements JsonAdapter<String> {
                  public static final PrefixedStringJsonAdapter INSTANCE = new PrefixedStringJsonAdapter();
                  private PrefixedStringJsonAdapter() {}
                  @Override public void writeTo(JsonWriter writer, String value) {
                    writer.writeString("p:" + value);
                  }
                  @Override public String readFrom(JsonReader reader) {
                    String s = reader.readString();
                    if (!s.startsWith("p:")) {
                      throw ProtoException.wireFormat("missing prefix: " + s);
                    }
                    return s.substring(2);
                  }
                }
                """),
            src("demo.AdaptedStringBytes", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.json.annotation.JsonField;
                import java.util.Optional;

                @ProtoMessage
                public class AdaptedStringBytes {
                  @ProtoField(number = 1)
                  @JsonField(adapter = PrefixedStringJsonAdapter.class)
                  public String adaptedText;

                  @ProtoField(number = 2)
                  @JsonField(adapter = HexBytesJsonAdapter.class)
                  public byte[] adaptedBytes;

                  @ProtoField(number = 3)
                  @JsonField(adapter = PrefixedStringJsonAdapter.class)
                  public Optional<String> optAdaptedText;

                  @ProtoField(number = 4)
                  @JsonField(adapter = HexBytesJsonAdapter.class)
                  public Optional<byte[]> optAdaptedBytes;

                  @ProtoField(number = 5)
                  public String plainText;
                }
                """));

        String genSrc = bundle.generatedSource("demo.AdaptedStringBytesJsonCodec");
        assertTrue(genSrc.contains("estimateJsonSize("), genSrc);
        assertFalse(genSrc.contains("adaptedText.length()"), genSrc);
        assertFalse(genSrc.contains("adaptedBytes.length"), genSrc);
        assertFalse(genSrc.contains("optAdaptedText.orElse"), genSrc);
        assertFalse(genSrc.contains("optAdaptedBytes.orElse"), genSrc);

        JsonCodec<Object> codec = bundle.jsonCodec("demo.AdaptedStringBytesJsonCodec");
        Object msg = bundle.newInstance("demo.AdaptedStringBytes");
        setField(msg, "adaptedText", "hello");
        setField(msg, "adaptedBytes", new byte[]{0x0A, (byte) 0xFE});
        setField(msg, "optAdaptedText", Optional.of("world"));
        setField(msg, "optAdaptedBytes", Optional.of(new byte[]{0x01, 0x02}));
        setField(msg, "plainText", "raw-你好");

        String json = codec.toJson(msg);
        byte[] utf8 = codec.toUtf8Bytes(msg);
        assertEquals(new String(utf8, StandardCharsets.UTF_8), json);
        assertEquals(
            "{\"adaptedText\":\"p:hello\",\"adaptedBytes\":\"0afe\","
                + "\"optAdaptedText\":\"p:world\",\"optAdaptedBytes\":\"0102\","
                + "\"plainText\":\"raw-你好\"}",
            json);

        for (Object decoded : List.of(codec.fromJson(json), codec.fromUtf8Bytes(utf8))) {
            assertEquals("hello", getField(decoded, "adaptedText"));
            assertArrayEquals(new byte[]{0x0A, (byte) 0xFE}, (byte[]) getField(decoded, "adaptedBytes"));
            assertEquals(Optional.of("world"), getField(decoded, "optAdaptedText"));
            @SuppressWarnings("unchecked")
            Optional<byte[]> optBytes = (Optional<byte[]>) getField(decoded, "optAdaptedBytes");
            assertArrayEquals(new byte[]{0x01, 0x02}, optBytes.orElseThrow());
            assertEquals("raw-你好", getField(decoded, "plainText"));
        }
    }

    // ---- 7. Null & presence contracts ----

    @Test
    void nullAndPresenceContractsAcrossAllPositions() throws Exception {
        LoadedBundle bundle = compileAndLoad(
            ProcessorTestSupport.localDateAdapter(),
            isoDateJsonAdapterSource(),
            nullableJsonStringDateAdapterSource(),
            nullReturningDateAdapterSource(),
            src("demo.PresenceHost", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.annotation.ProtoUseAdapters;
                import io.github.rawvoid.protovia.json.annotation.JsonUseAdapters;
                import java.time.LocalDate;
                import java.util.List;
                import java.util.Map;

                @ProtoMessage
                @ProtoUseAdapters(LocalDateEpochDay.class)
                @JsonUseAdapters(IsoDateJsonAdapter.class)
                public class PresenceHost {
                  @ProtoField(number = 1) public LocalDate date;
                  @ProtoField(number = 2) public List<LocalDate> dates;
                  @ProtoField(number = 3) public Map<String, LocalDate> dateMap;
                }
                """),
            src("demo.NullReadHost", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.annotation.ProtoOneof;
                import io.github.rawvoid.protovia.annotation.ProtoUseAdapters;
                import io.github.rawvoid.protovia.json.annotation.JsonUseAdapters;
                import java.time.LocalDate;
                import java.util.List;
                import java.util.Map;
                import java.util.Optional;

                @ProtoMessage
                @ProtoUseAdapters(LocalDateEpochDay.class)
                @JsonUseAdapters(NullReturningDateAdapter.class)
                public class NullReadHost {
                  @ProtoField(number = 1) public LocalDate single;
                  @ProtoField(number = 2) public Optional<LocalDate> opt;
                  @ProtoField(number = 3) public List<LocalDate> list;
                  @ProtoField(number = 4) public Map<String, LocalDate> entries;
                  @ProtoOneof(@ProtoOneof.Case(number = 5, of = LocalDate.class, name = "oneof_date"))
                  public Object choice;
                }
                """),
            src("demo.NullStringEncodeHost", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.annotation.ProtoOneof;
                import io.github.rawvoid.protovia.annotation.ProtoUseAdapters;
                import io.github.rawvoid.protovia.json.annotation.JsonUseAdapters;
                import java.time.LocalDate;
                import java.util.List;
                import java.util.Map;
                import java.util.Optional;

                @ProtoMessage
                @ProtoUseAdapters(LocalDateEpochDay.class)
                @JsonUseAdapters(NullableJsonStringDateAdapter.class)
                public class NullStringEncodeHost {
                  @ProtoField(number = 1) public LocalDate single;
                  @ProtoField(number = 2) public Optional<LocalDate> opt;
                  @ProtoField(number = 3) public List<LocalDate> list;
                  @ProtoField(number = 4) public Map<LocalDate, String> keyMap;
                  @ProtoField(number = 5) public Map<String, LocalDate> valMap;
                  @ProtoOneof(@ProtoOneof.Case(number = 6, of = LocalDate.class, name = "oneof_date"))
                  public Object choice;
                }
                """));

        JsonCodec<Object> presenceCodec = bundle.jsonCodec("demo.PresenceHostJsonCodec");
        JsonCodec<Object> presenceIncDef = presenceCodec.withOptions(
            JsonOptions.builder().includingDefaultValues(true).build());

        // Implicit adapted null field is omitted even with includingDefaultValues(true);
        // empty/null repeated and Map still emit [] / {}.
        Object empty = bundle.newInstance("demo.PresenceHost");
        assertEquals("{}", presenceCodec.toJson(empty));
        assertEquals("{\"dates\":[],\"dateMap\":{}}", presenceIncDef.toJson(empty));

        Object emptyContainers = bundle.newInstance("demo.PresenceHost");
        setField(emptyContainers, "dates", List.of());
        setField(emptyContainers, "dateMap", Map.of());
        assertEquals("{}", presenceCodec.toJson(emptyContainers));
        assertEquals("{\"dates\":[],\"dateMap\":{}}", presenceIncDef.toJson(emptyContainers));

        // Non-null LocalDate.ofEpochDay(0) ("1970-01-01") is always emitted even with includingDefaultValues(false).
        Object epoch = bundle.newInstance("demo.PresenceHost");
        setField(epoch, "date", LocalDate.ofEpochDay(0));
        assertEquals("{\"date\":\"1970-01-01\"}", presenceCodec.toJson(epoch));

        // JsonAdapter.readFrom returning null -> WIRE_FORMAT across all 5 positions.
        JsonCodec<Object> nullReadCodec = bundle.jsonCodec("demo.NullReadHostJsonCodec");
        assertNull(getField(nullReadCodec.fromJson("{\"single\":null}"), "single"));
        assertProtoError(ProtoException.Kind.WIRE_FORMAT, () -> nullReadCodec.fromJson("{\"single\":\"x\"}"));
        assertProtoError(ProtoException.Kind.WIRE_FORMAT, () -> nullReadCodec.fromJson("{\"opt\":\"x\"}"));
        assertProtoError(ProtoException.Kind.WIRE_FORMAT, () -> nullReadCodec.fromJson("{\"list\":[\"x\"]}"));
        assertProtoError(ProtoException.Kind.WIRE_FORMAT, () -> nullReadCodec.fromJson("{\"entries\":{\"k\":\"x\"}}"));
        assertProtoError(ProtoException.Kind.WIRE_FORMAT, () -> nullReadCodec.fromJson("{\"oneofDate\":\"x\"}"));

        // JsonStringAdapter.toJsonString returning null -> ENCODE_ERROR across all positions (incl. sorted map key).
        JsonCodec<Object> nullStrCodec = bundle.jsonCodec("demo.NullStringEncodeHostJsonCodec");
        JsonCodec<Object> nullStrSortedCodec = nullStrCodec.withOptions(
            JsonOptions.builder().sortingMapKeys(true).build());
        LocalDate sentinel = LocalDate.of(1900, 1, 1);

        Object badSingle = bundle.newInstance("demo.NullStringEncodeHost");
        setField(badSingle, "single", sentinel);
        assertProtoError(ProtoException.Kind.ENCODE_ERROR, () -> nullStrCodec.toJson(badSingle));

        Object badOpt = bundle.newInstance("demo.NullStringEncodeHost");
        setField(badOpt, "opt", Optional.of(sentinel));
        assertProtoError(ProtoException.Kind.ENCODE_ERROR, () -> nullStrCodec.toJson(badOpt));

        Object badList = bundle.newInstance("demo.NullStringEncodeHost");
        setField(badList, "list", List.of(sentinel));
        assertProtoError(ProtoException.Kind.ENCODE_ERROR, () -> nullStrCodec.toJson(badList));

        Object badKeyMap = bundle.newInstance("demo.NullStringEncodeHost");
        setField(badKeyMap, "keyMap", Map.of(sentinel, "v"));
        assertProtoError(ProtoException.Kind.ENCODE_ERROR, () -> nullStrCodec.toJson(badKeyMap));
        assertProtoError(ProtoException.Kind.ENCODE_ERROR, () -> nullStrSortedCodec.toJson(badKeyMap));

        Object badValMap = bundle.newInstance("demo.NullStringEncodeHost");
        setField(badValMap, "valMap", Map.of("k", sentinel));
        assertProtoError(ProtoException.Kind.ENCODE_ERROR, () -> nullStrCodec.toJson(badValMap));
        assertProtoError(ProtoException.Kind.ENCODE_ERROR, () -> nullStrSortedCodec.toJson(badValMap));

        Object badOneof = bundle.newInstance("demo.NullStringEncodeHost");
        setField(badOneof, "choice", sentinel);
        assertProtoError(ProtoException.Kind.ENCODE_ERROR, () -> nullStrCodec.toJson(badOneof));
    }

    // ---- 8. Records ----

    @Test
    void recordsWithComponentAndExplicitAccessorRoundtrip() throws Exception {
        LoadedBundle bundle = compileAndLoad(
            ProcessorTestSupport.localDateAdapter(),
            isoDateJsonAdapterSource(),
            src("demo.ImplicitRecord", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.annotation.ProtoUseAdapters;
                import io.github.rawvoid.protovia.json.annotation.JsonField;
                import java.time.LocalDate;

                @ProtoMessage
                @ProtoUseAdapters(LocalDateEpochDay.class)
                public record ImplicitRecord(
                    @ProtoField(number = 1, name = "birth_date")
                    @JsonField(name = "birth-date", adapter = IsoDateJsonAdapter.class)
                    LocalDate birthDate,
                    @ProtoField(number = 2, name = "display_name")
                    @JsonField(name = "display-name")
                    String displayName) {}
                """),
            src("demo.ExplicitRecord", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.annotation.ProtoUseAdapters;
                import io.github.rawvoid.protovia.json.annotation.JsonField;
                import java.time.LocalDate;

                @ProtoMessage
                @ProtoUseAdapters(LocalDateEpochDay.class)
                public record ExplicitRecord(LocalDate eventDate, String eventTitle) {
                  @Override
                  @ProtoField(number = 1, name = "event_date")
                  @JsonField(name = "event-date", adapter = IsoDateJsonAdapter.class)
                  public LocalDate eventDate() {
                    return eventDate;
                  }

                  @Override
                  @ProtoField(number = 2, name = "event_title")
                  @JsonField(name = "event-title")
                  public String eventTitle() {
                    return eventTitle;
                  }
                }
                """));

        LocalDate date = LocalDate.of(2025, 11, 20);

        JsonCodec<Object> impCodec = bundle.jsonCodec("demo.ImplicitRecordJsonCodec");
        JsonCodec<Object> impProtoNames = impCodec.withOptions(
            JsonOptions.builder().preservingProtoFieldNames(true).build());
        Object imp = bundle.newRecord("demo.ImplicitRecord",
            new Class<?>[]{LocalDate.class, String.class}, date, "Alice");
        assertEquals("{\"birth-date\":\"2025-11-20\",\"display-name\":\"Alice\"}", impCodec.toJson(imp));
        assertEquals("{\"birth_date\":\"2025-11-20\",\"display_name\":\"Alice\"}", impProtoNames.toJson(imp));
        assertEquals(imp, impCodec.fromJson("{\"birth-date\":\"2025-11-20\",\"display-name\":\"Alice\"}"));
        assertEquals(imp, impCodec.fromJson("{\"birth_date\":\"2025-11-20\",\"display_name\":\"Alice\"}"));
        assertProtoError(ProtoException.Kind.WIRE_FORMAT, () -> impCodec.fromJson("{\"birthDate\":\"2025-11-20\"}"));

        JsonCodec<Object> expCodec = bundle.jsonCodec("demo.ExplicitRecordJsonCodec");
        JsonCodec<Object> expProtoNames = expCodec.withOptions(
            JsonOptions.builder().preservingProtoFieldNames(true).build());
        Object exp = bundle.newRecord("demo.ExplicitRecord",
            new Class<?>[]{LocalDate.class, String.class}, date, "Launch");
        assertEquals("{\"event-date\":\"2025-11-20\",\"event-title\":\"Launch\"}", expCodec.toJson(exp));
        assertEquals("{\"event_date\":\"2025-11-20\",\"event_title\":\"Launch\"}", expProtoNames.toJson(exp));
        assertEquals(exp, expCodec.fromJson("{\"event-date\":\"2025-11-20\",\"event-title\":\"Launch\"}"));
        assertEquals(exp, expCodec.fromJson("{\"event_date\":\"2025-11-20\",\"event_title\":\"Launch\"}"));
        assertProtoError(ProtoException.Kind.WIRE_FORMAT, () -> expCodec.fromJson("{\"eventDate\":\"2025-11-20\"}"));
    }

    // ---- 9. Wide DTOs under strict warnings & < 8000 bytecode limit ----

    @Test
    void wideAdaptedDtosCompileStrictlyAndStayUnderBytecodeLimit() throws Exception {
        StringBuilder singularSrc = new StringBuilder()
            .append("package demo;\n")
            .append("import io.github.rawvoid.protovia.annotation.ProtoField;\n")
            .append("import io.github.rawvoid.protovia.annotation.ProtoMessage;\n")
            .append("import io.github.rawvoid.protovia.annotation.ProtoUseAdapters;\n")
            .append("import io.github.rawvoid.protovia.json.annotation.JsonUseAdapters;\n")
            .append("import java.time.LocalDate;\n")
            .append("@ProtoMessage\n")
            .append("@ProtoUseAdapters(LocalDateEpochDay.class)\n")
            .append("@JsonUseAdapters(IsoDateJsonAdapter.class)\n")
            .append("public class WideAdaptedSingular {\n");
        for (int i = 1; i <= 160; i++) {
            singularSrc.append("  @ProtoField(number = ").append(i).append(") public LocalDate d").append(i).append(";\n");
        }
        singularSrc.append("}\n");

        StringBuilder listsSrc = new StringBuilder()
            .append("package demo;\n")
            .append("import io.github.rawvoid.protovia.annotation.ProtoField;\n")
            .append("import io.github.rawvoid.protovia.annotation.ProtoMessage;\n")
            .append("import io.github.rawvoid.protovia.annotation.ProtoUseAdapters;\n")
            .append("import io.github.rawvoid.protovia.json.annotation.JsonUseAdapters;\n")
            .append("import java.time.LocalDate;\n")
            .append("import java.util.List;\n")
            .append("@ProtoMessage\n")
            .append("@ProtoUseAdapters(LocalDateEpochDay.class)\n")
            .append("@JsonUseAdapters(IsoDateJsonAdapter.class)\n")
            .append("public class WideAdaptedLists {\n");
        for (int i = 1; i <= 100; i++) {
            listsSrc.append("  @ProtoField(number = ").append(i).append(") public List<LocalDate> l").append(i).append(";\n");
        }
        listsSrc.append("}\n");

        StringBuilder oneofsSrc = new StringBuilder()
            .append("package demo;\n")
            .append("import io.github.rawvoid.protovia.annotation.ProtoMessage;\n")
            .append("import io.github.rawvoid.protovia.annotation.ProtoOneof;\n")
            .append("import io.github.rawvoid.protovia.annotation.ProtoUseAdapters;\n")
            .append("import io.github.rawvoid.protovia.json.annotation.JsonUseAdapters;\n")
            .append("import java.time.LocalDate;\n")
            .append("@ProtoMessage\n")
            .append("@ProtoUseAdapters(LocalDateEpochDay.class)\n")
            .append("@JsonUseAdapters({IsoDateJsonAdapter.class, StatusCodeJsonAdapter.class})\n")
            .append("public class WideAdaptedOneofs {\n");
        for (int i = 1; i <= 40; i++) {
            int statusNum = i * 2 - 1;
            int dateNum = i * 2;
            oneofsSrc.append("  @ProtoOneof({\n")
                .append("    @ProtoOneof.Case(number = ").append(statusNum)
                .append(", of = Status.class, name = \"s").append(i).append("\"),\n")
                .append("    @ProtoOneof.Case(number = ").append(dateNum)
                .append(", of = LocalDate.class, name = \"d").append(i).append("\")\n")
                .append("  })\n")
                .append("  public Object o").append(i).append(";\n");
        }
        oneofsSrc.append("}\n");

        LoadedBundle bundle = compileAndLoad(
            ProcessorTestSupport.localDateAdapter(),
            statusEnumSource(),
            isoDateJsonAdapterSource(),
            statusCodeJsonAdapterSource(),
            src("demo.WideAdaptedSingular", singularSrc.toString()),
            src("demo.WideAdaptedLists", listsSrc.toString()),
            src("demo.WideAdaptedOneofs", oneofsSrc.toString()));

        assertAllMethodsUnderLimit(bundle.compilation(), "demo/WideAdaptedSingularJsonCodec.class");
        assertAllMethodsUnderLimit(bundle.compilation(), "demo/WideAdaptedListsJsonCodec.class");
        assertAllMethodsUnderLimit(bundle.compilation(), "demo/WideAdaptedOneofsJsonCodec.class");

        String oneofsGenSrc = bundle.generatedSource("demo.WideAdaptedOneofsJsonCodec");
        assertFalse(oneofsGenSrc.contains("ENUM_"), oneofsGenSrc);
        assertFalse(oneofsGenSrc.contains("_enumNumber_"), oneofsGenSrc);
        assertFalse(oneofsGenSrc.contains("_writeEnum_"), oneofsGenSrc);
        assertFalse(oneofsGenSrc.contains("_readEnum_"), oneofsGenSrc);

        LocalDate d1 = LocalDate.of(2024, 1, 1);
        LocalDate d2 = LocalDate.of(2025, 5, 6);
        LocalDate d3 = LocalDate.of(2026, 12, 31);

        JsonCodec<Object> singularCodec = bundle.jsonCodec("demo.WideAdaptedSingularJsonCodec");
        Object singularMsg = bundle.newInstance("demo.WideAdaptedSingular");
        setField(singularMsg, "d1", d1);
        setField(singularMsg, "d80", d2);
        setField(singularMsg, "d160", d3);
        String singularJson = singularCodec.toJson(singularMsg);
        assertEquals("{\"d1\":\"2024-01-01\",\"d80\":\"2025-05-06\",\"d160\":\"2026-12-31\"}", singularJson);
        Object singularDecoded = singularCodec.fromJson(singularJson);
        assertEquals(d1, getField(singularDecoded, "d1"));
        assertNull(getField(singularDecoded, "d2"));
        assertEquals(d2, getField(singularDecoded, "d80"));
        assertEquals(d3, getField(singularDecoded, "d160"));

        JsonCodec<Object> listsCodec = bundle.jsonCodec("demo.WideAdaptedListsJsonCodec");
        Object listsMsg = bundle.newInstance("demo.WideAdaptedLists");
        setField(listsMsg, "l1", List.of(d1));
        setField(listsMsg, "l50", List.of(d2, d3));
        setField(listsMsg, "l100", List.of(d3));
        String listsJson = listsCodec.toJson(listsMsg);
        Object listsDecoded = listsCodec.fromJson(listsJson);
        assertEquals(List.of(d1), getField(listsDecoded, "l1"));
        assertEquals(List.of(), getField(listsDecoded, "l2"));
        assertEquals(List.of(d2, d3), getField(listsDecoded, "l50"));
        assertEquals(List.of(d3), getField(listsDecoded, "l100"));

        JsonCodec<Object> oneofsCodec = bundle.jsonCodec("demo.WideAdaptedOneofsJsonCodec");
        Object active = bundle.enumConstant("demo.Status", "ACTIVE");
        Object unknown = bundle.enumConstant("demo.Status", "UNKNOWN");
        Object oneofsMsg = bundle.newInstance("demo.WideAdaptedOneofs");
        setField(oneofsMsg, "o1", active);
        setField(oneofsMsg, "o20", d2);
        setField(oneofsMsg, "o40", unknown);
        String oneofsJson = oneofsCodec.toJson(oneofsMsg);
        assertEquals("{\"s1\":\"s:a\",\"d20\":\"2025-05-06\",\"s40\":\"s:u\"}", oneofsJson);
        Object oneofsDecoded = oneofsCodec.fromJson(oneofsJson);
        assertEquals(active, getField(oneofsDecoded, "o1"));
        assertNull(getField(oneofsDecoded, "o2"));
        assertEquals(d2, getField(oneofsDecoded, "o20"));
        assertEquals(unknown, getField(oneofsDecoded, "o40"));
    }

    // ---- 10. Non-record immutables & wide immutable split ----

    @Test
    void nonRecordImmutablesAndGetterJsonFieldRoundtrip() throws Exception {
        LoadedBundle bundle = compileAndLoad(
            ProcessorTestSupport.localDateAdapter(),
            isoDateJsonAdapterSource(),
            src("demo.BuilderDto", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoBuilder;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.annotation.ProtoUseAdapters;
                import io.github.rawvoid.protovia.json.annotation.JsonField;
                import java.time.LocalDate;

                @ProtoMessage
                @ProtoUseAdapters(LocalDateEpochDay.class)
                @ProtoBuilder(builderMethod = "create", buildMethod = "finish", setterPrefix = "with")
                public final class BuilderDto {
                  private final LocalDate birthDate;
                  private final String label;

                  private BuilderDto(LocalDate birthDate, String label) {
                    this.birthDate = birthDate;
                    this.label = label;
                  }

                  @ProtoField(number = 1, name = "birth_date")
                  @JsonField(name = "birth-date", adapter = IsoDateJsonAdapter.class)
                  public LocalDate getBirthDate() {
                    return birthDate;
                  }

                  @ProtoField(number = 2, name = "display_label")
                  @JsonField(name = "display-label")
                  public String getLabel() {
                    return label;
                  }

                  public static Builder create() {
                    return new Builder();
                  }

                  public static final class Builder {
                    private LocalDate birthDate;
                    private String label;

                    public Builder withBirthDate(LocalDate birthDate) {
                      this.birthDate = birthDate;
                      return this;
                    }

                    public Builder withLabel(String label) {
                      this.label = label;
                      return this;
                    }

                    public BuilderDto finish() {
                      return new BuilderDto(birthDate, label);
                    }
                  }
                }
                """),
            src("demo.CtorCreatorDto", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoCreator;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.annotation.ProtoUseAdapters;
                import io.github.rawvoid.protovia.json.annotation.JsonField;
                import java.time.LocalDate;

                @ProtoMessage
                @ProtoUseAdapters(LocalDateEpochDay.class)
                public final class CtorCreatorDto {
                  private final LocalDate birthDate;
                  private final String label;

                  @ProtoCreator
                  public CtorCreatorDto(LocalDate birthDate, String label) {
                    this.birthDate = birthDate;
                    this.label = label;
                  }

                  @ProtoField(number = 1, name = "birth_date")
                  @JsonField(name = "birth-date", adapter = IsoDateJsonAdapter.class)
                  public LocalDate getBirthDate() {
                    return birthDate;
                  }

                  @ProtoField(number = 2, name = "display_label")
                  @JsonField(name = "display-label")
                  public String getLabel() {
                    return label;
                  }
                }
                """),
            src("demo.FactoryCreatorDto", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoCreator;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.annotation.ProtoUseAdapters;
                import io.github.rawvoid.protovia.json.annotation.JsonField;
                import java.time.LocalDate;

                @ProtoMessage
                @ProtoUseAdapters(LocalDateEpochDay.class)
                public final class FactoryCreatorDto {
                  private final LocalDate birthDate;
                  private final String label;

                  private FactoryCreatorDto(LocalDate birthDate, String label) {
                    this.birthDate = birthDate;
                    this.label = label;
                  }

                  @ProtoCreator
                  public static FactoryCreatorDto of(LocalDate birthDate, String label) {
                    return new FactoryCreatorDto(birthDate, label);
                  }

                  @ProtoField(number = 1, name = "birth_date")
                  @JsonField(name = "birth-date", adapter = IsoDateJsonAdapter.class)
                  public LocalDate getBirthDate() {
                    return birthDate;
                  }

                  @ProtoField(number = 2, name = "display_label")
                  @JsonField(name = "display-label")
                  public String getLabel() {
                    return label;
                  }
                }
                """),
            src("demo.GetterSetterDto", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.annotation.ProtoUseAdapters;
                import io.github.rawvoid.protovia.json.annotation.JsonField;
                import java.time.LocalDate;

                @ProtoMessage
                @ProtoUseAdapters(LocalDateEpochDay.class)
                public class GetterSetterDto {
                  private LocalDate birthDate;
                  private String label;

                  @ProtoField(number = 1, name = "birth_date")
                  @JsonField(name = "birth-date", adapter = IsoDateJsonAdapter.class)
                  public LocalDate getBirthDate() {
                    return birthDate;
                  }

                  public void setBirthDate(LocalDate birthDate) {
                    this.birthDate = birthDate;
                  }

                  @ProtoField(number = 2, name = "display_label")
                  @JsonField(name = "display-label")
                  public String getLabel() {
                    return label;
                  }

                  public void setLabel(String label) {
                    this.label = label;
                  }
                }
                """));

        assertTrue(bundle.generatedSource("demo.BuilderDtoJsonCodec").contains("BuilderDto.create()"));
        assertTrue(bundle.generatedSource("demo.BuilderDtoJsonCodec").contains(".finish()"));
        assertTrue(bundle.generatedSource("demo.CtorCreatorDtoJsonCodec").contains("new CtorCreatorDto("));
        assertTrue(bundle.generatedSource("demo.FactoryCreatorDtoJsonCodec").contains("FactoryCreatorDto.of("));

        LocalDate date = LocalDate.of(2025, 8, 19);
        Object factoryInstance = bundle.invokeStatic("demo.FactoryCreatorDto", "of",
            new Class<?>[]{LocalDate.class, String.class}, date, "factory");
        Object ctorInstance = bundle.newRecord("demo.CtorCreatorDto",
            new Class<?>[]{LocalDate.class, String.class}, date, "ctor");
        Object built = buildBuilderDto(bundle.loadClass("demo.BuilderDto"), date, "builder");
        Object pojo = bundle.newInstance("demo.GetterSetterDto");
        pojo.getClass().getMethod("setBirthDate", LocalDate.class).invoke(pojo, date);
        pojo.getClass().getMethod("setLabel", String.class).invoke(pojo, "pojo");

        for (Object[] entry : new Object[][]{
            {"demo.BuilderDtoJsonCodec", built, "builder"},
            {"demo.CtorCreatorDtoJsonCodec", ctorInstance, "ctor"},
            {"demo.FactoryCreatorDtoJsonCodec", factoryInstance, "factory"},
            {"demo.GetterSetterDtoJsonCodec", pojo, "pojo"}
        }) {
            String codecName = (String) entry[0];
            Object sample = entry[1];
            String label = (String) entry[2];
            JsonCodec<Object> codec = bundle.jsonCodec(codecName);
            JsonCodec<Object> protoNamesCodec = codec.withOptions(
                JsonOptions.builder().preservingProtoFieldNames(true).build());

            String json = "{\"birth-date\":\"2025-08-19\",\"display-label\":\"" + label + "\"}";
            String protoJson = "{\"birth_date\":\"2025-08-19\",\"display_label\":\"" + label + "\"}";
            assertEquals(json, codec.toJson(sample), codecName);
            assertEquals(protoJson, protoNamesCodec.toJson(sample), codecName);

            for (String input : List.of(json, protoJson)) {
                Object decoded = codec.fromJson(input);
                assertEquals(date, getField(decoded, "birthDate"), codecName);
                assertEquals(label, getField(decoded, "label"), codecName);
            }
            assertProtoError(ProtoException.Kind.WIRE_FORMAT,
                () -> codec.fromJson("{\"birthDate\":\"2025-08-19\"}"));
        }
    }

    @Test
    void wideImmutableRecordSplitCompilesStrictlyAndRoundtrips() throws Exception {
        int count = 90;
        StringBuilder recordSrc = new StringBuilder()
            .append("package demo;\n")
            .append("import io.github.rawvoid.protovia.annotation.ProtoField;\n")
            .append("import io.github.rawvoid.protovia.annotation.ProtoMessage;\n")
            .append("import io.github.rawvoid.protovia.annotation.ProtoUseAdapters;\n")
            .append("import io.github.rawvoid.protovia.json.annotation.JsonField;\n")
            .append("import io.github.rawvoid.protovia.json.annotation.JsonUseAdapters;\n")
            .append("import java.time.LocalDate;\n")
            .append("@ProtoMessage\n")
            .append("@ProtoUseAdapters(LocalDateEpochDay.class)\n")
            .append("@JsonUseAdapters(IsoDateJsonAdapter.class)\n")
            .append("public record WideAdaptedRecord(\n");
        for (int i = 1; i <= count; i++) {
            recordSrc.append("    @ProtoField(number = ").append(i).append(")\n");
            if (i == 1) {
                recordSrc.append("    @JsonField(name = \"first-date\", adapter = IsoDateJsonAdapter.class)\n");
            }
            recordSrc.append("    LocalDate d").append(i).append(i < count ? ",\n" : ") {}\n");
        }

        LoadedBundle bundle = compileAndLoad(
            ProcessorTestSupport.localDateAdapter(),
            isoDateJsonAdapterSource(),
            src("demo.WideAdaptedRecord", recordSrc.toString()));

        String genSrc = bundle.generatedSource("demo.WideAdaptedRecordJsonCodec");
        assertTrue(genSrc.contains("_readChunk_0"), "expected split read helper:\n" + genSrc);
        assertAllMethodsUnderLimit(bundle.compilation(), "demo/WideAdaptedRecordJsonCodec.class");

        Class<?>[] paramTypes = new Class<?>[count];
        Arrays.fill(paramTypes, LocalDate.class);
        Object[] args = new Object[count];
        LocalDate base = LocalDate.of(2020, 1, 1);
        for (int i = 0; i < count; i++) {
            args[i] = base.plusDays(i);
        }
        Object original = bundle.newRecord("demo.WideAdaptedRecord", paramTypes, args);

        JsonCodec<Object> codec = bundle.jsonCodec("demo.WideAdaptedRecordJsonCodec");
        String json = codec.toJson(original);
        assertTrue(json.contains("\"first-date\":\"2020-01-01\""), json);
        assertTrue(json.contains("\"d90\":\"" + base.plusDays(89) + "\""), json);
        assertEquals(original, codec.fromJson(json));

        Object allNull = bundle.newRecord("demo.WideAdaptedRecord", paramTypes, new Object[count]);
        assertEquals("{}", codec.toJson(allNull));
        assertEquals(allNull, codec.fromJson("{}"));
    }

    // ---- 11. Map single-sided adapter combinations ----

    @Test
    void mapSingleSidedAdapterCombinations() throws Exception {
        LoadedBundle bundle = compileAndLoad(
            ProcessorTestSupport.localDateAdapter(),
            statusEnumSource(),
            codePointKeyAdapterSource(),
            isoDateJsonAdapterSource(),
            src("demo.KeyOnlyMapMsg", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.json.annotation.JsonField;
                import java.util.Map;

                @ProtoMessage
                public class KeyOnlyMapMsg {
                  @ProtoField(number = 1)
                  @JsonField(keyAdapter = CodePointKeyAdapter.class)
                  public Map<Integer, Status> statusById;
                }
                """),
            src("demo.ValueOnlyMapMsg", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.annotation.ProtoUseAdapters;
                import io.github.rawvoid.protovia.json.annotation.JsonField;
                import java.time.LocalDate;
                import java.util.Map;

                @ProtoMessage
                @ProtoUseAdapters(LocalDateEpochDay.class)
                public class ValueOnlyMapMsg {
                  @ProtoField(number = 1)
                  @JsonField(valueAdapter = IsoDateJsonAdapter.class)
                  public Map<Integer, LocalDate> dateById;
                }
                """));

        String keyOnlySrc = bundle.generatedSource("demo.KeyOnlyMapMsgJsonCodec");
        assertTrue(keyOnlySrc.contains("JsonSpi.UTF8_COMPARATOR"), keyOnlySrc);
        assertFalse(keyOnlySrc.contains("_compareUtf8"), keyOnlySrc);
        assertTrue(keyOnlySrc.contains("_skipped"), keyOnlySrc);
        assertTrue(keyOnlySrc.contains("ENUM_"), keyOnlySrc);

        String valOnlySrc = bundle.generatedSource("demo.ValueOnlyMapMsgJsonCodec");
        assertFalse(valOnlySrc.contains("JsonSpi.UTF8_COMPARATOR"),
            "non-String map keys must not reference JsonSpi.UTF8_COMPARATOR:\n" + valOnlySrc);
        assertFalse(valOnlySrc.contains("_compareUtf8"),
            "non-String map keys must not emit _compareUtf8:\n" + valOnlySrc);

        // keyAdapter-only + unadapted @ProtoEnum value.
        Object active = bundle.enumConstant("demo.Status", "ACTIVE");
        Object unknown = bundle.enumConstant("demo.Status", "UNKNOWN");
        JsonCodec<Object> keyOnlyCodec = bundle.jsonCodec("demo.KeyOnlyMapMsgJsonCodec");
        JsonCodec<Object> keyOnlySorted = keyOnlyCodec.withOptions(
            JsonOptions.builder().sortingMapKeys(true).build());
        JsonCodec<Object> keyOnlyIgnoreUnknown = keyOnlyCodec.withOptions(
            JsonOptions.builder().ignoringUnknownFields(true).build());

        Map<Integer, Object> statusEntries = new LinkedHashMap<>();
        statusEntries.put(1, active);  // "\uD83D\uDE00"
        statusEntries.put(2, unknown); // "\uE000"
        statusEntries.put(3, active);  // "a"
        Object keyMsg = bundle.newInstance("demo.KeyOnlyMapMsg");
        setField(keyMsg, "statusById", statusEntries);

        String sortedStatusJson = keyOnlySorted.toJson(keyMsg);
        assertEquals(
            "{\"statusById\":{\"a\":\"STATUS_ACTIVE\",\"\uE000\":\"STATUS_UNKNOWN\",\"\uD83D\uDE00\":\"STATUS_ACTIVE\"}}",
            sortedStatusJson);
        assertEquals(statusEntries, getField(keyOnlyCodec.fromJson(sortedStatusJson), "statusById"));

        String withUnknownEnum = "{\"statusById\":{\"a\":\"STATUS_ACTIVE\",\"k9\":\"NO_SUCH_STATUS\",\"k10\":999,\"\uE000\":\"STATUS_UNKNOWN\"}}";
        assertProtoError(ProtoException.Kind.WIRE_FORMAT, () -> keyOnlyCodec.fromJson(withUnknownEnum));
        assertEquals(
            Map.of(3, active, 2, unknown),
            getField(keyOnlyIgnoreUnknown.fromJson(withUnknownEnum), "statusById"));
        assertProtoError(ProtoException.Kind.WIRE_FORMAT, () ->
            keyOnlyIgnoreUnknown.fromJson("{\"statusById\":{\"k9\":\"NO_SUCH_STATUS\",\"k9\":\"STATUS_ACTIVE\"}}"));

        // valueAdapter-only + non-String key sorts numerically (2 before 10).
        JsonCodec<Object> valOnlyCodec = bundle.jsonCodec("demo.ValueOnlyMapMsgJsonCodec");
        JsonCodec<Object> valOnlySorted = valOnlyCodec.withOptions(
            JsonOptions.builder().sortingMapKeys(true).build());

        Map<Integer, LocalDate> dateEntries = new LinkedHashMap<>();
        dateEntries.put(10, LocalDate.of(2025, 10, 10));
        dateEntries.put(2, LocalDate.of(2025, 2, 2));
        Object valMsg = bundle.newInstance("demo.ValueOnlyMapMsg");
        setField(valMsg, "dateById", dateEntries);

        String sortedDateJson = valOnlySorted.toJson(valMsg);
        assertEquals(
            "{\"dateById\":{\"2\":\"2025-02-02\",\"10\":\"2025-10-10\"}}",
            sortedDateJson);
        assertEquals(dateEntries, getField(valOnlyCodec.fromJson(sortedDateJson), "dateById"));
    }

    // ---- 12. Mixed adapted + unadapted @ProtoEnum with printingEnumsAsInts ----

    @Test
    void mixedAdaptedAndUnadaptedProtoEnumWithPrintingEnumsAsInts() throws Exception {
        LoadedBundle bundle = compileAndLoad(
            statusEnumSource(),
            statusCodeJsonAdapterSource(),
            src("demo.MixedEnumMsg", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.json.annotation.JsonField;

                @ProtoMessage
                public class MixedEnumMsg {
                  @ProtoField(number = 1)
                  @JsonField(adapter = StatusCodeJsonAdapter.class)
                  public Status adapted;

                  @ProtoField(number = 2)
                  public Status unadapted;
                }
                """));

        JsonCodec<Object> codec = bundle.jsonCodec("demo.MixedEnumMsgJsonCodec");
        JsonCodec<Object> intEnumCodec = codec.withOptions(
            JsonOptions.builder().printingEnumsAsInts(true).build());
        JsonCodec<Object> intEnumIncDefCodec = codec.withOptions(
            JsonOptions.builder().printingEnumsAsInts(true).includingDefaultValues(true).build());

        Object active = bundle.enumConstant("demo.Status", "ACTIVE");
        Object unknown = bundle.enumConstant("demo.Status", "UNKNOWN");

        Object msg = bundle.newInstance("demo.MixedEnumMsg");
        setField(msg, "adapted", active);
        setField(msg, "unadapted", active);
        String json = intEnumCodec.toJson(msg);
        assertEquals("{\"adapted\":\"s:a\",\"unadapted\":1}", json);
        Object decoded = intEnumCodec.fromJson(json);
        assertEquals(active, getField(decoded, "adapted"));
        assertEquals(active, getField(decoded, "unadapted"));

        Object zeroMsg = bundle.newInstance("demo.MixedEnumMsg");
        setField(zeroMsg, "adapted", unknown);
        setField(zeroMsg, "unadapted", unknown);
        assertEquals("{\"adapted\":\"s:u\",\"unadapted\":0}", intEnumIncDefCodec.toJson(zeroMsg));
    }

    // ---- 13. @JsonField(name) degenerate & escaped input paths ----

    @Test
    void degenerateCustomNameAndEscapedJsonFieldNames() throws Exception {
        LoadedBundle bundle = compileAndLoad(
            src("demo.DegenerateCustomName", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.json.annotation.JsonField;

                @ProtoMessage
                public class DegenerateCustomName {
                  @ProtoField(number = 1, name = "user_id")
                  @JsonField(name = "user_id")
                  public int userId;
                }
                """),
            src("demo.EscapedNameTarget", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.json.annotation.JsonField;

                @ProtoMessage
                public class EscapedNameTarget {
                  @ProtoField(number = 1, name = "user_id")
                  @JsonField(name = "user-id")
                  public int userId;

                  @ProtoField(number = 2)
                  @JsonField(name = "名称")
                  public String cjk;
                }
                """));

        String degSrc = bundle.generatedSource("demo.DegenerateCustomNameJsonCodec");
        assertFalse(degSrc.contains("KEY_1_PROTO"), degSrc);
        assertFalse(degSrc.contains("NAME_1_PROTO"), degSrc);
        assertFalse(degSrc.contains("_presNames"), degSrc);

        JsonCodec<Object> degCodec = bundle.jsonCodec("demo.DegenerateCustomNameJsonCodec");
        JsonCodec<Object> degPresProto = degCodec.withOptions(
            JsonOptions.builder().preservingProtoFieldNames(true).build());
        Object deg = bundle.newInstance("demo.DegenerateCustomName");
        setField(deg, "userId", 7);
        assertEquals("{\"user_id\":7}", degCodec.toJson(deg));
        assertEquals("{\"user_id\":7}", degPresProto.toJson(deg));
        assertEquals(7, getField(degCodec.fromJson("{\"user_id\":7}"), "userId"));
        assertProtoError(ProtoException.Kind.WIRE_FORMAT, () -> degCodec.fromJson("{\"userId\":7}"));

        JsonCodec<Object> escCodec = bundle.jsonCodec("demo.EscapedNameTargetJsonCodec");
        Object cjkDecoded = escCodec.fromJson("{\"\\u540d\\u79f0\":\"中文\"}");
        assertEquals("中文", getField(cjkDecoded, "cjk"));
        assertEquals(0, getField(cjkDecoded, "userId"));

        Object idDecoded = escCodec.fromJson("{\"user\\u002did\":42}");
        assertEquals(42, getField(idDecoded, "userId"));
        assertNull(getField(idDecoded, "cjk"));

        assertProtoError(ProtoException.Kind.WIRE_FORMAT,
            () -> escCodec.fromJson("{\"user\\u002did\":1,\"user_id\":2}"));
    }

    // ---- 14. Remaining edge cases ----

    @Test
    void remainingEdgeCasesSelfMessageOneofNullBranchBoxedZeroWktAndAny() throws Exception {
        LoadedBundle bundle = compileAndLoad(
            ProcessorTestSupport.localDateAdapter(),
            moneyMessageSource(),
            moneyJsonAdapterSource(),
            isoDateJsonAdapterSource(),
            intStringJsonAdapterSource(),
            instantEpochMilliJsonAdapterSource(),
            rawAnyJsonAdapterSource(),
            src("demo.OneofSelfMessageAndNull", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.annotation.ProtoOneof;
                import io.github.rawvoid.protovia.json.annotation.JsonUseAdapters;

                @ProtoMessage
                @JsonUseAdapters(MoneyJsonAdapter.class)
                public class OneofSelfMessageAndNull {
                  @ProtoOneof({
                    @ProtoOneof.Case(number = 1, of = Money.class, name = "money"),
                    @ProtoOneof.Case(number = 2, of = String.class, name = "note")
                  })
                  public Object choice;
                }
                """),
            src("demo.BoxedAdaptedInt", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.json.annotation.JsonField;

                @ProtoMessage
                public class BoxedAdaptedInt {
                  @ProtoField(number = 1)
                  @JsonField(adapter = IntStringJsonAdapter.class)
                  public Integer count;
                }
                """),
            src("demo.AdaptedWktFields", """
                package demo;
                import io.github.rawvoid.protovia.ProtoAny;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.json.annotation.JsonField;
                import java.time.Instant;

                @ProtoMessage
                public class AdaptedWktFields {
                  @ProtoField(number = 1)
                  @JsonField(adapter = InstantEpochMilliJsonAdapter.class)
                  public Instant timestamp;

                  @ProtoField(number = 2)
                  @JsonField(adapter = RawAnyJsonAdapter.class)
                  public ProtoAny anyValue;
                }
                """),
            src("demo.AnyPayload", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import io.github.rawvoid.protovia.annotation.ProtoUseAdapters;
                import io.github.rawvoid.protovia.json.annotation.JsonField;
                import java.time.LocalDate;

                @ProtoMessage
                @ProtoUseAdapters(LocalDateEpochDay.class)
                public class AnyPayload {
                  @ProtoField(number = 1, name = "event_date")
                  @JsonField(name = "event-date", adapter = IsoDateJsonAdapter.class)
                  public LocalDate eventDate;

                  @ProtoField(number = 2)
                  public String tag;
                }
                """));

        // selfMessage oneof adapted via @JsonUseAdapters + null branch (no conflict).
        String oneofSrc = bundle.generatedSource("demo.OneofSelfMessageAndNullJsonCodec");
        assertFalse(oneofSrc.contains("MoneyJsonCodec"), oneofSrc);
        JsonCodec<Object> oneofCodec = bundle.jsonCodec("demo.OneofSelfMessageAndNullJsonCodec");
        Object money = bundle.newMoney("4.20", "USD");
        Object oneofHost = bundle.newInstance("demo.OneofSelfMessageAndNull");
        setField(oneofHost, "choice", money);
        String moneyJson = "{\"money\":{\"amount\":\"4.20\",\"ccy\":\"USD\"}}";
        assertEquals(moneyJson, oneofCodec.toJson(oneofHost));
        assertEquals(money, getField(oneofCodec.fromJson(moneyJson), "choice"));
        assertEquals(money, getField(oneofCodec.fromJson(
            "{\"money\":{\"amount\":\"4.20\",\"ccy\":\"USD\"},\"note\":null}"), "choice"));
        assertEquals(money, getField(oneofCodec.fromJson(
            "{\"note\":null,\"money\":{\"amount\":\"4.20\",\"ccy\":\"USD\"}}"), "choice"));
        assertEquals("hi", getField(oneofCodec.fromJson("{\"money\":null,\"note\":\"hi\"}"), "choice"));
        assertProtoError(ProtoException.Kind.WIRE_FORMAT, () ->
            oneofCodec.fromJson("{\"money\":{\"amount\":\"4.20\",\"ccy\":\"USD\"},\"note\":\"hi\"}"));

        // Boxed scalar Integer adapted at 0 vs null under includingDefaultValues(false/true).
        JsonCodec<Object> boxedCodec = bundle.jsonCodec("demo.BoxedAdaptedIntJsonCodec");
        JsonCodec<Object> boxedIncDef = boxedCodec.withOptions(
            JsonOptions.builder().includingDefaultValues(true).build());
        Object zeroBoxed = bundle.newInstance("demo.BoxedAdaptedInt");
        setField(zeroBoxed, "count", 0);
        assertEquals("{\"count\":\"#0\"}", boxedCodec.toJson(zeroBoxed));
        assertEquals("{\"count\":\"#0\"}", boxedIncDef.toJson(zeroBoxed));
        assertEquals(0, getField(boxedCodec.fromJson("{\"count\":\"#0\"}"), "count"));

        Object nullBoxed = bundle.newInstance("demo.BoxedAdaptedInt");
        assertEquals("{}", boxedCodec.toJson(nullBoxed));
        assertEquals("{}", boxedIncDef.toJson(nullBoxed));
        assertNull(getField(boxedCodec.fromJson("{}"), "count"));
        assertNull(getField(boxedCodec.fromJson("{\"count\":null}"), "count"));

        // Single WKT fields (Instant and ProtoAny) bypass WKT codecs when adapted.
        String wktSrc = bundle.generatedSource("demo.AdaptedWktFieldsJsonCodec");
        assertFalse(wktSrc.contains("TimestampJsonCodec"), wktSrc);
        assertFalse(wktSrc.contains("AnyJsonCodec"), wktSrc);
        JsonCodec<Object> wktCodec = bundle.jsonCodec("demo.AdaptedWktFieldsJsonCodec");
        Instant ts = Instant.ofEpochMilli(1735689600123L);
        ProtoAny rawAny = new ProtoAny("example.com/demo.X", new byte[]{0x01, 0x0A, (byte) 0xFF});
        Object wktHost = bundle.newInstance("demo.AdaptedWktFields");
        setField(wktHost, "timestamp", ts);
        setField(wktHost, "anyValue", rawAny);
        String wktJson = wktCodec.toJson(wktHost);
        assertEquals("{\"timestamp\":\"1735689600123\",\"anyValue\":\"example.com/demo.X|010aff\"}", wktJson);
        Object wktDecoded = wktCodec.fromJson(wktJson);
        assertEquals(ts, getField(wktDecoded, "timestamp"));
        assertEquals(rawAny, getField(wktDecoded, "anyValue"));

        // AnyJsonCodec pack/unpack of a message with @JsonField(name) + JsonAdapter.
        ProtoCodec<Object> payloadProto = bundle.protoCodec("demo.AnyPayloadProtoCodec");
        JsonCodec<Object> payloadJson = bundle.jsonCodec("demo.AnyPayloadJsonCodec");
        JsonTypeRegistry registry = JsonTypeRegistry.builder()
            .add(payloadProto, payloadJson)
            .build();
        JsonCodec<ProtoAny> anyCodec = AnyJsonCodec.INSTANCE.withOptions(
            JsonOptions.builder().typeRegistry(registry).build());

        LocalDate eventDate = LocalDate.of(2025, 7, 4);
        Object payload = bundle.newInstance("demo.AnyPayload");
        setField(payload, "eventDate", eventDate);
        setField(payload, "tag", "holiday");
        ProtoAny packed = payloadProto.pack(payload);

        String anyJson = anyCodec.toJson(packed);
        assertEquals(
            "{\"@type\":\"type.googleapis.com/demo.AnyPayload\",\"event-date\":\"2025-07-04\",\"tag\":\"holiday\"}",
            anyJson);
        Object unpacked = payloadProto.unpack(anyCodec.fromJson(anyJson));
        assertEquals(eventDate, getField(unpacked, "eventDate"));
        assertEquals("holiday", getField(unpacked, "tag"));

        Object unpackedFromProtoName = payloadProto.unpack(anyCodec.fromJson(
            "{\"@type\":\"type.googleapis.com/demo.AnyPayload\",\"event_date\":\"2025-07-04\",\"tag\":\"holiday\"}"));
        assertEquals(eventDate, getField(unpackedFromProtoName, "eventDate"));
        assertProtoError(ProtoException.Kind.WIRE_FORMAT, () -> anyCodec.fromJson(
            "{\"@type\":\"type.googleapis.com/demo.AnyPayload\",\"eventDate\":\"2025-07-04\"}"));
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

    private static JavaFileObject isoDateJsonAdapterSource() {
        return src("demo.IsoDateJsonAdapter", """
            package demo;
            import io.github.rawvoid.protovia.ProtoException;
            import io.github.rawvoid.protovia.json.JsonStringAdapter;
            import java.time.LocalDate;
            import java.time.format.DateTimeParseException;

            public final class IsoDateJsonAdapter implements JsonStringAdapter<LocalDate> {
              public static final IsoDateJsonAdapter INSTANCE = new IsoDateJsonAdapter();
              private IsoDateJsonAdapter() {}
              @Override public String toJsonString(LocalDate value) {
                return value.toString();
              }
              @Override public LocalDate fromJsonString(String value) {
                try {
                  return LocalDate.parse(value);
                } catch (DateTimeParseException e) {
                  throw ProtoException.wireFormat("invalid ISO date: " + value, e);
                }
              }
            }
            """);
    }

    private static JavaFileObject upperUuidJsonAdapterSource() {
        return src("demo.UpperUuidJsonAdapter", """
            package demo;
            import io.github.rawvoid.protovia.ProtoException;
            import io.github.rawvoid.protovia.json.JsonStringAdapter;
            import java.util.Locale;
            import java.util.UUID;

            public final class UpperUuidJsonAdapter implements JsonStringAdapter<UUID> {
              public static final UpperUuidJsonAdapter INSTANCE = new UpperUuidJsonAdapter();
              private UpperUuidJsonAdapter() {}
              @Override public String toJsonString(UUID value) {
                return value.toString().toUpperCase(Locale.ROOT);
              }
              @Override public UUID fromJsonString(String value) {
                try {
                  return UUID.fromString(value);
                } catch (IllegalArgumentException e) {
                  throw ProtoException.wireFormat("invalid UUID: " + value, e);
                }
              }
            }
            """);
    }

    private static JavaFileObject bigDecimalDollarJsonAdapterSource() {
        return src("demo.BigDecimalDollarJsonAdapter", """
            package demo;
            import io.github.rawvoid.protovia.ProtoException;
            import io.github.rawvoid.protovia.json.JsonStringAdapter;
            import java.math.BigDecimal;

            public final class BigDecimalDollarJsonAdapter implements JsonStringAdapter<BigDecimal> {
              public static final BigDecimalDollarJsonAdapter INSTANCE = new BigDecimalDollarJsonAdapter();
              private BigDecimalDollarJsonAdapter() {}
              @Override public String toJsonString(BigDecimal value) {
                return "$" + value.toPlainString();
              }
              @Override public BigDecimal fromJsonString(String value) {
                if (!value.startsWith("$")) {
                  throw ProtoException.wireFormat("expected leading '$': " + value);
                }
                try {
                  return new BigDecimal(value.substring(1));
                } catch (NumberFormatException e) {
                  throw ProtoException.wireFormat("invalid decimal: " + value, e);
                }
              }
            }
            """);
    }

    private static JavaFileObject moneyMessageSource() {
        return src("demo.Money", """
            package demo;
            import io.github.rawvoid.protovia.annotation.ProtoField;
            import io.github.rawvoid.protovia.annotation.ProtoMessage;
            import java.util.Objects;

            @ProtoMessage
            public class Money {
              @ProtoField(number = 1) public String rawAmount;
              @ProtoField(number = 2) public String currencyCode;

              public Money() {}

              public Money(String rawAmount, String currencyCode) {
                this.rawAmount = rawAmount;
                this.currencyCode = currencyCode;
              }

              @Override public boolean equals(Object o) {
                return o instanceof Money other
                    && Objects.equals(rawAmount, other.rawAmount)
                    && Objects.equals(currencyCode, other.currencyCode);
              }

              @Override public int hashCode() {
                return Objects.hash(rawAmount, currencyCode);
              }
            }
            """);
    }

    private static JavaFileObject moneyJsonAdapterSource() {
        return src("demo.MoneyJsonAdapter", """
            package demo;
            import io.github.rawvoid.protovia.ProtoException;
            import io.github.rawvoid.protovia.json.JsonAdapter;
            import io.github.rawvoid.protovia.json.io.JsonReader;
            import io.github.rawvoid.protovia.json.io.JsonWriter;

            public final class MoneyJsonAdapter implements JsonAdapter<Money> {
              public static final MoneyJsonAdapter INSTANCE = new MoneyJsonAdapter();
              private MoneyJsonAdapter() {}

              @Override public void writeTo(JsonWriter writer, Money value) {
                if (value.rawAmount == null || value.currencyCode == null) {
                  throw ProtoException.encodeError("Money fields must not be null");
                }
                writer.beginObject();
                writer.writeFieldName("amount");
                writer.writeString(value.rawAmount);
                writer.writeFieldName("ccy");
                writer.writeString(value.currencyCode);
                writer.endObject();
              }

              @Override public Money readFrom(JsonReader reader) {
                String amount = null;
                String ccy = null;
                reader.beginObject();
                while (reader.nextField()) {
                  String name = reader.fieldName();
                  switch (name) {
                    case "amount" -> amount = reader.readString();
                    case "ccy" -> ccy = reader.readString();
                    default -> throw ProtoException.wireFormat("unknown Money field: " + name);
                  }
                }
                reader.endObject();
                if (amount == null || ccy == null) {
                  throw ProtoException.wireFormat("missing Money field");
                }
                return new Money(amount, ccy);
              }
            }
            """);
    }

    private static JavaFileObject hexBytesJsonAdapterSource() {
        return src("demo.HexBytesJsonAdapter", """
            package demo;
            import io.github.rawvoid.protovia.ProtoException;
            import io.github.rawvoid.protovia.json.JsonStringAdapter;
            import java.util.HexFormat;

            public final class HexBytesJsonAdapter implements JsonStringAdapter<byte[]> {
              public static final HexBytesJsonAdapter INSTANCE = new HexBytesJsonAdapter();
              private static final HexFormat HEX = HexFormat.of();
              private HexBytesJsonAdapter() {}
              @Override public String toJsonString(byte[] value) {
                return HEX.formatHex(value);
              }
              @Override public byte[] fromJsonString(String value) {
                try {
                  return HEX.parseHex(value);
                } catch (IllegalArgumentException e) {
                  throw ProtoException.wireFormat("invalid hex bytes: " + value, e);
                }
              }
            }
            """);
    }

    private static JavaFileObject intStringJsonAdapterSource() {
        return src("demo.IntStringJsonAdapter", """
            package demo;
            import io.github.rawvoid.protovia.ProtoException;
            import io.github.rawvoid.protovia.json.JsonAdapter;
            import io.github.rawvoid.protovia.json.io.JsonReader;
            import io.github.rawvoid.protovia.json.io.JsonWriter;

            public final class IntStringJsonAdapter implements JsonAdapter<Integer> {
              public static final IntStringJsonAdapter INSTANCE = new IntStringJsonAdapter();
              private IntStringJsonAdapter() {}
              @Override public void writeTo(JsonWriter writer, Integer value) {
                writer.writeString("#" + value);
              }
              @Override public Integer readFrom(JsonReader reader) {
                String s = reader.readString();
                if (!s.startsWith("#")) {
                  throw ProtoException.wireFormat("expected '#': " + s);
                }
                try {
                  return Integer.parseInt(s.substring(1));
                } catch (NumberFormatException e) {
                  throw ProtoException.wireFormat("invalid int: " + s, e);
                }
              }
            }
            """);
    }

    private static JavaFileObject statusCodeJsonAdapterSource() {
        return src("demo.StatusCodeJsonAdapter", """
            package demo;
            import io.github.rawvoid.protovia.ProtoException;
            import io.github.rawvoid.protovia.json.JsonAdapter;
            import io.github.rawvoid.protovia.json.io.JsonReader;
            import io.github.rawvoid.protovia.json.io.JsonWriter;

            public final class StatusCodeJsonAdapter implements JsonAdapter<Status> {
              public static final StatusCodeJsonAdapter INSTANCE = new StatusCodeJsonAdapter();
              private StatusCodeJsonAdapter() {}
              @Override public void writeTo(JsonWriter writer, Status value) {
                switch (value) {
                  case UNKNOWN -> writer.writeString("s:u");
                  case ACTIVE -> writer.writeString("s:a");
                  case UNRECOGNIZED -> throw ProtoException.encodeError("cannot encode UNRECOGNIZED");
                }
              }
              @Override public Status readFrom(JsonReader reader) {
                String s = reader.readString();
                return switch (s) {
                  case "s:u" -> Status.UNKNOWN;
                  case "s:a" -> Status.ACTIVE;
                  case "s:null" -> null;
                  default -> throw ProtoException.wireFormat("unknown status code: " + s);
                };
              }
            }
            """);
    }

    private static JavaFileObject codePointKeyAdapterSource() {
        return src("demo.CodePointKeyAdapter", """
            package demo;
            import io.github.rawvoid.protovia.ProtoException;
            import io.github.rawvoid.protovia.json.JsonStringAdapter;

            public final class CodePointKeyAdapter implements JsonStringAdapter<Integer> {
              public static final CodePointKeyAdapter INSTANCE = new CodePointKeyAdapter();
              private CodePointKeyAdapter() {}
              @Override public String toJsonString(Integer value) {
                if (value == Integer.MIN_VALUE) {
                  return null;
                }
                return switch (value) {
                  case 1 -> "\uD83D\uDE00";
                  case 2 -> "\uE000";
                  case 3 -> "a";
                  default -> "k" + value;
                };
              }
              @Override public Integer fromJsonString(String value) {
                return switch (value) {
                  case "\uD83D\uDE00" -> 1;
                  case "\uE000" -> 2;
                  case "a" -> 3;
                  case "NULL" -> null;
                  default -> {
                    if (!value.startsWith("k")) {
                      throw ProtoException.wireFormat("invalid key: " + value);
                    }
                    try {
                      yield Integer.parseInt(value.substring(1));
                    } catch (NumberFormatException e) {
                      throw ProtoException.wireFormat("invalid key int: " + value, e);
                    }
                  }
                };
              }
            }
            """);
    }

    private static JavaFileObject instantEpochMilliJsonAdapterSource() {
        return src("demo.InstantEpochMilliJsonAdapter", """
            package demo;
            import io.github.rawvoid.protovia.ProtoException;
            import io.github.rawvoid.protovia.json.JsonStringAdapter;
            import java.time.Instant;

            public final class InstantEpochMilliJsonAdapter implements JsonStringAdapter<Instant> {
              public static final InstantEpochMilliJsonAdapter INSTANCE = new InstantEpochMilliJsonAdapter();
              private InstantEpochMilliJsonAdapter() {}
              @Override public String toJsonString(Instant value) {
                return Long.toString(value.toEpochMilli());
              }
              @Override public Instant fromJsonString(String value) {
                try {
                  return Instant.ofEpochMilli(Long.parseLong(value));
                } catch (NumberFormatException e) {
                  throw ProtoException.wireFormat("invalid epoch millis: " + value, e);
                }
              }
            }
            """);
    }

    private static JavaFileObject nullableJsonStringDateAdapterSource() {
        return src("demo.NullableJsonStringDateAdapter", """
            package demo;
            import io.github.rawvoid.protovia.json.JsonStringAdapter;
            import java.time.LocalDate;

            public final class NullableJsonStringDateAdapter implements JsonStringAdapter<LocalDate> {
              public static final NullableJsonStringDateAdapter INSTANCE = new NullableJsonStringDateAdapter();
              private static final LocalDate SENTINEL = LocalDate.of(1900, 1, 1);
              private NullableJsonStringDateAdapter() {}
              @Override public String toJsonString(LocalDate value) {
                return SENTINEL.equals(value) ? null : value.toString();
              }
              @Override public LocalDate fromJsonString(String value) {
                return "NULL".equals(value) ? null : LocalDate.parse(value);
              }
            }
            """);
    }

    private static JavaFileObject nullReturningDateAdapterSource() {
        return src("demo.NullReturningDateAdapter", """
            package demo;
            import io.github.rawvoid.protovia.json.JsonAdapter;
            import io.github.rawvoid.protovia.json.io.JsonReader;
            import io.github.rawvoid.protovia.json.io.JsonWriter;
            import java.time.LocalDate;

            public final class NullReturningDateAdapter implements JsonAdapter<LocalDate> {
              public static final NullReturningDateAdapter INSTANCE = new NullReturningDateAdapter();
              private NullReturningDateAdapter() {}
              @Override public void writeTo(JsonWriter writer, LocalDate value) {
                writer.writeString(value.toString());
              }
              @Override public LocalDate readFrom(JsonReader reader) {
                reader.skipValue();
                return null;
              }
            }
            """);
    }

    private static JavaFileObject rawAnyJsonAdapterSource() {
        return src("demo.RawAnyJsonAdapter", """
            package demo;
            import io.github.rawvoid.protovia.ProtoAny;
            import io.github.rawvoid.protovia.ProtoException;
            import io.github.rawvoid.protovia.json.JsonStringAdapter;
            import java.util.HexFormat;

            public final class RawAnyJsonAdapter implements JsonStringAdapter<ProtoAny> {
              public static final RawAnyJsonAdapter INSTANCE = new RawAnyJsonAdapter();
              private static final HexFormat HEX = HexFormat.of();
              private RawAnyJsonAdapter() {}
              @Override public String toJsonString(ProtoAny value) {
                return value.typeUrl() + "|" + HEX.formatHex(value.value());
              }
              @Override public ProtoAny fromJsonString(String value) {
                int sep = value.indexOf('|');
                if (sep < 0) {
                  throw ProtoException.wireFormat("expected '|' separator: " + value);
                }
                try {
                  return new ProtoAny(value.substring(0, sep), HEX.parseHex(value.substring(sep + 1)));
                } catch (IllegalArgumentException e) {
                  throw ProtoException.wireFormat("invalid raw any: " + value, e);
                }
              }
            }
            """);
    }

    private static JavaFileObject prefixDateAdapterSource(String pkg, String simpleName, String prefix) {
        return src(pkg + "." + simpleName, """
            package %s;
            import io.github.rawvoid.protovia.ProtoException;
            import io.github.rawvoid.protovia.json.JsonStringAdapter;
            import java.time.LocalDate;

            public final class %s implements JsonStringAdapter<LocalDate> {
              public static final %s INSTANCE = new %s();
              private %s() {}
              @Override public String toJsonString(LocalDate value) {
                return "%s" + value;
              }
              @Override public LocalDate fromJsonString(String value) {
                if (!value.startsWith("%s")) {
                  throw ProtoException.wireFormat("expected prefix %s: " + value);
                }
                return LocalDate.parse(value.substring("%s".length()));
              }
            }
            """.formatted(pkg, simpleName, simpleName, simpleName, simpleName, prefix, prefix, prefix, prefix));
    }

    // ---- Compile & load helper ----

    private static LoadedBundle compileAndLoad(JavaFileObject... files) throws IOException {
        Compilation compilation = javac()
            .withOptions(STRICT_UNCHECKED)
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
        ClassLoader loader = new ByteArrayClassLoader(JsonAdapterRuntimeTest.class.getClassLoader(), classBytes);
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

        Object newMoney(String rawAmount, String currencyCode) throws Exception {
            Constructor<?> ctor = loadClass("demo.Money").getDeclaredConstructor(String.class, String.class);
            ctor.setAccessible(true);
            return ctor.newInstance(rawAmount, currencyCode);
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

        Object invokeStatic(String fqcn, String method, Class<?>[] paramTypes, Object... args) throws Exception {
            Method m = loadClass(fqcn).getDeclaredMethod(method, paramTypes);
            m.setAccessible(true);
            return m.invoke(null, args);
        }

        String generatedSource(String fqcn) throws IOException {
            return compilation.generatedSourceFile(fqcn).orElseThrow().getCharContent(false).toString();
        }
    }

    private static Object buildBuilderDto(Class<?> dtoClass, LocalDate birthDate, String label) throws Exception {
        Object builder = dtoClass.getMethod("create").invoke(null);
        builder.getClass().getMethod("withBirthDate", LocalDate.class).invoke(builder, birthDate);
        builder.getClass().getMethod("withLabel", String.class).invoke(builder, label);
        return builder.getClass().getMethod("finish").invoke(builder);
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

    private static void assertProtoError(ProtoException.Kind expected, Runnable action) {
        ProtoException ex = assertThrows(ProtoException.class, action::run);
        assertEquals(expected, ex.kind(), () -> "expected " + expected + " but got " + ex.kind() + ": " + ex.getMessage());
    }
}
