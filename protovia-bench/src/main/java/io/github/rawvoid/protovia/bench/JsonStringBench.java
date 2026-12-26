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
import com.google.protobuf.util.JsonFormat;
import io.github.rawvoid.protovia.bench.model.User;
import io.github.rawvoid.protovia.json.ProtoviaJson;
import org.openjdk.jmh.annotations.*;

import java.util.concurrent.TimeUnit;

/**
 * JMH suite comparing {@link String} Proto3 JSON serialization and deserialization across
 * Protovia, {@code protobuf-java-util}, Jackson Databind, Jackson with Blackbird, and Fastjson2.
 *
 * @author Rawvoid
 */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@State(Scope.Thread)
@Fork(1)
@Warmup(iterations = 3, time = 1)
@Measurement(iterations = 5, time = 1)
public class JsonStringBench {

    private User protoviaSmall;
    private User protoviaCjk;
    private User protoviaPacked;
    private User pojoPacked;
    private io.github.rawvoid.protovia.bench.official.User officialSmall;
    private io.github.rawvoid.protovia.bench.official.User officialCjk;
    private io.github.rawvoid.protovia.bench.official.User officialPacked;
    private String smallJson;
    private String cjkJson;
    private String packedJson;
    private JsonFormat.Printer officialPrinter;
    private JsonFormat.Parser officialParser;
    private ObjectWriter jacksonWriter;
    private ObjectReader jacksonReader;
    private ObjectWriter blackbirdWriter;
    private ObjectReader blackbirdReader;

    @Setup
    public void setup() throws Exception {
        protoviaSmall = Samples.protoviaSmall();
        protoviaCjk = Samples.protoviaCjk();
        protoviaPacked = Samples.protoviaPacked();
        pojoPacked = Samples.pojoPacked();
        officialSmall = Samples.officialSmall();
        officialCjk = Samples.officialCjk();
        officialPacked = Samples.officialPacked();
        officialPrinter = JsonFormat.printer().omittingInsignificantWhitespace();
        officialParser = JsonFormat.parser();
        smallJson = officialPrinter.print(officialSmall);
        cjkJson = officialPrinter.print(officialCjk);
        packedJson = officialPrinter.print(officialPacked);

        ObjectMapper jacksonMapper = new ObjectMapper();
        jacksonWriter = jacksonMapper.writerFor(User.class);
        jacksonReader = jacksonMapper.readerFor(User.class);

        ObjectMapper blackbirdMapper = new ObjectMapper().registerModule(new BlackbirdModule());
        blackbirdWriter = blackbirdMapper.writerFor(User.class);
        blackbirdReader = blackbirdMapper.readerFor(User.class);
    }

    @Benchmark
    public String protoviaSerializeSmall() {
        return ProtoviaJson.toJson(protoviaSmall);
    }

    @Benchmark
    public String officialSerializeSmall() throws Exception {
        return officialPrinter.print(officialSmall);
    }

    @Benchmark
    public String jacksonSerializeSmall() throws Exception {
        return jacksonWriter.writeValueAsString(protoviaSmall);
    }

    @Benchmark
    public String blackbirdSerializeSmall() throws Exception {
        return blackbirdWriter.writeValueAsString(protoviaSmall);
    }

    @Benchmark
    public String fastjson2SerializeSmall() {
        return JSON.toJSONString(protoviaSmall);
    }

    @Benchmark
    public String protoviaSerializeCjk() {
        return ProtoviaJson.toJson(protoviaCjk);
    }

    @Benchmark
    public String officialSerializeCjk() throws Exception {
        return officialPrinter.print(officialCjk);
    }

    @Benchmark
    public String jacksonSerializeCjk() throws Exception {
        return jacksonWriter.writeValueAsString(protoviaCjk);
    }

    @Benchmark
    public String blackbirdSerializeCjk() throws Exception {
        return blackbirdWriter.writeValueAsString(protoviaCjk);
    }

    @Benchmark
    public String fastjson2SerializeCjk() {
        return JSON.toJSONString(protoviaCjk);
    }

    @Benchmark
    public String protoviaSerializePacked() {
        return ProtoviaJson.toJson(protoviaPacked);
    }

    @Benchmark
    public String officialSerializePacked() throws Exception {
        return officialPrinter.print(officialPacked);
    }

    @Benchmark
    public String jacksonSerializePacked() throws Exception {
        return jacksonWriter.writeValueAsString(pojoPacked);
    }

    @Benchmark
    public String blackbirdSerializePacked() throws Exception {
        return blackbirdWriter.writeValueAsString(pojoPacked);
    }

    @Benchmark
    public String fastjson2SerializePacked() {
        return JSON.toJSONString(pojoPacked);
    }

    @Benchmark
    public User protoviaDeserializeSmall() {
        return ProtoviaJson.fromJson(smallJson, User.class);
    }

    @Benchmark
    public io.github.rawvoid.protovia.bench.official.User officialDeserializeSmall()
        throws Exception {
        io.github.rawvoid.protovia.bench.official.User.Builder builder =
            io.github.rawvoid.protovia.bench.official.User.newBuilder();
        officialParser.merge(smallJson, builder);
        return builder.build();
    }

    @Benchmark
    public User jacksonDeserializeSmall() throws Exception {
        return jacksonReader.readValue(smallJson);
    }

    @Benchmark
    public User blackbirdDeserializeSmall() throws Exception {
        return blackbirdReader.readValue(smallJson);
    }

    @Benchmark
    public User fastjson2DeserializeSmall() {
        return JSON.parseObject(smallJson, User.class);
    }

    @Benchmark
    public User protoviaDeserializeCjk() {
        return ProtoviaJson.fromJson(cjkJson, User.class);
    }

    @Benchmark
    public io.github.rawvoid.protovia.bench.official.User officialDeserializeCjk()
        throws Exception {
        io.github.rawvoid.protovia.bench.official.User.Builder builder =
            io.github.rawvoid.protovia.bench.official.User.newBuilder();
        officialParser.merge(cjkJson, builder);
        return builder.build();
    }

    @Benchmark
    public User jacksonDeserializeCjk() throws Exception {
        return jacksonReader.readValue(cjkJson);
    }

    @Benchmark
    public User blackbirdDeserializeCjk() throws Exception {
        return blackbirdReader.readValue(cjkJson);
    }

    @Benchmark
    public User fastjson2DeserializeCjk() {
        return JSON.parseObject(cjkJson, User.class);
    }

    @Benchmark
    public User protoviaDeserializePacked() {
        return ProtoviaJson.fromJson(packedJson, User.class);
    }

    @Benchmark
    public io.github.rawvoid.protovia.bench.official.User officialDeserializePacked()
        throws Exception {
        io.github.rawvoid.protovia.bench.official.User.Builder builder =
            io.github.rawvoid.protovia.bench.official.User.newBuilder();
        officialParser.merge(packedJson, builder);
        return builder.build();
    }

    @Benchmark
    public User jacksonDeserializePacked() throws Exception {
        return jacksonReader.readValue(packedJson);
    }

    @Benchmark
    public User blackbirdDeserializePacked() throws Exception {
        return blackbirdReader.readValue(packedJson);
    }

    @Benchmark
    public User fastjson2DeserializePacked() {
        return JSON.parseObject(packedJson, User.class);
    }
}
