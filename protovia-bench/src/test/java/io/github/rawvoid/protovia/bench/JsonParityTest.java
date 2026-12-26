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
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import com.fasterxml.jackson.databind.ObjectWriter;
import com.fasterxml.jackson.module.blackbird.BlackbirdModule;
import com.google.protobuf.InvalidProtocolBufferException;
import com.google.protobuf.util.JsonFormat;
import io.github.rawvoid.protovia.bench.model.Address;
import io.github.rawvoid.protovia.bench.model.User;
import io.github.rawvoid.protovia.json.ProtoviaJson;
import org.junit.jupiter.api.Test;

import java.beans.BeanInfo;
import java.beans.Introspector;
import java.beans.PropertyDescriptor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Cross-engine round-trip and interoperability parity tests for the JSON benchmark suite.
 *
 * @author Rawvoid
 */
class JsonParityTest {

    private static final JsonFormat.Printer OFFICIAL_PRINTER =
        JsonFormat.printer().omittingInsignificantWhitespace();
    private static final JsonFormat.Parser OFFICIAL_PARSER = JsonFormat.parser();

    private static final ObjectMapper JACKSON_MAPPER = new ObjectMapper();
    private static final ObjectWriter JACKSON_WRITER = JACKSON_MAPPER.writerFor(User.class);
    private static final ObjectReader JACKSON_READER = JACKSON_MAPPER.readerFor(User.class);

    private static final ObjectMapper BLACKBIRD_MAPPER =
        new ObjectMapper().registerModule(new BlackbirdModule());
    private static final ObjectWriter BLACKBIRD_WRITER = BLACKBIRD_MAPPER.writerFor(User.class);
    private static final ObjectReader BLACKBIRD_READER = BLACKBIRD_MAPPER.readerFor(User.class);

    private record Fixture(
        String label,
        User protovia,
        User pojo,
        io.github.rawvoid.protovia.bench.official.User official
    ) {
    }

    private static List<Fixture> fixtures() {
        User small = Samples.protoviaSmall();
        User cjk = Samples.protoviaCjk();
        return List.of(
            new Fixture("small", small, small, Samples.officialSmall()),
            new Fixture("cjk", cjk, cjk, Samples.officialCjk()),
            new Fixture("packed", Samples.protoviaPacked(), Samples.pojoPacked(), Samples.officialPacked())
        );
    }

    @Test
    void allEnginesRoundTripSmallCjkAndPackedAsUtf8AndString() throws Exception {
        for (Fixture fixture : fixtures()) {
            String label = fixture.label();
            User expected = fixture.protovia();
            User expectedPojo = fixture.pojo();
            io.github.rawvoid.protovia.bench.official.User expectedOfficial = fixture.official();

            // ProtoviaJson
            byte[] protoviaUtf8 = ProtoviaJson.toUtf8Bytes(expected);
            assertProtoviaUserEquals(expected, ProtoviaJson.fromUtf8Bytes(protoviaUtf8, User.class), label);
            String protoviaJson = ProtoviaJson.toJson(expected);
            assertProtoviaUserEquals(expected, ProtoviaJson.fromJson(protoviaJson, User.class), label);

            // protobuf-java-util JsonFormat
            String officialJson = OFFICIAL_PRINTER.print(expectedOfficial);
            assertOfficialUserEquals(expectedOfficial, parseOfficial(officialJson), label);
            byte[] officialUtf8 = officialJson.getBytes(StandardCharsets.UTF_8);
            assertOfficialUserEquals(expectedOfficial, parseOfficialUtf8(officialUtf8), label);

            // Jackson
            byte[] jacksonUtf8 = JACKSON_WRITER.writeValueAsBytes(expectedPojo);
            assertProtoviaUserEquals(expectedPojo, JACKSON_READER.readValue(jacksonUtf8), label);
            String jacksonJson = JACKSON_WRITER.writeValueAsString(expectedPojo);
            assertProtoviaUserEquals(expectedPojo, JACKSON_READER.readValue(jacksonJson), label);

            // Jackson + Blackbird
            byte[] blackbirdUtf8 = BLACKBIRD_WRITER.writeValueAsBytes(expectedPojo);
            assertProtoviaUserEquals(expectedPojo, BLACKBIRD_READER.readValue(blackbirdUtf8), label);
            String blackbirdJson = BLACKBIRD_WRITER.writeValueAsString(expectedPojo);
            assertProtoviaUserEquals(expectedPojo, BLACKBIRD_READER.readValue(blackbirdJson), label);

            // Fastjson2
            byte[] fastjsonUtf8 = JSON.toJSONBytes(expectedPojo);
            assertProtoviaUserEquals(expectedPojo, JSON.parseObject(fastjsonUtf8, User.class), label);
            String fastjsonJson = JSON.toJSONString(expectedPojo);
            assertProtoviaUserEquals(expectedPojo, JSON.parseObject(fastjsonJson, User.class), label);
        }
    }

    @Test
    void crossEngineInteroperability() throws Exception {
        for (Fixture fixture : fixtures()) {
            String label = fixture.label();
            User expected = fixture.protovia();
            User expectedPojo = fixture.pojo();
            io.github.rawvoid.protovia.bench.official.User expectedOfficial = fixture.official();

            // Canonical JsonFormat output -> ProtoviaJson, Jackson, Blackbird, Fastjson2
            String officialJson = OFFICIAL_PRINTER.print(expectedOfficial);
            byte[] officialUtf8 = officialJson.getBytes(StandardCharsets.UTF_8);
            assertProtoviaUserEquals(expected, ProtoviaJson.fromJson(officialJson, User.class), label);
            assertProtoviaUserEquals(expected, ProtoviaJson.fromUtf8Bytes(officialUtf8, User.class), label);
            assertProtoviaUserEquals(expected, JACKSON_READER.readValue(officialJson), label);
            assertProtoviaUserEquals(expected, JACKSON_READER.readValue(officialUtf8), label);
            assertProtoviaUserEquals(expected, BLACKBIRD_READER.readValue(officialJson), label);
            assertProtoviaUserEquals(expected, BLACKBIRD_READER.readValue(officialUtf8), label);
            assertProtoviaUserEquals(expected, JSON.parseObject(officialJson, User.class), label);
            assertProtoviaUserEquals(expected, JSON.parseObject(officialUtf8, User.class), label);

            // ProtoviaJson output -> JsonFormat, Jackson, Blackbird, Fastjson2
            String protoviaJson = ProtoviaJson.toJson(expected);
            byte[] protoviaUtf8 = ProtoviaJson.toUtf8Bytes(expected);
            assertOfficialUserEquals(expectedOfficial, parseOfficial(protoviaJson), label);
            assertOfficialUserEquals(expectedOfficial, parseOfficialUtf8(protoviaUtf8), label);
            assertProtoviaUserEquals(expected, JACKSON_READER.readValue(protoviaJson), label);
            assertProtoviaUserEquals(expected, JACKSON_READER.readValue(protoviaUtf8), label);
            assertProtoviaUserEquals(expected, BLACKBIRD_READER.readValue(protoviaJson), label);
            assertProtoviaUserEquals(expected, BLACKBIRD_READER.readValue(protoviaUtf8), label);
            assertProtoviaUserEquals(expected, JSON.parseObject(protoviaJson, User.class), label);
            assertProtoviaUserEquals(expected, JSON.parseObject(protoviaUtf8, User.class), label);

            // Jackson output -> ProtoviaJson, JsonFormat
            String jacksonJson = JACKSON_WRITER.writeValueAsString(expectedPojo);
            byte[] jacksonUtf8 = JACKSON_WRITER.writeValueAsBytes(expectedPojo);
            assertProtoviaUserEquals(expectedPojo, ProtoviaJson.fromJson(jacksonJson, User.class), label);
            assertProtoviaUserEquals(expectedPojo, ProtoviaJson.fromUtf8Bytes(jacksonUtf8, User.class), label);
            assertOfficialUserEquals(expectedOfficial, parseOfficial(jacksonJson), label);
            assertOfficialUserEquals(expectedOfficial, parseOfficialUtf8(jacksonUtf8), label);

            // Jackson + Blackbird output -> ProtoviaJson, JsonFormat
            String blackbirdJson = BLACKBIRD_WRITER.writeValueAsString(expectedPojo);
            byte[] blackbirdUtf8 = BLACKBIRD_WRITER.writeValueAsBytes(expectedPojo);
            assertProtoviaUserEquals(expectedPojo, ProtoviaJson.fromJson(blackbirdJson, User.class), label);
            assertProtoviaUserEquals(expectedPojo, ProtoviaJson.fromUtf8Bytes(blackbirdUtf8, User.class), label);
            assertOfficialUserEquals(expectedOfficial, parseOfficial(blackbirdJson), label);
            assertOfficialUserEquals(expectedOfficial, parseOfficialUtf8(blackbirdUtf8), label);

            // Fastjson2 output -> ProtoviaJson, JsonFormat
            String fastjsonJson = JSON.toJSONString(expectedPojo);
            byte[] fastjsonUtf8 = JSON.toJSONBytes(expectedPojo);
            assertProtoviaUserEquals(expectedPojo, ProtoviaJson.fromJson(fastjsonJson, User.class), label);
            assertProtoviaUserEquals(expectedPojo, ProtoviaJson.fromUtf8Bytes(fastjsonUtf8, User.class), label);
            assertOfficialUserEquals(expectedOfficial, parseOfficial(fastjsonJson), label);
            assertOfficialUserEquals(expectedOfficial, parseOfficialUtf8(fastjsonUtf8), label);
        }
    }

    @Test
    void blackbirdModuleIsRegisteredAndBeanAccessorsExist() throws Exception {
        Object blackbirdTypeId = new BlackbirdModule().getTypeId();
        assertTrue(BLACKBIRD_MAPPER.getRegisteredModuleIds().contains(blackbirdTypeId));

        assertBeanAccessors(
            User.class, Set.of("name", "age", "tags", "address", "scores", "ranks", "bio"));
        assertBeanAccessors(Address.class, Set.of("city", "street"));
    }

    private static io.github.rawvoid.protovia.bench.official.User parseOfficial(String json)
        throws InvalidProtocolBufferException {
        io.github.rawvoid.protovia.bench.official.User.Builder builder =
            io.github.rawvoid.protovia.bench.official.User.newBuilder();
        OFFICIAL_PARSER.merge(json, builder);
        return builder.build();
    }

    private static io.github.rawvoid.protovia.bench.official.User parseOfficialUtf8(byte[] utf8)
        throws InvalidProtocolBufferException {
        return parseOfficial(new String(utf8, StandardCharsets.UTF_8));
    }

    private static void assertProtoviaUserEquals(User expected, User actual, String label) {
        assertNotNull(actual, label);
        assertEquals(expected.name, actual.name, label + ": name");
        assertEquals(expected.age, actual.age, label + ": age");
        assertEquals(expected.tags, actual.tags, label + ": tags");
        assertNotNull(actual.address, label + ": address");
        assertEquals(expected.address.city, actual.address.city, label + ": address.city");
        assertEquals(expected.address.street, actual.address.street, label + ": address.street");
        assertEquals(expected.scores, actual.scores, label + ": scores");
        assertNotNull(actual.ranks, label + ": ranks");
        assertEquals(expected.ranks.size(), actual.ranks.size(), label + ": ranks.size");
        for (int i = 0; i < expected.ranks.size(); i++) {
            assertEquals(expected.ranks.get(i), actual.ranks.get(i), label + ": ranks[" + i + "]");
        }
        assertEquals(expected.bio, actual.bio, label + ": bio");
    }

    private static void assertOfficialUserEquals(
        io.github.rawvoid.protovia.bench.official.User expected,
        io.github.rawvoid.protovia.bench.official.User actual,
        String label) {
        assertNotNull(actual, label);
        assertEquals(expected.getName(), actual.getName(), label + ": name");
        assertEquals(expected.getAge(), actual.getAge(), label + ": age");
        assertEquals(expected.getTagsList(), actual.getTagsList(), label + ": tags");
        assertTrue(actual.hasAddress(), label + ": address");
        assertEquals(expected.getAddress().getCity(), actual.getAddress().getCity(), label + ": address.city");
        assertEquals(expected.getAddress().getStreet(), actual.getAddress().getStreet(), label + ": address.street");
        assertEquals(expected.getScoresMap(), actual.getScoresMap(), label + ": scores");
        assertEquals(expected.getRanksCount(), actual.getRanksCount(), label + ": ranks.size");
        for (int i = 0; i < expected.getRanksCount(); i++) {
            assertEquals(expected.getRanks(i), actual.getRanks(i), label + ": ranks[" + i + "]");
        }
        assertEquals(expected.getBio(), actual.getBio(), label + ": bio");
    }

    private static void assertBeanAccessors(Class<?> type, Set<String> expectedProperties)
        throws Exception {
        BeanInfo beanInfo = Introspector.getBeanInfo(type, Object.class);
        Map<String, PropertyDescriptor> descriptors = new HashMap<>();
        for (PropertyDescriptor descriptor : beanInfo.getPropertyDescriptors()) {
            descriptors.put(descriptor.getName(), descriptor);
        }
        for (String property : expectedProperties) {
            PropertyDescriptor descriptor = descriptors.get(property);
            assertNotNull(descriptor, type.getSimpleName() + "." + property + " descriptor");
            Method getter = descriptor.getReadMethod();
            Method setter = descriptor.getWriteMethod();
            assertNotNull(getter, type.getSimpleName() + "." + property + " getter");
            assertNotNull(setter, type.getSimpleName() + "." + property + " setter");
            assertTrue(Modifier.isPublic(getter.getModifiers()), getter.getName() + " must be public");
            assertTrue(Modifier.isPublic(setter.getModifiers()), setter.getName() + " must be public");
            assertTrue(getter.getName().startsWith("get"), getter.getName() + " must start with get");
            assertTrue(setter.getName().startsWith("set"), setter.getName() + " must start with set");
        }
    }
}
