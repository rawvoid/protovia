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

package io.github.rawvoid.protovia.bench;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONWriter;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import com.fasterxml.jackson.databind.ObjectWriter;
import com.fasterxml.jackson.module.blackbird.BlackbirdModule;
import com.google.protobuf.util.JsonFormat;
import io.github.rawvoid.protovia.bench.model.synthetic.AlertBody;
import io.github.rawvoid.protovia.bench.model.synthetic.CatalogEnvelope;
import io.github.rawvoid.protovia.bench.model.synthetic.CatalogEntry;
import io.github.rawvoid.protovia.bench.model.synthetic.DocumentPayload;
import io.github.rawvoid.protovia.bench.model.synthetic.EventBatch;
import io.github.rawvoid.protovia.bench.model.synthetic.EventDetail;
import io.github.rawvoid.protovia.bench.model.synthetic.EventRecord;
import io.github.rawvoid.protovia.bench.model.synthetic.FeedCard;
import io.github.rawvoid.protovia.bench.model.synthetic.FeedPage;
import io.github.rawvoid.protovia.bench.model.synthetic.MetricBatch;
import io.github.rawvoid.protovia.bench.model.synthetic.MetricRecord;
import io.github.rawvoid.protovia.bench.model.synthetic.NotificationBatch;
import io.github.rawvoid.protovia.bench.model.synthetic.NotificationItem;
import io.github.rawvoid.protovia.bench.model.synthetic.NumericPayload;
import io.github.rawvoid.protovia.bench.model.synthetic.OrderSnapshot;
import io.github.rawvoid.protovia.bench.model.synthetic.PolicyGroup;
import io.github.rawvoid.protovia.bench.model.synthetic.RuleBlockA;
import io.github.rawvoid.protovia.bench.model.synthetic.RuleBlockB;
import io.github.rawvoid.protovia.bench.model.synthetic.RuleBlockC;
import io.github.rawvoid.protovia.bench.model.synthetic.RuleBlockD;
import io.github.rawvoid.protovia.bench.model.synthetic.SegmentNode;
import io.github.rawvoid.protovia.bench.model.synthetic.WebhookBody;
import io.github.rawvoid.protovia.json.JsonCodec;
import io.github.rawvoid.protovia.json.JsonOptions;
import io.github.rawvoid.protovia.json.ProtoviaJson;
import org.junit.jupiter.api.Test;

import java.beans.BeanInfo;
import java.beans.Introspector;
import java.beans.PropertyDescriptor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Cross-engine JSON tree parity, interoperability, payload size sanity, and JavaBean accessor
 * tests for {@link RealisticJsonBench}.
 *
 * @author Rawvoid
 */
class RealisticJsonParityTest {

    private static final ObjectMapper JACKSON_MAPPER = new ObjectMapper();
    private static final ObjectMapper BLACKBIRD_MAPPER =
        new ObjectMapper().registerModule(new BlackbirdModule());
    private static final JsonOptions INCLUDE_DEFAULTS =
        JsonOptions.DEFAULT.withIncludeDefaultValues(true);

    private static final List<Class<?>> SYNTHETIC_POJOS = List.of(
        CatalogEnvelope.class,
        CatalogEntry.class,
        SegmentNode.class,
        PolicyGroup.class,
        RuleBlockA.class,
        RuleBlockB.class,
        RuleBlockC.class,
        RuleBlockD.class,
        MetricBatch.class,
        MetricRecord.class,
        DocumentPayload.class,
        FeedPage.class,
        FeedCard.class,
        EventBatch.class,
        EventRecord.class,
        EventDetail.class,
        NotificationBatch.class,
        NotificationItem.class,
        AlertBody.class,
        WebhookBody.class
    );

    private record Fixture<T>(
        String label,
        Class<T> type,
        T sample,
        JsonCodec<T> protoviaCodec,
        boolean omitDefaultsInFastjson2,
        int minBytes,
        int maxBytes
    ) {
    }

    private static List<Fixture<?>> fixtures() {
        JsonCodec<CatalogEnvelope> catalogCodec =
            ProtoviaJson.codec(CatalogEnvelope.class).withOptions(INCLUDE_DEFAULTS);
        JsonCodec<MetricBatch> metricBatchCodec =
            ProtoviaJson.codec(MetricBatch.class).withOptions(INCLUDE_DEFAULTS);
        JsonCodec<DocumentPayload> documentCodec = ProtoviaJson.codec(DocumentPayload.class);
        JsonCodec<FeedPage> feedPageCodec =
            ProtoviaJson.codec(FeedPage.class).withOptions(INCLUDE_DEFAULTS);

        return List.of(
            new Fixture<>(
                "NestedCatalogSingle",
                CatalogEnvelope.class,
                RealisticJsonSamples.nestedCatalogSingle(),
                catalogCodec,
                false,
                1024,
                3 * 1024),
            new Fixture<>(
                "NestedCatalogBatch20",
                CatalogEnvelope.class,
                RealisticJsonSamples.nestedCatalogBatch20(),
                catalogCodec,
                false,
                25 * 1024,
                45 * 1024),
            new Fixture<>(
                "TelemetryBatch10",
                MetricBatch.class,
                RealisticJsonSamples.telemetryBatch10(),
                metricBatchCodec,
                false,
                2 * 1024,
                15 * 1024),
            new Fixture<>(
                "SparseDocumentSparse",
                DocumentPayload.class,
                RealisticJsonSamples.sparseDocumentSparse(),
                documentCodec,
                true,
                300,
                2 * 1024),
            new Fixture<>(
                "MixedLocaleFeed",
                FeedPage.class,
                RealisticJsonSamples.mixedLocaleFeed(),
                feedPageCodec,
                false,
                2 * 1024,
                10 * 1024),
            new Fixture<>(
                "OrderSnapshot",
                OrderSnapshot.class,
                RealisticJsonSamples.orderSnapshot(),
                ProtoviaJson.codec(OrderSnapshot.class).withOptions(INCLUDE_DEFAULTS),
                false,
                200,
                1024)
        );
    }

    @Test
    void allEnginesProduceIdenticalJsonTreesAndRoundTripCrossEngine() throws Exception {
        for (Fixture<?> fixture : fixtures()) {
            verifyFixtureParity(fixture);
        }
    }

    @Test
    void blackbirdModuleIsRegisteredAndAllSyntheticPojosExposeBeanAccessors() throws Exception {
        Object blackbirdTypeId = new BlackbirdModule().getTypeId();
        assertTrue(BLACKBIRD_MAPPER.getRegisteredModuleIds().contains(blackbirdTypeId));

        for (Class<?> pojo : SYNTHETIC_POJOS) {
            assertBeanAccessors(pojo);
        }
    }

    @Test
    void numericPayloadAndJsonGuardrailFixturesRoundTripCleanly() throws Exception {
        JsonCodec<NumericPayload> numericCodec = ProtoviaJson.codec(NumericPayload.class);
        NumericPayload numericSample = RealisticJsonSamples.numericPayload();
        byte[] numericUtf8 = numericCodec.toBytes(numericSample);
        String numericJson = numericCodec.toJson(numericSample);
        JsonNode numericTree = JACKSON_MAPPER.readTree(numericUtf8);
        assertEquals(numericTree, JACKSON_MAPPER.readTree(numericJson));
        assertTrue(numericTree.get("id").isTextual());
        assertEquals(Long.toString(numericSample.id), numericTree.get("id").asText());
        assertTrue(numericTree.get("timestampMs").isTextual());
        assertEquals(Long.toUnsignedString(numericSample.timestampMs), numericTree.get("timestampMs").asText());
        assertTrue(numericTree.get("hash").isTextual());
        assertEquals(Long.toUnsignedString(numericSample.hash), numericTree.get("hash").asText());
        assertTrue(numericTree.get("payload").isTextual());
        assertEquals(256, numericTree.get("intSeries").size());
        assertEquals(128, numericTree.get("longSeries").size());
        assertTrue(numericTree.get("longSeries").get(0).isTextual());
        assertEquals(128, numericTree.get("doubleSeries").size());
        NumericPayload fromUtf8 = numericCodec.fromBytes(numericUtf8);
        NumericPayload fromString = numericCodec.fromJson(numericJson);
        assertArrayEquals(numericUtf8, numericCodec.toBytes(fromUtf8));
        assertEquals(numericJson, numericCodec.toJson(fromString));

        JsonCodec<DocumentPayload> docCodec = ProtoviaJson.codec(DocumentPayload.class);
        String canonicalDocJson = docCodec.toJson(RealisticJsonSamples.sparseDocumentSparse());
        String reversedDocJson = RealisticJsonSamples.reverseTopLevelJsonFields(canonicalDocJson);
        assertNotEquals(canonicalDocJson, reversedDocJson);
        JsonNode canonicalDocTree = JACKSON_MAPPER.readTree(canonicalDocJson);
        JsonNode reversedDocTree = JACKSON_MAPPER.readTree(reversedDocJson);
        assertEquals(canonicalDocTree, reversedDocTree);
        List<String> canonicalKeys = new ArrayList<>();
        canonicalDocTree.fieldNames().forEachRemaining(canonicalKeys::add);
        List<String> reversedKeys = new ArrayList<>();
        reversedDocTree.fieldNames().forEachRemaining(reversedKeys::add);
        Collections.reverse(canonicalKeys);
        assertEquals(canonicalKeys, reversedKeys);
        assertEquals(
            canonicalDocTree,
            JACKSON_MAPPER.readTree(
                docCodec.toBytes(docCodec.fromBytes(reversedDocJson.getBytes(StandardCharsets.UTF_8)))));
        assertEquals(
            canonicalDocTree,
            JACKSON_MAPPER.readTree(docCodec.toJson(docCodec.fromJson(reversedDocJson))));

        CatalogEnvelope batch20 = RealisticJsonSamples.nestedCatalogBatch20();
        JsonCodec<CatalogEnvelope> includeCodec =
            ProtoviaJson.codec(CatalogEnvelope.class).withOptions(INCLUDE_DEFAULTS);
        JsonCodec<CatalogEnvelope> defaultCodec = ProtoviaJson.codec(CatalogEnvelope.class);
        JsonCodec<CatalogEnvelope> prettyCodec =
            ProtoviaJson.codec(CatalogEnvelope.class).withOptions(INCLUDE_DEFAULTS.withPrettyPrint(true));
        JsonCodec<CatalogEnvelope> preserveCodec =
            ProtoviaJson.codec(CatalogEnvelope.class).withOptions(INCLUDE_DEFAULTS.withPreserveProtoFieldNames(true));

        String includeJson = includeCodec.toJson(batch20);
        String defaultJson = defaultCodec.toJson(batch20);
        String prettyJson = prettyCodec.toJson(batch20);
        String preserveJson = preserveCodec.toJson(batch20);

        assertTrue(defaultJson.length() < includeJson.length(), "DEFAULT should omit default fields");
        assertTrue(prettyJson.contains("\n") && prettyJson.length() > includeJson.length());
        assertNotEquals(includeJson, preserveJson, "preserveProtoFieldNames should emit proto names");

        JsonNode includeTree = JACKSON_MAPPER.readTree(includeJson);
        assertEquals(
            JACKSON_MAPPER.readTree(defaultJson),
            JACKSON_MAPPER.readTree(defaultCodec.toJson(defaultCodec.fromJson(defaultJson))));
        assertEquals(
            includeTree,
            JACKSON_MAPPER.readTree(prettyCodec.toJson(prettyCodec.fromJson(prettyJson))));
        assertEquals(
            JACKSON_MAPPER.readTree(preserveJson),
            JACKSON_MAPPER.readTree(preserveCodec.toJson(preserveCodec.fromJson(preserveJson))));

        FeedPage cjkFeed = RealisticJsonSamples.cjkFeed();
        JsonCodec<FeedPage> feedPageCodec =
            ProtoviaJson.codec(FeedPage.class).withOptions(INCLUDE_DEFAULTS);
        byte[] cjkUtf8 = feedPageCodec.toBytes(cjkFeed);
        String cjkJson = feedPageCodec.toJson(cjkFeed);

        assertTrue(cjkUtf8.length >= 4096, "CjkFeed UTF-8 bytes should be >= 4096, got " + cjkUtf8.length);
        assertTrue(cjkJson.length() >= 2048, "CjkFeed JSON chars should be >= 2048, got " + cjkJson.length());
        assertEquals(12, cjkFeed.cards.size());
        int emojiCardCount = 0;
        for (int i = 0; i < cjkFeed.cards.size(); i++) {
            FeedCard card = cjkFeed.cards.get(i);
            assertTrue(
                card.title.length() >= 24 && card.title.length() <= 32,
                "CjkFeed card " + i + " title length out of [24, 32]: " + card.title.length());
            int minBodyChars = ((i % 4) + 1) * 64;
            assertTrue(
                card.body.length() >= minBodyChars,
                "CjkFeed card " + i + " body length < " + minBodyChars + ": " + card.body.length());
            assertTrue(card.body.indexOf('\uFF0C') >= 0, "CjkFeed card " + i + " body should include U+FF0C");
            boolean hasSurrogate = card.body.codePoints().anyMatch(Character::isSupplementaryCodePoint);
            assertEquals((i % 4) == 3, hasSurrogate, "CjkFeed card " + i + " surrogate expectation");
            if (hasSurrogate) {
                emojiCardCount++;
            }
        }
        assertEquals(3, emojiCardCount);

        JsonNode cjkTree = JACKSON_MAPPER.readTree(cjkUtf8);
        assertEquals(cjkTree, JACKSON_MAPPER.readTree(cjkJson));
        assertEquals(
            JACKSON_MAPPER.readTree(JACKSON_MAPPER.writeValueAsBytes(cjkFeed)),
            cjkTree);
        assertEquals(
            JACKSON_MAPPER.readTree(JACKSON_MAPPER.writeValueAsString(cjkFeed)),
            cjkTree);
        assertArrayEquals(cjkUtf8, feedPageCodec.toBytes(feedPageCodec.fromBytes(cjkUtf8)));
        assertEquals(cjkJson, feedPageCodec.toJson(feedPageCodec.fromJson(cjkJson)));
    }

    @Test
    void eventBatchWktJsonMatchesOfficialJsonFormatAndRoundTrips() throws Exception {
        JsonOptions eventOptions = JsonOptions.DEFAULT.withTypeRegistry(RealisticJsonSamples.eventTypeRegistry());
        JsonCodec<EventBatch> codec = ProtoviaJson.codec(EventBatch.class).withOptions(eventOptions);
        EventBatch sample = RealisticJsonSamples.eventBatch();

        byte[] protoviaUtf8 = codec.toBytes(sample);
        String protoviaJson = codec.toJson(sample);
        JsonNode protoviaTree = JACKSON_MAPPER.readTree(protoviaUtf8);
        assertEquals(protoviaTree, JACKSON_MAPPER.readTree(protoviaJson));

        JsonFormat.TypeRegistry officialRegistry = JsonFormat.TypeRegistry.newBuilder()
            .add(io.github.rawvoid.protovia.bench.official.synthetic.EventDetail.getDescriptor())
            .build();
        JsonFormat.Printer printer = JsonFormat.printer()
            .usingTypeRegistry(officialRegistry)
            .omittingInsignificantWhitespace();
        JsonFormat.Parser parser = JsonFormat.parser().usingTypeRegistry(officialRegistry);

        io.github.rawvoid.protovia.bench.official.synthetic.EventBatch officialSample =
            RealisticWireSamples.officialEventBatch();
        String officialJson = printer.print(officialSample);
        assertEquals(JACKSON_MAPPER.readTree(officialJson), protoviaTree);

        // Verify canonical @type-first ordering on both regular message and special WKT Any payloads
        assertEquals("@type", protoviaTree.get("events").get(0).get("payload").fieldNames().next());
        assertEquals(
            "type.googleapis.com/bench.synthetic.EventDetail",
            protoviaTree.get("events").get(0).get("payload").get("@type").asText());
        assertEquals("@type", protoviaTree.get("events").get(2).get("payload").fieldNames().next());
        assertEquals(
            "type.googleapis.com/google.protobuf.Timestamp",
            protoviaTree.get("events").get(2).get("payload").get("@type").asText());
        assertEquals("@type", protoviaTree.get("events").get(3).get("payload").fieldNames().next());
        assertEquals(
            "type.googleapis.com/google.protobuf.Duration",
            protoviaTree.get("events").get(3).get("payload").get("@type").asText());
        assertEquals("0s", protoviaTree.get("events").get(0).get("elapsed").asText());
        assertEquals("-3.250s", protoviaTree.get("events").get(2).get("elapsed").asText());
        assertEquals("-0.123456789s", protoviaTree.get("events").get(6).get("elapsed").asText());

        // Cross-engine roundtrip: official -> protovia (UTF-8 & String) -> official
        var parsedFromProtovia = io.github.rawvoid.protovia.bench.official.synthetic.EventBatch.newBuilder();
        parser.merge(protoviaJson, parsedFromProtovia);
        assertEquals(officialSample, parsedFromProtovia.build());

        byte[] officialUtf8 = officialJson.getBytes(StandardCharsets.UTF_8);
        assertArrayEquals(protoviaUtf8, codec.toBytes(codec.fromBytes(officialUtf8)));
        assertEquals(protoviaJson, codec.toJson(codec.fromJson(officialJson)));
        assertArrayEquals(protoviaUtf8, codec.toBytes(codec.fromBytes(protoviaUtf8)));
        assertEquals(protoviaJson, codec.toJson(codec.fromJson(protoviaJson)));
    }

    @Test
    void notificationBatchOneofJsonMatchesOfficialJsonFormatAndRoundTrips() throws Exception {
        JsonCodec<NotificationBatch> codec = ProtoviaJson.codec(NotificationBatch.class);
        NotificationBatch sample = RealisticJsonSamples.notificationBatch();

        byte[] protoviaUtf8 = codec.toBytes(sample);
        String protoviaJson = codec.toJson(sample);
        JsonNode protoviaTree = JACKSON_MAPPER.readTree(protoviaUtf8);
        assertEquals(protoviaTree, JACKSON_MAPPER.readTree(protoviaJson));

        JsonFormat.Printer printer = JsonFormat.printer().omittingInsignificantWhitespace();
        JsonFormat.Parser parser = JsonFormat.parser();

        io.github.rawvoid.protovia.bench.official.synthetic.NotificationBatch officialSample =
            RealisticWireSamples.officialNotificationBatch();
        String officialJson = printer.print(officialSample);
        assertEquals(JACKSON_MAPPER.readTree(officialJson), protoviaTree);

        // Verify active variants, explicit zero int32, explicit UNKNOWN enum, and omitted unset case
        JsonNode items = protoviaTree.get("items");
        assertEquals(12, items.size());
        assertTrue(items.get(0).has("alert"));
        assertTrue(items.get(1).has("webhook"));
        assertTrue(items.get(2).has("text"));
        assertEquals(0, items.get(3).get("numericCode").asInt());
        assertEquals("METRIC_STATE_WARN", items.get(4).get("state").asText());
        assertFalse(items.get(5).has("alert") || items.get(5).has("webhook")
            || items.get(5).has("text") || items.get(5).has("numericCode")
            || items.get(5).has("state"));
        assertEquals("METRIC_STATE_UNKNOWN", items.get(10).get("state").asText());

        // Cross-engine roundtrip: protovia -> official and official -> protovia
        var parsedFromProtovia = io.github.rawvoid.protovia.bench.official.synthetic.NotificationBatch.newBuilder();
        parser.merge(protoviaJson, parsedFromProtovia);
        assertEquals(officialSample, parsedFromProtovia.build());

        byte[] officialUtf8 = officialJson.getBytes(StandardCharsets.UTF_8);
        assertArrayEquals(protoviaUtf8, codec.toBytes(codec.fromBytes(officialUtf8)));
        assertEquals(protoviaJson, codec.toJson(codec.fromJson(officialJson)));
        assertArrayEquals(protoviaUtf8, codec.toBytes(codec.fromBytes(protoviaUtf8)));
        assertEquals(protoviaJson, codec.toJson(codec.fromJson(protoviaJson)));
    }

    private static <T> void verifyFixtureParity(Fixture<T> fixture) throws Exception {
        String label = fixture.label();
        Class<T> type = fixture.type();
        T sample = fixture.sample();
        JsonCodec<T> protoviaCodec = fixture.protoviaCodec();
        boolean omitDefaults = fixture.omitDefaultsInFastjson2();

        ObjectWriter jacksonWriter = JACKSON_MAPPER.writerFor(type);
        ObjectReader jacksonReader = JACKSON_MAPPER.readerFor(type);
        ObjectWriter blackbirdWriter = BLACKBIRD_MAPPER.writerFor(type);
        ObjectReader blackbirdReader = BLACKBIRD_MAPPER.readerFor(type);

        // Initial serialization across all four engines (UTF-8 bytes and String)
        Map<String, byte[]> utf8Outputs = new LinkedHashMap<>();
        utf8Outputs.put("protovia", protoviaCodec.toBytes(sample));
        utf8Outputs.put("jackson", jacksonWriter.writeValueAsBytes(sample));
        utf8Outputs.put("blackbird", blackbirdWriter.writeValueAsBytes(sample));
        utf8Outputs.put("fastjson2", toFastjson2Bytes(sample, omitDefaults));

        Map<String, String> stringOutputs = new LinkedHashMap<>();
        stringOutputs.put("protovia", protoviaCodec.toJson(sample));
        stringOutputs.put("jackson", jacksonWriter.writeValueAsString(sample));
        stringOutputs.put("blackbird", blackbirdWriter.writeValueAsString(sample));
        stringOutputs.put("fastjson2", toFastjson2String(sample, omitDefaults));

        int utf8Length = utf8Outputs.get("protovia").length;
        assertTrue(
            utf8Length >= fixture.minBytes() && utf8Length <= fixture.maxBytes(),
            label + " UTF-8 byte length out of expected range ["
                + fixture.minBytes() + ", " + fixture.maxBytes() + "]: " + utf8Length);

        JsonNode canonicalTree = JACKSON_MAPPER.readTree(utf8Outputs.get("protovia"));

        for (Map.Entry<String, byte[]> entry : utf8Outputs.entrySet()) {
            assertEquals(
                canonicalTree,
                JACKSON_MAPPER.readTree(entry.getValue()),
                label + " utf8 tree mismatch for " + entry.getKey());
        }
        for (Map.Entry<String, String> entry : stringOutputs.entrySet()) {
            assertEquals(
                canonicalTree,
                JACKSON_MAPPER.readTree(entry.getValue()),
                label + " string tree mismatch for " + entry.getKey());
        }

        // Cross-engine deserialize -> re-serialize round-trip checks back to canonical tree
        for (Map.Entry<String, byte[]> source : utf8Outputs.entrySet()) {
            String srcName = source.getKey();
            byte[] srcBytes = source.getValue();

            assertEquals(
                canonicalTree,
                JACKSON_MAPPER.readTree(
                    protoviaCodec.toBytes(protoviaCodec.fromBytes(srcBytes))),
                label + " utf8 round-trip " + srcName + " -> protovia");
            assertEquals(
                canonicalTree,
                JACKSON_MAPPER.readTree(
                    jacksonWriter.writeValueAsBytes(jacksonReader.readValue(srcBytes))),
                label + " utf8 round-trip " + srcName + " -> jackson");
            assertEquals(
                canonicalTree,
                JACKSON_MAPPER.readTree(
                    blackbirdWriter.writeValueAsBytes(blackbirdReader.readValue(srcBytes))),
                label + " utf8 round-trip " + srcName + " -> blackbird");
            assertEquals(
                canonicalTree,
                JACKSON_MAPPER.readTree(
                    toFastjson2Bytes(JSON.parseObject(srcBytes, type), omitDefaults)),
                label + " utf8 round-trip " + srcName + " -> fastjson2");
        }

        for (Map.Entry<String, String> source : stringOutputs.entrySet()) {
            String srcName = source.getKey();
            String srcJson = source.getValue();

            assertEquals(
                canonicalTree,
                JACKSON_MAPPER.readTree(protoviaCodec.toJson(protoviaCodec.fromJson(srcJson))),
                label + " string round-trip " + srcName + " -> protovia");
            assertEquals(
                canonicalTree,
                JACKSON_MAPPER.readTree(
                    jacksonWriter.writeValueAsString(jacksonReader.readValue(srcJson))),
                label + " string round-trip " + srcName + " -> jackson");
            assertEquals(
                canonicalTree,
                JACKSON_MAPPER.readTree(
                    blackbirdWriter.writeValueAsString(blackbirdReader.readValue(srcJson))),
                label + " string round-trip " + srcName + " -> blackbird");
            assertEquals(
                canonicalTree,
                JACKSON_MAPPER.readTree(
                    toFastjson2String(JSON.parseObject(srcJson, type), omitDefaults)),
                label + " string round-trip " + srcName + " -> fastjson2");
        }
    }

    private static byte[] toFastjson2Bytes(Object value, boolean omitDefaults) {
        return omitDefaults
            ? JSON.toJSONBytes(value, JSONWriter.Feature.NotWriteDefaultValue)
            : JSON.toJSONBytes(value);
    }

    private static String toFastjson2String(Object value, boolean omitDefaults) {
        return omitDefaults
            ? JSON.toJSONString(value, JSONWriter.Feature.NotWriteDefaultValue)
            : JSON.toJSONString(value);
    }

    private static void assertBeanAccessors(Class<?> type) throws Exception {
        BeanInfo beanInfo = Introspector.getBeanInfo(type, Object.class);
        Map<String, PropertyDescriptor> descriptors = new HashMap<>();
        for (PropertyDescriptor descriptor : beanInfo.getPropertyDescriptors()) {
            descriptors.put(descriptor.getName(), descriptor);
        }
        int checked = 0;
        for (Field field : type.getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers()) || field.isSynthetic()) {
                continue;
            }
            checked++;
            String property = field.getName();
            PropertyDescriptor descriptor = descriptors.get(property);
            assertNotNull(descriptor, type.getSimpleName() + "." + property + " descriptor");
            Method getter = descriptor.getReadMethod();
            Method setter = descriptor.getWriteMethod();
            assertNotNull(getter, type.getSimpleName() + "." + property + " getter");
            assertNotNull(setter, type.getSimpleName() + "." + property + " setter");
            assertTrue(Modifier.isPublic(getter.getModifiers()), getter.getName() + " must be public");
            assertTrue(Modifier.isPublic(setter.getModifiers()), setter.getName() + " must be public");
            boolean validGetterName = getter.getName().startsWith("get")
                || (field.getType() == boolean.class && getter.getName().startsWith("is"));
            assertTrue(validGetterName, getter.getName() + " must start with get (or is for boolean)");
            assertTrue(setter.getName().startsWith("set"), setter.getName() + " must start with set");
        }
        assertFalse(checked == 0, type.getSimpleName() + " must declare non-static fields");
    }
}
