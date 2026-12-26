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

package io.github.rawvoid.protovia.json.wkt;

import io.github.rawvoid.protovia.ProtoException;
import io.github.rawvoid.protovia.json.JsonCodec;
import io.github.rawvoid.protovia.wkt.BoolValue;
import io.github.rawvoid.protovia.wkt.BytesValue;
import io.github.rawvoid.protovia.wkt.DoubleValue;
import io.github.rawvoid.protovia.wkt.FloatValue;
import io.github.rawvoid.protovia.wkt.Int32Value;
import io.github.rawvoid.protovia.wkt.Int64Value;
import io.github.rawvoid.protovia.wkt.StringValue;
import io.github.rawvoid.protovia.wkt.UInt32Value;
import io.github.rawvoid.protovia.wkt.UInt64Value;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WrapperJsonCodecsTest {

    private static ProtoException assertProtoFailure(ProtoException.Kind expected, Runnable action) {
        ProtoException ex = assertThrows(ProtoException.class, action::run);
        assertEquals(expected, ex.kind(), () -> "Unexpected kind for message: " + ex.getMessage());
        return ex;
    }

    @Test
    void doubleValueWrapper() {
        assertEquals("1.5", WrapperJsonCodecs.DOUBLE.toJson(new DoubleValue(1.5)));
        assertEquals(new DoubleValue(1.5), WrapperJsonCodecs.DOUBLE.fromJson("1.5"));

        assertEquals("0.0", WrapperJsonCodecs.DOUBLE.toJson(new DoubleValue(0.0)));
        assertEquals(Double.doubleToRawLongBits(0.0),
            Double.doubleToRawLongBits(WrapperJsonCodecs.DOUBLE.fromJson("0").value()));

        assertEquals("-0.0", WrapperJsonCodecs.DOUBLE.toJson(new DoubleValue(-0.0)));
        assertEquals(Double.doubleToRawLongBits(-0.0),
            Double.doubleToRawLongBits(WrapperJsonCodecs.DOUBLE.fromJson("-0.0").value()));

        assertEquals("\"NaN\"", WrapperJsonCodecs.DOUBLE.toJson(new DoubleValue(Double.NaN)));
        assertTrue(Double.isNaN(WrapperJsonCodecs.DOUBLE.fromJson("\"NaN\"").value()));

        assertEquals("\"Infinity\"", WrapperJsonCodecs.DOUBLE.toJson(new DoubleValue(Double.POSITIVE_INFINITY)));
        assertEquals(Double.POSITIVE_INFINITY, WrapperJsonCodecs.DOUBLE.fromJson("\"Infinity\"").value());

        assertEquals("\"-Infinity\"", WrapperJsonCodecs.DOUBLE.toJson(new DoubleValue(Double.NEGATIVE_INFINITY)));
        assertEquals(Double.NEGATIVE_INFINITY, WrapperJsonCodecs.DOUBLE.fromJson("\"-Infinity\"").value());
    }

    @Test
    void floatValueWrapper() {
        assertEquals("2.5", WrapperJsonCodecs.FLOAT.toJson(new FloatValue(2.5f)));
        assertEquals(new FloatValue(2.5f), WrapperJsonCodecs.FLOAT.fromJson("2.5"));

        assertEquals("0.0", WrapperJsonCodecs.FLOAT.toJson(new FloatValue(0.0f)));
        assertEquals(Float.floatToRawIntBits(0.0f),
            Float.floatToRawIntBits(WrapperJsonCodecs.FLOAT.fromJson("0").value()));

        assertEquals("-0.0", WrapperJsonCodecs.FLOAT.toJson(new FloatValue(-0.0f)));
        assertEquals(Float.floatToRawIntBits(-0.0f),
            Float.floatToRawIntBits(WrapperJsonCodecs.FLOAT.fromJson("-0.0").value()));

        assertEquals("\"NaN\"", WrapperJsonCodecs.FLOAT.toJson(new FloatValue(Float.NaN)));
        assertTrue(Float.isNaN(WrapperJsonCodecs.FLOAT.fromJson("\"NaN\"").value()));

        assertEquals("\"Infinity\"", WrapperJsonCodecs.FLOAT.toJson(new FloatValue(Float.POSITIVE_INFINITY)));
        assertEquals(Float.POSITIVE_INFINITY, WrapperJsonCodecs.FLOAT.fromJson("\"Infinity\"").value());

        assertEquals("\"-Infinity\"", WrapperJsonCodecs.FLOAT.toJson(new FloatValue(Float.NEGATIVE_INFINITY)));
        assertEquals(Float.NEGATIVE_INFINITY, WrapperJsonCodecs.FLOAT.fromJson("\"-Infinity\"").value());
    }

    @Test
    void integerWrappers() {
        assertEquals("\"0\"", WrapperJsonCodecs.INT64.toJson(new Int64Value(0L)));
        assertEquals("\"" + Long.MIN_VALUE + "\"",
            WrapperJsonCodecs.INT64.toJson(new Int64Value(Long.MIN_VALUE)));
        assertEquals("\"" + Long.MAX_VALUE + "\"",
            WrapperJsonCodecs.INT64.toJson(new Int64Value(Long.MAX_VALUE)));
        assertEquals(new Int64Value(Long.MIN_VALUE),
            WrapperJsonCodecs.INT64.fromJson("\"" + Long.MIN_VALUE + "\""));
        assertEquals(new Int64Value(Long.MAX_VALUE),
            WrapperJsonCodecs.INT64.fromJson("\"" + Long.MAX_VALUE + "\""));

        assertEquals("\"0\"", WrapperJsonCodecs.UINT64.toJson(new UInt64Value(0L)));
        assertEquals("\"18446744073709551615\"",
            WrapperJsonCodecs.UINT64.toJson(new UInt64Value(-1L)));
        assertEquals(new UInt64Value(-1L),
            WrapperJsonCodecs.UINT64.fromJson("\"18446744073709551615\""));

        assertEquals("0", WrapperJsonCodecs.INT32.toJson(new Int32Value(0)));
        assertEquals(String.valueOf(Integer.MIN_VALUE),
            WrapperJsonCodecs.INT32.toJson(new Int32Value(Integer.MIN_VALUE)));
        assertEquals(String.valueOf(Integer.MAX_VALUE),
            WrapperJsonCodecs.INT32.toJson(new Int32Value(Integer.MAX_VALUE)));
        assertEquals(new Int32Value(Integer.MIN_VALUE),
            WrapperJsonCodecs.INT32.fromJson(String.valueOf(Integer.MIN_VALUE)));
        assertEquals(new Int32Value(Integer.MAX_VALUE),
            WrapperJsonCodecs.INT32.fromJson(String.valueOf(Integer.MAX_VALUE)));

        assertEquals("0", WrapperJsonCodecs.UINT32.toJson(new UInt32Value(0)));
        assertEquals("4294967295", WrapperJsonCodecs.UINT32.toJson(new UInt32Value(-1)));
        assertEquals(new UInt32Value(-1), WrapperJsonCodecs.UINT32.fromJson("4294967295"));
    }

    @Test
    void boolStringAndBytesWrappers() {
        assertEquals("false", WrapperJsonCodecs.BOOL.toJson(new BoolValue(false)));
        assertEquals("true", WrapperJsonCodecs.BOOL.toJson(new BoolValue(true)));
        assertEquals(new BoolValue(false), WrapperJsonCodecs.BOOL.fromJson("false"));
        assertEquals(new BoolValue(true), WrapperJsonCodecs.BOOL.fromJson("true"));

        assertEquals("\"\"", WrapperJsonCodecs.STRING.toJson(new StringValue("")));
        assertEquals(new StringValue(""), WrapperJsonCodecs.STRING.fromJson("\"\""));
        assertEquals("\"hello\\n\\\"world\\\"\"",
            WrapperJsonCodecs.STRING.toJson(new StringValue("hello\n\"world\"")));
        assertEquals(new StringValue("hello\n\"world\" こんにちは"),
            WrapperJsonCodecs.STRING.fromJson("\"hello\\n\\\"world\\\" こんにちは\""));

        assertEquals("\"\"", WrapperJsonCodecs.BYTES.toJson(new BytesValue(new byte[0])));
        assertEquals(new BytesValue(new byte[0]), WrapperJsonCodecs.BYTES.fromJson("\"\""));
        byte[] payload = {0, 1, 2, (byte) 0xFF, (byte) 0xFE, (byte) 0x80, 127};
        assertEquals("\"AAEC//6Afw==\"", WrapperJsonCodecs.BYTES.toJson(new BytesValue(payload)));
        assertArrayEquals(payload, WrapperJsonCodecs.BYTES.fromJson("\"AAEC//6Afw==\"").value());
    }

    @Test
    void topLevelNullRejectedOnAllNineWrappers() {
        List<JsonCodec<?>> allWrappers = List.of(
            WrapperJsonCodecs.DOUBLE,
            WrapperJsonCodecs.FLOAT,
            WrapperJsonCodecs.INT64,
            WrapperJsonCodecs.UINT64,
            WrapperJsonCodecs.INT32,
            WrapperJsonCodecs.UINT32,
            WrapperJsonCodecs.BOOL,
            WrapperJsonCodecs.STRING,
            WrapperJsonCodecs.BYTES);
        for (JsonCodec<?> codec : allWrappers) {
            assertProtoFailure(ProtoException.Kind.WIRE_FORMAT, () -> codec.fromJson("null"));
        }
    }
}
