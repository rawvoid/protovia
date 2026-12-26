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

import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/**
 * JMH suite comparing UTF-8 {@code byte[]} Proto3 JSON serialization and deserialization across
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
public class JsonBench {

    private User protoviaSmall;
    private User protoviaCjk;
    private User protoviaPacked;
    private User pojoPacked;
    private io.github.rawvoid.protovia.bench.official.User officialSmall;
    private io.github.rawvoid.protovia.bench.official.User officialCjk;
    private io.github.rawvoid.protovia.bench.official.User officialPacked;
    private byte[] smallUtf8;
    private byte[] cjkUtf8;
    private byte[] packedUtf8;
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
        smallUtf8 = officialPrinter.print(officialSmall).getBytes(StandardCharsets.UTF_8);
        cjkUtf8 = officialPrinter.print(officialCjk).getBytes(StandardCharsets.UTF_8);
        packedUtf8 = officialPrinter.print(officialPacked).getBytes(StandardCharsets.UTF_8);

        ObjectMapper jacksonMapper = new ObjectMapper();
        jacksonWriter = jacksonMapper.writerFor(User.class);
        jacksonReader = jacksonMapper.readerFor(User.class);

        ObjectMapper blackbirdMapper = new ObjectMapper().registerModule(new BlackbirdModule());
        blackbirdWriter = blackbirdMapper.writerFor(User.class);
        blackbirdReader = blackbirdMapper.readerFor(User.class);
    }

    @Benchmark
    public byte[] protoviaSerializeSmall() {
        return ProtoviaJson.toUtf8Bytes(protoviaSmall);
    }

    @Benchmark
    public byte[] officialSerializeSmall() throws Exception {
        return officialPrinter.print(officialSmall).getBytes(StandardCharsets.UTF_8);
    }

    @Benchmark
    public byte[] jacksonSerializeSmall() throws Exception {
        return jacksonWriter.writeValueAsBytes(protoviaSmall);
    }

    @Benchmark
    public byte[] blackbirdSerializeSmall() throws Exception {
        return blackbirdWriter.writeValueAsBytes(protoviaSmall);
    }

    @Benchmark
    public byte[] fastjson2SerializeSmall() {
        return JSON.toJSONBytes(protoviaSmall);
    }

    @Benchmark
    public byte[] protoviaSerializeCjk() {
        return ProtoviaJson.toUtf8Bytes(protoviaCjk);
    }

    @Benchmark
    public byte[] officialSerializeCjk() throws Exception {
        return officialPrinter.print(officialCjk).getBytes(StandardCharsets.UTF_8);
    }

    @Benchmark
    public byte[] jacksonSerializeCjk() throws Exception {
        return jacksonWriter.writeValueAsBytes(protoviaCjk);
    }

    @Benchmark
    public byte[] blackbirdSerializeCjk() throws Exception {
        return blackbirdWriter.writeValueAsBytes(protoviaCjk);
    }

    @Benchmark
    public byte[] fastjson2SerializeCjk() {
        return JSON.toJSONBytes(protoviaCjk);
    }

    @Benchmark
    public byte[] protoviaSerializePacked() {
        return ProtoviaJson.toUtf8Bytes(protoviaPacked);
    }

    @Benchmark
    public byte[] officialSerializePacked() throws Exception {
        return officialPrinter.print(officialPacked).getBytes(StandardCharsets.UTF_8);
    }

    @Benchmark
    public byte[] jacksonSerializePacked() throws Exception {
        return jacksonWriter.writeValueAsBytes(pojoPacked);
    }

    @Benchmark
    public byte[] blackbirdSerializePacked() throws Exception {
        return blackbirdWriter.writeValueAsBytes(pojoPacked);
    }

    @Benchmark
    public byte[] fastjson2SerializePacked() {
        return JSON.toJSONBytes(pojoPacked);
    }

    @Benchmark
    public User protoviaDeserializeSmall() {
        return ProtoviaJson.fromUtf8Bytes(smallUtf8, User.class);
    }

    @Benchmark
    public io.github.rawvoid.protovia.bench.official.User officialDeserializeSmall()
        throws Exception {
        io.github.rawvoid.protovia.bench.official.User.Builder builder =
            io.github.rawvoid.protovia.bench.official.User.newBuilder();
        officialParser.merge(new String(smallUtf8, StandardCharsets.UTF_8), builder);
        return builder.build();
    }

    @Benchmark
    public User jacksonDeserializeSmall() throws Exception {
        return jacksonReader.readValue(smallUtf8);
    }

    @Benchmark
    public User blackbirdDeserializeSmall() throws Exception {
        return blackbirdReader.readValue(smallUtf8);
    }

    @Benchmark
    public User fastjson2DeserializeSmall() {
        return JSON.parseObject(smallUtf8, User.class);
    }

    @Benchmark
    public User protoviaDeserializeCjk() {
        return ProtoviaJson.fromUtf8Bytes(cjkUtf8, User.class);
    }

    @Benchmark
    public io.github.rawvoid.protovia.bench.official.User officialDeserializeCjk()
        throws Exception {
        io.github.rawvoid.protovia.bench.official.User.Builder builder =
            io.github.rawvoid.protovia.bench.official.User.newBuilder();
        officialParser.merge(new String(cjkUtf8, StandardCharsets.UTF_8), builder);
        return builder.build();
    }

    @Benchmark
    public User jacksonDeserializeCjk() throws Exception {
        return jacksonReader.readValue(cjkUtf8);
    }

    @Benchmark
    public User blackbirdDeserializeCjk() throws Exception {
        return blackbirdReader.readValue(cjkUtf8);
    }

    @Benchmark
    public User fastjson2DeserializeCjk() {
        return JSON.parseObject(cjkUtf8, User.class);
    }

    @Benchmark
    public User protoviaDeserializePacked() {
        return ProtoviaJson.fromUtf8Bytes(packedUtf8, User.class);
    }

    @Benchmark
    public io.github.rawvoid.protovia.bench.official.User officialDeserializePacked()
        throws Exception {
        io.github.rawvoid.protovia.bench.official.User.Builder builder =
            io.github.rawvoid.protovia.bench.official.User.newBuilder();
        officialParser.merge(new String(packedUtf8, StandardCharsets.UTF_8), builder);
        return builder.build();
    }

    @Benchmark
    public User jacksonDeserializePacked() throws Exception {
        return jacksonReader.readValue(packedUtf8);
    }

    @Benchmark
    public User blackbirdDeserializePacked() throws Exception {
        return blackbirdReader.readValue(packedUtf8);
    }

    @Benchmark
    public User fastjson2DeserializePacked() {
        return JSON.parseObject(packedUtf8, User.class);
    }
}
