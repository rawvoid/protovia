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
import io.github.rawvoid.protovia.ProtoException;
import io.github.rawvoid.protovia.ProtoException.Kind;
import io.github.rawvoid.protovia.json.JsonCodec;
import io.github.rawvoid.protovia.json.JsonOptions;
import io.github.rawvoid.protovia.json.ProtoviaJson;
import io.github.rawvoid.protovia.json.io.JsonWriter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import javax.tools.JavaFileObject;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static com.google.testing.compile.CompilationSubject.assertThat;
import static com.google.testing.compile.Compiler.javac;
import static io.github.rawvoid.protovia.processor.ProcessorTestSupport.localDateAdapter;
import static io.github.rawvoid.protovia.processor.ProcessorTestSupport.uuidAdapter;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Compile-and-execute tests for generated {@code XxxJsonCodec} scalar types, presence rules,
 * field-name policies, duplicate/unknown field handling, enums, adapted fields, and null guards.
 *
 * @author Rawvoid
 */
class JsonCodecScalarsAndEnumsTest {

    private static final JsonOptions INCLUDE_DEFAULTS =
        JsonOptions.builder().includingDefaultValues(true).build();
    private static final JsonOptions PRESERVE_NAMES =
        JsonOptions.builder().preservingProtoFieldNames(true).build();
    private static final JsonOptions IGNORE_UNKNOWN =
        JsonOptions.builder().ignoringUnknownFields(true).build();
    private static final JsonOptions ENUMS_AS_INTS =
        JsonOptions.builder().printingEnumsAsInts(true).build();
    private static final JsonOptions DEFAULTS_AND_INTS =
        JsonOptions.builder().includingDefaultValues(true).printingEnumsAsInts(true).build();

    private static final byte[] BINARY_SAMPLE = {(byte) 0xFB, (byte) 0xFF, (byte) 0xFE, 0x01};
    private static final String STANDARD_PADDED_B64 = "+//+AQ==";
    private static final String URL_SAFE_UNPADDED_B64 = "-__-AQ";

    @Test
    void allFifteenScalarTypesRoundTripWithExactJsonFormat() throws Exception {
        CompiledClasses compiled = compileAndLoad(JavaFileObjects.forSourceLines(
            "demo.AllScalars",
            "package demo;",
            "import io.github.rawvoid.protovia.ProtoType;",
            "import io.github.rawvoid.protovia.annotation.ProtoField;",
            "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
            "import java.nio.ByteBuffer;",
            "@ProtoMessage",
            "public class AllScalars {",
            "  @ProtoField(number = 1, type = ProtoType.INT32) public int i32;",
            "  @ProtoField(number = 2, type = ProtoType.SINT32) public int s32;",
            "  @ProtoField(number = 3, type = ProtoType.SFIXED32) public int sf32;",
            "  @ProtoField(number = 4, type = ProtoType.UINT32) public int u32;",
            "  @ProtoField(number = 5, type = ProtoType.FIXED32) public int f32;",
            "  @ProtoField(number = 6, type = ProtoType.INT64) public long i64;",
            "  @ProtoField(number = 7, type = ProtoType.SINT64) public long s64;",
            "  @ProtoField(number = 8, type = ProtoType.SFIXED64) public long sf64;",
            "  @ProtoField(number = 9, type = ProtoType.UINT64) public long u64;",
            "  @ProtoField(number = 10, type = ProtoType.FIXED64) public long f64;",
            "  @ProtoField(number = 11, type = ProtoType.FLOAT) public float flt;",
            "  @ProtoField(number = 12, type = ProtoType.DOUBLE) public double dbl;",
            "  @ProtoField(number = 13, type = ProtoType.BOOL) public boolean b;",
            "  @ProtoField(number = 14, type = ProtoType.STRING) public String str;",
            "  @ProtoField(number = 15, type = ProtoType.BYTES) public byte[] raw;",
            "  @ProtoField(number = 16, type = ProtoType.BYTES) public ByteBuffer buf;",
            "}"));

        JsonCodec<Object> codec = compiled.codec("demo.AllScalars");
        assertSame(codec, ProtoviaJson.codec(compiled.rawClass("demo.AllScalars")));

        byte[] backing = {9, 9, (byte) 0xFB, (byte) 0xFF, (byte) 0xFE, 0x01, 8, 8};
        ByteBuffer heapSlice = ByteBuffer.wrap(backing, 2, 4);

        Object msg = compiled.newInstance("demo.AllScalars");
        setField(msg, "i32", Integer.MIN_VALUE);
        setField(msg, "s32", -12345);
        setField(msg, "sf32", Integer.MAX_VALUE);
        setField(msg, "u32", -1);
        setField(msg, "f32", -1);
        setField(msg, "i64", Long.MIN_VALUE);
        setField(msg, "s64", -9876543210123L);
        setField(msg, "sf64", Long.MAX_VALUE);
        setField(msg, "u64", -1L);
        setField(msg, "f64", -1L);
        setField(msg, "flt", -0.0f);
        setField(msg, "dbl", -0.0d);
        setField(msg, "b", true);
        setField(msg, "str", "a\"b\nc\td\\e 你好🌍");
        setField(msg, "raw", BINARY_SAMPLE);
        setField(msg, "buf", heapSlice);

        String expected = "{"
            + "\"i32\":-2147483648,"
            + "\"s32\":-12345,"
            + "\"sf32\":2147483647,"
            + "\"u32\":4294967295,"
            + "\"f32\":4294967295,"
            + "\"i64\":\"-9223372036854775808\","
            + "\"s64\":\"-9876543210123\","
            + "\"sf64\":\"9223372036854775807\","
            + "\"u64\":\"18446744073709551615\","
            + "\"f64\":\"18446744073709551615\","
            + "\"flt\":-0.0,"
            + "\"dbl\":-0.0,"
            + "\"b\":true,"
            + "\"str\":\"a\\\"b\\nc\\td\\\\e 你好🌍\","
            + "\"raw\":\"" + STANDARD_PADDED_B64 + "\","
            + "\"buf\":\"" + STANDARD_PADDED_B64 + "\""
            + "}";
        String json = codec.toJson(msg);
        assertEquals(expected, json);
        assertEquals(2, heapSlice.position());
        assertEquals(6, heapSlice.limit());

        Object decoded = codec.fromJson(json);
        assertEquals(Integer.MIN_VALUE, getField(decoded, "i32"));
        assertEquals(-12345, getField(decoded, "s32"));
        assertEquals(Integer.MAX_VALUE, getField(decoded, "sf32"));
        assertEquals(-1, getField(decoded, "u32"));
        assertEquals(-1, getField(decoded, "f32"));
        assertEquals(Long.MIN_VALUE, getField(decoded, "i64"));
        assertEquals(-9876543210123L, getField(decoded, "s64"));
        assertEquals(Long.MAX_VALUE, getField(decoded, "sf64"));
        assertEquals(-1L, getField(decoded, "u64"));
        assertEquals(-1L, getField(decoded, "f64"));
        assertEquals(Float.floatToRawIntBits(-0.0f), Float.floatToRawIntBits((float) getField(decoded, "flt")));
        assertEquals(Double.doubleToRawLongBits(-0.0d), Double.doubleToRawLongBits((double) getField(decoded, "dbl")));
        assertEquals(true, getField(decoded, "b"));
        assertEquals("a\"b\nc\td\\e 你好🌍", getField(decoded, "str"));
        assertArrayEquals(BINARY_SAMPLE, (byte[]) getField(decoded, "raw"));
        assertArrayEquals(BINARY_SAMPLE, remainingBytes((ByteBuffer) getField(decoded, "buf")));

        // URL-safe unpadded Base64 accepted on input for both byte[] and ByteBuffer.
        Object fromUrlSafe = codec.fromJson(
            "{\"raw\":\"" + URL_SAFE_UNPADDED_B64 + "\",\"buf\":\"" + URL_SAFE_UNPADDED_B64 + "\"}");
        assertArrayEquals(BINARY_SAMPLE, (byte[]) getField(fromUrlSafe, "raw"));
        assertArrayEquals(BINARY_SAMPLE, remainingBytes((ByteBuffer) getField(fromUrlSafe, "buf")));

        // Direct ByteBuffer position/limit are preserved during encoding.
        ByteBuffer direct = ByteBuffer.allocateDirect(6);
        direct.put((byte) 7).put(BINARY_SAMPLE).put((byte) 8);
        direct.position(1).limit(5);
        Object directMsg = compiled.newInstance("demo.AllScalars");
        setField(directMsg, "buf", direct);
        assertEquals("{\"buf\":\"" + STANDARD_PADDED_B64 + "\"}", codec.toJson(directMsg));
        assertEquals(1, direct.position());
        assertEquals(5, direct.limit());

        // Special float and double values: NaN, Infinity, -Infinity.
        Object specials = compiled.newInstance("demo.AllScalars");
        setField(specials, "flt", Float.NaN);
        setField(specials, "dbl", Double.POSITIVE_INFINITY);
        String nanInfJson = codec.toJson(specials);
        assertEquals("{\"flt\":\"NaN\",\"dbl\":\"Infinity\"}", nanInfJson);
        Object nanInfDecoded = codec.fromJson(nanInfJson);
        assertTrue(Float.isNaN((float) getField(nanInfDecoded, "flt")));
        assertEquals(Double.POSITIVE_INFINITY, getField(nanInfDecoded, "dbl"));

        setField(specials, "flt", Float.NEGATIVE_INFINITY);
        setField(specials, "dbl", Double.NaN);
        String negInfNanJson = codec.toJson(specials);
        assertEquals("{\"flt\":\"-Infinity\",\"dbl\":\"NaN\"}", negInfNanJson);
        Object negInfNanDecoded = codec.fromJson(negInfNanJson);
        assertEquals(Float.NEGATIVE_INFINITY, getField(negInfNanDecoded, "flt"));
        assertTrue(Double.isNaN((double) getField(negInfNanDecoded, "dbl")));
        setField(specials, "flt", Float.POSITIVE_INFINITY);
        setField(specials, "dbl", Double.NEGATIVE_INFINITY);
        String posInfNegInfJson = codec.toJson(specials);
        assertEquals("{\"flt\":\"Infinity\",\"dbl\":\"-Infinity\"}", posInfNegInfJson);
        Object posInfNegInfDecoded = codec.fromJson(posInfNegInfJson);
        assertEquals(Float.POSITIVE_INFINITY, getField(posInfNegInfDecoded, "flt"));
        assertEquals(Double.NEGATIVE_INFINITY, getField(posInfNegInfDecoded, "dbl"));

        // Default false/empty values omitted by default and emitted when includingDefaultValues is true.
        Object zero = compiled.newInstance("demo.AllScalars");
        assertEquals("{}", codec.toJson(zero));
        assertEquals(
            "{\"i32\":0,\"s32\":0,\"sf32\":0,\"u32\":0,\"f32\":0,"
                + "\"i64\":\"0\",\"s64\":\"0\",\"sf64\":\"0\",\"u64\":\"0\",\"f64\":\"0\","
                + "\"flt\":0.0,\"dbl\":0.0,\"b\":false,\"str\":\"\",\"raw\":\"\",\"buf\":\"\"}",
            codec.withOptions(INCLUDE_DEFAULTS).toJson(zero));
    }

    @Test
    void implicitPresenceVsOptionalVsIncludingDefaultValuesAndNullInput() throws Exception {
        CompiledClasses compiled = compileAndLoad(
            JavaFileObjects.forSourceLines(
                "demo.Presence",
                "package demo;",
                "import io.github.rawvoid.protovia.annotation.ProtoField;",
                "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                "import java.nio.ByteBuffer;",
                "import java.util.Optional;",
                "@ProtoMessage",
                "public class Presence {",
                "  @ProtoField(number = 1) public int pInt;",
                "  @ProtoField(number = 2) public long pLong;",
                "  @ProtoField(number = 3) public float pFloat;",
                "  @ProtoField(number = 4) public double pDouble;",
                "  @ProtoField(number = 5) public boolean pBool;",
                "  @ProtoField(number = 6) public Integer bInt;",
                "  @ProtoField(number = 7) public Long bLong;",
                "  @ProtoField(number = 8) public Float bFloat;",
                "  @ProtoField(number = 9) public Double bDouble;",
                "  @ProtoField(number = 10) public Boolean bBool;",
                "  @ProtoField(number = 11) public String bStr;",
                "  @ProtoField(number = 12) public byte[] bBytes;",
                "  @ProtoField(number = 13) public ByteBuffer bBuf;",
                "  @ProtoField(number = 14, optional = true) public Integer oInt;",
                "  @ProtoField(number = 15, optional = true) public String oStr;",
                "  @ProtoField(number = 16, optional = true) public Boolean oBool;",
                "  @ProtoField(number = 17, optional = true) public byte[] oBytes;",
                "  @ProtoField(number = 18) public Optional<Integer> jInt = Optional.empty();",
                "  @ProtoField(number = 19) public Optional<String> jStr = Optional.empty();",
                "  @ProtoField(number = 20) public Optional<Boolean> jBool = Optional.empty();",
                "  @ProtoField(number = 21) public Optional<Integer> jNull;",
                "}"),
            JavaFileObjects.forSourceLines(
                "demo.DefaultsInit",
                "package demo;",
                "import io.github.rawvoid.protovia.annotation.ProtoField;",
                "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                "import java.util.Optional;",
                "@ProtoMessage",
                "public class DefaultsInit {",
                "  @ProtoField(number = 1) public int count = 42;",
                "  @ProtoField(number = 2) public String label = \"keep\";",
                "  @ProtoField(number = 3, optional = true) public Integer optNum = 9;",
                "  @ProtoField(number = 4) public Optional<String> optText = Optional.of(\"stay\");",
                "}"));

        JsonCodec<Object> codec = compiled.codec("demo.Presence");
        JsonCodec<Object> incDefCodec = codec.withOptions(INCLUDE_DEFAULTS);

        // Default options omit all zero/null/empty implicit and optional fields.
        Object empty = compiled.newInstance("demo.Presence");
        assertEquals("{}", codec.toJson(empty));

        // includingDefaultValues prints implicit defaults (including null boxed/ref fields), never unset optionals.
        assertEquals(
            "{\"pInt\":0,\"pLong\":\"0\",\"pFloat\":0.0,\"pDouble\":0.0,\"pBool\":false,"
                + "\"bInt\":0,\"bLong\":\"0\",\"bFloat\":0.0,\"bDouble\":0.0,\"bBool\":false,"
                + "\"bStr\":\"\",\"bBytes\":\"\",\"bBuf\":\"\"}",
            incDefCodec.toJson(empty));

        // Negative zero (-0.0f / -0.0d) has raw bits != 0, so it is preserved even without includingDefaultValues.
        Object negZero = compiled.newInstance("demo.Presence");
        setField(negZero, "pFloat", -0.0f);
        setField(negZero, "pDouble", -0.0d);
        setField(negZero, "bFloat", -0.0f);
        setField(negZero, "bDouble", -0.0d);
        String negZeroJson = codec.toJson(negZero);
        assertEquals("{\"pFloat\":-0.0,\"pDouble\":-0.0,\"bFloat\":-0.0,\"bDouble\":-0.0}", negZeroJson);
        Object negZeroDecoded = codec.fromJson(negZeroJson);
        assertEquals(Float.floatToRawIntBits(-0.0f), Float.floatToRawIntBits((float) getField(negZeroDecoded, "pFloat")));
        assertEquals(Double.doubleToRawLongBits(-0.0d), Double.doubleToRawLongBits((double) getField(negZeroDecoded, "pDouble")));
        assertEquals(Float.floatToRawIntBits(-0.0f), Float.floatToRawIntBits((Float) getField(negZeroDecoded, "bFloat")));
        assertEquals(Double.doubleToRawLongBits(-0.0d), Double.doubleToRawLongBits((Double) getField(negZeroDecoded, "bDouble")));

        // Explicitly set default values on optional and Optional<T> are emitted even without includingDefaultValues.
        Object explicitDefaults = compiled.newInstance("demo.Presence");
        setField(explicitDefaults, "oInt", 0);
        setField(explicitDefaults, "oStr", "");
        setField(explicitDefaults, "oBool", false);
        setField(explicitDefaults, "oBytes", new byte[0]);
        setField(explicitDefaults, "jInt", Optional.of(0));
        setField(explicitDefaults, "jStr", Optional.of(""));
        setField(explicitDefaults, "jBool", Optional.of(false));
        assertEquals(
            "{\"oInt\":0,\"oStr\":\"\",\"oBool\":false,\"oBytes\":\"\","
                + "\"jInt\":0,\"jStr\":\"\",\"jBool\":false}",
            codec.toJson(explicitDefaults));

        // JSON null leaves fields absent and preserves POJO default initializers.
        JsonCodec<Object> initCodec = compiled.codec("demo.DefaultsInit");
        Object withNulls = initCodec.fromJson(
            "{\"count\":null,\"label\":null,\"optNum\":null,\"optText\":null}");
        assertEquals(42, getField(withNulls, "count"));
        assertEquals("keep", getField(withNulls, "label"));
        assertEquals(9, getField(withNulls, "optNum"));
        assertEquals(Optional.of("stay"), getField(withNulls, "optText"));
    }

    @Test
    void preservingProtoFieldNamesAndDualNameInput() throws Exception {
        CompiledClasses compiled = compileAndLoad(JavaFileObjects.forSourceLines(
            "demo.Named",
            "package demo;",
            "import io.github.rawvoid.protovia.annotation.ProtoField;",
            "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
            "@ProtoMessage",
            "public class Named {",
            "  @ProtoField(number = 1, name = \"foo_bar\") public int fooBar;",
            "  @ProtoField(number = 2, name = \"user_display_name\") public String userDisplayName;",
            "}"));

        JsonCodec<Object> camelCodec = compiled.codec("demo.Named");
        JsonCodec<Object> snakeCodec = camelCodec.withOptions(PRESERVE_NAMES);

        Object msg = compiled.newInstance("demo.Named");
        setField(msg, "fooBar", 7);
        setField(msg, "userDisplayName", "Alice");

        assertEquals("{\"fooBar\":7,\"userDisplayName\":\"Alice\"}", camelCodec.toJson(msg));
        assertEquals("{\"foo_bar\":7,\"user_display_name\":\"Alice\"}", snakeCodec.toJson(msg));

        // Both codecs accept snake_case, lowerCamelCase, and mixed input.
        String[] inputs = {
            "{\"foo_bar\":7,\"user_display_name\":\"Alice\"}",
            "{\"fooBar\":7,\"userDisplayName\":\"Alice\"}",
            "{\"foo_bar\":7,\"userDisplayName\":\"Alice\"}",
            "{\"fooBar\":7,\"user_display_name\":\"Alice\"}"
        };
        for (String input : inputs) {
            Object fromCamel = camelCodec.fromJson(input);
            assertEquals(7, getField(fromCamel, "fooBar"));
            assertEquals("Alice", getField(fromCamel, "userDisplayName"));

            Object fromSnake = snakeCodec.fromJson(input);
            assertEquals(7, getField(fromSnake, "fooBar"));
            assertEquals("Alice", getField(fromSnake, "userDisplayName"));
        }
    }

    @Test
    void duplicateFieldsRejectedIncludingAliasesAndNullPairs() throws Exception {
        CompiledClasses compiled = compileAndLoad(JavaFileObjects.forSourceLines(
            "demo.Dup",
            "package demo;",
            "import io.github.rawvoid.protovia.annotation.ProtoField;",
            "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
            "@ProtoMessage",
            "public class Dup {",
            "  @ProtoField(number = 1) public int a;",
            "  @ProtoField(number = 2, name = \"foo_bar\") public int fooBar;",
            "}"));

        JsonCodec<Object> codec = compiled.codec("demo.Dup");
        assertProtoError(Kind.WIRE_FORMAT, () -> codec.fromJson("{\"a\":1,\"a\":2}"));
        assertProtoError(Kind.WIRE_FORMAT, () -> codec.fromJson("{\"foo_bar\":1,\"fooBar\":2}"));
        assertProtoError(Kind.WIRE_FORMAT, () -> codec.fromJson("{\"fooBar\":1,\"foo_bar\":2}"));
        assertProtoError(Kind.WIRE_FORMAT, () -> codec.fromJson("{\"a\":null,\"a\":1}"));
        assertProtoError(Kind.WIRE_FORMAT, () -> codec.fromJson("{\"a\":1,\"a\":null}"));
    }

    @Test
    void unknownFieldsRejectedOrSkippedIncludingDeeplyNestedValues() throws Exception {
        CompiledClasses compiled = compileAndLoad(JavaFileObjects.forSourceLines(
            "demo.Known",
            "package demo;",
            "import io.github.rawvoid.protovia.annotation.ProtoField;",
            "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
            "@ProtoMessage",
            "public class Known {",
            "  @ProtoField(number = 1) public String name;",
            "  @ProtoField(number = 2) public int count;",
            "}"));

        JsonCodec<Object> strictCodec = compiled.codec("demo.Known");
        JsonCodec<Object> ignoreCodec = strictCodec.withOptions(IGNORE_UNKNOWN);

        String payload = "{"
            + "\"extraObj\":{\"nested\":{\"arr\":[1,-2.5e3,true,false,null,\"hi\\\"\\\\\\n\",{\"deep\":[]}]}},"
            + "\"name\":\"ok\","
            + "\"extraArr\":[[{\"k\":\"v\"}],null,true,false,42,\"text\"],"
            + "\"extraNull\":null,"
            + "\"extraBool\":false,"
            + "\"extraNum\":123.456,"
            + "\"extraStr\":\"skip me\","
            + "\"count\":9"
            + "}";

        assertProtoError(Kind.WIRE_FORMAT, () -> strictCodec.fromJson(payload));

        Object decoded = ignoreCodec.fromJson(payload);
        assertEquals("ok", getField(decoded, "name"));
        assertEquals(9, getField(decoded, "count"));
    }

    @Test
    void enumsEncodeDecodeUnknownsShiftedZeroAndCrossPackageCollisions() throws Exception {
        CompiledClasses compiled = compileAndLoad(
            JavaFileObjects.forSourceLines(
                "demo.Status",
                "package demo;",
                "import io.github.rawvoid.protovia.annotation.ProtoEnum;",
                "import io.github.rawvoid.protovia.annotation.ProtoEnumValue;",
                "@ProtoEnum",
                "public enum Status {",
                "  @ProtoEnumValue(0) UNKNOWN,",
                "  @ProtoEnumValue(1) ACTIVE,",
                "  @ProtoEnumValue(2) PAUSED",
                "}"),
            JavaFileObjects.forSourceLines(
                "demo.OpenStatus",
                "package demo;",
                "import io.github.rawvoid.protovia.annotation.ProtoEnum;",
                "import io.github.rawvoid.protovia.annotation.ProtoEnumValue;",
                "import io.github.rawvoid.protovia.annotation.ProtoUnrecognized;",
                "@ProtoEnum",
                "public enum OpenStatus {",
                "  @ProtoEnumValue(0) UNKNOWN,",
                "  @ProtoEnumValue(1) ACTIVE,",
                "  @ProtoUnrecognized UNRECOGNIZED",
                "}"),
            JavaFileObjects.forSourceLines(
                "demo.ShiftedStatus",
                "package demo;",
                "import io.github.rawvoid.protovia.annotation.ProtoEnum;",
                "import io.github.rawvoid.protovia.annotation.ProtoEnumValue;",
                "@ProtoEnum",
                "public enum ShiftedStatus {",
                "  @ProtoEnumValue(1) ACTIVE,",
                "  @ProtoEnumValue(2) PAUSED,",
                "  @ProtoEnumValue(0) UNKNOWN",
                "}"),
            JavaFileObjects.forSourceLines(
                "a.Status",
                "package a;",
                "import io.github.rawvoid.protovia.annotation.ProtoEnum;",
                "import io.github.rawvoid.protovia.annotation.ProtoEnumValue;",
                "@ProtoEnum",
                "public enum Status {",
                "  @ProtoEnumValue(0) UNKNOWN,",
                "  @ProtoEnumValue(1) A_ONE",
                "}"),
            JavaFileObjects.forSourceLines(
                "b.Status",
                "package b;",
                "import io.github.rawvoid.protovia.annotation.ProtoEnum;",
                "import io.github.rawvoid.protovia.annotation.ProtoEnumValue;",
                "@ProtoEnum",
                "public enum Status {",
                "  @ProtoEnumValue(0) UNKNOWN,",
                "  @ProtoEnumValue(2) B_TWO",
                "}"),
            JavaFileObjects.forSourceLines(
                "demo.EnumHolder",
                "package demo;",
                "import io.github.rawvoid.protovia.annotation.ProtoField;",
                "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                "import java.util.Optional;",
                "@ProtoMessage",
                "public class EnumHolder {",
                "  @ProtoField(number = 1) public Status status = Status.ACTIVE;",
                "  @ProtoField(number = 2) public Optional<Status> optStatus = Optional.empty();",
                "  @ProtoField(number = 3) public OpenStatus openStatus;",
                "  @ProtoField(number = 4) public ShiftedStatus shiftedStatus;",
                "  @ProtoField(number = 5) public a.Status statusA;",
                "  @ProtoField(number = 6) public b.Status statusB;",
                "  @ProtoField(number = 7) public Optional<OpenStatus> optOpenStatus = Optional.empty();",
                "}"));

        JsonCodec<Object> codec = compiled.codec("demo.EnumHolder");
        JsonCodec<Object> intCodec = codec.withOptions(ENUMS_AS_INTS);
        JsonCodec<Object> incDefCodec = codec.withOptions(INCLUDE_DEFAULTS);
        JsonCodec<Object> incDefIntCodec = codec.withOptions(DEFAULTS_AND_INTS);
        JsonCodec<Object> ignoreCodec = codec.withOptions(IGNORE_UNKNOWN);

        Object statusUnknown = compiled.enumConstant("demo.Status", "UNKNOWN");
        Object statusActive = compiled.enumConstant("demo.Status", "ACTIVE");
        Object openActive = compiled.enumConstant("demo.OpenStatus", "ACTIVE");
        Object openUnrecognized = compiled.enumConstant("demo.OpenStatus", "UNRECOGNIZED");
        Object shiftedPaused = compiled.enumConstant("demo.ShiftedStatus", "PAUSED");
        Object aOne = compiled.enumConstant("a.Status", "A_ONE");
        Object bTwo = compiled.enumConstant("b.Status", "B_TWO");

        // Zero values omitted by default; shifted zero uses @ProtoEnumValue(0), not declaration index 0.
        Object zeros = compiled.newInstance("demo.EnumHolder");
        setField(zeros, "status", statusUnknown);
        assertEquals("{}", codec.toJson(zeros));
        assertEquals(
            "{\"status\":\"STATUS_UNKNOWN\",\"openStatus\":\"OPEN_STATUS_UNKNOWN\","
                + "\"shiftedStatus\":\"SHIFTED_STATUS_UNKNOWN\",\"statusA\":\"STATUS_UNKNOWN\","
                + "\"statusB\":\"STATUS_UNKNOWN\"}",
            incDefCodec.toJson(zeros));
        assertEquals(
            "{\"status\":0,\"openStatus\":0,\"shiftedStatus\":0,\"statusA\":0,\"statusB\":0}",
            incDefIntCodec.toJson(zeros));

        // Encodes exported .proto constant names and unquoted ints when printingEnumsAsInts is true.
        Object populated = compiled.newInstance("demo.EnumHolder");
        setField(populated, "status", statusActive);
        setField(populated, "optStatus", Optional.of(statusUnknown));
        setField(populated, "openStatus", openActive);
        setField(populated, "shiftedStatus", shiftedPaused);
        setField(populated, "statusA", aOne);
        setField(populated, "statusB", bTwo);

        String namesJson = codec.toJson(populated);
        assertEquals(
            "{\"status\":\"STATUS_ACTIVE\",\"optStatus\":\"STATUS_UNKNOWN\","
                + "\"openStatus\":\"OPEN_STATUS_ACTIVE\",\"shiftedStatus\":\"SHIFTED_STATUS_PAUSED\","
                + "\"statusA\":\"STATUS_A_ONE\",\"statusB\":\"STATUS_B_TWO\"}",
            namesJson);
        String intsJson = intCodec.toJson(populated);
        assertEquals(
            "{\"status\":1,\"optStatus\":0,\"openStatus\":1,\"shiftedStatus\":2,\"statusA\":1,\"statusB\":2}",
            intsJson);

        // Decodes both .proto names and unquoted int32, including cross-package same-simple-name enums.
        for (String input : new String[]{namesJson, intsJson}) {
            Object decoded = codec.fromJson(input);
            assertEquals(statusActive, getField(decoded, "status"));
            assertEquals(Optional.of(statusUnknown), getField(decoded, "optStatus"));
            assertEquals(openActive, getField(decoded, "openStatus"));
            assertEquals(shiftedPaused, getField(decoded, "shiftedStatus"));
            assertEquals(aOne, getField(decoded, "statusA"));
            assertEquals(bTwo, getField(decoded, "statusB"));
        }

        // Rejects quoted integer, bare Java constant name, and unknown enum string when strict.
        assertProtoError(Kind.WIRE_FORMAT, () -> codec.fromJson("{\"status\":\"1\"}"));
        assertProtoError(Kind.WIRE_FORMAT, () -> codec.fromJson("{\"status\":\"ACTIVE\"}"));
        assertProtoError(Kind.WIRE_FORMAT, () -> codec.fromJson("{\"status\":\"STATUS_FUTURE\"}"));

        // Unknown enum string is ignored when ignoringUnknownFields is true (no NPE on Optional, POJO default kept).
        Object ignored = ignoreCodec.fromJson(
            "{\"status\":\"STATUS_FUTURE\",\"optStatus\":\"STATUS_FUTURE\",\"optOpenStatus\":\"OPEN_STATUS_FUTURE\"}");
        assertEquals(statusActive, getField(ignored, "status"));
        assertEquals(Optional.empty(), getField(ignored, "optStatus"));
        assertEquals(Optional.empty(), getField(ignored, "optOpenStatus"));

        // Unknown int32 without @ProtoUnrecognized behaves as absent; with @ProtoUnrecognized decodes to sentinel.
        Object unknownInts = codec.fromJson(
            "{\"status\":99,\"optStatus\":99,\"openStatus\":99,\"optOpenStatus\":999}");
        assertEquals(statusActive, getField(unknownInts, "status"));
        assertEquals(Optional.empty(), getField(unknownInts, "optStatus"));
        assertEquals(openUnrecognized, getField(unknownInts, "openStatus"));
        assertEquals(Optional.of(openUnrecognized), getField(unknownInts, "optOpenStatus"));

        // Encoding @ProtoUnrecognized throws ENCODE_ERROR whether includingDefaultValues is false or true.
        assertProtoError(Kind.ENCODE_ERROR, () -> codec.toJson(unknownInts));
        assertProtoError(Kind.ENCODE_ERROR, () -> incDefCodec.toJson(unknownInts));

        // Optional<OpenStatus> alone decoding unknown int 999 also rejects encoding.
        Object onlyOptOpen = codec.fromJson("{\"optOpenStatus\":999}");
        assertEquals(Optional.of(openUnrecognized), getField(onlyOptOpen, "optOpenStatus"));
        assertProtoError(Kind.ENCODE_ERROR, () -> codec.toJson(onlyOptOpen));
        assertProtoError(Kind.ENCODE_ERROR, () -> incDefCodec.toJson(onlyOptOpen));
    }

    @Test
    void adaptedFieldsEmitEpochDayZeroDefaultsAndRejectNullToWire() throws Exception {
        CompiledClasses compiled = compileAndLoad(
            localDateAdapter(),
            uuidAdapter(),
            JavaFileObjects.forSourceLines(
                "demo.BytesTag",
                "package demo;",
                "import java.util.Arrays;",
                "public final class BytesTag {",
                "  public final byte[] raw;",
                "  public BytesTag(byte[] raw) { this.raw = raw; }",
                "  @Override public boolean equals(Object o) {",
                "    return o instanceof BytesTag other && Arrays.equals(raw, other.raw);",
                "  }",
                "  @Override public int hashCode() { return Arrays.hashCode(raw); }",
                "}"),
            JavaFileObjects.forSourceLines(
                "demo.TagBytesAdapter",
                "package demo;",
                "import io.github.rawvoid.protovia.ProtoType;",
                "import io.github.rawvoid.protovia.annotation.ProtoScalar;",
                "import io.github.rawvoid.protovia.ProtoAdapter;",
                "@ProtoScalar(ProtoType.BYTES)",
                "public final class TagBytesAdapter implements ProtoAdapter<BytesTag, byte[]> {",
                "  public static final TagBytesAdapter INSTANCE = new TagBytesAdapter();",
                "  public byte[] toWire(BytesTag value) { return value.raw; }",
                "  public BytesTag fromWire(byte[] wire) { return new BytesTag(wire); }",
                "}"),
            JavaFileObjects.forSourceLines(
                "demo.NullIntAdapter",
                "package demo;",
                "import io.github.rawvoid.protovia.ProtoType;",
                "import io.github.rawvoid.protovia.annotation.ProtoScalar;",
                "import io.github.rawvoid.protovia.ProtoAdapter;",
                "@ProtoScalar(ProtoType.INT32)",
                "public final class NullIntAdapter implements ProtoAdapter<String, Integer> {",
                "  public static final NullIntAdapter INSTANCE = new NullIntAdapter();",
                "  public Integer toWire(String value) { return null; }",
                "  public String fromWire(Integer wire) { return String.valueOf(wire); }",
                "}"),
            JavaFileObjects.forSourceLines(
                "demo.NullStringAdapter",
                "package demo;",
                "import io.github.rawvoid.protovia.ProtoType;",
                "import io.github.rawvoid.protovia.annotation.ProtoScalar;",
                "import io.github.rawvoid.protovia.ProtoAdapter;",
                "@ProtoScalar(ProtoType.STRING)",
                "public final class NullStringAdapter implements ProtoAdapter<Integer, String> {",
                "  public static final NullStringAdapter INSTANCE = new NullStringAdapter();",
                "  public String toWire(Integer value) { return null; }",
                "  public Integer fromWire(String wire) { return Integer.valueOf(wire); }",
                "}"),
            JavaFileObjects.forSourceLines(
                "demo.Adapted",
                "package demo;",
                "import io.github.rawvoid.protovia.annotation.ProtoField;",
                "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                "import java.time.LocalDate;",
                "import java.util.Optional;",
                "import java.util.UUID;",
                "@ProtoMessage",
                "public class Adapted {",
                "  @ProtoField(number = 1, adapter = LocalDateEpochDay.class) public LocalDate date;",
                "  @ProtoField(number = 2, adapter = UuidString.class) public UUID id;",
                "  @ProtoField(number = 3, adapter = TagBytesAdapter.class) public BytesTag tag;",
                "  @ProtoField(number = 4, adapter = LocalDateEpochDay.class) public Optional<LocalDate> optDate = Optional.empty();",
                "}"),
            JavaFileObjects.forSourceLines(
                "demo.NullAdaptedInt",
                "package demo;",
                "import io.github.rawvoid.protovia.annotation.ProtoField;",
                "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                "@ProtoMessage",
                "public class NullAdaptedInt {",
                "  @ProtoField(number = 1, adapter = NullIntAdapter.class) public String value;",
                "}"),
            JavaFileObjects.forSourceLines(
                "demo.NullAdaptedString",
                "package demo;",
                "import io.github.rawvoid.protovia.annotation.ProtoField;",
                "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                "@ProtoMessage",
                "public class NullAdaptedString {",
                "  @ProtoField(number = 1, adapter = NullStringAdapter.class) public Integer value;",
                "}"));

        JsonCodec<Object> codec = compiled.codec("demo.Adapted");
        JsonCodec<Object> incDefCodec = codec.withOptions(INCLUDE_DEFAULTS);

        // Implicit null adapted fields are omitted by default and emit wire defaults when includingDefaultValues is true.
        Object empty = compiled.newInstance("demo.Adapted");
        assertEquals("{}", codec.toJson(empty));
        assertEquals("{\"date\":0,\"id\":\"\",\"tag\":\"\"}", incDefCodec.toJson(empty));

        // Non-null epoch day 0 is always emitted even without includingDefaultValues and roundtrips cleanly.
        LocalDate epoch = LocalDate.ofEpochDay(0);
        UUID uuid = UUID.fromString("123e4567-e89b-12d3-a456-426614174000");
        Object tag = compiled.rawClass("demo.BytesTag").getConstructor(byte[].class).newInstance((Object) BINARY_SAMPLE);

        Object populated = compiled.newInstance("demo.Adapted");
        setField(populated, "date", epoch);
        setField(populated, "id", uuid);
        setField(populated, "tag", tag);
        setField(populated, "optDate", Optional.of(epoch));

        String json = codec.toJson(populated);
        assertEquals(
            "{\"date\":0,\"id\":\"" + uuid + "\",\"tag\":\"" + STANDARD_PADDED_B64 + "\",\"optDate\":0}",
            json);
        Object decoded = codec.fromJson(json);
        assertEquals(epoch, getField(decoded, "date"));
        assertEquals(uuid, getField(decoded, "id"));
        assertEquals(tag, getField(decoded, "tag"));
        assertEquals(Optional.of(epoch), getField(decoded, "optDate"));

        // Adapter toWire returning null throws ENCODE_ERROR for both boxed Integer and String wires.
        JsonCodec<Object> nullIntCodec = compiled.codec("demo.NullAdaptedInt");
        Object badInt = compiled.newInstance("demo.NullAdaptedInt");
        setField(badInt, "value", "boom");
        assertProtoError(Kind.ENCODE_ERROR, () -> nullIntCodec.toJson(badInt));

        JsonCodec<Object> nullStringCodec = compiled.codec("demo.NullAdaptedString");
        Object badString = compiled.newInstance("demo.NullAdaptedString");
        setField(badString, "value", 1);
        assertProtoError(Kind.ENCODE_ERROR, () -> nullStringCodec.toJson(badString));
    }

    @Test
    void jsonInternalFieldNamesCompileStrictlyAndRoundtrip() throws Exception {
        CompiledClasses compiled = compileAndLoad(
            JavaFileObjects.forSourceLines(
                "demo.Flag",
                "package demo;",
                "import io.github.rawvoid.protovia.annotation.ProtoEnum;",
                "import io.github.rawvoid.protovia.annotation.ProtoEnumValue;",
                "@ProtoEnum",
                "public enum Flag {",
                "  @ProtoEnumValue(0) ZERO,",
                "  @ProtoEnumValue(1) ONE",
                "}"),
            JavaFileObjects.forSourceLines(
                "demo.InternalNames",
                "package demo;",
                "import io.github.rawvoid.protovia.annotation.ProtoField;",
                "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                "import io.github.rawvoid.protovia.annotation.ProtoOneof;",
                "import java.util.Map;",
                "@ProtoMessage",
                "public class InternalNames {",
                "  @ProtoField(number = 1) public String _opts;",
                "  @ProtoField(number = 2) public boolean _incDef;",
                "  @ProtoField(number = 3) public boolean _presNames;",
                "  @ProtoField(number = 4) public boolean _ignoreUnknown;",
                "  @ProtoField(number = 5) public int _seen;",
                "  @ProtoField(number = 6) public int _oneofs;",
                "  @ProtoField(number = 7) public int _slot;",
                "  @ProtoField(number = 8) public int _s;",
                "  @ProtoField(number = 9) public Map<String, Flag> _map;",
                "  @ProtoField(number = 10) public Flag _skipped;",
                "  @ProtoField(number = 11) public int _bit;",
                "  @ProtoField(number = 12) public int _wi;",
                "  @ProtoField(number = 13) public int _obit;",
                "  @ProtoField(number = 14) public int _ow;",
                "  @ProtoField(number = 15) public String writer;",
                "  @ProtoField(number = 16) public String reader;",
                "  @ProtoField(number = 17) public String value;",
                "  @ProtoField(number = 18) public String msg;",
                "  @ProtoField(number = 19) public String builder;",
                "  @ProtoOneof({",
                "    @ProtoOneof.Case(number = 20, of = Integer.class, name = \"choice_num\")",
                "  }) public Object choice;",
                "}"));

        JsonCodec<Object> codec = compiled.codec("demo.InternalNames");
        JsonCodec<Object> preserveCodec = codec.withOptions(PRESERVE_NAMES);
        JsonCodec<Object> incDefCodec = codec.withOptions(INCLUDE_DEFAULTS);
        JsonCodec<Object> ignoreCodec = codec.withOptions(IGNORE_UNKNOWN);
        Object flagOne = compiled.enumConstant("demo.Flag", "ONE");

        Object sample = compiled.newInstance("demo.InternalNames");
        setField(sample, "_opts", "o");
        setField(sample, "_incDef", true);
        setField(sample, "_presNames", true);
        setField(sample, "_ignoreUnknown", true);
        setField(sample, "_seen", 5);
        setField(sample, "_oneofs", 6);
        setField(sample, "_slot", 7);
        setField(sample, "_s", 8);
        setField(sample, "_map", Map.of("k", flagOne));
        setField(sample, "_skipped", flagOne);
        setField(sample, "_bit", 11);
        setField(sample, "_wi", 12);
        setField(sample, "_obit", 13);
        setField(sample, "_ow", 14);
        setField(sample, "writer", "w");
        setField(sample, "reader", "r");
        setField(sample, "value", "v");
        setField(sample, "msg", "m");
        setField(sample, "builder", "b");
        setField(sample, "choice", 20);

        String camelJson = codec.toJson(sample);
        String protoJson = preserveCodec.toJson(sample);
        assertTrue(protoJson.contains("\"_opts\":\"o\""));
        assertTrue(protoJson.contains("\"_map\":{\"k\":\"FLAG_ONE\"}"));
        assertTrue(protoJson.contains("\"choice_num\":20"));

        for (String json : new String[]{camelJson, protoJson}) {
            Object decoded = codec.fromJson(json);
            assertEquals("o", getField(decoded, "_opts"));
            assertEquals(true, getField(decoded, "_incDef"));
            assertEquals(true, getField(decoded, "_presNames"));
            assertEquals(true, getField(decoded, "_ignoreUnknown"));
            assertEquals(5, getField(decoded, "_seen"));
            assertEquals(6, getField(decoded, "_oneofs"));
            assertEquals(7, getField(decoded, "_slot"));
            assertEquals(8, getField(decoded, "_s"));
            assertEquals(Map.of("k", flagOne), getField(decoded, "_map"));
            assertEquals(flagOne, getField(decoded, "_skipped"));
            assertEquals(11, getField(decoded, "_bit"));
            assertEquals(12, getField(decoded, "_wi"));
            assertEquals(13, getField(decoded, "_obit"));
            assertEquals(14, getField(decoded, "_ow"));
            assertEquals("w", getField(decoded, "writer"));
            assertEquals("r", getField(decoded, "reader"));
            assertEquals("v", getField(decoded, "value"));
            assertEquals("m", getField(decoded, "msg"));
            assertEquals("b", getField(decoded, "builder"));
            assertEquals(20, getField(decoded, "choice"));
        }

        Object empty = compiled.newInstance("demo.InternalNames");
        String defaultsJson = incDefCodec.toJson(empty);
        assertTrue(defaultsJson.contains("\"Opts\":\"\""));
        assertTrue(defaultsJson.contains("\"Map\":{}"));
        assertTrue(defaultsJson.contains("\"Skipped\":\"FLAG_ZERO\""));

        Object withUnknown = ignoreCodec.fromJson("{\"extra\":1,\"_seen\":9}");
        assertEquals(9, getField(withUnknown, "_seen"));
        assertProtoError(Kind.WIRE_FORMAT, () -> codec.fromJson("{\"_seen\":1,\"_seen\":2}"));
    }

    @Test
    void nullArgumentGuardsThrowNullPointerException() throws Exception {
        CompiledClasses compiled = compileAndLoad(JavaFileObjects.forSourceLines(
            "demo.Simple",
            "package demo;",
            "import io.github.rawvoid.protovia.annotation.ProtoField;",
            "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
            "@ProtoMessage",
            "public class Simple {",
            "  @ProtoField(number = 1) public int value;",
            "}"));

        JsonCodec<Object> codec = compiled.codec("demo.Simple");
        Object msg = compiled.newInstance("demo.Simple");
        JsonWriter writer = JsonWriter.of();

        String generatedSource = compiled.generatedSource("demo.SimpleJsonCodec");
        assertFalse(generatedSource.contains("Objects.requireNonNull"),
            "generated JsonCodec must not emit redundant Objects.requireNonNull:\n" + generatedSource);

        assertThrows(NullPointerException.class, () -> codec.toJson(null));
        assertThrows(NullPointerException.class, () -> codec.fromJson(null));
        assertThrows(NullPointerException.class, () -> codec.writeTo(null, msg));
        assertThrows(NullPointerException.class, () -> codec.writeTo(writer, null));
        assertThrows(NullPointerException.class, () -> codec.readFrom(null));
    }

    private static void assertProtoError(Kind expected, Executable action) {
        ProtoException ex = assertThrows(ProtoException.class, action);
        assertEquals(expected, ex.kind(), () -> "unexpected ProtoException kind: " + ex.getMessage());
    }

    private static byte[] remainingBytes(ByteBuffer buf) {
        byte[] out = new byte[buf.remaining()];
        buf.duplicate().get(out);
        return out;
    }

    private static void setField(Object target, String name, Object value) throws ReflectiveOperationException {
        target.getClass().getField(name).set(target, value);
    }

    private static Object getField(Object target, String name) throws ReflectiveOperationException {
        return target.getClass().getField(name).get(target);
    }

    private static CompiledClasses compileAndLoad(JavaFileObject... sources) {
        Compilation compilation = javac()
            .withOptions("--release", "21", "-Xlint:unchecked", "-Werror")
            .withProcessors(new ProtoviaProcessor())
            .compile(sources);
        assertThat(compilation).succeededWithoutWarnings();
        Map<String, byte[]> bytecode = new HashMap<>();
        for (JavaFileObject file : compilation.generatedFiles()) {
            if (file.getKind() != JavaFileObject.Kind.CLASS) {
                continue;
            }
            String className = toClassName(file.getName());
            try (InputStream in = file.openInputStream()) {
                bytecode.put(className, in.readAllBytes());
            } catch (IOException e) {
                throw new UncheckedIOException("failed to read " + file.getName(), e);
            }
        }
        return new CompiledClasses(
            compilation,
            new MemoryClassLoader(JsonCodecScalarsAndEnumsTest.class.getClassLoader(), bytecode));
    }

    private static String toClassName(String name) {
        String normalized = name;
        int marker = normalized.indexOf("CLASS_OUTPUT/");
        if (marker >= 0) {
            normalized = normalized.substring(marker + "CLASS_OUTPUT/".length());
        }
        if (normalized.startsWith("/")) {
            normalized = normalized.substring(1);
        }
        if (!normalized.endsWith(".class")) {
            throw new IllegalArgumentException("unexpected class file name: " + name);
        }
        return normalized.substring(0, normalized.length() - ".class".length()).replace('/', '.');
    }

    private static final class CompiledClasses {

        private final Compilation compilation;
        private final ClassLoader loader;

        CompiledClasses(Compilation compilation, ClassLoader loader) {
            this.compilation = compilation;
            this.loader = loader;
        }

        String generatedSource(String fqcn) throws IOException {
            return compilation.generatedSourceFile(fqcn).orElseThrow().getCharContent(false).toString();
        }

        Class<?> load(String fqcn) throws ReflectiveOperationException {
            return loader.loadClass(fqcn);
        }

        @SuppressWarnings("unchecked")
        Class<Object> rawClass(String fqcn) throws ReflectiveOperationException {
            return (Class<Object>) load(fqcn);
        }

        @SuppressWarnings("unchecked")
        JsonCodec<Object> codec(String messageFqcn) throws ReflectiveOperationException {
            Class<?> codecClass = loader.loadClass(messageFqcn + "JsonCodec");
            return (JsonCodec<Object>) codecClass.getField("INSTANCE").get(null);
        }

        Object newInstance(String fqcn) throws ReflectiveOperationException {
            return load(fqcn).getDeclaredConstructor().newInstance();
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        Object enumConstant(String enumFqcn, String constantName) throws ReflectiveOperationException {
            return Enum.valueOf((Class<? extends Enum>) load(enumFqcn), constantName);
        }
    }

    private static final class MemoryClassLoader extends ClassLoader {

        private final Map<String, byte[]> classes;

        MemoryClassLoader(ClassLoader parent, Map<String, byte[]> classes) {
            super(parent);
            this.classes = classes;
        }

        @Override
        protected Class<?> findClass(String name) throws ClassNotFoundException {
            byte[] bytes = classes.get(name);
            if (bytes == null) {
                throw new ClassNotFoundException(name);
            }
            return defineClass(name, bytes, 0, bytes.length);
        }
    }
}
