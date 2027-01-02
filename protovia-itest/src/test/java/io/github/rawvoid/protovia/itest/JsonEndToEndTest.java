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

package io.github.rawvoid.protovia.itest;

import io.github.rawvoid.protovia.ProtoException;
import io.github.rawvoid.protovia.Protovia;
import io.github.rawvoid.protovia.itest.model.Address;
import io.github.rawvoid.protovia.itest.model.CollidingNamesPojo;
import io.github.rawvoid.protovia.itest.model.CollidingNamesRecord;
import io.github.rawvoid.protovia.itest.model.FactoryUser;
import io.github.rawvoid.protovia.itest.model.ImmutableUser;
import io.github.rawvoid.protovia.itest.model.NodeA;
import io.github.rawvoid.protovia.itest.model.NodeB;
import io.github.rawvoid.protovia.itest.model.SelfMapNode;
import io.github.rawvoid.protovia.itest.model.SelfMapNodeJsonCodec;
import io.github.rawvoid.protovia.itest.model.SortedByField;
import io.github.rawvoid.protovia.itest.model.SortedByType;
import io.github.rawvoid.protovia.itest.model.Status;
import io.github.rawvoid.protovia.itest.model.UserRecord;
import io.github.rawvoid.protovia.itest.model.ValueUser;
import io.github.rawvoid.protovia.itest.model.WideSplitPojo;
import io.github.rawvoid.protovia.itest.model.WideSplitPojoJsonCodec;
import io.github.rawvoid.protovia.itest.model.WideSplitRecord;
import io.github.rawvoid.protovia.itest.model.WideSplitRecordJsonCodec;
import io.github.rawvoid.protovia.itest.model.detpkg.PackagedMaps;
import io.github.rawvoid.protovia.itest.model.json.JsonAdaptedRecord;
import io.github.rawvoid.protovia.itest.model.json.JsonLombokOrder;
import io.github.rawvoid.protovia.itest.model.json.JsonMixinChild;
import io.github.rawvoid.protovia.itest.model.json.MoneyAmount;
import io.github.rawvoid.protovia.itest.model.json.MoneyJsonAdapter;
import io.github.rawvoid.protovia.itest.model.json.MoneyProtoAdapter;
import io.github.rawvoid.protovia.itest.model.json.TagKey;
import io.github.rawvoid.protovia.itest.model.json.TagKeyJsonAdapter;
import io.github.rawvoid.protovia.itest.model.json.TagKeyProtoAdapter;
import io.github.rawvoid.protovia.json.JsonCodec;
import io.github.rawvoid.protovia.json.JsonOptions;
import io.github.rawvoid.protovia.json.ProtoviaJson;
import io.github.rawvoid.protovia.json.io.JsonReader;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * End-to-end integration tests for generated JSON codecs, custom binary/JSON adapters,
 * Lombok builders, mixin inheritance, wide split codecs, colliding names, cyclic graphs,
 * safety limits, deterministic map key ordering, and package-private entities.
 *
 * @author Rawvoid
 */
class JsonEndToEndTest {

    @Test
    void lombokOrderAndValueUserJsonRoundTrip() {
        Map<TagKey, MoneyAmount> fees = new LinkedHashMap<>();
        fees.put(new TagKey("tax", "vat"), new MoneyAmount("USD", 150));
        fees.put(new TagKey("ship", "express"), new MoneyAmount("EUR", 500));

        JsonLombokOrder order = JsonLombokOrder.builder()
            .orderId("ORD-42")
            .total(new MoneyAmount("USD", 1299))
            .discount(Optional.of(new MoneyAmount("USD", 100)))
            .lineTotals(List.of(new MoneyAmount("USD", 699), new MoneyAmount("USD", 600)))
            .feeBreakdown(fees)
            .build();

        String json = ProtoviaJson.toJson(order);
        assertTrue(json.contains("\"orderId\":\"ORD-42\""));
        assertTrue(json.contains("\"totalAmount\":\"USD:1299\""));
        assertTrue(json.contains("\"discount\":{\"currency\":\"USD\",\"minorUnits\":\"100\"}"));
        assertTrue(json.contains("\"lineTotals\":[\"USD:699\",\"USD:600\"]"));
        assertTrue(json.contains("\"tax/vat\":{\"currency\":\"USD\",\"minorUnits\":\"150\"}"));
        assertTrue(json.contains("\"ship/express\":{\"currency\":\"EUR\",\"minorUnits\":\"500\"}"));
        assertFalse(json.contains("|"));
        assertFalse(json.contains("::"));

        JsonLombokOrder restored = ProtoviaJson.fromJson(json, JsonLombokOrder.class);
        assertEquals(order, restored);

        byte[] wire = Protovia.toBytes(order);
        String wireText = new String(wire, StandardCharsets.UTF_8);
        assertTrue(wireText.contains("USD|1299"));
        assertTrue(wireText.contains("USD|100"));
        assertTrue(wireText.contains("tax::vat"));
        assertFalse(wireText.contains("USD:1299"));
        assertFalse(wireText.contains("tax/vat"));
        assertFalse(wireText.contains("\"currency\""));
        assertEquals(order, Protovia.fromBytes(wire, JsonLombokOrder.class));

        JsonLombokOrder noDiscount = JsonLombokOrder.builder()
            .orderId("ORD-43")
            .total(new MoneyAmount("GBP", 250))
            .discount(Optional.empty())
            .lineTotals(List.of())
            .feeBreakdown(Map.of())
            .build();
        String noDiscountJson = ProtoviaJson.toJson(noDiscount);
        assertFalse(noDiscountJson.contains("\"discount\""));
        assertEquals(noDiscount, ProtoviaJson.fromJson(noDiscountJson, JsonLombokOrder.class));

        ValueUser user = ValueUser.builder().name("Bob").age(25).build();
        assertEquals(user, ProtoviaJson.fromJson(ProtoviaJson.toJson(user), ValueUser.class));
    }

    @Test
    void dualTrackBinaryAndJsonCoexistenceAndDeterministicAdaptedMap() {
        Map<TagKey, MoneyAmount> adjustments = new LinkedHashMap<>();
        adjustments.put(new TagKey("z", "2"), new MoneyAmount("USD", 20));
        adjustments.put(new TagKey("m", "3"), new MoneyAmount("USD", 30));
        adjustments.put(new TagKey("a", "10"), new MoneyAmount("USD", 10));
        adjustments.put(new TagKey("a", "1"), new MoneyAmount("USD", 1));

        JsonAdaptedRecord original = new JsonAdaptedRecord(
            new MoneyAmount("USD", 1299),
            adjustments,
            Optional.of(new MoneyAmount("USD", 104)),
            new JsonAdaptedRecord.FlatAmount(new MoneyAmount("GBP", 500)));

        byte[] wire = Protovia.toBytes(original);
        String wireText = new String(wire, StandardCharsets.UTF_8);
        assertTrue(wireText.contains("USD|1299"));
        assertTrue(wireText.contains("GBP|500"));
        assertTrue(wireText.contains("a::1"));
        assertTrue(wireText.contains("z::2"));
        assertFalse(wireText.contains("USD:1299"));
        assertFalse(wireText.contains("a/1"));

        String json = ProtoviaJson.toJson(original);
        assertTrue(json.contains("\"标签_\\\"价格\\\"\":"));
        assertTrue(json.contains("\"USD:1299\""));
        assertTrue(json.contains("\"tax\":\"USD:104\""));
        assertTrue(json.contains("\"flatAmount\":\"GBP:500\""));
        assertFalse(json.contains("USD|1299"));
        assertFalse(json.contains("a::1"));

        int idxA1 = json.indexOf("\"a/1\"");
        int idxA10 = json.indexOf("\"a/10\"");
        int idxM3 = json.indexOf("\"m/3\"");
        int idxZ2 = json.indexOf("\"z/2\"");
        assertTrue(idxA1 >= 0 && idxA1 < idxA10 && idxA10 < idxM3 && idxM3 < idxZ2,
            "expected deterministic JSON key order a/1 < a/10 < m/3 < z/2 in: " + json);

        JsonAdaptedRecord fromWire = Protovia.fromBytes(wire, JsonAdaptedRecord.class);
        JsonAdaptedRecord fromJson = ProtoviaJson.fromJson(json, JsonAdaptedRecord.class);
        assertEquals(original, fromWire);
        assertEquals(original, fromJson);
        assertEquals(fromWire, fromJson);

        JsonAdaptedRecord noteRecord = new JsonAdaptedRecord(
            new MoneyAmount("EUR", 99),
            Map.of(),
            Optional.empty(),
            new JsonAdaptedRecord.Note("memo"));
        String noteJson = ProtoviaJson.toJson(noteRecord);
        assertTrue(noteJson.contains("\"note\":\"memo\""));
        assertFalse(noteJson.contains("\"tax\""));
        assertEquals(noteRecord, ProtoviaJson.fromJson(noteJson, JsonAdaptedRecord.class));
        assertEquals(noteRecord, Protovia.fromBytes(Protovia.toBytes(noteRecord), JsonAdaptedRecord.class));
    }

    @Test
    void adapterValidationRejectsMalformedInput() {
        assertEquals(ProtoException.Kind.DECODE_ERROR,
            assertThrows(ProtoException.class, () -> MoneyJsonAdapter.INSTANCE.fromJsonString("USD|100")).kind());
        assertEquals(ProtoException.Kind.DECODE_ERROR,
            assertThrows(ProtoException.class, () -> MoneyJsonAdapter.INSTANCE.fromJsonString("USD:bad")).kind());
        assertEquals(ProtoException.Kind.DECODE_ERROR,
            assertThrows(ProtoException.class, () -> MoneyProtoAdapter.INSTANCE.fromWire("USD:100")).kind());
        assertEquals(ProtoException.Kind.DECODE_ERROR,
            assertThrows(ProtoException.class, () -> TagKeyJsonAdapter.INSTANCE.fromJsonString("a::b")).kind());
        assertEquals(ProtoException.Kind.DECODE_ERROR,
            assertThrows(ProtoException.class, () -> TagKeyJsonAdapter.INSTANCE.fromJsonString("a/b/c")).kind());
        assertEquals(ProtoException.Kind.DECODE_ERROR,
            assertThrows(ProtoException.class, () -> TagKeyProtoAdapter.INSTANCE.fromWire("a/b")).kind());

        ProtoException jsonError = assertThrows(ProtoException.class,
            () -> ProtoviaJson.fromJson("{\"totalAmount\":\"USD|1299\"}", JsonLombokOrder.class));
        assertEquals(ProtoException.Kind.DECODE_ERROR, jsonError.kind());

        ProtoException mapKeyError = assertThrows(ProtoException.class,
            () -> ProtoviaJson.fromJson("{\"extras\":{\"tax::vat\":\"USD:1\"}}", JsonMixinChild.class));
        assertEquals(ProtoException.Kind.DECODE_ERROR, mapKeyError.kind());
    }

    @Test
    void mixinChildInheritsAdaptersAndCustomJsonFieldName() {
        JsonMixinChild child = new JsonMixinChild();
        child.setTotal(new MoneyAmount("JPY", 4500));
        child.setLabel("mixin");
        child.setExtras(Map.of(new TagKey("tax", "local"), new MoneyAmount("JPY", 450)));

        String json = ProtoviaJson.toJson(child);
        assertTrue(json.contains("\"baseTotal\":\"JPY:4500\""));
        assertTrue(json.contains("\"label\":\"mixin\""));
        assertTrue(json.contains("\"extras\":{\"tax/local\":\"JPY:450\"}"));
        assertFalse(json.contains("\"total\""));
        assertFalse(json.contains("|"));
        assertFalse(json.contains("::"));

        JsonMixinChild fromJson = ProtoviaJson.fromJson(json, JsonMixinChild.class);
        assertEquals(new MoneyAmount("JPY", 4500), fromJson.getTotal());
        assertEquals("mixin", fromJson.getLabel());
        assertEquals(Map.of(new TagKey("tax", "local"), new MoneyAmount("JPY", 450)), fromJson.getExtras());

        byte[] wire = Protovia.toBytes(child);
        String wireText = new String(wire, StandardCharsets.UTF_8);
        assertTrue(wireText.contains("JPY|4500"));
        assertTrue(wireText.contains("tax::local"));
        JsonMixinChild fromWire = Protovia.fromBytes(wire, JsonMixinChild.class);
        assertEquals(new MoneyAmount("JPY", 4500), fromWire.getTotal());
        assertEquals("mixin", fromWire.getLabel());
        assertEquals(Map.of(new TagKey("tax", "local"), new MoneyAmount("JPY", 450)), fromWire.getExtras());
    }

    @Test
    void wideSplitPojoAndRecordJsonRoundTripAndSplitHelpers() {
        assertTrue(hasDeclaredMethod(WideSplitPojoJsonCodec.class, "_writeTo_0"));
        assertTrue(hasDeclaredMethod(WideSplitPojoJsonCodec.class, "_matchFieldUtf8"));
        assertTrue(hasDeclaredMethod(WideSplitPojoJsonCodec.class, "_matchFieldStr"));
        assertTrue(hasDeclaredMethod(WideSplitPojoJsonCodec.class, "_matchField_0_utf8"));
        assertTrue(hasDeclaredMethod(WideSplitPojoJsonCodec.class, "_matchField_0_str"));
        assertTrue(hasDeclaredMethod(WideSplitPojoJsonCodec.class, "_readChunk_0_utf8"));
        assertTrue(hasDeclaredMethod(WideSplitPojoJsonCodec.class, "_readChunk_0_str"));
        assertTrue(hasDeclaredMethod(WideSplitPojoJsonCodec.class, "readFromUtf8"));
        assertTrue(hasDeclaredMethod(WideSplitPojoJsonCodec.class, "readFromStr"));
        assertTrue(hasDeclaredMethod(WideSplitRecordJsonCodec.class, "_writeTo_0"));
        assertTrue(hasDeclaredMethod(WideSplitRecordJsonCodec.class, "_matchFieldUtf8"));
        assertTrue(hasDeclaredMethod(WideSplitRecordJsonCodec.class, "_matchFieldStr"));
        assertTrue(hasDeclaredMethod(WideSplitRecordJsonCodec.class, "_matchField_0_utf8"));
        assertTrue(hasDeclaredMethod(WideSplitRecordJsonCodec.class, "_matchField_0_str"));
        assertTrue(hasDeclaredMethod(WideSplitRecordJsonCodec.class, "_readChunk_0_utf8"));
        assertTrue(hasDeclaredMethod(WideSplitRecordJsonCodec.class, "_readChunk_0_str"));
        assertTrue(hasDeclaredMethod(WideSplitRecordJsonCodec.class, "readFromUtf8"));
        assertTrue(hasDeclaredMethod(WideSplitRecordJsonCodec.class, "readFromStr"));

        WideSplitPojo pojo = new WideSplitPojo();
        pojo.f1 = 101;
        pojo.f2 = "hello";
        pojo.f3 = Status.ACTIVE;
        pojo.f4 = List.of(1, 2, 3);
        pojo.f5 = new int[]{10, 20, 30};
        pojo.f6 = linked("b", 2, "a", 1);
        pojo.f7 = Optional.of("opt-val");
        pojo.f8 = new Address("Paris", "Rue de Rivoli");
        pojo.f9 = List.of(1.5, 2.5);
        pojo.f10 = 999_999_999L;
        pojo.f31 = true;
        pojo.f50 = "mid";
        pojo.f56 = Status.BANNED;
        pojo.f57 = List.of("x", "y");
        pojo.f58 = new int[]{7, 8};
        pojo.f59 = Map.of("k", 42);
        pojo.f60 = "tail";
        pojo.f75 = 75_000_000_000L;
        pojo.f85 = "chunk2-tail";

        String pojoJson = ProtoviaJson.toJson(pojo);
        assertTrue(pojoJson.indexOf("\"a\":1") < pojoJson.indexOf("\"b\":2"));
        WideSplitPojo pojoBack = ProtoviaJson.fromJson(pojoJson, WideSplitPojo.class);
        assertEquals(101, pojoBack.f1);
        assertEquals("hello", pojoBack.f2);
        assertEquals(Status.ACTIVE, pojoBack.f3);
        assertEquals(List.of(1, 2, 3), pojoBack.f4);
        assertArrayEquals(new int[]{10, 20, 30}, pojoBack.f5);
        assertEquals(Map.of("a", 1, "b", 2), pojoBack.f6);
        assertEquals(Optional.of("opt-val"), pojoBack.f7);
        assertEquals(new Address("Paris", "Rue de Rivoli"), pojoBack.f8);
        assertEquals(List.of(1.5, 2.5), pojoBack.f9);
        assertEquals(999_999_999L, pojoBack.f10);
        assertTrue(pojoBack.f31);
        assertEquals("mid", pojoBack.f50);
        assertEquals(Status.BANNED, pojoBack.f56);
        assertEquals(List.of("x", "y"), pojoBack.f57);
        assertArrayEquals(new int[]{7, 8}, pojoBack.f58);
        assertEquals(Map.of("k", 42), pojoBack.f59);
        assertEquals("tail", pojoBack.f60);
        assertEquals(75_000_000_000L, pojoBack.f75);
        assertEquals("chunk2-tail", pojoBack.f85);

        WideSplitRecord rec = new WideSplitRecord(
            10, "first", Status.ACTIVE, List.of(1, 2), new int[]{100, 200},
            linked("z", 26, "a", 1), Optional.of("opt1"), new Address("NYC", "5th Ave"),
            0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0,
            null, null, null, null, null, null, null, null, null, null,
            true, false, false, false, false,
            0, 0, 0, 0, 0,
            0, 0, 0, 0, 0,
            null, null, null, null, "fifty",
            0, 0, 0, 0, 0,
            Status.BANNED, List.of("tag1"), new int[]{7, 8}, Map.of("k", 42), "end1",
            0, 0, 0, 0, 0, 0, 0, 0, 0, 0,
            0L, 0L, 0L, 0L, 75_000_000_000L,
            false, false, false, false, false,
            null, null, null, null, "rec-tail",
            null, "transient");

        String recJson = ProtoviaJson.toJson(rec);
        assertTrue(recJson.indexOf("\"a\":1") < recJson.indexOf("\"z\":26"));
        WideSplitRecord recBack = ProtoviaJson.fromJson(recJson, WideSplitRecord.class);
        assertEquals(10, recBack.f1());
        assertEquals("first", recBack.f2());
        assertEquals(Status.ACTIVE, recBack.f3());
        assertEquals(List.of(1, 2), recBack.f4());
        assertArrayEquals(new int[]{100, 200}, recBack.f5());
        assertEquals(Map.of("a", 1, "z", 26), recBack.f6());
        assertEquals(Optional.of("opt1"), recBack.f7());
        assertEquals(new Address("NYC", "5th Ave"), recBack.f8());
        assertTrue(recBack.f31());
        assertEquals("fifty", recBack.f50());
        assertEquals(Status.BANNED, recBack.f56());
        assertEquals(List.of("tag1"), recBack.f57());
        assertArrayEquals(new int[]{7, 8}, recBack.f58());
        assertEquals(Map.of("k", 42), recBack.f59());
        assertEquals("end1", recBack.f60());
        assertEquals(75_000_000_000L, recBack.f75());
        assertEquals("rec-tail", recBack.f85());
        assertNull(recBack.transientNote());
    }

    @Test
    void collidingNamesPojoAndRecordJsonRoundTrip() {
        CollidingNamesPojo pojo = new CollidingNamesPojo();
        pojo.size = 11;
        pojo.value = "val";
        pojo.tag = 22;
        pojo.setMsg(List.of("m1", "m2"));
        pojo.cache = "c";
        pojo.writer = "w";
        pojo.reader = "r";
        pojo.setExisting(Map.of("e", 3));
        pojo._n = Status.ACTIVE;
        pojo.foo = List.of(1, 2);
        pojo.Foo = List.of(3, 4);
        pojo.x = new Address("Berlin", "Unter den Linden");
        pojo.xSize = 55;
        pojo.xSlot = 66;
        pojo.arr = new int[]{9, 8};
        pojo.arrBuilder = "ab";

        CollidingNamesPojo pojoBack = ProtoviaJson.fromJson(ProtoviaJson.toJson(pojo), CollidingNamesPojo.class);
        assertEquals(11, pojoBack.size);
        assertEquals("val", pojoBack.value);
        assertEquals(22, pojoBack.tag);
        assertEquals(List.of("m1", "m2"), pojoBack.getMsg());
        assertEquals("c", pojoBack.cache);
        assertEquals("w", pojoBack.writer);
        assertEquals("r", pojoBack.reader);
        assertEquals(Map.of("e", 3), pojoBack.getExisting());
        assertEquals(Status.ACTIVE, pojoBack._n);
        assertEquals(List.of(1, 2), pojoBack.foo);
        assertEquals(List.of(3, 4), pojoBack.Foo);
        assertEquals(new Address("Berlin", "Unter den Linden"), pojoBack.x);
        assertEquals(55, pojoBack.xSize);
        assertEquals(66, pojoBack.xSlot);
        assertArrayEquals(new int[]{9, 8}, pojoBack.arr);
        assertEquals("ab", pojoBack.arrBuilder);

        CollidingNamesRecord rec = new CollidingNamesRecord(
            1, "v", 2, "m", "c", "n", List.of(1), List.of(2), Map.of("k", 9), null, 99);
        CollidingNamesRecord recBack = ProtoviaJson.fromJson(ProtoviaJson.toJson(rec), CollidingNamesRecord.class);
        assertEquals(1, recBack.size());
        assertEquals("v", recBack.value());
        assertEquals(2, recBack.tag());
        assertEquals("m", recBack.msg());
        assertEquals("c", recBack.cache());
        assertEquals("n", recBack._n());
        assertEquals(List.of(1), recBack.foo());
        assertEquals(List.of(2), recBack.Foo());
        assertEquals(Map.of("k", 9), recBack.existing());
        assertEquals(0, recBack.reader());
    }

    @Test
    void immutableFactoryAndRecordUsersJsonRoundTrip() {
        ImmutableUser immutable = new ImmutableUser("Carol", 33, new Address("SF", "Market"), List.of("admin", "ops"));
        assertEquals(immutable, ProtoviaJson.fromJson(ProtoviaJson.toJson(immutable), ImmutableUser.class));

        FactoryUser factory = FactoryUser.of("Alice", 30);
        assertEquals(factory, ProtoviaJson.fromJson(ProtoviaJson.toJson(factory), FactoryUser.class));

        UserRecord withLevel = new UserRecord(
            "Dave", 40, new Address("LDN", "Baker"), List.of("x", "y"),
            Map.of("k", 7), Status.ACTIVE, Optional.of(5));
        assertEquals(withLevel, ProtoviaJson.fromJson(ProtoviaJson.toJson(withLevel), UserRecord.class));

        // Implicit-presence enum zero (Status.UNKNOWN) is omitted on write and stays null on read,
        // matching Protovia's binary ProtoCodec contract.
        UserRecord withoutLevel = new UserRecord(
            "Eve", 28, null, List.of(), Map.of(), null, Optional.empty());
        assertEquals(withoutLevel, ProtoviaJson.fromJson(ProtoviaJson.toJson(withoutLevel), UserRecord.class));
        UserRecord withZeroStatus = new UserRecord(
            "Eve", 28, null, List.of(), Map.of(), Status.UNKNOWN, Optional.empty());
        assertEquals(withoutLevel, ProtoviaJson.fromJson(ProtoviaJson.toJson(withZeroStatus), UserRecord.class));
        assertEquals(withoutLevel, Protovia.fromBytes(Protovia.toBytes(withZeroStatus), UserRecord.class));
    }

    @Test
    void cyclicGraphsAndLimitEnforcement() {
        SelfMapNode leaf = new SelfMapNode();
        leaf.tail = 7;
        SelfMapNode mid = new SelfMapNode();
        mid.children = Map.of("leaf", leaf);
        SelfMapNode root = new SelfMapNode();
        root.children = Map.of("mid", mid);

        String selfJson = ProtoviaJson.toJson(root);
        SelfMapNode selfBack = ProtoviaJson.fromJson(selfJson, SelfMapNode.class);
        assertEquals(7, selfBack.children.get("mid").children.get("leaf").tail);

        NodeA a2 = NodeA.builder().name("a2").next(NodeB.builder().name("b2").build()).build();
        NodeA a1 = NodeA.builder().name("a1").next(NodeB.builder().name("b1").next(a2).build()).build();
        NodeA cycleBack = ProtoviaJson.fromJson(ProtoviaJson.toJson(a1), NodeA.class);
        assertEquals(a1, cycleBack);

        int exactBytes = selfJson.getBytes(StandardCharsets.UTF_8).length;
        JsonCodec<SelfMapNode> tightSize = SelfMapNodeJsonCodec.INSTANCE
            .withOptions(JsonOptions.DEFAULT.withLimits(exactBytes - 1, 64));
        ProtoException sizeEx = assertThrows(ProtoException.class, () -> tightSize.fromJson(selfJson));
        assertEquals(ProtoException.Kind.LIMIT_EXCEEDED, sizeEx.kind());

        JsonCodec<SelfMapNode> exactSize = SelfMapNodeJsonCodec.INSTANCE
            .withOptions(JsonOptions.DEFAULT.withLimits(exactBytes, 64));
        assertEquals(7, exactSize.fromJson(selfJson).children.get("mid").children.get("leaf").tail);

        JsonCodec<SelfMapNode> tightDepth = SelfMapNodeJsonCodec.INSTANCE
            .withOptions(JsonOptions.DEFAULT.withLimits(1024, 2));
        ProtoException depthEx = assertThrows(ProtoException.class, () -> tightDepth.fromJson(selfJson));
        assertEquals(ProtoException.Kind.LIMIT_EXCEEDED, depthEx.kind());

        JsonCodec<SelfMapNode> sufficientDepth = SelfMapNodeJsonCodec.INSTANCE
            .withOptions(JsonOptions.DEFAULT.withLimits(1024, 16));
        assertEquals(7, sufficientDepth.fromJson(selfJson).children.get("mid").children.get("leaf").tail);
    }

    @Test
    void deterministicMapsPreserveSortedKeyOrderInJson() {
        SortedByField byField = new SortedByField();
        byField.labels = linked("z", 4, "m", 3, "a10", 2, "a1", 1);
        String fieldJson = ProtoviaJson.toJson(byField);
        assertKeyOrder(fieldJson, "\"a1\"", "\"a10\"", "\"m\"", "\"z\"");
        assertEquals(byField.labels, ProtoviaJson.fromJson(fieldJson, SortedByField.class).labels);

        SortedByType byType = new SortedByType();
        byType.headers = linked("c", 3, "b", 2, "a", 1);
        byType.blobs = linked("c", 3, "b", 2, "a", 1);
        String typeJson = ProtoviaJson.toJson(byType);
        int headersStart = typeJson.indexOf("\"headers\":");
        int blobsStart = typeJson.indexOf("\"blobs\":");
        String headersSlice = typeJson.substring(headersStart, blobsStart);
        String blobsSlice = typeJson.substring(blobsStart);
        assertKeyOrder(headersSlice, "\"a\"", "\"b\"", "\"c\"");
        assertKeyOrder(blobsSlice, "\"c\"", "\"b\"", "\"a\"");
        SortedByType typeBack = ProtoviaJson.fromJson(typeJson, SortedByType.class);
        assertEquals(byType.headers, typeBack.headers);
        assertEquals(byType.blobs, typeBack.blobs);

        PackagedMaps packaged = new PackagedMaps();
        packaged.labels = linked("z", 3, "m", 2, "a", 1);
        String packagedJson = ProtoviaJson.toJson(packaged);
        assertKeyOrder(packagedJson, "\"a\"", "\"m\"", "\"z\"");
        assertEquals(packaged.labels, ProtoviaJson.fromJson(packagedJson, PackagedMaps.class).labels);
    }

    @Test
    void packagePrivateModelsRoundTripViaDirectJsonCodecs() {
        assertSame(
            PackagePrivateRoundTripTest$LocalPojoJsonCodec.INSTANCE,
            ProtoviaJson.codec(PackagePrivateRoundTripTest.LocalPojo.class));
        assertSame(
            PackagePrivateRoundTripTest$LocalRecordJsonCodec.INSTANCE,
            ProtoviaJson.codec(PackagePrivateRoundTripTest.LocalRecord.class));
        assertSame(
            PackagePrivateRoundTripTest$LocalImmutableJsonCodec.INSTANCE,
            ProtoviaJson.codec(PackagePrivateRoundTripTest.LocalImmutable.class));

        PackagePrivateRoundTripTest.LocalPojo pojo = new PackagePrivateRoundTripTest.LocalPojo();
        pojo.id = "abc";
        pojo.setCount(7);
        pojo.kind = PackagePrivateRoundTripTest.LocalKind.PRIMARY;
        pojo.day = LocalDate.of(2026, 12, 3);
        pojo.choice = new PackagePrivateRoundTripTest.LocalText("hello");

        String pojoJson = PackagePrivateRoundTripTest$LocalPojoJsonCodec.INSTANCE.toJson(pojo);
        PackagePrivateRoundTripTest.LocalPojo pojoBack =
            PackagePrivateRoundTripTest$LocalPojoJsonCodec.INSTANCE.fromJson(pojoJson);
        assertEquals("abc", pojoBack.id);
        assertEquals(7, pojoBack.getCount());
        assertEquals(PackagePrivateRoundTripTest.LocalKind.PRIMARY, pojoBack.kind);
        assertEquals(LocalDate.of(2026, 12, 3), pojoBack.day);
        assertEquals(new PackagePrivateRoundTripTest.LocalText("hello"), pojoBack.choice);

        PackagePrivateRoundTripTest.LocalRecord rec = new PackagePrivateRoundTripTest.LocalRecord(
            "rec", new PackagePrivateRoundTripTest.LocalImmutable(9, "tag"));
        String recJson = PackagePrivateRoundTripTest$LocalRecordJsonCodec.INSTANCE.toJson(rec);
        assertEquals(rec, PackagePrivateRoundTripTest$LocalRecordJsonCodec.INSTANCE.fromJson(recJson));

        PackagePrivateRoundTripTest.LocalImmutable imm = new PackagePrivateRoundTripTest.LocalImmutable(42, "direct");
        String immJson = PackagePrivateRoundTripTest$LocalImmutableJsonCodec.INSTANCE.toJson(imm);
        assertEquals(imm, PackagePrivateRoundTripTest$LocalImmutableJsonCodec.INSTANCE.fromJson(immJson));
    }

    @Test
    void interleavedUtf8AndStringRoundTripAcrossTopologies() {
        UserRecord rec = new UserRecord(
            "Interleave-中文", 41, new Address("Tokyo", "Shibuya"),
            List.of("alpha", "beta"), Map.of("k1", 1, "k2", 2), Status.ACTIVE, Optional.of(9));
        String recJson = ProtoviaJson.toJson(rec);
        byte[] recUtf8 = ProtoviaJson.toBytes(rec);

        SelfMapNode leaf = new SelfMapNode();
        leaf.tail = 99;
        SelfMapNode root = new SelfMapNode();
        root.children = Map.of("leaf", leaf);
        String selfJson = ProtoviaJson.toJson(root);
        byte[] selfUtf8 = ProtoviaJson.toBytes(root);

        WideSplitPojo splitPojo = new WideSplitPojo();
        splitPojo.f1 = 7;
        splitPojo.f2 = "split-中文";
        splitPojo.f3 = Status.BANNED;
        splitPojo.f4 = List.of(10, 20);
        splitPojo.f6 = Map.of("a", 1);
        splitPojo.f8 = new Address("Rome", "Via Veneto");
        splitPojo.f85 = "tail-85";
        String splitJson = ProtoviaJson.toJson(splitPojo);
        byte[] splitUtf8 = ProtoviaJson.toBytes(splitPojo);

        WideSplitRecord splitRec = new WideSplitRecord(
            5, "split-rec", Status.ACTIVE, List.of(3, 4), new int[]{8, 9},
            Map.of("m", 2), Optional.of("opt"), new Address("OSL", "Karl Johan"),
            0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0,
            null, null, null, null, null, null, null, null, null, null,
            true, false, false, false, false,
            0, 0, 0, 0, 0,
            0, 0, 0, 0, 0,
            null, null, null, null, "mid-50",
            0, 0, 0, 0, 0,
            Status.BANNED, List.of("z"), new int[]{1}, Map.of("x", 9), "end-60",
            0, 0, 0, 0, 0, 0, 0, 0, 0, 0,
            0L, 0L, 0L, 0L, 75L,
            false, false, false, false, false,
            null, null, null, null, "tail-rec",
            null, null);
        String splitRecJson = ProtoviaJson.toJson(splitRec);
        byte[] splitRecUtf8 = ProtoviaJson.toBytes(splitRec);

        JsonCodec<UserRecord> recCodec = ProtoviaJson.codec(UserRecord.class);
        for (int i = 0; i < 4; i++) {
            assertEquals(rec, recCodec.fromBytes(recUtf8));
            assertEquals(rec, recCodec.fromJson(recJson));
            assertEquals(rec, recCodec.fromByteBuffer(ByteBuffer.wrap(recUtf8)));
            assertEquals(rec, recCodec.readFrom(JsonReader.of(recUtf8)));
            assertEquals(rec, recCodec.readFrom(JsonReader.of(recJson)));

            assertEquals(99, SelfMapNodeJsonCodec.INSTANCE.fromBytes(selfUtf8).children.get("leaf").tail);
            assertEquals(99, SelfMapNodeJsonCodec.INSTANCE.fromJson(selfJson).children.get("leaf").tail);

            WideSplitPojo pUtf8 = WideSplitPojoJsonCodec.INSTANCE.fromBytes(splitUtf8);
            WideSplitPojo pStr = WideSplitPojoJsonCodec.INSTANCE.fromJson(splitJson);
            assertEquals("split-中文", pUtf8.f2);
            assertEquals("split-中文", pStr.f2);
            assertEquals(Status.BANNED, pUtf8.f3);
            assertEquals(Status.BANNED, pStr.f3);
            assertEquals("tail-85", pUtf8.f85);
            assertEquals("tail-85", pStr.f85);

            WideSplitRecord rUtf8 = WideSplitRecordJsonCodec.INSTANCE.fromBytes(splitRecUtf8);
            WideSplitRecord rStr = WideSplitRecordJsonCodec.INSTANCE.fromJson(splitRecJson);
            assertEquals("split-rec", rUtf8.f2());
            assertEquals("split-rec", rStr.f2());
            assertEquals("tail-rec", rUtf8.f85());
            assertEquals("tail-rec", rStr.f85());
        }
    }

    private static boolean hasDeclaredMethod(Class<?> type, String name) {
        return Arrays.stream(type.getDeclaredMethods()).anyMatch(m -> m.getName().equals(name));
    }

    private static void assertKeyOrder(String json, String... keys) {
        int prev = -1;
        for (String key : keys) {
            int idx = json.indexOf(key);
            assertTrue(idx > prev, "expected " + key + " after index " + prev + " in: " + json);
            prev = idx;
        }
    }

    private static Map<String, Integer> linked(Object... kv) {
        Map<String, Integer> map = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            map.put((String) kv[i], (Integer) kv[i + 1]);
        }
        return map;
    }
}
