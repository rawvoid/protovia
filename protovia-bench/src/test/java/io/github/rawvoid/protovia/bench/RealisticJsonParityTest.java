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
import io.github.rawvoid.protovia.bench.model.synthetic.CatalogEnvelope;
import io.github.rawvoid.protovia.bench.model.synthetic.CatalogEntry;
import io.github.rawvoid.protovia.bench.model.synthetic.DocumentPayload;
import io.github.rawvoid.protovia.bench.model.synthetic.FeedCard;
import io.github.rawvoid.protovia.bench.model.synthetic.FeedPage;
import io.github.rawvoid.protovia.bench.model.synthetic.MetricBatch;
import io.github.rawvoid.protovia.bench.model.synthetic.MetricRecord;
import io.github.rawvoid.protovia.bench.model.synthetic.PolicyGroup;
import io.github.rawvoid.protovia.bench.model.synthetic.RuleBlockA;
import io.github.rawvoid.protovia.bench.model.synthetic.RuleBlockB;
import io.github.rawvoid.protovia.bench.model.synthetic.RuleBlockC;
import io.github.rawvoid.protovia.bench.model.synthetic.RuleBlockD;
import io.github.rawvoid.protovia.bench.model.synthetic.SegmentNode;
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
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
        JsonOptions.DEFAULT.withIncludingDefaultValues(true);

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
        FeedCard.class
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
                10 * 1024)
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
        utf8Outputs.put("protovia", protoviaCodec.toUtf8Bytes(sample));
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
                    protoviaCodec.toUtf8Bytes(protoviaCodec.fromUtf8Bytes(srcBytes))),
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
