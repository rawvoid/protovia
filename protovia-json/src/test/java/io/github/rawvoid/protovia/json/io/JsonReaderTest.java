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

package io.github.rawvoid.protovia.json.io;

import io.github.rawvoid.protovia.ProtoException;
import io.github.rawvoid.protovia.ProtoLimits;
import io.github.rawvoid.protovia.json.JsonOptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for RFC 8259 grammar, streaming container handling, limits,
 * mark/rewind, {@code @type} scoping, and protocol misuse guards in
 * {@link JsonReader}.
 *
 * @author Rawvoid
 */
class JsonReaderTest {

    // ---- 1. RFC 8259 grammar ----

    @Test
    void whitespaceAndEmptyContainers() {
        JsonReader r1 = JsonReader.of(" \t\r\n { \t\r\n } \t\r\n ");
        assertEquals(JsonToken.BEGIN_OBJECT, r1.peek());
        r1.beginObject();
        assertEquals(1, r1.depth());
        assertFalse(r1.nextField());
        assertFalse(r1.nextField());
        r1.endObject();
        assertEquals(0, r1.depth());
        assertEquals(JsonToken.EOF, r1.peek());
        r1.ensureEnd();

        JsonReader r2 = JsonReader.of("\r\n[\t ]\n");
        assertEquals(JsonToken.BEGIN_ARRAY, r2.peek());
        r2.beginArray();
        assertEquals(1, r2.depth());
        assertFalse(r2.nextElement());
        assertFalse(r2.nextElement());
        r2.endArray();
        assertEquals(0, r2.depth());
        r2.ensureEnd();

        JsonReader r3 = JsonReader.of(" \t\r\n {\n  \"a\" \t:\r\n [ 1 , true , null ] \n } \r ");
        r3.skipValue();
        r3.ensureEnd();
    }

    @Test
    void rejectsNonRfc8259Whitespace() {
        char[] nonRfcWs = {'\u000B', '\u000C', '\u00A0', '\u0000'};
        for (char ws : nonRfcWs) {
            String label = "U+" + String.format("%04X", (int) ws);
            assertWireFormat(() -> JsonReader.of(ws + "{}").peek(), "leading peek " + label);
            assertWireFormat(() -> JsonReader.of(ws + "{}").beginObject(), "leading obj " + label);
            assertWireFormat(() -> JsonReader.of(ws + "{}").skipValue(), "leading skip " + label);
            assertWireFormat(() -> {
                JsonReader r = JsonReader.of("{" + ws + "}");
                r.beginObject();
                r.nextField();
            }, "inside obj " + label);
            assertWireFormat(() -> JsonReader.of("{" + ws + "}").skipValue(), "skip obj " + label);
            assertWireFormat(() -> {
                JsonReader r = JsonReader.of("[" + ws + "]");
                r.beginArray();
                assertTrue(r.nextElement());
                r.readInt32();
            }, "inside arr " + label);
            assertWireFormat(() -> consumeAny("[" + ws + "]"), "consumeAny arr " + label);
            assertWireFormat(() -> JsonReader.of("[" + ws + "]").skipValue(), "skip arr " + label);
            assertWireFormat(() -> {
                JsonReader r = JsonReader.of("{}" + ws);
                r.beginObject();
                r.endObject();
                r.ensureEnd();
            }, "trailing obj " + label);
            assertWireFormat(() -> {
                JsonReader r = JsonReader.of("{}" + ws);
                r.skipValue();
                r.ensureEnd();
            }, "trailing skip " + label);
            assertWireFormat(() -> JsonReader.of("1" + ws).readInt32(), "trailing num " + label);
            assertWireFormat(() -> JsonReader.of("1" + ws).skipValue(), "trailing num skip " + label);
        }
    }

    @Test
    void rejectsLeadingDoubleCommasAndMissingValues() {
        String[] invalid = {"[,]", "[1,,2]", "{,}", "{\"a\":1,,\"b\":2}", "{\"a\":}"};
        for (String json : invalid) {
            assertWireFormat(() -> consumeAny(json), "consumeAny: " + json);
            assertWireFormat(() -> {
                JsonReader r = JsonReader.of(json);
                r.skipValue();
                r.ensureEnd();
            }, "skipValue: " + json);
        }

        // Explicit streaming checks.
        assertWireFormat(() -> {
            JsonReader r = JsonReader.of("[,]");
            r.beginArray();
            assertTrue(r.nextElement());
            r.readInt32();
        }, "stream [,]");
        assertWireFormat(() -> {
            JsonReader r = JsonReader.of("[1,,2]");
            r.beginArray();
            assertTrue(r.nextElement());
            assertEquals(1, r.readInt32());
            assertTrue(r.nextElement());
            r.readInt32();
        }, "stream [1,,2]");
        assertWireFormat(() -> {
            JsonReader r = JsonReader.of("{,}");
            r.beginObject();
            r.nextField();
        }, "stream {,}");
        assertWireFormat(() -> {
            JsonReader r = JsonReader.of("{\"a\":1,,\"b\":2}");
            r.beginObject();
            assertTrue(r.nextField());
            assertEquals(1, r.readInt32());
            r.nextField();
        }, "stream {\"a\":1,,\"b\":2}");
        assertWireFormat(() -> {
            JsonReader r = JsonReader.of("{\"a\":}");
            r.beginObject();
            assertTrue(r.nextField());
            r.readInt32();
        }, "stream {\"a\":}");
    }

    @Test
    void rejectsUtf8Bom() {
        byte[] bomObject = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF, '{', '}'};
        assertWireFormat(() -> JsonReader.of(bomObject).beginObject());
        assertWireFormat(() -> JsonReader.of(bomObject).peek());
        assertWireFormat(() -> JsonReader.of(bomObject).skipValue());
    }

    @Test
    void rejectsCommentsSingleQuotesBareKeys() {
        String[] invalid = {
            "// comment\n{}",
            "/* comment */ {}",
            "{/* c */\"a\":1}",
            "{\"a\":1}// trailing",
            "'hello'",
            "{'a':1}",
            "{a:1}",
            "{a:\"b\"}"
        };
        for (String json : invalid) {
            assertWireFormat(() -> consumeAny(json), json);
            assertWireFormat(() -> {
                JsonReader r = JsonReader.of(json);
                r.skipValue();
                r.ensureEnd();
            }, "skipValue: " + json);
        }
    }

    @Test
    void rejectsTrailingCommasInObjectArrayAndAfterSkippedAtType() {
        assertWireFormat(() -> {
            JsonReader r = JsonReader.of("{\"a\":1,}");
            r.beginObject();
            assertTrue(r.nextField());
            assertEquals(1, r.readInt32());
            r.nextField();
        });
        assertWireFormat(() -> {
            JsonReader r = JsonReader.of("[1,]");
            r.beginArray();
            assertTrue(r.nextElement());
            assertEquals(1, r.readInt32());
            r.nextElement();
        });
        assertWireFormat(() -> {
            JsonReader r = JsonReader.of("{\"a\":1,}");
            r.skipValue();
        });
        assertWireFormat(() -> {
            JsonReader r = JsonReader.of("[1,]");
            r.skipValue();
        });
        assertWireFormat(() -> {
            JsonReader r = JsonReader.of("{\"@type\":\"type.googleapis.com/Foo\",}");
            int token = r.pushIgnoreAtTypeForNextObject();
            try {
                r.beginObject();
                r.nextField();
            } finally {
                r.popIgnoreAtType(token);
            }
        });
        assertWireFormat(() -> {
            JsonReader r = JsonReader.of("{\"@type\":\"type.googleapis.com/Foo\",\"x\":1,}");
            int token = r.pushIgnoreAtTypeForNextObject();
            try {
                r.beginObject();
                assertTrue(r.nextField());
                assertEquals("x", r.fieldName());
                assertEquals(1, r.readInt32());
                r.nextField();
            } finally {
                r.popIgnoreAtType(token);
            }
        });
    }

    @Test
    void rejectsTrailingTokensAndUnclosedContainers() {
        String[] trailing = {"{} {}", "[] 0", "1 2", "true false", "null null", "\"a\" \"b\"", "{},"};
        for (String json : trailing) {
            assertWireFormat(() -> {
                JsonReader r = JsonReader.of(json);
                r.skipValue();
                r.ensureEnd();
            }, json);
        }

        assertWireFormat(() -> {
            JsonReader r = JsonReader.of("{");
            r.beginObject();
            r.ensureEnd();
        });
        assertWireFormat(() -> {
            JsonReader r = JsonReader.of("[1");
            r.beginArray();
            assertTrue(r.nextElement());
            assertEquals(1, r.readInt32());
            r.ensureEnd();
        });
        assertWireFormat(() -> {
            JsonReader r = JsonReader.of("{\"a\"");
            r.beginObject();
            r.nextField();
        });
        assertWireFormat(() -> {
            JsonReader r = JsonReader.of("{\"a\" 1}");
            r.beginObject();
            r.nextField();
        });
        assertWireFormat(() -> {
            JsonReader r = JsonReader.of("{\"a\":1 \"b\":2}");
            r.beginObject();
            assertTrue(r.nextField());
            assertEquals(1, r.readInt32());
            r.nextField();
        });
        assertWireFormat(() -> {
            JsonReader r = JsonReader.of("[1 2]");
            r.beginArray();
            assertTrue(r.nextElement());
            assertEquals(1, r.readInt32());
            r.nextElement();
        });
        assertWireFormat(() -> JsonReader.of("\"unterminated").readString());
        assertWireFormat(() -> JsonReader.of("{\"k\":1").skipValue());
        assertWireFormat(() -> JsonReader.of("[1,2").skipValue());
    }

    @Test
    void rejectsMalformedLiteralsAndEscapes() {
        String[] badLiterals = {"tru", "truex", "fals", "falsex", "nul", "nullx", "True", "NULL"};
        for (String lit : badLiterals) {
            assertWireFormat(() -> JsonReader.of(lit).skipValue(), lit);
        }
        assertWireFormat(() -> JsonReader.of("nul").tryConsumeNull());
        assertWireFormat(() -> JsonReader.of("nullx").tryConsumeNull());

        String[] badEscapes = {
            "\"\\a\"",
            "\"\\x20\"",
            "\"\\'",
            "\"\\",
            "\"\\u123\"",
            "\"\\u123g\"",
            "\"\\u123G\""
        };
        for (String s : badEscapes) {
            assertWireFormat(() -> JsonReader.of(s).readString(), "readString: " + s);
            assertWireFormat(() -> JsonReader.of(s).skipValue(), "skipValue: " + s);
            String obj = "{" + s + ":1}";
            assertWireFormat(() -> {
                JsonReader r = JsonReader.of(obj);
                r.beginObject();
                r.nextField();
            }, "fieldName: " + obj);
        }
    }

    @Test
    void arraySliceRespectsOffsetAndLength() {
        byte[] backing = utf8("GARBAGE  [1, \"hi\"]  GARBAGE");
        int offset = 9;
        int length = 9;
        JsonReader r = JsonReader.of(backing, offset, length);
        r.beginArray();
        assertTrue(r.nextElement());
        assertEquals(1, r.readInt32());
        assertTrue(r.nextElement());
        assertEquals("hi", r.readString());
        assertFalse(r.nextElement());
        r.endArray();
        r.ensureEnd();

        // Trailing garbage inside slice reports byte offset relative to slice start.
        byte[] bad = utf8("XXX{} trailing");
        assertWireFormat(() -> {
            JsonReader r2 = JsonReader.of(bad, 3, 11);
            r2.beginObject();
            r2.endObject();
            r2.ensureEnd();
        });
    }

    // ---- 2. Limits & security ----

    @Test
    void maxMessageSizeEnforced() {
        JsonOptions limit5 = JsonOptions.builder().limits(5, 10).build();

        // JsonReader.of(String, options) checks char length AND multi-byte UTF-8 expansion.
        assertLimitExceeded(() -> JsonReader.of("123456", limit5));
        assertEquals("中", JsonReader.of("\"中\"", limit5).readString());
        assertLimitExceeded(() -> JsonReader.of("\"中中\"", limit5)); // 4 chars, 8 UTF-8 bytes > 5
        assertLimitExceeded(() -> JsonReader.of("\"😀\"", limit5));   // 4 chars, 6 UTF-8 bytes > 5

        // JsonReader.of(byte[], offset, length, options) checks slice length, not backing length.
        byte[] largeBacking = utf8("PADDING\"abc\"PADDING");
        assertEquals("abc", JsonReader.of(largeBacking, 7, 5, limit5).readString());
        assertLimitExceeded(() -> JsonReader.of(largeBacking, 7, 6, limit5));
    }

    @Test
    void maxDepthAndDeepIterativeSkipValue() {
        JsonOptions depth3 = JsonOptions.builder().limits(1024, 3).build();

        JsonReader rOk = JsonReader.of("[{\"a\":[]}]", depth3);
        rOk.beginArray();
        assertTrue(rOk.nextElement());
        rOk.beginObject();
        assertTrue(rOk.nextField());
        assertEquals("a", rOk.fieldName());
        rOk.beginArray();
        assertFalse(rOk.nextElement());
        rOk.endArray();
        assertFalse(rOk.nextField());
        rOk.endObject();
        assertFalse(rOk.nextElement());
        rOk.endArray();
        rOk.ensureEnd();

        assertLimitExceeded(() -> {
            JsonReader r = JsonReader.of("[[[[]]]]", depth3);
            r.beginArray();
            assertTrue(r.nextElement());
            r.beginArray();
            assertTrue(r.nextElement());
            r.beginArray();
            assertTrue(r.nextElement());
            r.beginArray();
        });
        assertLimitExceeded(() -> JsonReader.of("[[[[]]]]", depth3).skipValue());
        assertLimitExceeded(() -> JsonReader.of("{\"a\":{\"b\":{\"c\":{}}}}", depth3).skipValue());

        // Depth inside an already-open container adds up against maxDepth.
        assertLimitExceeded(() -> {
            JsonReader r = JsonReader.of("[[[[]]]]", depth3);
            r.beginArray();
            assertTrue(r.nextElement());
            r.skipValue();
        });

        // 5000-deep array and object skipped iteratively with zero StackOverflowError.
        int deep = 5000;
        String deepArray = "[".repeat(deep) + "1" + "]".repeat(deep);
        String deepObject = "{\"k\":".repeat(deep) + "null" + "}".repeat(deep);
        JsonOptions deepOpts = JsonOptions.builder().limits(128 * 1024, 10_000).build();

        JsonReader ra = JsonReader.of(deepArray, deepOpts);
        ra.skipValue();
        ra.ensureEnd();

        JsonReader ro = JsonReader.of(deepObject, deepOpts);
        ro.skipValue();
        ro.ensureEnd();

        JsonOptions tooShallow = JsonOptions.builder().limits(128 * 1024, deep - 1).build();
        assertLimitExceeded(() -> JsonReader.of(deepArray, tooShallow).skipValue());
        assertLimitExceeded(() -> JsonReader.of(deepObject, tooShallow).skipValue());
    }

    @Test
    void maxDepthIntegerMaxValueDoesNotOom() {
        ProtoLimits limits = ProtoLimits.of(1024, Integer.MAX_VALUE);
        JsonOptions opts = JsonOptions.builder().limits(limits).build();

        JsonReader r = JsonReader.of(utf8("{\"a\":42}"), opts);
        r.skipValue();
        r.ensureEnd();
    }

    // ---- 3. Mark/rewind, @type scoping & protocol guards ----

    @Test
    void markRewindAndIgnoreAtTypeScoping() {
        // Mid-object mark and rewind.
        JsonReader r = JsonReader.of("{\"a\":1,\"@type\":\"type.googleapis.com/Outer\",\"b\":{\"@type\":\"inner\"}}");
        r.beginObject();
        JsonSpi.Mark midObject = r.mark();
        assertTrue(r.nextField());
        assertEquals("a", r.fieldName());
        assertEquals(1, r.readInt32());
        assertTrue(r.nextField());
        assertEquals("@type", r.fieldName());
        assertEquals("type.googleapis.com/Outer", r.readString());

        r.rewindTo(midObject);
        assertThrows(IllegalStateException.class, r::fieldName);
        assertTrue(r.nextField());
        assertEquals("a", r.fieldName());
        assertEquals(1, r.readInt32());
        assertTrue(r.nextField());
        assertEquals("@type", r.fieldName());
        assertEquals("type.googleapis.com/Outer", r.readString());
        assertTrue(r.nextField());
        assertEquals("b", r.fieldName());
        r.beginObject();
        assertTrue(r.nextField());
        assertEquals("@type", r.fieldName());
        assertEquals("inner", r.readString());
        assertFalse(r.nextField());
        r.endObject();
        assertFalse(r.nextField());
        r.endObject();
        r.ensureEnd();

        // Mark from another JsonReader is rejected.
        JsonReader other = JsonReader.of("{}");
        assertThrows(IllegalArgumentException.class, () -> r.rewindTo(other.mark()));

        // Escaped "\u0040type" ignored in outer object; nested object's "@type" is NOT ignored.
        JsonReader scoped = JsonReader.of(
            "{\"\\u0040type\":\"type.googleapis.com/Outer\",\"nested\":{\"@type\":\"keep\"},\"v\":2}");
        int token = scoped.pushIgnoreAtTypeForNextObject();
        try {
            scoped.beginObject();
            assertTrue(scoped.nextField());
            assertEquals("nested", scoped.fieldName());
            scoped.beginObject();
            assertTrue(scoped.nextField());
            assertEquals("@type", scoped.fieldName());
            assertEquals("keep", scoped.readString());
            assertFalse(scoped.nextField());
            scoped.endObject();

            assertTrue(scoped.nextField());
            assertEquals("v", scoped.fieldName());
            assertEquals(2, scoped.readInt32());
            assertFalse(scoped.nextField());
            scoped.endObject();
            scoped.ensureEnd();
        } finally {
            scoped.popIgnoreAtType(token);
        }

        // Duplicate @type (literal + escaped) rejected.
        assertWireFormat(() -> {
            JsonReader dup = JsonReader.of(
                "{\"@type\":\"type.googleapis.com/A\",\"\\u0040type\":\"type.googleapis.com/B\"}");
            int t = dup.pushIgnoreAtTypeForNextObject();
            try {
                dup.beginObject();
                dup.nextField();
            } finally {
                dup.popIgnoreAtType(t);
            }
        });

        // Non-string @type rejected.
        assertWireFormat(() -> {
            JsonReader bad = JsonReader.of("{\"@type\":123}");
            int t = bad.pushIgnoreAtTypeForNextObject();
            try {
                bad.beginObject();
                bad.nextField();
            } finally {
                bad.popIgnoreAtType(t);
            }
        });

        // Nested pushIgnoreAtTypeForNextObject (Any inside Any) scopes independently.
        JsonReader nestedAny = JsonReader.of(
            "{\"@type\":\"type.googleapis.com/Outer\",\"inner\":{\"@type\":\"type.googleapis.com/Inner\",\"z\":9}}");
        int outerTok = nestedAny.pushIgnoreAtTypeForNextObject();
        try {
            nestedAny.beginObject();
            assertTrue(nestedAny.nextField());
            assertEquals("inner", nestedAny.fieldName());
            int innerTok = nestedAny.pushIgnoreAtTypeForNextObject();
            try {
                nestedAny.beginObject();
                assertTrue(nestedAny.nextField());
                assertEquals("z", nestedAny.fieldName());
                assertEquals(9, nestedAny.readInt32());
                assertFalse(nestedAny.nextField());
                nestedAny.endObject();
            } finally {
                nestedAny.popIgnoreAtType(innerTok);
            }
            assertFalse(nestedAny.nextField());
            nestedAny.endObject();
            nestedAny.ensureEnd();
        } finally {
            nestedAny.popIgnoreAtType(outerTok);
        }

        // Mismatched pop token rejected.
        JsonReader popTest = JsonReader.of("{}");
        int t = popTest.pushIgnoreAtTypeForNextObject();
        assertThrows(IllegalStateException.class, () -> popTest.popIgnoreAtType(t + 1));
        popTest.popIgnoreAtType(t);

        // Non-first @type in object is skipped cleanly between regular fields.
        JsonReader nonFirst = JsonReader.of("{\"a\":1,\"@type\":\"type.googleapis.com/Foo\",\"b\":2}");
        int nfTok = nonFirst.pushIgnoreAtTypeForNextObject();
        try {
            nonFirst.beginObject();
            assertTrue(nonFirst.nextField());
            assertEquals("a", nonFirst.fieldName());
            assertEquals(1, nonFirst.readInt32());
            assertTrue(nonFirst.nextField());
            assertEquals("b", nonFirst.fieldName());
            assertEquals(2, nonFirst.readInt32());
            assertFalse(nonFirst.nextField());
            nonFirst.endObject();
            nonFirst.ensureEnd();
        } finally {
            nonFirst.popIgnoreAtType(nfTok);
        }

        // Sole @type in object leaves zero fields for caller.
        JsonReader soleAtType = JsonReader.of("{\"@type\":\"type.googleapis.com/Empty\"}");
        int soleTok = soleAtType.pushIgnoreAtTypeForNextObject();
        try {
            soleAtType.beginObject();
            assertFalse(soleAtType.nextField());
            soleAtType.endObject();
            soleAtType.ensureEnd();
        } finally {
            soleAtType.popIgnoreAtType(soleTok);
        }

        // Missing comma after skipped @type is rejected.
        assertWireFormat(() -> {
            JsonReader noComma = JsonReader.of("{\"@type\":\"type.googleapis.com/Foo\"\"a\":1}");
            int ncTok = noComma.pushIgnoreAtTypeForNextObject();
            try {
                noComma.beginObject();
                noComma.nextField();
            } finally {
                noComma.popIgnoreAtType(ncTok);
            }
        });

        // Invalid escape, unpaired surrogate, control char, and invalid UTF-8 in skipped @type value.
        byte[][] badAtTypeValues = {
            utf8("{\"@type\":\"bad\\x20escape\"}"),
            utf8("{\"@type\":\"\\uD800\"}"),
            new byte[]{'{', '"', '@', 't', 'y', 'p', 'e', '"', ':', '"', 0x01, '"', '}'},
            new byte[]{'{', '"', '@', 't', 'y', 'p', 'e', '"', ':', '"', (byte) 0xC0, (byte) 0x80, '"', '}'}
        };
        for (byte[] badBytes : badAtTypeValues) {
            assertWireFormat(() -> {
                JsonReader bad = JsonReader.of(badBytes);
                int bt = bad.pushIgnoreAtTypeForNextObject();
                try {
                    bad.beginObject();
                    bad.nextField();
                } finally {
                    bad.popIgnoreAtType(bt);
                }
            });
        }
    }

    @Test
    void markRewindRestoresAncestorContainersAndIgnoreAtTypeState() {
        // Bug #1: mark inside nested object (depth > 1), exit and mutate enclosing object frame
        // to STATE_OBJECT_VALUE and STATE_OBJECT_END, then rewind and re-read completely.
        JsonReader objNested = JsonReader.of("{\"outer\":{\"inner\":1},\"after\":2}");
        objNested.beginObject();
        assertTrue(objNested.nextField());
        assertEquals("outer", objNested.fieldName());
        objNested.beginObject();
        JsonSpi.Mark innerMark = objNested.mark();

        // Advance out of inner object and mutate enclosing frame to STATE_OBJECT_VALUE.
        assertTrue(objNested.nextField());
        assertEquals("inner", objNested.fieldName());
        assertEquals(1, objNested.readInt32());
        assertFalse(objNested.nextField());
        objNested.endObject();
        assertTrue(objNested.nextField());
        assertEquals("after", objNested.fieldName());

        objNested.rewindTo(innerMark);
        assertEquals(2, objNested.depth());
        assertTrue(objNested.nextField());
        assertEquals("inner", objNested.fieldName());
        assertEquals(1, objNested.readInt32());
        assertFalse(objNested.nextField());
        objNested.endObject();
        assertTrue(objNested.nextField());
        assertEquals("after", objNested.fieldName());
        assertEquals(2, objNested.readInt32());
        // Mutate enclosing frame all the way to STATE_OBJECT_END, then rewind again.
        assertFalse(objNested.nextField());

        objNested.rewindTo(innerMark);
        assertEquals(2, objNested.depth());
        assertTrue(objNested.nextField());
        assertEquals("inner", objNested.fieldName());
        assertEquals(1, objNested.readInt32());
        assertFalse(objNested.nextField());
        objNested.endObject();
        assertTrue(objNested.nextField());
        assertEquals("after", objNested.fieldName());
        assertEquals(2, objNested.readInt32());
        assertFalse(objNested.nextField());
        objNested.endObject();
        objNested.ensureEnd();

        // Enclosing array frame mutated to STATE_ARRAY_END and restored on rewind.
        JsonReader arrNested = JsonReader.of("[{\"inner\":1},2]");
        arrNested.beginArray();
        assertTrue(arrNested.nextElement());
        arrNested.beginObject();
        JsonSpi.Mark arrInnerMark = arrNested.mark();

        assertTrue(arrNested.nextField());
        assertEquals(1, arrNested.readInt32());
        assertFalse(arrNested.nextField());
        arrNested.endObject();
        assertTrue(arrNested.nextElement());
        assertEquals(2, arrNested.readInt32());
        assertFalse(arrNested.nextElement());

        arrNested.rewindTo(arrInnerMark);
        assertEquals(2, arrNested.depth());
        assertTrue(arrNested.nextField());
        assertEquals("inner", arrNested.fieldName());
        assertEquals(1, arrNested.readInt32());
        assertFalse(arrNested.nextField());
        arrNested.endObject();
        assertTrue(arrNested.nextElement());
        assertEquals(2, arrNested.readInt32());
        assertFalse(arrNested.nextElement());
        arrNested.endArray();
        arrNested.ensureEnd();

        // Bug #2: mark/rewind inside active pushIgnoreAtTypeForNextObject() before @type is consumed.
        JsonReader ignoreBeforeObj = JsonReader.of("{\"@type\":\"type.googleapis.com/Foo\",\"x\":7}");
        int tok1 = ignoreBeforeObj.pushIgnoreAtTypeForNextObject();
        try {
            JsonSpi.Mark mBeforeBegin = ignoreBeforeObj.mark();
            ignoreBeforeObj.beginObject();
            assertTrue(ignoreBeforeObj.nextField());
            assertEquals("x", ignoreBeforeObj.fieldName());
            assertEquals(7, ignoreBeforeObj.readInt32());

            ignoreBeforeObj.rewindTo(mBeforeBegin);
            ignoreBeforeObj.beginObject();
            assertTrue(ignoreBeforeObj.nextField());
            assertEquals("x", ignoreBeforeObj.fieldName());
            assertEquals(7, ignoreBeforeObj.readInt32());
            assertFalse(ignoreBeforeObj.nextField());
            ignoreBeforeObj.endObject();
            ignoreBeforeObj.ensureEnd();
        } finally {
            ignoreBeforeObj.popIgnoreAtType(tok1);
        }

        // Mark after beginObject() but before nextField() consumes @type.
        JsonReader ignoreInsideObj = JsonReader.of("{\"@type\":\"type.googleapis.com/Foo\",\"x\":7}");
        int tok2 = ignoreInsideObj.pushIgnoreAtTypeForNextObject();
        try {
            ignoreInsideObj.beginObject();
            JsonSpi.Mark mInside = ignoreInsideObj.mark();
            assertTrue(ignoreInsideObj.nextField());
            assertEquals("x", ignoreInsideObj.fieldName());
            assertEquals(7, ignoreInsideObj.readInt32());

            ignoreInsideObj.rewindTo(mInside);
            assertTrue(ignoreInsideObj.nextField());
            assertEquals("x", ignoreInsideObj.fieldName());
            assertEquals(7, ignoreInsideObj.readInt32());
            assertFalse(ignoreInsideObj.nextField());
            ignoreInsideObj.endObject();
            ignoreInsideObj.ensureEnd();
        } finally {
            ignoreInsideObj.popIgnoreAtType(tok2);
        }

        // Mark taken AFTER @type was already consumed still rejects a subsequent duplicate @type.
        JsonReader ignoreAfterSeen = JsonReader.of(
            "{\"@type\":\"type.googleapis.com/Foo\",\"x\":7,\"@type\":\"type.googleapis.com/Dup\"}");
        int tok3 = ignoreAfterSeen.pushIgnoreAtTypeForNextObject();
        try {
            ignoreAfterSeen.beginObject();
            assertTrue(ignoreAfterSeen.nextField());
            assertEquals("x", ignoreAfterSeen.fieldName());
            assertEquals(7, ignoreAfterSeen.readInt32());
            JsonSpi.Mark mAfterSeen = ignoreAfterSeen.mark();
            assertWireFormat(ignoreAfterSeen::nextField);
            ignoreAfterSeen.rewindTo(mAfterSeen);
            assertWireFormat(ignoreAfterSeen::nextField);
        } finally {
            ignoreAfterSeen.popIgnoreAtType(tok3);
        }

        // Mark taken when ignoreAtTypeSize == 0, then push and consume @type, rewind, and re-read
        // cleanly without throwing duplicate @type.
        JsonReader ignorePushedAfterMark = JsonReader.of(
            "{\"@type\":\"type.googleapis.com/Foo\",\"x\":7}");
        JsonSpi.Mark mBeforePush = ignorePushedAfterMark.mark();
        int pushedTok = ignorePushedAfterMark.pushIgnoreAtTypeForNextObject();
        try {
            ignorePushedAfterMark.beginObject();
            assertTrue(ignorePushedAfterMark.nextField());
            assertEquals("x", ignorePushedAfterMark.fieldName());
            assertEquals(7, ignorePushedAfterMark.readInt32());

            ignorePushedAfterMark.rewindTo(mBeforePush);
            ignorePushedAfterMark.beginObject();
            assertTrue(ignorePushedAfterMark.nextField());
            assertEquals("x", ignorePushedAfterMark.fieldName());
            assertEquals(7, ignorePushedAfterMark.readInt32());
            assertFalse(ignorePushedAfterMark.nextField());
            ignorePushedAfterMark.endObject();
            ignorePushedAfterMark.ensureEnd();
        } finally {
            ignorePushedAfterMark.popIgnoreAtType(pushedTok);
        }

        // Mark taken at ignoreAtTypeSize == 1, then nested push and consume inner @type, rewind,
        // and re-read inner object cleanly without throwing duplicate @type.
        JsonReader ignoreNestedAfterMark = JsonReader.of(
            "{\"@type\":\"type.googleapis.com/Outer\",\"inner\":"
                + "{\"@type\":\"type.googleapis.com/Inner\",\"z\":9}}");
        int outerTok = ignoreNestedAfterMark.pushIgnoreAtTypeForNextObject();
        try {
            ignoreNestedAfterMark.beginObject();
            assertTrue(ignoreNestedAfterMark.nextField());
            assertEquals("inner", ignoreNestedAfterMark.fieldName());
            JsonSpi.Mark mBeforeInnerPush = ignoreNestedAfterMark.mark();
            int innerTok = ignoreNestedAfterMark.pushIgnoreAtTypeForNextObject();
            try {
                ignoreNestedAfterMark.beginObject();
                assertTrue(ignoreNestedAfterMark.nextField());
                assertEquals("z", ignoreNestedAfterMark.fieldName());
                assertEquals(9, ignoreNestedAfterMark.readInt32());

                ignoreNestedAfterMark.rewindTo(mBeforeInnerPush);
                ignoreNestedAfterMark.beginObject();
                assertTrue(ignoreNestedAfterMark.nextField());
                assertEquals("z", ignoreNestedAfterMark.fieldName());
                assertEquals(9, ignoreNestedAfterMark.readInt32());
                assertFalse(ignoreNestedAfterMark.nextField());
                ignoreNestedAfterMark.endObject();
            } finally {
                ignoreNestedAfterMark.popIgnoreAtType(innerTok);
            }
            assertFalse(ignoreNestedAfterMark.nextField());
            ignoreNestedAfterMark.endObject();
            ignoreNestedAfterMark.ensureEnd();
        } finally {
            ignoreNestedAfterMark.popIgnoreAtType(outerTok);
        }
    }

    @Test
    void tryConsumeNullAndPeekDoNotAdvanceOnNonMatch() {
        JsonReader r = JsonReader.of("  [ null , 42 , \"hi\" , true ]");
        assertEquals(JsonToken.BEGIN_ARRAY, r.peek());
        assertFalse(r.tryConsumeNull());
        r.beginArray();

        assertTrue(r.nextElement());
        assertEquals(JsonToken.NULL, r.peek());
        assertTrue(r.tryConsumeNull());

        assertTrue(r.nextElement());
        assertEquals(JsonToken.NUMBER, r.peek());
        assertFalse(r.tryConsumeNull());
        assertEquals(JsonToken.NUMBER, r.peek());
        assertEquals(42, r.readInt32());

        assertTrue(r.nextElement());
        assertEquals(JsonToken.STRING, r.peek());
        assertFalse(r.tryConsumeNull());
        assertEquals("hi", r.readString());

        assertTrue(r.nextElement());
        assertEquals(JsonToken.BOOLEAN, r.peek());
        assertFalse(r.tryConsumeNull());
        assertTrue(r.readBool());

        assertFalse(r.nextElement());
        assertEquals(JsonToken.END_ARRAY, r.peek());
        r.endArray();
        assertEquals(JsonToken.EOF, r.peek());
        r.ensureEnd();
    }

    @Test
    void protocolMisuseThrowsIllegalStateException() {
        assertThrows(IllegalStateException.class, () -> {
            JsonReader r = JsonReader.of("1");
            assertEquals(1, r.readInt32());
            r.readInt32();
        });
        assertThrows(IllegalStateException.class, () -> JsonReader.of("{}").nextField());
        assertThrows(IllegalStateException.class, () -> JsonReader.of("[]").nextElement());
        assertThrows(IllegalStateException.class, () -> JsonReader.of("{}").endObject());
        assertThrows(IllegalStateException.class, () -> JsonReader.of("[]").endArray());
        assertThrows(IllegalStateException.class, () -> JsonReader.of("{}").fieldName());
        assertThrows(IllegalStateException.class, () -> JsonReader.of("{}").fieldNameHash());
        assertThrows(IllegalStateException.class, () -> JsonReader.of("{}").fieldNameEquals(utf8("a")));
        assertThrows(IllegalStateException.class, () -> {
            JsonReader r = JsonReader.of("{\"a\":1}");
            r.beginObject();
            assertTrue(r.nextField());
            r.nextField();
        });
        assertThrows(IllegalStateException.class, () -> {
            JsonReader r = JsonReader.of("{\"a\":1}");
            r.beginObject();
            assertTrue(r.nextField());
            r.endObject();
        });
        assertThrows(IllegalStateException.class, () -> {
            JsonReader r = JsonReader.of("{\"a\":1}");
            r.beginObject();
            assertTrue(r.nextField());
            assertEquals(1, r.readInt32());
            r.fieldName();
        });
        assertThrows(IllegalStateException.class, () -> {
            JsonReader r = JsonReader.of("{\"a\":1}");
            r.beginObject();
            r.endArray();
        });
        assertThrows(IllegalStateException.class, () -> {
            JsonReader r = JsonReader.of("[1]");
            r.beginArray();
            r.endObject();
        });
    }

    // ---- 4. Depth transitions, SWAR boundaries, trusted UTF-8 & tryConsumeNull ----

    @Test
    void depthTransitionsAcrossStateBitsAndOverflowStack() {
        int[] depths = {15, 16, 17, 18, 32, 64, 100};
        JsonOptions opts = JsonOptions.builder().limits(64 * 1024, 128).build();

        for (int target : depths) {
            // Nested arrays.
            String arrJson = "[".repeat(target) + target + "]".repeat(target);
            JsonReader ra = JsonReader.of(arrJson, opts);
            for (int d = 1; d <= target; d++) {
                ra.beginArray();
                assertEquals(d, ra.depth());
                assertTrue(ra.nextElement());
            }
            assertEquals(target, ra.readInt32());
            for (int d = target; d >= 1; d--) {
                assertFalse(ra.nextElement());
                ra.endArray();
                assertEquals(d - 1, ra.depth());
            }
            ra.ensureEnd();

            // Nested objects.
            String objJson = "{\"a\":".repeat(target) + target + "}".repeat(target);
            JsonReader ro = JsonReader.of(objJson, opts);
            for (int d = 1; d <= target; d++) {
                ro.beginObject();
                assertEquals(d, ro.depth());
                assertTrue(ro.nextField());
                assertEquals("a", ro.fieldName());
            }
            assertEquals(target, ro.readInt32());
            for (int d = target; d >= 1; d--) {
                assertFalse(ro.nextField());
                ro.endObject();
                assertEquals(d - 1, ro.depth());
            }
            ro.ensureEnd();

            // Iterative skipValue at each depth (succeeds at maxDepth == target, fails at target - 1).
            if (target <= 64) {
                JsonOptions exactDepth = JsonOptions.builder().limits(64 * 1024, target).build();
                JsonOptions tooShallow = JsonOptions.builder().limits(64 * 1024, target - 1).build();
                JsonReader sa = JsonReader.of(arrJson, exactDepth);
                sa.skipValue();
                sa.ensureEnd();
                JsonReader so = JsonReader.of(objJson, exactDepth);
                so.skipValue();
                so.ensureEnd();
                assertLimitExceeded(() -> JsonReader.of(arrJson, tooShallow).skipValue());
                assertLimitExceeded(() -> JsonReader.of(objJson, tooShallow).skipValue());
            }
        }

        // Explicitly exercise STATE_ARRAY_END == 8 at depth 16 (bit 63 of stateBits, unsigned >>>)
        // followed by sibling elements at depth 15 and a fresh object at depth 16.
        String arr16Json = "[".repeat(15) + "[1,2],3,{\"k\":4}" + "]".repeat(15);
        JsonReader r16 = JsonReader.of(arr16Json, opts);
        for (int d = 1; d <= 15; d++) {
            r16.beginArray();
            assertTrue(r16.nextElement());
        }
        r16.beginArray();
        assertEquals(16, r16.depth());
        assertTrue(r16.nextElement());
        assertEquals(1, r16.readInt32());
        assertTrue(r16.nextElement());
        assertEquals(2, r16.readInt32());
        assertFalse(r16.nextElement()); // sets STATE_ARRAY_END == 8 (bit 63 set)
        assertFalse(r16.nextElement()); // reads STATE_ARRAY_END == 8 via unsigned >>>
        r16.endArray();
        assertEquals(15, r16.depth());
        assertTrue(r16.nextElement());
        assertEquals(3, r16.readInt32());
        assertTrue(r16.nextElement());
        r16.beginObject();
        assertEquals(16, r16.depth());
        assertTrue(r16.nextField());
        assertEquals("k", r16.fieldName());
        assertEquals(4, r16.readInt32());
        assertFalse(r16.nextField());
        r16.endObject();
        for (int d = 15; d >= 1; d--) {
            assertFalse(r16.nextElement());
            r16.endArray();
        }
        r16.ensureEnd();
    }

    @Test
    void markRewindAcrossDepthBoundaries() {
        int[] markDepths = {0, 1, 15, 16, 17, 20};
        JsonOptions opts = JsonOptions.builder().limits(64 * 1024, 64).build();

        for (int d : markDepths) {
            String json;
            if (d == 0) {
                json = "{\"a\":1,\"b\":2}";
            } else {
                json = "[".repeat(d) + "1,2" + "]".repeat(d);
            }
            JsonReader r = JsonReader.of(json, opts);
            for (int i = 0; i < d; i++) {
                r.beginArray();
                assertTrue(r.nextElement());
            }
            JsonSpi.Mark mark = r.mark();
            assertEquals(d, r.depth());

            if (d == 0) {
                r.beginObject();
                assertTrue(r.nextField());
                assertEquals("a", r.fieldName());
                assertEquals(1, r.readInt32());
                assertTrue(r.nextField());
                assertEquals("b", r.fieldName());
                assertEquals(2, r.readInt32());
                assertFalse(r.nextField());
                r.endObject();
                r.ensureEnd();

                r.rewindTo(mark);
                assertEquals(0, r.depth());
                r.beginObject();
                assertTrue(r.nextField());
                assertEquals("a", r.fieldName());
                assertEquals(1, r.readInt32());
                assertTrue(r.nextField());
                assertEquals("b", r.fieldName());
                assertEquals(2, r.readInt32());
                assertFalse(r.nextField());
                r.endObject();
                r.ensureEnd();
            } else {
                // Consume through closing brackets (mutating frames to STATE_ARRAY_END), then rewind.
                assertEquals(1, r.readInt32());
                assertTrue(r.nextElement());
                assertEquals(2, r.readInt32());
                for (int i = d; i >= 1; i--) {
                    assertFalse(r.nextElement());
                    r.endArray();
                }
                r.ensureEnd();

                r.rewindTo(mark);
                assertEquals(d, r.depth());
                assertEquals(1, r.readInt32());
                assertTrue(r.nextElement());
                assertEquals(2, r.readInt32());
                for (int i = d; i >= 1; i--) {
                    assertFalse(r.nextElement());
                    r.endArray();
                }
                r.ensureEnd();
            }
        }

        // Reverse transition: mark at depth 15 and depth 16 (before overflowStack is populated),
        // descend past depth 16 (populating overflowStack), rewind back to depth <= 16 (both from
        // inside overflowStack and after closing to root), then re-descend past 16 and verify
        // identical values.
        int totalDepth = 20;
        for (int markDepth : new int[]{15, 16}) {
            int extraDepth = totalDepth - markDepth;
            String deepJson = "[".repeat(markDepth)
                + "[".repeat(extraDepth) + "{\"v\":101},102" + "]".repeat(extraDepth)
                + ",203"
                + "]".repeat(markDepth);
            JsonReader r = JsonReader.of(deepJson, opts);
            for (int i = 0; i < markDepth; i++) {
                r.beginArray();
                assertTrue(r.nextElement());
            }
            assertEquals(markDepth, r.depth());
            JsonSpi.Mark mark = r.mark();

            // Pass 1: descend past 16 (allocating & populating overflowStack) and rewind directly
            // from depth > 16 back to depth <= 16.
            for (int i = 0; i < extraDepth; i++) {
                r.beginArray();
                assertTrue(r.nextElement());
            }
            assertEquals(totalDepth, r.depth());
            r.beginObject();
            assertEquals(totalDepth + 1, r.depth());
            assertTrue(r.nextField());
            assertEquals("v", r.fieldName());
            assertEquals(101, r.readInt32());

            r.rewindTo(mark);
            assertEquals(markDepth, r.depth());

            // Pass 2 & Pass 3: re-descend past 16, verify identical values all the way to
            // ensureEnd(), then rewind again from depth 0 and re-verify.
            for (int pass = 0; pass < 2; pass++) {
                if (pass > 0) {
                    r.rewindTo(mark);
                    assertEquals(markDepth, r.depth());
                }
                for (int i = 0; i < extraDepth; i++) {
                    r.beginArray();
                    assertTrue(r.nextElement());
                }
                assertEquals(totalDepth, r.depth());
                r.beginObject();
                assertEquals(totalDepth + 1, r.depth());
                assertTrue(r.nextField());
                assertEquals("v", r.fieldName());
                assertEquals(101, r.readInt32());
                assertFalse(r.nextField());
                r.endObject();
                assertTrue(r.nextElement());
                assertEquals(102, r.readInt32());
                for (int i = 0; i < extraDepth; i++) {
                    assertFalse(r.nextElement());
                    r.endArray();
                }
                assertEquals(markDepth, r.depth());
                assertTrue(r.nextElement());
                assertEquals(203, r.readInt32());
                for (int i = markDepth; i >= 1; i--) {
                    assertFalse(r.nextElement());
                    r.endArray();
                }
                r.ensureEnd();
            }
        }
    }

    @Test
    void maxDepthIntegerMaxValueSmokeAtDepth20() {
        ProtoLimits limits = ProtoLimits.of(1024, Integer.MAX_VALUE);
        JsonOptions opts = JsonOptions.builder().limits(limits).build();
        String json = "[".repeat(20) + "{\"x\":42}" + "]".repeat(20);

        JsonReader r = JsonReader.of(utf8(json), opts);
        for (int d = 1; d <= 20; d++) {
            r.beginArray();
            assertTrue(r.nextElement());
        }
        r.beginObject();
        assertTrue(r.nextField());
        assertEquals("x", r.fieldName());
        assertEquals(42, r.readInt32());
        assertFalse(r.nextField());
        r.endObject();
        for (int d = 20; d >= 1; d--) {
            assertFalse(r.nextElement());
            r.endArray();
        }
        r.ensureEnd();

        JsonReader rs = JsonReader.of(utf8(json), opts);
        rs.skipValue();
        rs.ensureEnd();
    }

    @Test
    void swar8ByteBoundaryStringsSkipAndQuotedSlice() {
        // Pure ASCII strings of every length 0..24 including 0x20 and 0x7F.
        for (int len = 0; len <= 24; len++) {
            StringBuilder sb = new StringBuilder(len);
            for (int i = 0; i < len; i++) {
                if (i == 0) {
                    sb.append(' ');
                } else if (i == len - 1) {
                    sb.append('\u007F');
                } else {
                    sb.append((char) ('a' + (i % 26)));
                }
            }
            String s = sb.toString();
            byte[] json = utf8("\"" + s + "\"");
            assertEquals(s, JsonReader.of(json).readString(), "len=" + len);
            JsonReader sr = JsonReader.of(json);
            sr.skipValue();
            sr.ensureEnd();
        }

        // Control chars (0x00, 0x01, 0x1F), quote, backslash, 2/3/4-byte UTF-8 at every lane 0..7
        // across 8-byte blocks (lengths 8..16 and 16..24).
        byte[] ctrlChars = {0x00, 0x01, 0x1F};
        String[] multiByte = {"é", "中", "😀"};
        int[] blockOffsets = {0, 8, 16};
        for (int block : blockOffsets) {
            for (int lane = 0; lane < 8; lane++) {
                int prefixLen = block + lane;
                String prefix = "a".repeat(prefixLen);
                String tail = "z".repeat(4);

                // Quote at lane.
                byte[] quoteJson = utf8("\"" + prefix + "\"" + "ignored");
                assertEquals(prefix, JsonReader.of(quoteJson).readString(),
                    "quote at " + prefixLen);

                // Backslash escape at lane.
                byte[] escJson = utf8("\"" + prefix + "\\n" + tail + "\"");
                assertEquals(prefix + "\n" + tail, JsonReader.of(escJson).readString(),
                    "esc at " + prefixLen);
                JsonReader escSkip = JsonReader.of(escJson);
                escSkip.skipValue();
                escSkip.ensureEnd();

                // 2/3/4-byte UTF-8 at lane.
                for (String mb : multiByte) {
                    byte[] mbJson = utf8("\"" + prefix + mb + tail + "\"");
                    assertEquals(prefix + mb + tail, JsonReader.of(mbJson).readString(),
                        mb + " at " + prefixLen);
                    JsonReader mbSkip = JsonReader.of(mbJson);
                    mbSkip.skipValue();
                    mbSkip.ensureEnd();
                }

                // Invalid control chars at lane: exact byte offset reported in readString, skipString,
                // and readQuotedSlice (via readBytes and quoted readInt64).
                for (byte ctrl : ctrlChars) {
                    int expectedOffset = 1 + prefixLen;
                    byte[] bad = new byte[1 + prefixLen + 1 + tail.length() + 1];
                    bad[0] = '"';
                    for (int i = 0; i < prefixLen; i++) {
                        bad[1 + i] = 'A';
                    }
                    bad[expectedOffset] = ctrl;
                    for (int i = 0; i < tail.length(); i++) {
                        bad[expectedOffset + 1 + i] = 'Z';
                    }
                    bad[bad.length - 1] = '"';

                    assertWireFormatAtByte(
                        () -> JsonReader.of(bad).readString(),
                        expectedOffset,
                        "readString ctrl=0x" + Integer.toHexString(ctrl) + " pos=" + prefixLen);
                    assertWireFormatAtByte(
                        () -> JsonReader.of(bad).skipValue(),
                        expectedOffset,
                        "skipString ctrl=0x" + Integer.toHexString(ctrl) + " pos=" + prefixLen);
                    assertWireFormatAtByte(
                        () -> JsonReader.of(bad).readBytes(),
                        expectedOffset,
                        "readBytes ctrl=0x" + Integer.toHexString(ctrl) + " pos=" + prefixLen);
                    assertWireFormatAtByte(
                        () -> JsonReader.of(bad).readInt64(),
                        expectedOffset,
                        "readInt64 quoted ctrl=0x" + Integer.toHexString(ctrl) + " pos=" + prefixLen);

                    // Non-zero slice baseOffset still reports offset relative to slice start.
                    byte[] padded = new byte[5 + bad.length + 3];
                    System.arraycopy(bad, 0, padded, 5, bad.length);
                    assertWireFormatAtByte(
                        () -> JsonReader.of(padded, 5, bad.length).readString(),
                        expectedOffset,
                        "sliced readString ctrl=0x" + Integer.toHexString(ctrl) + " pos=" + prefixLen);
                }
            }
        }
    }

    @Test
    void stringFactoryTrustedUtf8ValidationAndCharScratchReuse() {
        // Control chars 0x00..0x1F are still rejected on JsonReader.of(String).
        for (int c = 0; c <= 0x1F; c++) {
            String json = "\"" + (char) c + "\"";
            assertWireFormat(() -> JsonReader.of(json).readString(), "ctrl 0x" + Integer.toHexString(c));
            assertWireFormat(() -> JsonReader.of(json).skipValue(), "skip ctrl 0x" + Integer.toHexString(c));
        }

        // Unpaired surrogate escapes and invalid escapes are still rejected on JsonReader.of(String).
        String[] badEscapes = {"\"\\uD800\"", "\"\\uDC00\"", "\"\\uD800\\u0041\"", "\"\\x\""};
        for (String bad : badEscapes) {
            assertWireFormat(() -> JsonReader.of(bad).readString(), "readString " + bad);
            assertWireFormat(() -> JsonReader.of(bad).skipValue(), "skipValue " + bad);
            assertWireFormat(() -> {
                JsonReader r = JsonReader.of("{" + bad + ":1}");
                r.beginObject();
                r.nextField();
            }, "nextField " + bad);
        }

        // Consecutive readString() calls reusing charScratch (growing past initial 64 chars and shrinking).
        String[] values = {
            "hello",
            "café",
            "你好世界",
            "😀🚀",
            "👨‍👩‍👧‍👦",
            "\uD83D\uDE00",
            "prefix-" + "中".repeat(40) + "-😀-" + "é".repeat(20),
            "short-é"
        };
        String[] jsonItems = {
            "\"hello\"",
            "\"café\"",
            "\"你好世界\"",
            "\"😀🚀\"",
            "\"👨‍👩‍👧‍👦\"",
            "\"\\uD83D\\uDE00\"",
            "\"prefix-" + "中".repeat(40) + "-😀-" + "é".repeat(20) + "\"",
            "\"short-é\""
        };
        JsonReader r = JsonReader.of("[" + String.join(",", jsonItems) + "]");
        r.beginArray();
        for (String expected : values) {
            assertTrue(r.nextElement());
            assertEquals(expected, r.readString());
        }
        assertFalse(r.nextElement());
        r.endArray();
        r.ensureEnd();
    }

    @Test
    void tryConsumeNullWhitespaceAndInvalidTokenOffsets() {
        JsonReader rNull = JsonReader.of("  \t\r\n null ");
        assertTrue(rNull.tryConsumeNull());
        rNull.ensureEnd();

        JsonReader rInt = JsonReader.of("  \t\n 42");
        assertFalse(rInt.tryConsumeNull());
        assertEquals(42, rInt.readInt32());
        rInt.ensureEnd();

        JsonReader rStr = JsonReader.of("  \"hi\"");
        assertFalse(rStr.tryConsumeNull());
        assertEquals("hi", rStr.readString());
        rStr.ensureEnd();

        JsonReader rObj = JsonReader.of("  {}");
        assertFalse(rObj.tryConsumeNull());
        rObj.beginObject();
        assertFalse(rObj.nextField());
        rObj.endObject();
        rObj.ensureEnd();

        JsonReader rBad = JsonReader.of("  x");
        assertFalse(rBad.tryConsumeNull());
        assertWireFormatAtByte(rBad::readInt32, 2, "invalid token offset after tryConsumeNull");
        assertWireFormatAtByte(() -> {
            JsonReader r2 = JsonReader.of("  x");
            assertFalse(r2.tryConsumeNull());
            r2.peek();
        }, 2, "peek invalid token offset after tryConsumeNull");
        assertWireFormatAtByte(
            () -> JsonReader.of("  nulx").tryConsumeNull(),
            2,
            "invalid null-prefix literal offset");
    }

    @Test
    void emptyStringFastReturnInRootArraysAndObjects() {
        // Root empty string.
        JsonReader root = JsonReader.of("\"\"");
        assertEquals("", root.readString());
        root.ensureEnd();

        // Consecutive empty and non-empty strings in array (including sliced buffer).
        byte[] paddedArr = utf8("SKIP[\"\",\"a\",\"\",\"b\",\"\"]TAIL");
        JsonReader arr = JsonReader.of(paddedArr, 4, 18);
        arr.beginArray();
        for (String expected : new String[]{"", "a", "", "b", ""}) {
            assertTrue(arr.nextElement());
            assertEquals(expected, arr.readString());
        }
        assertFalse(arr.nextElement());
        arr.endArray();
        arr.ensureEnd();

        // Empty string values (and empty key) in object.
        JsonReader obj = JsonReader.of("{\"a\":\"\",\"b\":\"x\",\"c\":\"\",\"\":\"\"}");
        obj.beginObject();
        assertTrue(obj.nextField());
        assertEquals("a", obj.fieldName());
        assertEquals("", obj.readString());
        assertTrue(obj.nextField());
        assertEquals("b", obj.fieldName());
        assertEquals("x", obj.readString());
        assertTrue(obj.nextField());
        assertEquals("c", obj.fieldName());
        assertEquals("", obj.readString());
        assertTrue(obj.nextField());
        assertEquals("", obj.fieldName());
        assertEquals("", obj.readString());
        assertFalse(obj.nextField());
        obj.endObject();
        obj.ensureEnd();
    }

    @Test
    void nextFieldFastSlowColonSlowPathsAndExactOffsets() {
        // Compact object and empty object.
        JsonReader empty = JsonReader.of("{}");
        empty.beginObject();
        assertFalse(empty.nextField());
        empty.endObject();
        empty.ensureEnd();

        JsonReader compact = JsonReader.of("{\"a\":1,\"b\":2}");
        compact.beginObject();
        assertTrue(compact.nextField());
        assertEquals("a", compact.fieldName());
        assertEquals(1, compact.readInt32());
        assertTrue(compact.nextField());
        assertEquals("b", compact.fieldName());
        assertEquals(2, compact.readInt32());
        assertFalse(compact.nextField());
        compact.endObject();
        compact.ensureEnd();

        // Whitespace specifically between field name and ':' hits nextFieldColonSlow from fast path.
        JsonReader colonWs = JsonReader.of("{\"a\" :1,\"b\"\t\r\n:2}");
        colonWs.beginObject();
        assertTrue(colonWs.nextField());
        assertEquals("a", colonWs.fieldName());
        assertEquals(1, colonWs.readInt32());
        assertTrue(colonWs.nextField());
        assertEquals("b", colonWs.fieldName());
        assertEquals(2, colonWs.readInt32());
        assertFalse(colonWs.nextField());
        colonWs.endObject();
        colonWs.ensureEnd();

        // Whitespace around ',', ':', '}', and field names.
        JsonReader spaced = JsonReader.of(" { \t\n \"a\" \t : 1 \r\n , \t \"b\" : 2 \n } ");
        spaced.beginObject();
        assertTrue(spaced.nextField());
        assertEquals("a", spaced.fieldName());
        assertEquals(1, spaced.readInt32());
        assertTrue(spaced.nextField());
        assertEquals("b", spaced.fieldName());
        assertEquals(2, spaced.readInt32());
        assertFalse(spaced.nextField());
        spaced.endObject();
        spaced.ensureEnd();

        // @type ignore scope with whitespace around ':' and ','.
        JsonReader atType = JsonReader.of("{\"@type\" : \"type.googleapis.com/T\" , \"x\" : 7 }");
        int tok = atType.pushIgnoreAtTypeForNextObject();
        try {
            atType.beginObject();
            assertTrue(atType.nextField());
            assertEquals("x", atType.fieldName());
            assertEquals(7, atType.readInt32());
            assertFalse(atType.nextField());
            atType.endObject();
            atType.ensureEnd();
        } finally {
            atType.popIgnoreAtType(tok);
        }

        // Exact error byte offsets with non-zero baseOffset.
        int baseOffset = 7;
        assertSlicedWireFormatAtByte("{\"a\" 1}", baseOffset, 5, "missing colon after space", r -> {
            r.beginObject();
            r.nextField();
        });
        assertSlicedWireFormatAtByte("{\"a\"  1}", baseOffset, 6, "missing colon after two spaces", r -> {
            r.beginObject();
            r.nextField();
        });
        assertSlicedWireFormatAtByte("{\"a\"", baseOffset, 4, "eof expecting colon", r -> {
            r.beginObject();
            r.nextField();
        });
        assertSlicedWireFormatAtByte("{\"a\":1 \"b\":2}", baseOffset, 7, "missing comma", r -> {
            r.beginObject();
            assertTrue(r.nextField());
            assertEquals(1, r.readInt32());
            r.nextField();
        });
        assertSlicedWireFormatAtByte("{\"a\":1", baseOffset, 6, "unterminated after value", r -> {
            r.beginObject();
            assertTrue(r.nextField());
            assertEquals(1, r.readInt32());
            r.nextField();
        });
        assertSlicedWireFormatAtByte("{\"a\":1,", baseOffset, 7, "eof after comma", r -> {
            r.beginObject();
            assertTrue(r.nextField());
            assertEquals(1, r.readInt32());
            r.nextField();
        });
        assertSlicedWireFormatAtByte("{", baseOffset, 1, "unterminated empty object", r -> {
            r.beginObject();
            r.nextField();
        });
        assertSlicedWireFormatAtByte("{1:2}", baseOffset, 1, "non-string first key", r -> {
            r.beginObject();
            r.nextField();
        });
        assertSlicedWireFormatAtByte("{\"a\":1,2:3}", baseOffset, 7, "non-string second key", r -> {
            r.beginObject();
            assertTrue(r.nextField());
            assertEquals(1, r.readInt32());
            r.nextField();
        });
        assertSlicedWireFormatAtByte("{\"@type\" \"x\"}", baseOffset, 9, "missing colon in @type scope", r -> {
            int t = r.pushIgnoreAtTypeForNextObject();
            try {
                r.beginObject();
                r.nextField();
            } finally {
                r.popIgnoreAtType(t);
            }
        });
        assertSlicedWireFormatAtByte("{\"@type\":\"T\",\"@type\":\"T2\"}", baseOffset, 21, "duplicate @type", r -> {
            int t = r.pushIgnoreAtTypeForNextObject();
            try {
                r.beginObject();
                r.nextField();
            } finally {
                r.popIgnoreAtType(t);
            }
        });
    }

    @Test
    void readDoubleAndFloatStrictRfc8259EdgeCases() {
        // Valid fast-path literals: no exponent, e/E, +/- exponent, signed zeros.
        String[] fastValid = {
            "0", "-0", "0.0", "-0.0", "-0e0", "-0.0E+10", "-0e-9999",
            "42", "-42", "3.14159", "-0.001", "1e5", "1E5", "1e+5", "1.5e-3", "2.5E+10"
        };
        for (String s : fastValid) {
            long expectedDoubleBits = Double.doubleToRawLongBits(Double.parseDouble(s));
            int expectedFloatBits = Float.floatToRawIntBits(Float.parseFloat(s));
            JsonReader rd = JsonReader.of(s);
            assertEquals(expectedDoubleBits, Double.doubleToRawLongBits(rd.readDouble()), "double: " + s);
            rd.ensureEnd();
            JsonReader rf = JsonReader.of(s);
            assertEquals(expectedFloatBits, Float.floatToRawIntBits(rf.readFloat()), "float: " + s);
            rf.ensureEnd();
        }

        // Valid slow-path literals: >17 sig digits, trailing zeros, >350 fractional digits,
        // subnormals, MIN_NORMAL, MAX_VALUE, and long exponents.
        String[] slowValidDoubles = {
            "1.23456789012345678901",
            "1234567890123456789000000",
            "0." + "0".repeat(351) + "1",
            "1e00002",
            "1e-00002",
            "1e-400",
            "-1e-400",
            Double.toString(Double.MIN_VALUE),
            Double.toString(-Double.MIN_VALUE),
            Double.toString(Double.MIN_NORMAL),
            Double.toString(Double.MAX_VALUE),
            Double.toString(-Double.MAX_VALUE)
        };
        for (String s : slowValidDoubles) {
            long expectedBits = Double.doubleToRawLongBits(Double.parseDouble(s));
            JsonReader r = JsonReader.of(s);
            assertEquals(expectedBits, Double.doubleToRawLongBits(r.readDouble()), "double slow: " + s);
            r.ensureEnd();
        }

        String[] slowValidFloats = {
            "1.23456789012345678901",
            "1234567890123456789000000",
            "0." + "0".repeat(351) + "1",
            "1e00002",
            "1e-00002",
            "1e-50",
            "-1e-50",
            "1.401298464324817e-45",
            "3.4028235677973366e38",
            "1.000000059604644775390625",
            Float.toString(Float.MIN_VALUE),
            Float.toString(-Float.MIN_VALUE),
            Float.toString(Float.MIN_NORMAL),
            Float.toString(Float.MAX_VALUE),
            Float.toString(-Float.MAX_VALUE)
        };
        for (String s : slowValidFloats) {
            int expectedBits = Float.floatToRawIntBits(Float.parseFloat(s));
            JsonReader r = JsonReader.of(s);
            assertEquals(expectedBits, Float.floatToRawIntBits(r.readFloat()), "float slow: " + s);
            r.ensureEnd();
        }

        // Quoted specials accepted per Proto3 JSON.
        assertTrue(Double.isNaN(JsonReader.of("\"NaN\"").readDouble()));
        assertEquals(Double.POSITIVE_INFINITY, JsonReader.of("\"Infinity\"").readDouble());
        assertEquals(Double.NEGATIVE_INFINITY, JsonReader.of("\"-Infinity\"").readDouble());
        assertTrue(Float.isNaN(JsonReader.of("\"NaN\"").readFloat()));
        assertEquals(Float.POSITIVE_INFINITY, JsonReader.of("\"Infinity\"").readFloat());
        assertEquals(Float.NEGATIVE_INFINITY, JsonReader.of("\"-Infinity\"").readFloat());

        // Quoted valid finite numbers accepted.
        assertEquals(Double.doubleToRawLongBits(-0.0d),
            Double.doubleToRawLongBits(JsonReader.of("\"-0.0\"").readDouble()));
        assertEquals(Float.floatToRawIntBits(1.25f),
            Float.floatToRawIntBits(JsonReader.of("\"1.25e0\"").readFloat()));

        // Overflow to infinity rejected with WIRE_FORMAT.
        for (String s : new String[]{"1e309", "-1e309", "1.7976931348623159e308", "\"1e309\""}) {
            assertWireFormat(() -> JsonReader.of(s).readDouble(), "double overflow: " + s);
        }
        for (String s : new String[]{"3.4028236e38", "-3.4028236e38", "1e39", "1e309", "\"3.4028236e38\""}) {
            assertWireFormat(() -> JsonReader.of(s).readFloat(), "float overflow: " + s);
        }

        // Malformed literals rejected with WIRE_FORMAT.
        String[] malformed = {
            "01", "-01", "00.5", "-00.5",
            "1.", "-0.", "1.e2",
            ".5", "-.5",
            "1e", "1E", "1e+", "1e-", "1.5e+",
            "1.2.3",
            "1.0abc", "1x",
            "+1.0", "+0",
            "\"\"", "",
            "NaN", "Infinity", "-Infinity",
            "\"01\"", "\"1.\"", "\" 1.0\"", "\"1.0 \"", "\"+1.0\"", "\"nan\"", "\"infinity\""
        };
        for (String s : malformed) {
            assertWireFormat(() -> JsonReader.of(s).readDouble(), "double malformed: " + s);
            assertWireFormat(() -> JsonReader.of(s).readFloat(), "float malformed: " + s);
        }

        // Trailing whitespace and delimiters (',', '}', ']', EOF), including non-zero slice offset.
        byte[] padded = utf8("PAD[ -0.0 , 1.5e2 , 1.23456789012345678901 , {\"v\": 3.5e-2\t\r\n} ]END");
        JsonReader r = JsonReader.of(padded, 3, padded.length - 6);
        r.beginArray();
        assertTrue(r.nextElement());
        assertEquals(Double.doubleToRawLongBits(-0.0d), Double.doubleToRawLongBits(r.readDouble()));
        assertTrue(r.nextElement());
        assertEquals(Float.floatToRawIntBits(150.0f), Float.floatToRawIntBits(r.readFloat()));
        assertTrue(r.nextElement());
        assertEquals(
            Double.doubleToRawLongBits(Double.parseDouble("1.23456789012345678901")),
            Double.doubleToRawLongBits(r.readDouble()));
        assertTrue(r.nextElement());
        r.beginObject();
        assertTrue(r.nextField());
        assertEquals("v", r.fieldName());
        assertEquals(Float.floatToRawIntBits(0.035f), Float.floatToRawIntBits(r.readFloat()));
        assertFalse(r.nextField());
        r.endObject();
        assertFalse(r.nextElement());
        r.endArray();
        r.ensureEnd();

        // Buffer boundary with zero trailing bytes and single trailing whitespace.
        for (String lit : new String[]{"1.5", "1.5e2", "1.23456789012345678901", "1.5 "}) {
            byte[] raw = utf8(lit);
            byte[] slice = new byte[4 + raw.length];
            System.arraycopy(raw, 0, slice, 4, raw.length);
            JsonReader rbD = JsonReader.of(slice, 4, raw.length);
            assertEquals(
                Double.doubleToRawLongBits(Double.parseDouble(lit.trim())),
                Double.doubleToRawLongBits(rbD.readDouble()),
                lit);
            rbD.ensureEnd();

            JsonReader rbF = JsonReader.of(slice, 4, raw.length);
            assertEquals(
                Float.floatToRawIntBits(Float.parseFloat(lit.trim())),
                Float.floatToRawIntBits(rbF.readFloat()),
                lit);
            rbF.ensureEnd();
        }
    }

    // ---- 10. String-mode native reader boundaries, parity, and adversarial cases ----

    @Test
    void stringModeInline24AndCross512ChunkBoundaries() {
        // Lengths 0..30 (covering exact 23/24/25 inline-24 boundary)
        for (int len = 0; len <= 30; len++) {
            String ascii = "a".repeat(len);
            assertEquals(ascii, JsonReader.of("\"" + ascii + "\"").readString(), "ascii len=" + len);
            String cjk = "中".repeat(len);
            assertEquals(cjk, JsonReader.of("\"" + cjk + "\"").readString(), "cjk len=" + len);
            // Surrogate pair straddling index 23..24 when len == 23
            String withEmoji = "a".repeat(len) + "😀";
            assertEquals(withEmoji, JsonReader.of("\"" + withEmoji + "\"").readString(), "emoji at " + len);
            // Escape at exact index 23 / 24 / 25
            String withEsc = "a".repeat(len) + "\\n" + "b";
            assertEquals("a".repeat(len) + "\nb", JsonReader.of("\"" + withEsc + "\"").readString(), "esc at " + len);
            // Unterminated string at length 24
            assertWireFormat(() -> JsonReader.of("\"" + ascii).readString(), "unterminated len=" + len);
            // Control char and lone surrogate right at index len
            assertWireFormat(() -> JsonReader.of("\"" + ascii + "\u0001\"").readString(), "ctrl at " + len);
            assertWireFormat(() -> JsonReader.of("\"" + ascii + "\uD800\"").readString(), "lone high at " + len);
            assertWireFormat(() -> JsonReader.of("\"" + ascii + "\uDC00\"").readString(), "lone low at " + len);
        }

        // Cross-512 validation chunk boundaries (510..514 and 1022..1026)
        int[] chunkIndices = {510, 511, 512, 513, 514, 1022, 1023, 1024, 1025};
        for (int idx : chunkIndices) {
            String validEmoji = "a".repeat(idx) + "😀" + "b".repeat(20);
            String jsonValid = "\"" + validEmoji + "\"";
            assertEquals(validEmoji, JsonReader.of(jsonValid).readString(), "chunk emoji @" + idx);
            JsonReader skipValid = JsonReader.of(jsonValid);
            skipValid.skipValue();
            skipValid.ensureEnd();

            String validCjk = "a".repeat(idx) + "中文日本語" + "b".repeat(20);
            assertEquals(validCjk, JsonReader.of("\"" + validCjk + "\"").readString(), "chunk cjk @" + idx);

            String loneHigh = "\"" + "a".repeat(idx) + "\uD83D" + "b".repeat(20) + "\"";
            assertWireFormat(() -> JsonReader.of(loneHigh).readString(), "chunk loneHigh read @" + idx);
            assertWireFormat(() -> JsonReader.of(loneHigh).skipValue(), "chunk loneHigh skip @" + idx);

            String loneLow = "\"" + "a".repeat(idx) + "\uDC00" + "b".repeat(20) + "\"";
            assertWireFormat(() -> JsonReader.of(loneLow).readString(), "chunk loneLow read @" + idx);
            assertWireFormat(() -> JsonReader.of(loneLow).skipValue(), "chunk loneLow skip @" + idx);

            String ctrl = "\"" + "a".repeat(idx) + "\u0007" + "b".repeat(20) + "\"";
            assertWireFormat(() -> JsonReader.of(ctrl).readString(), "chunk ctrl read @" + idx);
            assertWireFormat(() -> JsonReader.of(ctrl).skipValue(), "chunk ctrl skip @" + idx);

            String escaped = "\"" + "a".repeat(idx) + "\\t" + "b".repeat(20) + "\"";
            assertEquals("a".repeat(idx) + "\t" + "b".repeat(20), JsonReader.of(escaped).readString(), "chunk esc @" + idx);
        }
    }

    @Test
    void stringModeRejectsHighUnicodeCharTableCollisions() {
        // Characters whose low 8 bits collide with JSON whitespace/delimiters/digits/base64/hex
        char[] collisions = {'\u0120', '\u0109', '\u010A', '\u010D', '\u012C', '\u015D', '\u017D', '\u0130', '\u0141', '\uFEFF'};
        for (char c : collisions) {
            String label = "U+" + String.format("%04X", (int) c);
            assertWireFormat(() -> JsonReader.of(c + "{}").peek(), "ws peek " + label);
            assertWireFormat(() -> JsonReader.of("1" + c).readInt32(), "num delim " + label);
            assertWireFormat(() -> JsonReader.of("1" + c).skipValue(), "num skip delim " + label);
            assertWireFormat(() -> JsonReader.of("true" + c).readBool(), "bool delim " + label);
            assertWireFormat(() -> JsonReader.of("\"\\u000" + c + "\"").readString(), "hex " + label);
            assertWireFormat(() -> JsonReader.of("\"AA" + c + "=\"").readBytes(), "base64 " + label);
        }
    }

    @Test
    void stringModeAllFieldNameMethodsAndAtTypeAndByteOffsets() {
        String json = """
            {
              "@type": "type.googleapis.com/demo.Msg",
              "\\u0040type": "ignored",
              "-42": 1,
              "4294967295": 2,
              "-9223372036854775808": 3,
              "18446744073709551615": 4,
              "true": 5,
              "false": 6,
              "日本語キー": "値😀",
              "a\\nb": "escapedKey"
            }""";
        JsonReader r = JsonReader.of(json);
        r.beginObject();

        assertTrue(r.nextField());
        assertTrue(r.isCurrentKeyAtType());
        assertTrue(r.fieldNameEquals(utf8("@type")));
        assertEquals("@type", r.fieldName());
        assertEquals("type.googleapis.com/demo.Msg", r.readString());

        assertTrue(r.nextField());
        assertTrue(r.isCurrentKeyAtType());
        assertEquals("@type", r.fieldName());
        assertEquals("ignored", r.readString());

        assertTrue(r.nextField());
        assertEquals(-42, r.fieldNameAsInt32());
        assertEquals(1, r.readInt32());

        assertTrue(r.nextField());
        assertEquals(-1, r.fieldNameAsUInt32());
        assertEquals(2, r.readInt32());

        assertTrue(r.nextField());
        assertEquals(Long.MIN_VALUE, r.fieldNameAsInt64());
        assertEquals(3, r.readInt32());

        assertTrue(r.nextField());
        assertEquals(-1L, r.fieldNameAsUInt64());
        assertEquals(4, r.readInt32());

        assertTrue(r.nextField());
        assertTrue(r.fieldNameAsBool());
        assertEquals(5, r.readInt32());

        assertTrue(r.nextField());
        assertFalse(r.fieldNameAsBool());
        assertEquals(6, r.readInt32());

        assertTrue(r.nextField());
        assertTrue(r.fieldNameEquals(utf8("日本語キー")));
        assertEquals(JsonSpi.hashFieldName("日本語キー"), r.fieldNameHash());
        assertEquals("日本語キー", r.fieldName());
        assertEquals("値😀", r.readString());

        assertTrue(r.nextField());
        assertTrue(r.fieldNameEquals(utf8("a\nb")));
        assertEquals("a\nb", r.fieldName());
        assertEquals("escapedKey", r.readString());

        assertFalse(r.nextField());
        r.endObject();
        r.ensureEnd();

        // Exact UTF-8 byte offsets after multi-byte non-ASCII prefixes (parity with byte[] mode)
        String badAfterUnicode = "{\"中😀é\":invalid}";
        // '{' (1) + '"' (1) + '中' (3) + '😀' (4) + 'é' (2) + '"' (1) + ':' (1) = 13
        ProtoException exBytes = assertThrows(ProtoException.class, () -> {
            JsonReader rb = JsonReader.of(utf8(badAfterUnicode));
            rb.beginObject();
            assertTrue(rb.nextField());
            rb.readInt32();
        });
        ProtoException exStr = assertThrows(ProtoException.class, () -> {
            JsonReader rs = JsonReader.of(badAfterUnicode);
            rs.beginObject();
            assertTrue(rs.nextField());
            rs.readInt32();
        });
        assertEquals(ProtoException.Kind.DECODE_ERROR, exStr.kind());
        assertTrue(exBytes.getMessage().contains("at byte 13"), exBytes.getMessage());
        assertTrue(exStr.getMessage().contains("at byte 13"), exStr.getMessage());

        // String-mode maxMessageSize UTF-8 byte enforcement and Option 2 lone-surrogate limit precedence
        String cjkJson = "\"中中中\""; // 2 + 9 = 11 UTF-8 bytes
        assertEquals("中中中", JsonReader.of(cjkJson, JsonOptions.builder().limits(11, 10).build()).readString());
        assertLimitExceeded(() -> JsonReader.of(cjkJson, JsonOptions.builder().limits(10, 10).build()));

        // Lone surrogate exceeding maxMessageSize -> LIMIT_EXCEEDED (not WIRE_FORMAT)
        String loneOverLimit = "\"\uD800\uD800\""; // 2 + 6 = 8 conservative UTF-8 bytes
        assertLimitExceeded(() -> JsonReader.of(loneOverLimit, JsonOptions.builder().limits(7, 10).build()));
        assertWireFormat(() -> JsonReader.of(loneOverLimit, JsonOptions.builder().limits(8, 10).build()).readString());

        // readBytes with escapes in String mode
        assertArrayEquals(utf8("Hello"), JsonReader.of("\"\\u0053GVsbG8=\"").readBytes());
    }

    @Test
    void utf8AndStringModeParityOnGrammarSkipAndAnyScoping() {
        // Ensure byte[] mode keeps full regression coverage alongside String mode on grammar, skipValue, and mark/rewind.
        String[] badGrammar = {"[,]", "[1,,2]", "{,}", "{\"a\":1,,\"b\":2}", "{\"a\":}", "{\"a\":1,}", "[1,]", "\u000B{}", "{}\u000C"};
        for (String bad : badGrammar) {
            byte[] bytes = utf8(bad);
            assertWireFormat(() -> {
                JsonReader r = JsonReader.of(bad);
                r.skipValue();
                r.ensureEnd();
            }, "str bad: " + bad);
            assertWireFormat(() -> {
                JsonReader r = JsonReader.of(bytes);
                r.skipValue();
                r.ensureEnd();
            }, "utf8 bad: " + bad);
        }

        // mark / rewind / pushIgnoreAtType / popIgnoreAtType parity on both String and byte[] modes
        String anyJson = "{\"a\":1,\"@type\":\"type.googleapis.com/Demo\",\"nested\":{\"@type\":\"inner\",\"x\":[1,true,null,\"中😀\"]},\"b\":\"ok\"}";
        for (JsonReader r : new JsonReader[]{JsonReader.of(anyJson), JsonReader.of(utf8(anyJson))}) {
            JsonSpi.Mark m = r.mark();
            r.beginObject();
            String typeUrl = null;
            while (r.nextField()) {
                if (r.isCurrentKeyAtType()) {
                    typeUrl = r.readString();
                } else {
                    r.skipValue();
                }
            }
            r.endObject();
            assertEquals("type.googleapis.com/Demo", typeUrl);

            r.rewindTo(m);
            int token = r.pushIgnoreAtTypeForNextObject();
            r.beginObject();
            int seen = 0;
            while (r.nextField()) {
                seen++;
                if (r.fieldNameEquals(utf8("a"))) {
                    assertEquals(1, r.readInt32());
                } else if (r.fieldNameEquals(utf8("b"))) {
                    assertEquals("ok", r.readString());
                } else {
                    r.skipValue();
                }
            }
            r.endObject();
            r.popIgnoreAtType(token);
            r.ensureEnd();
            assertEquals(3, seen);
        }
    }

    @Test
    void tryMatchFieldAndTryEndObjectParityBothModes() {
        byte[] keyA = utf8("\"a\":");
        byte[] keyB = utf8("\"beta\":");
        byte[] keyC = utf8("\"c\":");
        byte[] keyLong = utf8("\"veryLongFieldName\":");
        byte[] keyUtf8 = utf8("\"标签\":");

        for (boolean stringMode : new boolean[]{false, true}) {
            String mode = stringMode ? "string" : "utf8";

            // 1. Dense canonical in-order + explicit null + whitespace after colon + tryEndObject.
            String dense = "{\"a\":42,\"beta\": null,\"c\": \"ok\"}";
            JsonReader r = stringMode ? JsonReader.of(dense) : JsonReader.of(utf8(dense));
            r.beginObject();
            assertEquals(1, r.tryMatchField(keyA), mode);
            assertEquals(42, r.readInt32(), mode);
            assertEquals(0, r.tryMatchField(keyB), mode);
            assertEquals(1, r.tryMatchField(keyC), mode);
            assertEquals("ok", r.readString(), mode);
            assertTrue(r.tryEndObject(), mode);
            assertEquals(0, r.depth(), mode);
            r.ensureEnd();

            // Whitespace between null and ',' exits speculation cleanly so nextField() handles it.
            String spacedNull = "{\"beta\": null ,\"c\":\"ok\"}";
            JsonReader sn = stringMode ? JsonReader.of(spacedNull) : JsonReader.of(utf8(spacedNull));
            sn.beginObject();
            assertEquals(JsonSpi.MATCH_NULL, sn.tryMatchField(keyB), mode);
            assertEquals(JsonSpi.MATCH_EXIT, sn.tryMatchField(keyC), mode);
            assertTrue(sn.nextField(), mode);
            assertEquals("c", sn.fieldName(), mode);
            assertEquals("ok", sn.readString(), mode);
            assertTrue(sn.tryEndObject(), mode);
            sn.ensureEnd();

            // 2. Empty object {} -> tryMatchField returns MATCH_EXIT, tryEndObject succeeds.
            JsonReader empty = stringMode ? JsonReader.of("{}") : JsonReader.of(utf8("{}"));
            empty.beginObject();
            assertEquals(JsonSpi.MATCH_EXIT, empty.tryMatchField(keyA), mode);
            assertTrue(empty.tryEndObject(), mode);
            empty.ensureEnd();

            // 3. Mismatches leave position and state untouched so skip-omitted / nextField() fallback works.
            for (String compactMissJson : new String[]{
                "{\"c\":\"x\",\"a\":1}",
                "{\"z\":9}",
                "{\"a\":1,\"extra\":2}"
            }) {
                JsonReader fr = stringMode
                    ? JsonReader.of(compactMissJson)
                    : JsonReader.of(utf8(compactMissJson));
                fr.beginObject();
                int first = fr.tryMatchField(keyA);
                if (first > 0) {
                    fr.readInt32();
                }
                assertEquals(JsonSpi.MATCH_MISS, fr.tryMatchField(keyLong), mode + " " + compactMissJson);
                assertEquals(JsonSpi.MATCH_MISS, fr.tryMatchField(keyB), mode + " " + compactMissJson);
                if (!fr.tryEndObject()) {
                    while (fr.nextField()) {
                        fr.skipValue();
                    }
                    fr.endObject();
                }
                fr.ensureEnd();
            }

            for (String exitFallbackJson : new String[]{
                "{ \"a\":1}",
                "{\"a\":1, \"beta\":\"v\"}",
                "{\"\\u0061\":7}"
            }) {
                JsonReader fr = stringMode
                    ? JsonReader.of(exitFallbackJson)
                    : JsonReader.of(utf8(exitFallbackJson));
                fr.beginObject();
                int first = fr.tryMatchField(keyA);
                if (first > 0) {
                    fr.readInt32();
                }
                assertEquals(JsonSpi.MATCH_EXIT, fr.tryMatchField(keyLong), mode + " " + exitFallbackJson);
                assertEquals(JsonSpi.MATCH_EXIT, fr.tryMatchField(keyB), mode + " " + exitFallbackJson);
                if (!fr.tryEndObject()) {
                    while (fr.nextField()) {
                        fr.skipValue();
                    }
                    fr.endObject();
                }
                fr.ensureEnd();
            }

            // 4. Non-ASCII key: both UTF-8 and String modes match directly.
            String nonAsciiKey = "{\"标签\":11}";
            JsonReader nak = stringMode
                ? JsonReader.of(nonAsciiKey)
                : JsonReader.of(utf8(nonAsciiKey));
            nak.beginObject();
            assertEquals(JsonSpi.MATCH_VALUE, nak.tryMatchField(keyUtf8), mode);
            assertEquals(11, nak.readInt32(), mode);
            assertTrue(nak.tryEndObject(), mode);
            nak.ensureEnd();

            // 5. Active @type ignore scope forces MATCH_EXIT so nextField() strips @type.
            String anyJson = "{\"a\":1,\"@type\":\"type.googleapis.com/Demo\"}";
            JsonReader ar = stringMode ? JsonReader.of(anyJson) : JsonReader.of(utf8(anyJson));
            int tok = ar.pushIgnoreAtTypeForNextObject();
            ar.beginObject();
            assertEquals(JsonSpi.MATCH_EXIT, ar.tryMatchField(keyA), mode);
            assertTrue(ar.nextField(), mode);
            assertEquals("a", ar.fieldName(), mode);
            assertEquals(1, ar.readInt32(), mode);
            assertFalse(ar.nextField(), mode);
            ar.endObject();
            ar.popIgnoreAtType(tok);
            ar.ensureEnd();

            // 6. Malformed trailing comma / invalid literal / truncated input after colon.
            JsonReader trailingComma = stringMode
                ? JsonReader.of("{\"a\":1,}")
                : JsonReader.of(utf8("{\"a\":1,}"));
            trailingComma.beginObject();
            assertEquals(JsonSpi.MATCH_VALUE, trailingComma.tryMatchField(keyA), mode);
            assertEquals(1, trailingComma.readInt32(), mode);
            assertEquals(JsonSpi.MATCH_EXIT, trailingComma.tryMatchField(keyB), mode);
            assertFalse(trailingComma.tryEndObject(), mode);
            assertWireFormat(trailingComma::nextField, mode + " trailing comma");

            for (String badLit : new String[]{"{\"a\":nul}", "{\"a\":nullx}", "{\"a\":nan}"}) {
                JsonReader bl = stringMode ? JsonReader.of(badLit) : JsonReader.of(utf8(badLit));
                bl.beginObject();
                assertWireFormat(() -> bl.tryMatchField(keyA), mode + " " + badLit);
            }

            for (String trunc : new String[]{"{\"a\":", "{\"a\":   "}) {
                JsonReader tr = stringMode ? JsonReader.of(trunc) : JsonReader.of(utf8(trunc));
                tr.beginObject();
                assertEquals(JsonSpi.MATCH_VALUE, tr.tryMatchField(keyA), mode + " " + trunc);
                assertWireFormat(tr::readInt32, mode + " " + trunc);
            }

            // Non-whitespace control char after colon is NOT skipped and fails value decode.
            String ctrlAfterColon = "{\"a\":\u0001}";
            JsonReader cr = stringMode
                ? JsonReader.of(ctrlAfterColon)
                : JsonReader.of(utf8(ctrlAfterColon));
            cr.beginObject();
            assertEquals(JsonSpi.MATCH_VALUE, cr.tryMatchField(keyA), mode);
            assertWireFormat(cr::readInt32, mode);

            // Null right before EOF is consumed cleanly and nextField() reports unterminated object.
            JsonReader nullEof = stringMode
                ? JsonReader.of("{\"a\":null")
                : JsonReader.of(utf8("{\"a\":null"));
            nullEof.beginObject();
            assertEquals(JsonSpi.MATCH_NULL, nullEof.tryMatchField(keyA), mode);
            assertFalse(nullEof.tryEndObject(), mode);
            assertWireFormat(nullEof::nextField, mode);

            // 7. Defensive guards: null key -> NPE; malformed SPI keys / invalid states -> MATCH_EXIT / false.
            JsonReader guard = stringMode ? JsonReader.of("{\"a\":1}") : JsonReader.of(utf8("{\"a\":1}"));
            assertThrows(NullPointerException.class, () -> guard.tryMatchField(null), mode);
            assertEquals(JsonSpi.MATCH_EXIT, guard.tryMatchField(keyA), mode + " depth 0");
            assertFalse(guard.tryEndObject(), mode + " depth 0");
            guard.beginObject();
            assertEquals(JsonSpi.MATCH_EXIT, guard.tryMatchField(new byte[0]), mode);
            assertEquals(JsonSpi.MATCH_EXIT, guard.tryMatchField(utf8("\"a")), mode);
            assertEquals(JsonSpi.MATCH_EXIT, guard.tryMatchField(utf8("\"a\"x")), mode);
            assertEquals(JsonSpi.MATCH_EXIT, guard.tryMatchField(utf8("xa\":")), mode);
            assertEquals(JsonSpi.MATCH_EXIT, guard.tryMatchField(utf8("\"ab:")), mode);
            assertEquals(JsonSpi.MATCH_VALUE, guard.tryMatchField(keyA), mode);
            // Now in STATE_OBJECT_VALUE: neither tryMatchField nor tryEndObject mutates state.
            assertEquals(JsonSpi.MATCH_EXIT, guard.tryMatchField(keyB), mode);
            assertFalse(guard.tryEndObject(), mode);
            assertEquals(1, guard.readInt32(), mode);
            assertTrue(guard.tryEndObject(), mode);
            guard.ensureEnd();

            // Inside array: tryMatchField -> MATCH_EXIT, tryEndObject -> false.
            JsonReader arrR = stringMode ? JsonReader.of("[1]") : JsonReader.of(utf8("[1]"));
            arrR.beginArray();
            assertEquals(JsonSpi.MATCH_EXIT, arrR.tryMatchField(keyA), mode);
            assertFalse(arrR.tryEndObject(), mode);
            assertTrue(arrR.nextElement(), mode);
            assertEquals(1, arrR.readInt32(), mode);
            assertFalse(arrR.nextElement(), mode);
            arrR.endArray();
            arrR.ensureEnd();
        }
    }

    @Test
    void tryMatchFieldUtf8AndStrBoundarySymmetry() {
        // 1. Invalid expected keys MUST return MATCH_EXIT even when input bytes match expected verbatim.
        String[][] matchingInvalidPairs = {
            // {jsonInput, invalidExpectedKey}
            {"{\"a\":1}", ""},
            {"{\"\":1}", ""},
            {"{\"a\":1}", "\""},
            {"{\"a\":1}", "\"a"},
            {"{\"\":1}", "\"\""},
            {"{a:1}", "a:"},
            // Missing colon, exact byte prefix match
            {"{\"a\":1}", "\"a\""},
            {"{\"foo\":1}", "\"foo\""},
            {"{\"foo\" :1}", "\"foo\" "},
            {"{\"\"x:1}", "\"\"x"},
            // Missing opening quote, exact byte prefix match
            {"{a\":1}", "a\":"},
            {"{foo\":1}", "foo\":"},
            {"{:\":1}", ":\":"},
            // Missing closing quote before colon, exact byte prefix match
            {"{\"ab:1}", "\"ab:"},
            {"{\"foo:\":1}", "\"foo:"},
            // Missing both quotes, exact byte prefix match
            {"{foo:1}", "foo:"},
            {"{abc:1}", "abc"},
        };
        for (boolean stringMode : new boolean[]{false, true}) {
            String mode = stringMode ? "string" : "utf8";
            for (String[] pair : matchingInvalidPairs) {
                String json = pair[0];
                String badStr = pair[1];
                byte[] badBytes = utf8(badStr);
                String label = mode + " json=" + json + " bad=" + badStr;

                JsonReader r1 = stringMode ? JsonReader.of(json) : JsonReader.of(utf8(json));
                r1.beginObject();
                assertEquals(JsonSpi.MATCH_EXIT, r1.tryMatchField(badBytes), label + " single-arg");
                assertEquals(1, r1.pos, label + " single-arg pos");
                assertEquals(JsonReader.STATE_OBJECT_START, r1.state, label + " single-arg state");
                assertEquals(JsonSpi.MATCH_EXIT, r1.tryMatchField(badBytes, badStr), label + " dual-arg");
                assertEquals(1, r1.pos, label + " dual-arg pos");
                assertEquals(JsonReader.STATE_OBJECT_START, r1.state, label + " dual-arg state");
            }

            // Invalid expected keys after comma (STATE_OBJECT_AFTER_VALUE) with exact prefix match leave state intact.
            String afterCommaJson = "{\"a\":1,\"foo\":2}";
            JsonReader ac = stringMode ? JsonReader.of(afterCommaJson) : JsonReader.of(utf8(afterCommaJson));
            ac.beginObject();
            assertEquals(JsonSpi.MATCH_VALUE, ac.tryMatchField(utf8("\"a\":"), "\"a\":"), mode);
            assertEquals(1, ac.readInt32(), mode);
            for (String badStr : new String[]{"", "\"", "\"f", "\"fo", "\"foo", "\"foo\"", "foo\":", "\"foo:"}) {
                byte[] badBytes = utf8(badStr);
                assertEquals(JsonSpi.MATCH_EXIT, ac.tryMatchField(badBytes), mode + " after-comma single " + badStr);
                assertEquals(JsonSpi.MATCH_EXIT, ac.tryMatchField(badBytes, badStr), mode + " after-comma dual " + badStr);
            }
            assertEquals(JsonSpi.MATCH_VALUE, ac.tryMatchField(utf8("\"foo\":"), "\"foo\":"), mode);
            assertEquals(2, ac.readInt32(), mode);
            assertTrue(ac.tryEndObject(), mode);
            ac.ensureEnd();

            // 2. Shortest valid key ("":) at object start, after comma, with null, with colon spacing, and on miss.
            byte[] keyEmpty = utf8("\"\":");
            String emptyKeyJson = "{\"\":1,\"\":null,\"\": 42}";
            JsonReader ek = stringMode ? JsonReader.of(emptyKeyJson) : JsonReader.of(utf8(emptyKeyJson));
            ek.beginObject();
            assertEquals(JsonSpi.MATCH_MISS, ek.tryMatchField(utf8("\"a\":"), "\"a\":"), mode);
            assertEquals(JsonSpi.MATCH_VALUE, ek.tryMatchField(keyEmpty, "\"\":"), mode);
            assertEquals(1, ek.readInt32(), mode);
            assertEquals(JsonSpi.MATCH_NULL, ek.tryMatchField(keyEmpty), mode);
            assertEquals(JsonSpi.MATCH_VALUE, ek.tryMatchField(keyEmpty, "\"\":"), mode);
            assertEquals(42, ek.readInt32(), mode);
            assertTrue(ek.tryEndObject(), mode);
            ek.ensureEnd();

            String spacedEmptyKey = "{\"\" :9}";
            JsonReader sek = stringMode ? JsonReader.of(spacedEmptyKey) : JsonReader.of(utf8(spacedEmptyKey));
            sek.beginObject();
            assertEquals(JsonSpi.MATCH_EXIT, sek.tryMatchField(keyEmpty, "\"\":"), mode);
            assertTrue(sek.nextField(), mode);
            assertEquals("", sek.fieldName(), mode);
            assertEquals(9, sek.readInt32(), mode);
            assertFalse(sek.nextField(), mode);
            sek.endObject();
            sek.ensureEnd();

            // 3. In-order hits + first/middle/last/prefix/longer byte mismatches (both start and after-comma).
            String seqJson = "{\"abcdef\":10,\"alphaBetaGammaDelta\":20,\"z\":30}";
            JsonReader seq = stringMode ? JsonReader.of(seqJson) : JsonReader.of(utf8(seqJson));
            seq.beginObject();
            for (String miss : new String[]{
                "\"xbcdef\":",   // first interior byte mismatch
                "\"abxdef\":",   // middle byte mismatch
                "\"abcxef\":",   // middle byte mismatch
                "\"abcdex\":",   // last interior byte mismatch
                "\"abc\":",      // shorter prefix mismatch
                "\"abcdefg\":"   // longer extension mismatch
            }) {
                assertEquals(JsonSpi.MATCH_MISS, seq.tryMatchField(utf8(miss)), mode + " start miss " + miss);
                assertEquals(JsonSpi.MATCH_MISS, seq.tryMatchField(utf8(miss), miss), mode + " start dual miss " + miss);
            }
            assertEquals(JsonSpi.MATCH_VALUE, seq.tryMatchField(utf8("\"abcdef\":"), "\"abcdef\":"), mode);
            assertEquals(10, seq.readInt32(), mode);

            for (String miss : new String[]{
                "\"XlphaBetaGammaDelta\":",
                "\"alphaBetaXammaDelta\":",
                "\"alphaBetaGammaDeltX\":",
                "\"alphaBeta\":"
            }) {
                assertEquals(JsonSpi.MATCH_MISS, seq.tryMatchField(utf8(miss), miss), mode + " comma miss " + miss);
            }
            assertEquals(JsonSpi.MATCH_VALUE,
                seq.tryMatchField(utf8("\"alphaBetaGammaDelta\":"), "\"alphaBetaGammaDelta\":"), mode);
            assertEquals(20, seq.readInt32(), mode);
            assertEquals(JsonSpi.MATCH_VALUE, seq.tryMatchField(utf8("\"z\":"), "\"z\":"), mode);
            assertEquals(30, seq.readInt32(), mode);
            assertTrue(seq.tryEndObject(), mode);
            seq.ensureEnd();

            // 4. Escaped field names: leading escape exits unless expected also starts with '\\'; interior escapes match/miss symmetrically.
            String leadingEsc = "{\"\\u0061bc\":1}";
            JsonReader le = stringMode ? JsonReader.of(leadingEsc) : JsonReader.of(utf8(leadingEsc));
            le.beginObject();
            assertEquals(JsonSpi.MATCH_EXIT, le.tryMatchField(utf8("\"abc\":"), "\"abc\":"), mode);
            assertTrue(le.nextField(), mode);
            assertEquals("abc", le.fieldName(), mode);
            assertEquals(1, le.readInt32(), mode);
            le.endObject();
            le.ensureEnd();

            String slashKeys = "{\"\\\\a\":1,\"a\\\"b\":2,\"a\\\\b\":3}";
            JsonReader sk = stringMode ? JsonReader.of(slashKeys) : JsonReader.of(utf8(slashKeys));
            sk.beginObject();
            // Both input and expected start with '\\': mismatch is MATCH_MISS, exact match is MATCH_VALUE.
            assertEquals(JsonSpi.MATCH_MISS, sk.tryMatchField(utf8("\"\\\\b\":"), "\"\\\\b\":"), mode);
            assertEquals(JsonSpi.MATCH_VALUE, sk.tryMatchField(utf8("\"\\\\a\":"), "\"\\\\a\":"), mode);
            assertEquals(1, sk.readInt32(), mode);
            assertEquals(JsonSpi.MATCH_MISS, sk.tryMatchField(utf8("\"a\\\"c\":"), "\"a\\\"c\":"), mode);
            assertEquals(JsonSpi.MATCH_VALUE, sk.tryMatchField(utf8("\"a\\\"b\":"), "\"a\\\"b\":"), mode);
            assertEquals(2, sk.readInt32(), mode);
            assertEquals(JsonSpi.MATCH_VALUE, sk.tryMatchField(utf8("\"a\\\\b\":"), "\"a\\\\b\":"), mode);
            assertEquals(3, sk.readInt32(), mode);
            assertTrue(sk.tryEndObject(), mode);
            sk.ensureEnd();

            // 5. Whitespace before key, before colon, before comma, after comma, and after colon.
            for (String wsExit : new String[]{
                "{ \"a\":1}", "{\t\"a\":1}", "{\n\"a\":1}", "{\r\"a\":1}",
                "{\"a\" :1}", "{\"a\"\t:1}", "{\"a\"\n:1}", "{\"a\"\r:1}"
            }) {
                JsonReader wr = stringMode ? JsonReader.of(wsExit) : JsonReader.of(utf8(wsExit));
                wr.beginObject();
                assertEquals(JsonSpi.MATCH_EXIT, wr.tryMatchField(utf8("\"a\":"), "\"a\":"), mode + " " + wsExit);
                assertTrue(wr.nextField(), mode + " " + wsExit);
                assertEquals("a", wr.fieldName(), mode + " " + wsExit);
                assertEquals(1, wr.readInt32(), mode + " " + wsExit);
                wr.endObject();
                wr.ensureEnd();
            }

            for (String wsAroundComma : new String[]{
                "{\"a\":1 ,\"b\":2}",
                "{\"a\":1, \"b\":2}",
                "{\"a\":1,\t\"b\":2}",
                "{\"a\":1,\n\"b\":2}"
            }) {
                JsonReader wacComma = stringMode ? JsonReader.of(wsAroundComma) : JsonReader.of(utf8(wsAroundComma));
                wacComma.beginObject();
                assertEquals(JsonSpi.MATCH_VALUE, wacComma.tryMatchField(utf8("\"a\":"), "\"a\":"), mode + " " + wsAroundComma);
                assertEquals(1, wacComma.readInt32(), mode + " " + wsAroundComma);
                int posBeforeExit = wacComma.pos;
                assertEquals(JsonSpi.MATCH_EXIT, wacComma.tryMatchField(utf8("\"b\":"), "\"b\":"), mode + " " + wsAroundComma);
                assertEquals(posBeforeExit, wacComma.pos, mode + " pos unchanged " + wsAroundComma);
                assertEquals(JsonReader.STATE_OBJECT_AFTER_VALUE, wacComma.state, mode + " state unchanged " + wsAroundComma);
                assertTrue(wacComma.nextField(), mode + " " + wsAroundComma);
                assertEquals("b", wacComma.fieldName(), mode + " " + wsAroundComma);
                assertEquals(2, wacComma.readInt32(), mode + " " + wsAroundComma);
                wacComma.endObject();
                wacComma.ensureEnd();
            }

            String wsAfterColon = "{\"a\":\t\r\n 5,\"b\": \n null}";
            JsonReader wac = stringMode ? JsonReader.of(wsAfterColon) : JsonReader.of(utf8(wsAfterColon));
            wac.beginObject();
            assertEquals(JsonSpi.MATCH_VALUE, wac.tryMatchField(utf8("\"a\":"), "\"a\":"), mode);
            assertEquals(5, wac.readInt32(), mode);
            assertEquals(JsonSpi.MATCH_NULL, wac.tryMatchField(utf8("\"b\":"), "\"b\":"), mode);
            assertTrue(wac.tryEndObject(), mode);
            wac.ensureEnd();

            // 6. Truncated inputs and insufficient remaining length (rem = 0, 1, 2, 3, < key.length).
            for (String truncExit : new String[]{"{", "{\"", "{\"a", "{\"\"", "{\"b\":1,"}) {
                JsonReader tr = stringMode ? JsonReader.of(truncExit) : JsonReader.of(utf8(truncExit));
                tr.beginObject();
                if (truncExit.startsWith("{\"b\"")) {
                    assertEquals(JsonSpi.MATCH_VALUE, tr.tryMatchField(utf8("\"b\":"), "\"b\":"), mode);
                    assertEquals(1, tr.readInt32(), mode);
                }
                assertEquals(JsonSpi.MATCH_EXIT, tr.tryMatchField(keyEmpty, "\"\":"), mode + " trunc=" + truncExit);
                assertEquals(JsonSpi.MATCH_EXIT, tr.tryMatchField(utf8("\"a\":"), "\"a\":"), mode + " trunc=" + truncExit);
            }
            // rem == 3 ("\"\" ") exits on len==3 keyEmpty (whitespace at len-1), misses on longer key "\"a\":" (len 4 > rem 3).
            JsonReader truncSpacedEmpty = stringMode ? JsonReader.of("{\"\" ") : JsonReader.of(utf8("{\"\" "));
            truncSpacedEmpty.beginObject();
            assertEquals(JsonSpi.MATCH_EXIT, truncSpacedEmpty.tryMatchField(keyEmpty, "\"\":"), mode);
            assertEquals(JsonSpi.MATCH_MISS, truncSpacedEmpty.tryMatchField(utf8("\"a\":"), "\"a\":"), mode);

            // rem == 3 ("\"a\"") with valid key "\"a\":" (len 4 > rem 3) -> MATCH_MISS in both modes.
            JsonReader truncMiss = stringMode ? JsonReader.of("{\"a\"") : JsonReader.of(utf8("{\"a\""));
            truncMiss.beginObject();
            assertEquals(JsonSpi.MATCH_MISS, truncMiss.tryMatchField(utf8("\"a\":"), "\"a\":"), mode);

            // 7. Multi-byte UTF-8 keys (2-byte Latin-1, 3-byte CJK, 4-byte emoji) and high-byte mismatches.
            String multiByteJson = "{\"café\":1,\"姓名\":2,\"🚀\":null,\"end\":3}";
            JsonReader mb = stringMode ? JsonReader.of(multiByteJson) : JsonReader.of(utf8(multiByteJson));
            mb.beginObject();
            // 2-byte UTF-8: café (C3 A9) vs cafè (C3 A8) - differs only in trailing high byte.
            assertEquals(JsonSpi.MATCH_MISS, mb.tryMatchField(utf8("\"cafè\":"), "\"cafè\":"), mode);
            assertEquals(JsonSpi.MATCH_VALUE, mb.tryMatchField(utf8("\"café\":"), "\"café\":"), mode);
            assertEquals(1, mb.readInt32(), mode);
            // 3-byte UTF-8: 姓名 (E5 A7 93 E5 90 8D) vs 妹名 (first char high-byte diff) & 姓吉 (last byte 8D vs 89).
            assertEquals(JsonSpi.MATCH_MISS, mb.tryMatchField(utf8("\"妹名\":"), "\"妹名\":"), mode);
            assertEquals(JsonSpi.MATCH_MISS, mb.tryMatchField(utf8("\"姓吉\":"), "\"姓吉\":"), mode);
            assertEquals(JsonSpi.MATCH_VALUE, mb.tryMatchField(utf8("\"姓名\":"), "\"姓名\":"), mode);
            assertEquals(2, mb.readInt32(), mode);
            // 4-byte UTF-8: 🚀 (F0 9F 9A 80) vs 🚁 (F0 9F 9A 81) - differs only in 4th byte.
            assertEquals(JsonSpi.MATCH_MISS, mb.tryMatchField(utf8("\"🚁\":"), "\"🚁\":"), mode);
            assertEquals(JsonSpi.MATCH_NULL, mb.tryMatchField(utf8("\"🚀\":"), "\"🚀\":"), mode);
            assertEquals(JsonSpi.MATCH_VALUE, mb.tryMatchField(utf8("\"end\":"), "\"end\":"), mode);
            assertEquals(3, mb.readInt32(), mode);
            assertTrue(mb.tryEndObject(), mode);
            mb.ensureEnd();

            // Multi-byte UTF-8 key with space before colon -> MATCH_EXIT and clean fallback.
            String spacedEmoji = "{\"🚀\" :7}";
            JsonReader se = stringMode ? JsonReader.of(spacedEmoji) : JsonReader.of(utf8(spacedEmoji));
            se.beginObject();
            assertEquals(JsonSpi.MATCH_EXIT, se.tryMatchField(utf8("\"🚀\":"), "\"🚀\":"), mode);
            assertTrue(se.nextField(), mode);
            assertEquals("🚀", se.fieldName(), mode);
            assertEquals(7, se.readInt32(), mode);
            se.endObject();
            se.ensureEnd();
        }

        // 8. UTF-8 non-zero offset slice must strictly respect limit and never read trailing backing-array bytes.
        byte[] backed = utf8("PAD{\"alpha\":1,\"姓名\":2}TRAIL");
        int start = 3;
        int fullLen = backed.length - start - 5;
        JsonReader sliced = JsonReader.of(backed, start, fullLen);
        sliced.beginObject();
        assertEquals(JsonSpi.MATCH_EXIT, sliced.tryMatchField(utf8("\"alpha\"")), "sliced invalid key matching bytes");
        assertEquals(JsonSpi.MATCH_MISS, sliced.tryMatchField(utf8("\"alphb\":")), "sliced last-byte miss");
        assertEquals(JsonSpi.MATCH_VALUE, sliced.tryMatchField(utf8("\"alpha\":")), "sliced hit 1");
        assertEquals(1, sliced.readInt32());
        assertEquals(JsonSpi.MATCH_MISS, sliced.tryMatchField(utf8("\"姓吉\":")), "sliced UTF-8 high-byte miss");
        assertEquals(JsonSpi.MATCH_VALUE, sliced.tryMatchField(utf8("\"姓名\":")), "sliced hit 2");
        assertEquals(2, sliced.readInt32());
        assertTrue(sliced.tryEndObject());
        sliced.ensureEnd();

        // Backing array contains ':' right after slice limit (offset+len): must NOT match past limit!
        byte[] full = utf8("{\"alpha\":1}");
        JsonReader cutBeforeColon = JsonReader.of(full, 0, 8); // "{\"alpha\""
        cutBeforeColon.beginObject();
        assertEquals(JsonSpi.MATCH_MISS, cutBeforeColon.tryMatchField(utf8("\"alpha\":")));

        JsonReader cutRemTwo = JsonReader.of(full, 0, 3); // "{\"a"
        cutRemTwo.beginObject();
        assertEquals(JsonSpi.MATCH_EXIT, cutRemTwo.tryMatchField(utf8("\"alpha\":")));
    }

    @Test
    void tryReadStringSliceAndFieldNameAsciiParityBothModes() {
        byte[] quotedOk = utf8("\"METRIC_STATE_OK\"");
        byte[] quotedEmpty = utf8("\"\"");
        byte[] quotedUtf8 = utf8("\"标签🚀\"");

        for (boolean stringMode : new boolean[]{false, true}) {
            String mode = stringMode ? "string" : "utf8";

            // 1. ASCII, empty, escaped, non-ASCII UTF-8/emoji, and non-string tokens.
            String arr = "[\"METRIC_STATE_OK\",\"\",\"METRIC_STATE_\\u004FK\",\"标签🚀\",123,true,null]";
            JsonReader r = stringMode ? JsonReader.of(arr) : JsonReader.of(utf8(arr));
            assertThrows(IllegalStateException.class, r::stringSliceHash, mode);
            assertThrows(IllegalStateException.class, r::stringSlice, mode);
            assertThrows(IllegalStateException.class, () -> r.stringSliceEqualsQuoted(quotedOk), mode);

            r.beginArray();

            assertTrue(r.nextElement(), mode);
            assertTrue(r.tryReadStringSlice(), mode);
            assertEquals(JsonSpi.hashFieldName("METRIC_STATE_OK"), r.stringSliceHash(), mode);
            assertTrue(r.stringSliceEqualsQuoted(quotedOk), mode);
            assertFalse(r.stringSliceEqualsQuoted(quotedEmpty), mode);
            assertFalse(r.stringSliceEqualsQuoted(quotedUtf8), mode);
            assertFalse(r.stringSliceEqualsQuoted(new byte[1]), mode);
            assertThrows(NullPointerException.class, () -> r.stringSliceEqualsQuoted(null), mode);
            assertEquals("METRIC_STATE_OK", r.stringSlice(), mode);

            assertTrue(r.nextElement(), mode);
            assertTrue(r.tryReadStringSlice(), mode);
            assertEquals(JsonSpi.hashFieldName(""), r.stringSliceHash(), mode);
            assertTrue(r.stringSliceEqualsQuoted(quotedEmpty), mode);
            assertEquals("", r.stringSlice(), mode);

            assertTrue(r.nextElement(), mode);
            assertTrue(r.tryReadStringSlice(), mode);
            assertEquals(JsonSpi.hashFieldName("METRIC_STATE_OK"), r.stringSliceHash(), mode);
            assertTrue(r.stringSliceEqualsQuoted(quotedOk), mode);
            assertEquals("METRIC_STATE_OK", r.stringSlice(), mode);

            assertTrue(r.nextElement(), mode);
            assertTrue(r.tryReadStringSlice(), mode);
            assertEquals(JsonSpi.hashFieldName("标签🚀"), r.stringSliceHash(), mode);
            assertTrue(r.stringSliceEqualsQuoted(quotedUtf8), mode);
            assertEquals("标签🚀", r.stringSlice(), mode);

            // Non-string tokens return false and clear active slice state.
            assertTrue(r.nextElement(), mode);
            assertFalse(r.tryReadStringSlice(), mode);
            assertThrows(IllegalStateException.class, r::stringSliceHash, mode);
            assertEquals(123, r.readInt32(), mode);

            assertTrue(r.nextElement(), mode);
            assertFalse(r.tryReadStringSlice(), mode);
            assertTrue(r.readBool(), mode);

            assertTrue(r.nextElement(), mode);
            assertFalse(r.tryReadStringSlice(), mode);
            assertTrue(r.tryConsumeNull(), mode);

            assertFalse(r.nextElement(), mode);
            r.endArray();
            r.ensureEnd();

            // 2. rewindTo invalidates active slice.
            JsonReader rr = stringMode ? JsonReader.of("\"OK\"") : JsonReader.of(utf8("\"OK\""));
            JsonSpi.Mark mark = rr.mark();
            assertTrue(rr.tryReadStringSlice(), mode);
            assertEquals("OK", rr.stringSlice(), mode);
            rr.rewindTo(mark);
            assertThrows(IllegalStateException.class, rr::stringSlice, mode);
            assertEquals("OK", rr.readString(), mode);
            rr.ensureEnd();

            // 3. Invalid string tokens fail with WIRE_FORMAT.
            for (String bad : new String[]{"\"unterminated", "\"a\u0000b\"", "\"\\x\"", "\"\\uD800\""}) {
                JsonReader br = stringMode ? JsonReader.of(bad) : JsonReader.of(utf8(bad));
                assertWireFormat(br::tryReadStringSlice, mode + " " + bad);
            }

            // 4. ASCII vs non-ASCII vs escaped object fieldName() decoding parity.
            String obj = "{\"ascii\":1,\"标签\":2,\"esc\\u0041\":3,\"emoji🚀\":4}";
            JsonReader fr = stringMode ? JsonReader.of(obj) : JsonReader.of(utf8(obj));
            fr.beginObject();
            assertTrue(fr.nextField(), mode);
            assertEquals("ascii", fr.fieldName(), mode);
            assertEquals(1, fr.readInt32(), mode);
            assertTrue(fr.nextField(), mode);
            assertEquals("标签", fr.fieldName(), mode);
            assertEquals(2, fr.readInt32(), mode);
            assertTrue(fr.nextField(), mode);
            assertEquals("escA", fr.fieldName(), mode);
            assertEquals(3, fr.readInt32(), mode);
            assertTrue(fr.nextField(), mode);
            assertEquals("emoji🚀", fr.fieldName(), mode);
            assertEquals(4, fr.readInt32(), mode);
            assertFalse(fr.nextField(), mode);
            fr.endObject();
            fr.ensureEnd();
        }

        // Unpaired raw UTF-16 surrogate in String mode and invalid UTF-8 bytes in UTF-8 mode.
        assertWireFormat(() -> JsonReader.of("\"" + '\uD800' + "\"").tryReadStringSlice());
        assertWireFormat(() -> JsonReader.of(new byte[]{'"', (byte) 0xFF, '"'}).tryReadStringSlice());

        // 5. Slice lifecycle symmetry: every advancing op & failed tryReadStringSlice clears hasActiveSlice,
        // including String-mode copyAsciiSliceToScratch reuse after escaped/non-ASCII slice.
        byte[] keyA = utf8("\"a\":");
        byte[] keyB = utf8("\"b\":");
        for (boolean stringMode : new boolean[]{false, true}) {
            String mode = stringMode ? "string" : "utf8";

            // nextElement + copyAsciiSliceToScratch reuse after escaped string slice.
            String arrReuse = "[\"\\u0041\",1000000000,\"\\u0042\"]";
            JsonReader ar = stringMode ? JsonReader.of(arrReuse) : JsonReader.of(utf8(arrReuse));
            ar.beginArray();
            assertTrue(ar.nextElement(), mode);
            assertTrue(ar.tryReadStringSlice(), mode);
            assertEquals("A", ar.stringSlice(), mode);
            assertTrue(ar.nextElement(), mode);
            assertThrows(IllegalStateException.class, ar::stringSlice, mode + " after nextElement");
            assertThrows(IllegalStateException.class, ar::stringSliceHash, mode + " after nextElement");
            assertEquals(1_000_000_000, ar.readInt32(), mode);
            assertTrue(ar.nextElement(), mode);
            assertTrue(ar.tryReadStringSlice(), mode);
            assertEquals("B", ar.stringSlice(), mode);
            assertFalse(ar.nextElement(), mode);
            assertThrows(IllegalStateException.class, ar::stringSlice, mode + " after nextElement false");
            ar.endArray();
            ar.ensureEnd();

            // endArray invalidates active slice when called directly after last element.
            String singleArr = "[\"X\"]";
            JsonReader ea = stringMode ? JsonReader.of(singleArr) : JsonReader.of(utf8(singleArr));
            ea.beginArray();
            assertTrue(ea.nextElement(), mode);
            assertTrue(ea.tryReadStringSlice(), mode);
            assertEquals("X", ea.stringSlice(), mode);
            ea.endArray();
            assertThrows(IllegalStateException.class, ea::stringSlice, mode + " after endArray");
            ea.ensureEnd();

            // tryMatchField (on match) and tryEndObject (on true) invalidate active slice;
            // mismatch (-1) leaves active slice intact.
            String objSpec = "{\"a\":\"V1\",\"b\":\"V2\"}";
            JsonReader os = stringMode ? JsonReader.of(objSpec) : JsonReader.of(utf8(objSpec));
            os.beginObject();
            assertEquals(1, os.tryMatchField(keyA), mode);
            assertTrue(os.tryReadStringSlice(), mode);
            assertEquals("V1", os.stringSlice(), mode);
            assertEquals(-1, os.tryMatchField(utf8("\"nope\":")), mode);
            assertEquals("V1", os.stringSlice(), mode + " untouched on tryMatchField mismatch");
            assertEquals(1, os.tryMatchField(keyB), mode);
            assertThrows(IllegalStateException.class, os::stringSlice, mode + " after tryMatchField match");
            assertTrue(os.tryReadStringSlice(), mode);
            assertEquals("V2", os.stringSlice(), mode);
            assertTrue(os.tryEndObject(), mode);
            assertThrows(IllegalStateException.class, os::stringSlice, mode + " after tryEndObject");
            os.ensureEnd();

            // nextField (true and false) and endObject invalidate active slice.
            String objLoop = "{\"a\":\"V1\",\"b\":\"V2\"}";
            JsonReader ol = stringMode ? JsonReader.of(objLoop) : JsonReader.of(utf8(objLoop));
            ol.beginObject();
            assertTrue(ol.nextField(), mode);
            assertTrue(ol.tryReadStringSlice(), mode);
            assertEquals("V1", ol.stringSlice(), mode);
            assertTrue(ol.nextField(), mode);
            assertThrows(IllegalStateException.class, ol::stringSlice, mode + " after nextField true");
            assertTrue(ol.tryReadStringSlice(), mode);
            assertEquals("V2", ol.stringSlice(), mode);
            assertFalse(ol.nextField(), mode);
            assertThrows(IllegalStateException.class, ol::stringSlice, mode + " after nextField false");
            ol.endObject();
            ol.ensureEnd();

            String objDirectEnd = "{\"a\":\"V1\"}";
            JsonReader ode = stringMode ? JsonReader.of(objDirectEnd) : JsonReader.of(utf8(objDirectEnd));
            ode.beginObject();
            assertTrue(ode.nextField(), mode);
            assertTrue(ode.tryReadStringSlice(), mode);
            assertEquals("V1", ode.stringSlice(), mode);
            ode.endObject();
            assertThrows(IllegalStateException.class, ode::stringSlice, mode + " after endObject");
            ode.ensureEnd();

            // ensureEnd invalidates root active slice.
            JsonReader rootSlice = stringMode ? JsonReader.of("\"ROOT\"") : JsonReader.of(utf8("\"ROOT\""));
            assertTrue(rootSlice.tryReadStringSlice(), mode);
            assertEquals("ROOT", rootSlice.stringSlice(), mode);
            rootSlice.ensureEnd();
            assertThrows(IllegalStateException.class, rootSlice::stringSlice, mode + " after ensureEnd");

            // Failed tryReadStringSlice clears any prior active slice before throwing.
            String badSecond = "[\"GOOD\",\"unterminated";
            JsonReader bs = stringMode ? JsonReader.of(badSecond) : JsonReader.of(utf8(badSecond));
            bs.beginArray();
            assertTrue(bs.nextElement(), mode);
            assertTrue(bs.tryReadStringSlice(), mode);
            assertEquals("GOOD", bs.stringSlice(), mode);
            assertTrue(bs.nextElement(), mode);
            assertWireFormat(bs::tryReadStringSlice, mode + " malformed second element");
            assertThrows(IllegalStateException.class, bs::stringSlice, mode + " after failed tryReadStringSlice");
        }
    }

    // ---- 11. Cached byte state, depth 16/17/18 boundaries, Any slowMask, and float/double edge cases ----

    @Test
    void rootScalarSecondReadThrowsExactRootConsumedMessage() {
        for (boolean stringMode : new boolean[]{false, true}) {
            String mode = stringMode ? "String" : "UTF-8";

            JsonReader rInt = stringMode ? JsonReader.of("42") : JsonReader.of(utf8("42"));
            assertEquals(42, rInt.readInt32(), mode);
            assertEquals("root JSON value already consumed",
                assertThrows(IllegalStateException.class, rInt::readInt32, mode).getMessage());
            assertEquals("root JSON value already consumed",
                assertThrows(IllegalStateException.class, rInt::beginObject, mode).getMessage());
            assertEquals("root JSON value already consumed",
                assertThrows(IllegalStateException.class, rInt::tryConsumeNull, mode).getMessage());

            JsonReader rUInt = stringMode ? JsonReader.of("7") : JsonReader.of(utf8("7"));
            assertEquals(7, rUInt.readUInt32(), mode);
            assertEquals("root JSON value already consumed",
                assertThrows(IllegalStateException.class, rUInt::readUInt32, mode).getMessage());

            JsonReader rLong = stringMode ? JsonReader.of("123456789012") : JsonReader.of(utf8("123456789012"));
            assertEquals(123456789012L, rLong.readInt64(), mode);
            assertEquals("root JSON value already consumed",
                assertThrows(IllegalStateException.class, rLong::readInt64, mode).getMessage());

            JsonReader rULong = stringMode ? JsonReader.of("99") : JsonReader.of(utf8("99"));
            assertEquals(99L, rULong.readUInt64(), mode);
            assertEquals("root JSON value already consumed",
                assertThrows(IllegalStateException.class, rULong::readUInt64, mode).getMessage());

            JsonReader rFloat = stringMode ? JsonReader.of("1.5") : JsonReader.of(utf8("1.5"));
            assertEquals(1.5f, rFloat.readFloat(), mode);
            assertEquals("root JSON value already consumed",
                assertThrows(IllegalStateException.class, rFloat::readFloat, mode).getMessage());

            JsonReader rDouble = stringMode ? JsonReader.of("2.5") : JsonReader.of(utf8("2.5"));
            assertEquals(2.5d, rDouble.readDouble(), mode);
            assertEquals("root JSON value already consumed",
                assertThrows(IllegalStateException.class, rDouble::readDouble, mode).getMessage());

            JsonReader rBool = stringMode ? JsonReader.of("true") : JsonReader.of(utf8("true"));
            assertTrue(rBool.readBool(), mode);
            assertEquals("root JSON value already consumed",
                assertThrows(IllegalStateException.class, rBool::readBool, mode).getMessage());

            JsonReader rStr = stringMode ? JsonReader.of("\"ok\"") : JsonReader.of(utf8("\"ok\""));
            assertEquals("ok", rStr.readString(), mode);
            assertEquals("root JSON value already consumed",
                assertThrows(IllegalStateException.class, rStr::readString, mode).getMessage());

            JsonReader rNull = stringMode ? JsonReader.of("null") : JsonReader.of(utf8("null"));
            assertTrue(rNull.tryConsumeNull(), mode);
            assertEquals("root JSON value already consumed",
                assertThrows(IllegalStateException.class, rNull::skipValue, mode).getMessage());

            JsonReader rObj = stringMode ? JsonReader.of("{}") : JsonReader.of(utf8("{}"));
            rObj.beginObject();
            rObj.endObject();
            assertEquals("root JSON value already consumed",
                assertThrows(IllegalStateException.class, rObj::beginObject, mode).getMessage());
            assertEquals("root JSON value already consumed",
                assertThrows(IllegalStateException.class, rObj::readInt32, mode).getMessage());

            // Root scalar consumed while SLOW_FLAG (ignoreAtTypeSize > 0) is active must also transition to ROOT_AFTER.
            JsonReader rSlow = stringMode ? JsonReader.of("10") : JsonReader.of(utf8("10"));
            int tok = rSlow.pushIgnoreAtTypeForNextObject();
            try {
                assertEquals(10, rSlow.readInt32(), mode);
                assertEquals("root JSON value already consumed",
                    assertThrows(IllegalStateException.class, rSlow::readInt32, mode).getMessage());
                assertEquals("root JSON value already consumed",
                    assertThrows(IllegalStateException.class, rSlow::beginObject, mode).getMessage());
            } finally {
                rSlow.popIgnoreAtType(tok);
            }
            assertEquals("root JSON value already consumed",
                assertThrows(IllegalStateException.class, rSlow::readInt32, mode).getMessage());
        }
    }

    @Test
    void endObjectAndEndArrayAtDepthZeroThrowExactMessage() {
        for (boolean stringMode : new boolean[]{false, true}) {
            String mode = stringMode ? "String" : "UTF-8";

            // Initial root (depth == 0, STATE_ROOT_BEFORE)
            JsonReader r0 = stringMode ? JsonReader.of("{}") : JsonReader.of(utf8("{}"));
            assertEquals("not inside a JSON object",
                assertThrows(IllegalStateException.class, r0::endObject, mode + " before obj").getMessage());
            assertEquals("not inside a JSON array",
                assertThrows(IllegalStateException.class, r0::endArray, mode + " before arr").getMessage());
            assertEquals("not inside a JSON object",
                assertThrows(IllegalStateException.class, r0::nextField, mode + " before field").getMessage());
            assertEquals("not inside a JSON array",
                assertThrows(IllegalStateException.class, r0::nextElement, mode + " before elem").getMessage());
            assertFalse(r0.tryEndObject(), mode + " tryEndObject at root before");

            // After closing root object (depth == 0, STATE_ROOT_AFTER)
            r0.beginObject();
            assertFalse(r0.nextField(), mode);
            r0.endObject();
            assertEquals("not inside a JSON object",
                assertThrows(IllegalStateException.class, r0::endObject, mode + " after obj").getMessage());
            assertEquals("not inside a JSON array",
                assertThrows(IllegalStateException.class, r0::endArray, mode + " after obj->arr").getMessage());
            assertFalse(r0.tryEndObject(), mode + " tryEndObject at root after");

            // After closing root array (depth == 0, STATE_ROOT_AFTER)
            JsonReader rArr = stringMode ? JsonReader.of("[]") : JsonReader.of(utf8("[]"));
            rArr.beginArray();
            assertFalse(rArr.nextElement(), mode);
            rArr.endArray();
            assertEquals("not inside a JSON object",
                assertThrows(IllegalStateException.class, rArr::endObject, mode + " after arr->obj").getMessage());
            assertEquals("not inside a JSON array",
                assertThrows(IllegalStateException.class, rArr::endArray, mode + " after arr").getMessage());
        }
    }

    @Test
    void depth16To18PushPopAndMaxDepth17And18Boundaries() {
        for (boolean stringMode : new boolean[]{false, true}) {
            String mode = stringMode ? "String" : "UTF-8";

            // Push/pop across stateBits (depth 1..16), exact stateBits cap (depth 17), and overflowStack (depth 18).
            // Each level carries a trailing sibling so parent state restoration is directly exercised on pop.
            JsonOptions deepOpts = JsonOptions.builder().limits(64 * 1024, 32).build();
            for (int targetDepth : new int[]{16, 17, 18}) {
                StringBuilder objSb = new StringBuilder();
                for (int d = 1; d < targetDepth; d++) {
                    objSb.append("{\"n\":");
                }
                objSb.append("{\"leaf\":7}");
                for (int d = targetDepth - 1; d >= 1; d--) {
                    objSb.append(",\"t\":").append(d).append('}');
                }
                String objJson = objSb.toString();

                // Verify both endObject() and tryEndObject() across depth 16/17/18.
                for (boolean useTryEnd : new boolean[]{false, true}) {
                    JsonReader ro = stringMode
                        ? JsonReader.of(objJson, deepOpts)
                        : JsonReader.of(utf8(objJson), deepOpts);
                    for (int d = 1; d < targetDepth; d++) {
                        ro.beginObject();
                        assertEquals(d, ro.depth(), mode);
                        assertTrue(ro.nextField(), mode);
                        assertEquals("n", ro.fieldName(), mode);
                    }
                    ro.beginObject();
                    assertEquals(targetDepth, ro.depth(), mode);
                    assertTrue(ro.nextField(), mode);
                    assertEquals("leaf", ro.fieldName(), mode);
                    assertEquals(7, ro.readInt32(), mode);
                    if (useTryEnd) {
                        assertTrue(ro.tryEndObject(), mode + " leaf tryEnd d=" + targetDepth);
                    } else {
                        assertFalse(ro.nextField(), mode);
                        ro.endObject();
                    }
                    for (int d = targetDepth - 1; d >= 1; d--) {
                        assertEquals(d, ro.depth(), mode);
                        assertTrue(ro.nextField(), mode + " sibling d=" + d);
                        assertEquals("t", ro.fieldName(), mode);
                        assertEquals(d, ro.readInt32(), mode);
                        if (useTryEnd) {
                            assertTrue(ro.tryEndObject(), mode + " parent tryEnd d=" + d);
                        } else {
                            assertFalse(ro.nextField(), mode);
                            ro.endObject();
                        }
                    }
                    assertEquals(0, ro.depth(), mode);
                    ro.ensureEnd();
                }

                // Arrays with trailing sibling elements (STATE_ARRAY_AFTER_VALUE == 8 has bit 3 set in bits 60..63).
                StringBuilder arrSb = new StringBuilder();
                for (int d = 1; d < targetDepth; d++) {
                    arrSb.append('[');
                }
                arrSb.append("[99]");
                for (int d = targetDepth - 1; d >= 1; d--) {
                    arrSb.append(',').append(d).append(']');
                }
                String arrJson = arrSb.toString();
                JsonReader ra = stringMode
                    ? JsonReader.of(arrJson, deepOpts)
                    : JsonReader.of(utf8(arrJson), deepOpts);
                for (int d = 1; d < targetDepth; d++) {
                    ra.beginArray();
                    assertEquals(d, ra.depth(), mode);
                    assertTrue(ra.nextElement(), mode);
                }
                ra.beginArray();
                assertEquals(targetDepth, ra.depth(), mode);
                assertTrue(ra.nextElement(), mode);
                assertEquals(99, ra.readInt32(), mode);
                assertFalse(ra.nextElement(), mode);
                ra.endArray();
                for (int d = targetDepth - 1; d >= 1; d--) {
                    assertEquals(d, ra.depth(), mode);
                    assertTrue(ra.nextElement(), mode + " arr sibling d=" + d);
                    assertEquals(d, ra.readInt32(), mode);
                    assertFalse(ra.nextElement(), mode);
                    ra.endArray();
                }
                assertEquals(0, ra.depth(), mode);
                ra.ensureEnd();
            }

            // Exact maxDepth == 17 and maxDepth == 18 enforcement (succeeds at maxDepth, fails at maxDepth + 1).
            for (int maxD : new int[]{17, 18}) {
                JsonOptions exactOpts = JsonOptions.builder().limits(64 * 1024, maxD).build();
                String okArr = "[".repeat(maxD) + "]".repeat(maxD);
                String failArr = "[".repeat(maxD + 1) + "]".repeat(maxD + 1);
                String okObj = "{\"a\":".repeat(maxD - 1) + "{}" + "}".repeat(maxD - 1);
                String failObj = "{\"a\":".repeat(maxD) + "{}" + "}".repeat(maxD);

                JsonReader rOkArr = stringMode
                    ? JsonReader.of(okArr, exactOpts)
                    : JsonReader.of(utf8(okArr), exactOpts);
                for (int d = 1; d <= maxD; d++) {
                    rOkArr.beginArray();
                    if (d < maxD) {
                        assertTrue(rOkArr.nextElement(), mode);
                    }
                }
                for (int d = maxD; d >= 1; d--) {
                    assertFalse(rOkArr.nextElement(), mode);
                    rOkArr.endArray();
                }
                rOkArr.ensureEnd();

                assertLimitExceeded(() -> {
                    JsonReader rFail = stringMode
                        ? JsonReader.of(failArr, exactOpts)
                        : JsonReader.of(utf8(failArr), exactOpts);
                    for (int d = 1; d <= maxD + 1; d++) {
                        rFail.beginArray();
                        if (d <= maxD) {
                            assertTrue(rFail.nextElement(), mode);
                        }
                    }
                });

                JsonReader rOkObj = stringMode
                    ? JsonReader.of(okObj, exactOpts)
                    : JsonReader.of(utf8(okObj), exactOpts);
                for (int d = 1; d <= maxD; d++) {
                    rOkObj.beginObject();
                    if (d < maxD) {
                        assertTrue(rOkObj.nextField(), mode);
                    }
                }
                for (int d = maxD; d >= 1; d--) {
                    assertFalse(rOkObj.nextField(), mode);
                    rOkObj.endObject();
                }
                rOkObj.ensureEnd();

                assertLimitExceeded(() -> {
                    JsonReader rFail = stringMode
                        ? JsonReader.of(failObj, exactOpts)
                        : JsonReader.of(utf8(failObj), exactOpts);
                    for (int d = 1; d <= maxD + 1; d++) {
                        rFail.beginObject();
                        if (d <= maxD) {
                            assertTrue(rFail.nextField(), mode);
                        }
                    }
                });
            }
        }
    }

    @Test
    void nestedAnyMarkRewindAcrossDepth16To18AndEmptyAnyTryEndObject() {
        JsonOptions deepOpts = JsonOptions.builder().limits(64 * 1024, 32).build();
        byte[] keyTail = utf8("\"tail\":");

        for (boolean stringMode : new boolean[]{false, true}) {
            String mode = stringMode ? "String" : "UTF-8";

            // 1. Empty Any {"@type":"..."}: peek() in STATE_OBJECT_PENDING_ANY returns BEGIN_OBJECT,
            //    tryEndObject() fails before beginObject(), and succeeds after beginObject() despite SLOW_FLAG.
            String emptyAny = "{\"@type\":\"type.googleapis.com/demo.Empty\"}";
            JsonReader re = stringMode ? JsonReader.of(emptyAny) : JsonReader.of(utf8(emptyAny));
            assertEquals("type.googleapis.com/demo.Empty", JsonSpi.tryBeginAnyAtType(re), mode);
            int emptyTok = JsonSpi.beginOpenedAnyObject(re);
            try {
                assertEquals(JsonToken.BEGIN_OBJECT, re.peek(), mode + " pending Any peek");
                assertFalse(JsonSpi.tryEndObject(re), mode + " tryEndObject must not fire while pending Any");
                re.beginObject();
                assertEquals(JsonToken.END_OBJECT, re.peek(), mode + " after beginObject peek");
                assertEquals(JsonSpi.MATCH_EXIT, JsonSpi.tryMatchField(re, keyTail), mode + " slowMask forces MATCH_EXIT");
                assertTrue(JsonSpi.tryEndObject(re), mode + " empty Any tryEndObject must mask SLOW_FLAG");
            } finally {
                JsonSpi.endOpenedAnyObject(re, emptyTok, true);
            }
            re.ensureEnd();
            assertEquals("root JSON value already consumed",
                assertThrows(IllegalStateException.class, re::readInt32, mode + " after empty Any").getMessage());

            // 2. Nested Any + mark/rewindTo at depth 16, 17, 18 with ignoreAtTypeSize > 0.
            for (int outerAnyDepth : new int[]{16, 17, 18}) {
                String prefix = "[".repeat(outerAnyDepth - 1);
                String suffix = ",77" + "]".repeat(outerAnyDepth - 1);
                String nestedAnyJson = prefix
                    + "{\"@type\":\"type.googleapis.com/demo.Outer\","
                    + "\"inner\":{\"@type\":\"type.googleapis.com/demo.InnerEmpty\"},"
                    + "\"tail\":42}"
                    + suffix;

                JsonReader r = stringMode
                    ? JsonReader.of(nestedAnyJson, deepOpts)
                    : JsonReader.of(utf8(nestedAnyJson), deepOpts);
                for (int d = 1; d < outerAnyDepth; d++) {
                    r.beginArray();
                    assertTrue(r.nextElement(), mode);
                }
                assertEquals(outerAnyDepth - 1, r.depth(), mode);

                assertEquals("type.googleapis.com/demo.Outer", JsonSpi.tryBeginAnyAtType(r), mode);
                assertEquals(outerAnyDepth, r.depth(), mode);
                int outerTok = JsonSpi.beginOpenedAnyObject(r);
                try {
                    assertEquals(JsonToken.BEGIN_OBJECT, r.peek(), mode + " d=" + outerAnyDepth);
                    JsonSpi.Mark pendingMark = JsonSpi.mark(r);

                    // Execute twice: first pass consumes outer+inner Any and pops back to depth-1,
                    // then rewinds to pendingMark while ignoreAtTypeSize == 1 (SLOW_FLAG active).
                    for (int pass = 0; pass < 2; pass++) {
                        if (pass == 1) {
                            JsonSpi.rewindTo(r, pendingMark);
                            assertEquals(outerAnyDepth, r.depth(), mode + " rewind d=" + outerAnyDepth);
                            assertEquals(JsonToken.BEGIN_OBJECT, r.peek(), mode + " rewind pending peek");
                        }
                        r.beginObject();
                        assertEquals(JsonSpi.MATCH_EXIT, JsonSpi.tryMatchField(r, keyTail), mode);
                        assertTrue(r.nextField(), mode);
                        assertEquals("inner", r.fieldName(), mode);

                        // Inner Any at depth outerAnyDepth + 1 (exercises 17, 18, 19) with ignoreAtTypeSize == 2.
                        assertEquals("type.googleapis.com/demo.InnerEmpty", JsonSpi.tryBeginAnyAtType(r), mode);
                        assertEquals(outerAnyDepth + 1, r.depth(), mode);
                        int innerTok = JsonSpi.beginOpenedAnyObject(r);
                        try {
                            assertEquals(JsonToken.BEGIN_OBJECT, r.peek(), mode + " inner pending peek");
                            JsonSpi.Mark innerMark = JsonSpi.mark(r);
                            r.beginObject();
                            assertTrue(JsonSpi.tryEndObject(r), mode + " inner empty Any tryEndObject");
                            JsonSpi.rewindTo(r, innerMark);
                            assertEquals(outerAnyDepth + 1, r.depth(), mode + " inner rewind depth");
                            assertEquals(JsonToken.BEGIN_OBJECT, r.peek(), mode + " inner rewind peek");
                            r.beginObject();
                            assertTrue(JsonSpi.tryEndObject(r), mode + " inner empty Any replay tryEndObject");
                        } finally {
                            JsonSpi.endOpenedAnyObject(r, innerTok, true);
                        }
                        assertEquals(outerAnyDepth, r.depth(), mode + " restored outer Any depth");

                        // Outer ignoreAtTypeSize == 1 must remain active after inner pop.
                        assertEquals(JsonSpi.MATCH_EXIT, JsonSpi.tryMatchField(r, keyTail), mode);
                        assertTrue(r.nextField(), mode);
                        assertEquals("tail", r.fieldName(), mode);
                        assertEquals(42, r.readInt32(), mode);
                        assertTrue(JsonSpi.tryEndObject(r), mode + " outer Any tryEndObject");
                        assertEquals(outerAnyDepth - 1, r.depth(), mode + " parent array depth");
                    }
                } finally {
                    JsonSpi.endOpenedAnyObject(r, outerTok, true);
                }

                // Parent frame at outerAnyDepth - 1 must have restored STATE_ARRAY_AFTER_VALUE so ",77]" succeeds.
                assertTrue(r.nextElement(), mode + " sibling after outer Any d=" + outerAnyDepth);
                assertEquals(77, r.readInt32(), mode);
                for (int d = outerAnyDepth - 1; d >= 1; d--) {
                    assertFalse(r.nextElement(), mode);
                    r.endArray();
                }
                r.ensureEnd();

                // 3. mark() taken before pushIgnoreAtTypeForNextObject(), then rewindTo() after push must
                //    preserve active SLOW_FLAG (mark.topState | this.slowMask) at depth 16/17/18.
                String twoPassJson = "[".repeat(outerAnyDepth - 1)
                    + "{\"tail\":5,\"@type\":\"type.googleapis.com/demo.TwoPass\"}"
                    + "]".repeat(outerAnyDepth - 1);
                JsonReader r2 = stringMode
                    ? JsonReader.of(twoPassJson, deepOpts)
                    : JsonReader.of(utf8(twoPassJson), deepOpts);
                for (int d = 1; d < outerAnyDepth - 1; d++) {
                    r2.beginArray();
                    assertTrue(r2.nextElement(), mode);
                }
                r2.beginArray();
                assertTrue(r2.nextElement(), mode);
                JsonSpi.Mark beforeIgnore = JsonSpi.mark(r2);
                r2.beginObject();
                assertTrue(r2.nextField(), mode);
                assertEquals("tail", r2.fieldName(), mode);
                assertEquals(5, r2.readInt32(), mode);
                assertTrue(r2.nextField(), mode);
                assertEquals("@type", r2.fieldName(), mode);
                assertEquals("type.googleapis.com/demo.TwoPass", r2.readString(), mode);
                JsonSpi.rewindTo(r2, beforeIgnore);
                int pushTok = JsonSpi.pushIgnoreAtTypeForNextObject(r2);
                try {
                    // Pass 1 consumes @type, then rewindTo(beforeIgnore) (a mark taken before push) must
                    // preserve active slowMask (mark.topState | this.slowMask) and reset ignoreAtTypeSeen.
                    for (int pass = 0; pass < 2; pass++) {
                        if (pass == 1) {
                            JsonSpi.rewindTo(r2, beforeIgnore);
                        }
                        assertEquals(outerAnyDepth - 1, r2.depth(), mode);
                        r2.beginObject();
                        assertEquals(JsonSpi.MATCH_EXIT, JsonSpi.tryMatchField(r2, keyTail), mode);
                        assertTrue(r2.nextField(), mode);
                        assertEquals("tail", r2.fieldName(), mode);
                        assertEquals(5, r2.readInt32(), mode);
                        // @type is silently ignored by nextFieldSlow because SLOW_FLAG remained active after rewindTo.
                        assertFalse(r2.nextField(), mode);
                        assertTrue(JsonSpi.tryEndObject(r2), mode);
                    }
                } finally {
                    JsonSpi.popIgnoreAtType(r2, pushTok);
                }
                for (int d = outerAnyDepth - 1; d >= 1; d--) {
                    assertFalse(r2.nextElement(), mode);
                    r2.endArray();
                }
                r2.ensureEnd();
            }
        }
    }

    @Test
    void floatAndDoubleScientificNotationAndEdgeCasesBothModes() {
        record NumCase(String json, float expectedFloat, double expectedDouble) {
        }
        NumCase[] validCases = {
            new NumCase("1.25E-4", 1.25E-4f, 1.25E-4d),
            new NumCase("3.45E7", 3.45E7f, 3.45E7d),
            new NumCase("-0.0e0", -0.0f, -0.0d),
            new NumCase("0.0", 0.0f, 0.0d),
            new NumCase("-0", -0.0f, -0.0d),
            new NumCase("0", 0.0f, 0.0d),
            new NumCase("0e0", 0.0f, 0.0d),
            new NumCase("-0E+12", -0.0f, -0.0d),
            new NumCase("0." + "0".repeat(360), 0.0f, 0.0d),
            new NumCase("-0." + "0".repeat(360), -0.0f, -0.0d),
            new NumCase("0." + "0".repeat(360) + "1e+361", 1.0f, 1.0d),
            new NumCase("1.25e+00004", 12500.0f, 12500.0d),
        };

        for (boolean stringMode : new boolean[]{false, true}) {
            String mode = stringMode ? "String" : "UTF-8";

            for (NumCase tc : validCases) {
                JsonReader rf = stringMode ? JsonReader.of(tc.json) : JsonReader.of(utf8(tc.json));
                assertEquals(
                    Float.floatToRawIntBits(tc.expectedFloat),
                    Float.floatToRawIntBits(rf.readFloat()),
                    mode + " float: " + tc.json);
                rf.ensureEnd();

                JsonReader rd = stringMode ? JsonReader.of(tc.json) : JsonReader.of(utf8(tc.json));
                assertEquals(
                    Double.doubleToRawLongBits(tc.expectedDouble),
                    Double.doubleToRawLongBits(rd.readDouble()),
                    mode + " double: " + tc.json);
                rd.ensureEnd();
            }

            // Inside compact object (',' and '}' delimiters after scientific notation and zero variants).
            String obj = "{\"a\":1.25E-4,\"b\":3.45E7,\"c\":-0.0e0,\"d\":0.0,\"e\":-0}";
            JsonReader roF = stringMode ? JsonReader.of(obj) : JsonReader.of(utf8(obj));
            roF.beginObject();
            assertTrue(roF.nextField());
            assertEquals(Float.floatToRawIntBits(1.25E-4f), Float.floatToRawIntBits(roF.readFloat()), mode);
            assertTrue(roF.nextField());
            assertEquals(Float.floatToRawIntBits(3.45E7f), Float.floatToRawIntBits(roF.readFloat()), mode);
            assertTrue(roF.nextField());
            assertEquals(Float.floatToRawIntBits(-0.0f), Float.floatToRawIntBits(roF.readFloat()), mode);
            assertTrue(roF.nextField());
            assertEquals(Float.floatToRawIntBits(0.0f), Float.floatToRawIntBits(roF.readFloat()), mode);
            assertTrue(roF.nextField());
            assertEquals(Float.floatToRawIntBits(-0.0f), Float.floatToRawIntBits(roF.readFloat()), mode);
            assertTrue(roF.tryEndObject(), mode);
            roF.ensureEnd();

            JsonReader roD = stringMode ? JsonReader.of(obj) : JsonReader.of(utf8(obj));
            roD.beginObject();
            assertTrue(roD.nextField());
            assertEquals(Double.doubleToRawLongBits(1.25E-4d), Double.doubleToRawLongBits(roD.readDouble()), mode);
            assertTrue(roD.nextField());
            assertEquals(Double.doubleToRawLongBits(3.45E7d), Double.doubleToRawLongBits(roD.readDouble()), mode);
            assertTrue(roD.nextField());
            assertEquals(Double.doubleToRawLongBits(-0.0d), Double.doubleToRawLongBits(roD.readDouble()), mode);
            assertTrue(roD.nextField());
            assertEquals(Double.doubleToRawLongBits(0.0d), Double.doubleToRawLongBits(roD.readDouble()), mode);
            assertTrue(roD.nextField());
            assertEquals(Double.doubleToRawLongBits(-0.0d), Double.doubleToRawLongBits(roD.readDouble()), mode);
            assertTrue(roD.tryEndObject(), mode);
            roD.ensureEnd();

            // Quoted NaN / Infinity / -Infinity accepted in both modes.
            JsonReader rfNan = stringMode ? JsonReader.of("\"NaN\"") : JsonReader.of(utf8("\"NaN\""));
            assertTrue(Float.isNaN(rfNan.readFloat()), mode + " float NaN");
            rfNan.ensureEnd();
            JsonReader rfInf = stringMode ? JsonReader.of("\"Infinity\"") : JsonReader.of(utf8("\"Infinity\""));
            assertEquals(Float.POSITIVE_INFINITY, rfInf.readFloat(), mode + " float +Inf");
            rfInf.ensureEnd();
            JsonReader rfNInf = stringMode ? JsonReader.of("\"-Infinity\"") : JsonReader.of(utf8("\"-Infinity\""));
            assertEquals(Float.NEGATIVE_INFINITY, rfNInf.readFloat(), mode + " float -Inf");
            rfNInf.ensureEnd();

            JsonReader rdNan = stringMode ? JsonReader.of("\"NaN\"") : JsonReader.of(utf8("\"NaN\""));
            assertTrue(Double.isNaN(rdNan.readDouble()), mode + " double NaN");
            rdNan.ensureEnd();
            JsonReader rdInf = stringMode ? JsonReader.of("\"Infinity\"") : JsonReader.of(utf8("\"Infinity\""));
            assertEquals(Double.POSITIVE_INFINITY, rdInf.readDouble(), mode + " double +Inf");
            rdInf.ensureEnd();
            JsonReader rdNInf = stringMode ? JsonReader.of("\"-Infinity\"") : JsonReader.of(utf8("\"-Infinity\""));
            assertEquals(Double.NEGATIVE_INFINITY, rdNInf.readDouble(), mode + " double -Inf");
            rdNInf.ensureEnd();

            // Leading zeros, trailing dots, overflow fallback, and unquoted NaN/Infinity rejected in both modes.
            String[] rejectedBoth = {
                "01", "-01", "00", "0.", "-0.", "1.", "0.1.2",
                "1e+309", "-1e+309", "NaN", "Infinity", "-Infinity"
            };
            for (String bad : rejectedBoth) {
                assertWireFormat(() -> {
                    JsonReader r = stringMode ? JsonReader.of(bad) : JsonReader.of(utf8(bad));
                    r.readFloat();
                }, mode + " float reject: " + bad);
                assertWireFormat(() -> {
                    JsonReader r = stringMode ? JsonReader.of(bad) : JsonReader.of(utf8(bad));
                    r.readDouble();
                }, mode + " double reject: " + bad);
            }
            // Float-only overflow (1e+39 fits in double, overflows float).
            assertWireFormat(() -> {
                JsonReader r = stringMode ? JsonReader.of("1e+39") : JsonReader.of(utf8("1e+39"));
                r.readFloat();
            }, mode + " float 1e+39 overflow");
            JsonReader rd39 = stringMode ? JsonReader.of("1e+39") : JsonReader.of(utf8("1e+39"));
            assertEquals(Double.doubleToRawLongBits(1e+39d), Double.doubleToRawLongBits(rd39.readDouble()), mode);
            rd39.ensureEnd();
        }
    }

    @Test
    void floatAndDoubleUtf8AndStrParityEdgeCases() {
        record FloatCase(String json, float expected) {
        }
        record DoubleCase(String json, double expected) {
        }

        String floatHalf = "1.000000059604644775390625"; // 1 + 2^-24 (24 frac digits)
        String doubleHalf = "1.00000000000000011102230246251565404236316680908203125"; // 1 + 2^-53 (53 frac digits)
        String minDoublePrefix = "0." + "0".repeat(323);

        FloatCase[] floatCases = {
            // Signed zeros (fast path & ultra-long zero fractions 350/351/360)
            new FloatCase("0", 0.0f),
            new FloatCase("-0", -0.0f),
            new FloatCase("0.0", 0.0f),
            new FloatCase("-0.0", -0.0f),
            new FloatCase("0." + "0".repeat(350), 0.0f),
            new FloatCase("-0." + "0".repeat(350), -0.0f),
            new FloatCase("0." + "0".repeat(351), 0.0f),
            new FloatCase("-0." + "0".repeat(351), -0.0f),
            new FloatCase("0." + "0".repeat(360), 0.0f),
            new FloatCase("-0." + "0".repeat(360), -0.0f),
            new FloatCase("-0e0", -0.0f),
            new FloatCase("-0.0E+10", -0.0f),
            new FloatCase("-0e-9999", -0.0f),
            // Non-zero ultra-long fractions (fracDigits = 350, 351, 360)
            new FloatCase("0." + "0".repeat(349) + "1", 0.0f),
            new FloatCase("-0." + "0".repeat(349) + "1", -0.0f),
            new FloatCase("0." + "0".repeat(350) + "1", 0.0f),
            new FloatCase("-0." + "0".repeat(350) + "1", -0.0f),
            new FloatCase("0." + "0".repeat(359) + "1", 0.0f),
            new FloatCase("-0." + "0".repeat(359) + "1", -0.0f),
            new FloatCase("0." + "0".repeat(349) + "1e+350", 1.0f),
            new FloatCase("0." + "0".repeat(350) + "1e+351", 1.0f),
            new FloatCase("0." + "0".repeat(359) + "1e+360", 1.0f),
            new FloatCase("-0." + "0".repeat(350) + "25e+352", -25.0f),
            // Exact IEEE-754 halfway-tie rounding at fracDigits 24 / 350 / 351 / 360
            new FloatCase(floatHalf, 1.0f),
            new FloatCase("-" + floatHalf, -1.0f),
            new FloatCase(floatHalf + "0".repeat(325) + "1", Math.nextUp(1.0f)),
            new FloatCase(floatHalf + "0".repeat(326) + "1", Math.nextUp(1.0f)),
            new FloatCase(floatHalf + "0".repeat(335) + "1", Math.nextUp(1.0f)),
            new FloatCase("-" + floatHalf + "0".repeat(326) + "1", Math.nextDown(-1.0f)),
            // Extremes, subnormals, scientific notation, and quoted numbers
            new FloatCase(Float.toString(Float.MIN_VALUE), Float.MIN_VALUE),
            new FloatCase(Float.toString(-Float.MIN_VALUE), -Float.MIN_VALUE),
            new FloatCase(Float.toString(Float.MIN_NORMAL), Float.MIN_NORMAL),
            new FloatCase(Float.toString(Float.MAX_VALUE), Float.MAX_VALUE),
            new FloatCase(Float.toString(-Float.MAX_VALUE), -Float.MAX_VALUE),
            new FloatCase("1.401298464324817e-45", Float.MIN_VALUE),
            new FloatCase("3.4028235677973366e38", Float.MAX_VALUE),
            new FloatCase("1e-50", 0.0f),
            new FloatCase("-1e-50", -0.0f),
            new FloatCase("1.23456789012345678901", 1.2345679f),
            new FloatCase("\"1.5\"", 1.5f),
            new FloatCase("\"-0.0\"", -0.0f),
            new FloatCase("\"0.0\"", 0.0f),
            new FloatCase("\"Infinity\"", Float.POSITIVE_INFINITY),
            new FloatCase("\"-Infinity\"", Float.NEGATIVE_INFINITY),
        };

        for (FloatCase tc : floatCases) {
            int expectedBits = Float.floatToRawIntBits(tc.expected);
            JsonReader rStr = JsonReader.of(tc.json);
            int strBits = Float.floatToRawIntBits(rStr.readFloat());
            rStr.ensureEnd();

            byte[] raw = utf8(tc.json);
            JsonReader rUtf8 = JsonReader.of(raw);
            int utf8Bits = Float.floatToRawIntBits(rUtf8.readFloat());
            rUtf8.ensureEnd();

            byte[] padded = new byte[5 + raw.length + 3];
            System.arraycopy(raw, 0, padded, 5, raw.length);
            JsonReader rSlice = JsonReader.of(padded, 5, raw.length);
            int sliceBits = Float.floatToRawIntBits(rSlice.readFloat());
            rSlice.ensureEnd();

            assertEquals(expectedBits, strBits, "String float: " + tc.json);
            assertEquals(expectedBits, utf8Bits, "UTF-8 float: " + tc.json);
            assertEquals(strBits, utf8Bits, "UTF-8 vs String float bits: " + tc.json);
            assertEquals(utf8Bits, sliceBits, "UTF-8 slice float bits: " + tc.json);
        }

        DoubleCase[] doubleCases = {
            // Signed zeros (fast path & ultra-long zero fractions 350/351/360)
            new DoubleCase("0", 0.0d),
            new DoubleCase("-0", -0.0d),
            new DoubleCase("0.0", 0.0d),
            new DoubleCase("-0.0", -0.0d),
            new DoubleCase("0." + "0".repeat(350), 0.0d),
            new DoubleCase("-0." + "0".repeat(350), -0.0d),
            new DoubleCase("0." + "0".repeat(351), 0.0d),
            new DoubleCase("-0." + "0".repeat(351), -0.0d),
            new DoubleCase("0." + "0".repeat(360), 0.0d),
            new DoubleCase("-0." + "0".repeat(360), -0.0d),
            new DoubleCase("-0e0", -0.0d),
            new DoubleCase("-0.0E+10", -0.0d),
            new DoubleCase("-0e-9999", -0.0d),
            // Non-zero ultra-long fractions (fracDigits = 350, 351, 360)
            new DoubleCase("0." + "0".repeat(349) + "1", 0.0d),
            new DoubleCase("-0." + "0".repeat(349) + "1", -0.0d),
            new DoubleCase("0." + "0".repeat(350) + "1", 0.0d),
            new DoubleCase("-0." + "0".repeat(350) + "1", -0.0d),
            new DoubleCase("0." + "0".repeat(359) + "1", 0.0d),
            new DoubleCase("-0." + "0".repeat(359) + "1", -0.0d),
            new DoubleCase("0." + "0".repeat(349) + "1e+350", 1.0d),
            new DoubleCase("0." + "0".repeat(350) + "1e+351", 1.0d),
            new DoubleCase("0." + "0".repeat(359) + "1e+360", 1.0d),
            new DoubleCase("-0." + "0".repeat(350) + "25e+352", -25.0d),
            // Exact subnormal rounding boundary around Double.MIN_VALUE / 2 at fracDigits = 350, 351, 360
            new DoubleCase(minDoublePrefix + "247032822920623272088284396", 0.0d),
            new DoubleCase(minDoublePrefix + "247032822920623272088284397", Double.MIN_VALUE),
            new DoubleCase(minDoublePrefix + "2470328229206232720882843964", 0.0d),
            new DoubleCase(minDoublePrefix + "2470328229206232720882843965", Double.MIN_VALUE),
            new DoubleCase(minDoublePrefix + "2470328229206232720882843964341106861", 0.0d),
            new DoubleCase(minDoublePrefix + "2470328229206232720882843964341106862", Double.MIN_VALUE),
            // Exact IEEE-754 halfway-tie rounding at fracDigits 53 / 350 / 351 / 360
            new DoubleCase(doubleHalf, 1.0d),
            new DoubleCase("-" + doubleHalf, -1.0d),
            new DoubleCase(doubleHalf + "0".repeat(296) + "1", Math.nextUp(1.0d)),
            new DoubleCase(doubleHalf + "0".repeat(297) + "1", Math.nextUp(1.0d)),
            new DoubleCase(doubleHalf + "0".repeat(306) + "1", Math.nextUp(1.0d)),
            new DoubleCase("-" + doubleHalf + "0".repeat(297) + "1", Math.nextDown(-1.0d)),
            // Extremes, subnormals, scientific notation, and quoted numbers
            new DoubleCase(Double.toString(Double.MIN_VALUE), Double.MIN_VALUE),
            new DoubleCase(Double.toString(-Double.MIN_VALUE), -Double.MIN_VALUE),
            new DoubleCase(Double.toString(Double.MIN_NORMAL), Double.MIN_NORMAL),
            new DoubleCase(Double.toString(Double.MAX_VALUE), Double.MAX_VALUE),
            new DoubleCase(Double.toString(-Double.MAX_VALUE), -Double.MAX_VALUE),
            new DoubleCase("1e-400", 0.0d),
            new DoubleCase("-1e-400", -0.0d),
            new DoubleCase("1.23456789012345678901", 1.2345678901234567d),
            new DoubleCase("\"1.5\"", 1.5d),
            new DoubleCase("\"-0.0\"", -0.0d),
            new DoubleCase("\"0.0\"", 0.0d),
            new DoubleCase("\"Infinity\"", Double.POSITIVE_INFINITY),
            new DoubleCase("\"-Infinity\"", Double.NEGATIVE_INFINITY),
        };

        for (DoubleCase tc : doubleCases) {
            long expectedBits = Double.doubleToRawLongBits(tc.expected);
            JsonReader rStr = JsonReader.of(tc.json);
            long strBits = Double.doubleToRawLongBits(rStr.readDouble());
            rStr.ensureEnd();

            byte[] raw = utf8(tc.json);
            JsonReader rUtf8 = JsonReader.of(raw);
            long utf8Bits = Double.doubleToRawLongBits(rUtf8.readDouble());
            rUtf8.ensureEnd();

            byte[] padded = new byte[5 + raw.length + 3];
            System.arraycopy(raw, 0, padded, 5, raw.length);
            JsonReader rSlice = JsonReader.of(padded, 5, raw.length);
            long sliceBits = Double.doubleToRawLongBits(rSlice.readDouble());
            rSlice.ensureEnd();

            assertEquals(expectedBits, strBits, "String double: " + tc.json);
            assertEquals(expectedBits, utf8Bits, "UTF-8 double: " + tc.json);
            assertEquals(strBits, utf8Bits, "UTF-8 vs String double bits: " + tc.json);
            assertEquals(utf8Bits, sliceBits, "UTF-8 slice double bits: " + tc.json);
        }

        // Quoted NaN parity in both modes
        for (boolean stringMode : new boolean[]{false, true}) {
            String mode = stringMode ? "String" : "UTF-8";
            JsonReader rf = stringMode ? JsonReader.of("\"NaN\"") : JsonReader.of(utf8("\"NaN\""));
            assertTrue(Float.isNaN(rf.readFloat()), mode + " float NaN");
            rf.ensureEnd();
            JsonReader rd = stringMode ? JsonReader.of("\"NaN\"") : JsonReader.of(utf8("\"NaN\""));
            assertTrue(Double.isNaN(rd.readDouble()), mode + " double NaN");
            rd.ensureEnd();
        }

        // Malformed inputs rejected symmetrically in both UTF-8 and String modes
        String[] badBoth = {
            "", "   ", "-", "- ", "+1.0", "+0",
            "00", "01", "-01", "00.5", "-00.5", "01.5",
            "0.", "-0.", "1.", "0.e2", "1.e2", ".5", "-.5", "1.2.3",
            "1e", "1E", "1e+", "1e-", "1ea", "1.5e+",
            "NaN", "Infinity", "-Infinity",
            "\"1.5", "\"\"", "\"01\"", "\"1.\"", "\"+1.0\"",
            "1é", "1.5é"
        };
        for (String bad : badBoth) {
            assertWireFormat(() -> JsonReader.of(bad).readFloat(), "String float bad: " + bad);
            assertWireFormat(() -> JsonReader.of(utf8(bad)).readFloat(), "UTF-8 float bad: " + bad);
            assertWireFormat(() -> JsonReader.of(bad).readDouble(), "String double bad: " + bad);
            assertWireFormat(() -> JsonReader.of(utf8(bad)).readDouble(), "UTF-8 double bad: " + bad);
        }

        // Signed-byte boundary checks in UTF-8 mode: high-bit bytes whose low 7 bits match 'e'/'E'/'0'/'.'/'-'
        byte[][] signedByteInvalid = {
            new byte[]{'1', (byte) 0xE5, '2'}, // 0xE5 & 0x7F == 'e'
            new byte[]{'1', (byte) 0xC5, '2'}, // 0xC5 & 0x7F == 'E'
            new byte[]{(byte) 0xB0},           // 0xB0 & 0x7F == '0'
            new byte[]{'1', (byte) 0xAE, '2'}, // 0xAE & 0x7F == '.'
            new byte[]{(byte) 0xAD, '1'},      // 0xAD & 0x7F == '-'
        };
        for (int i = 0; i < signedByteInvalid.length; i++) {
            byte[] badBytes = signedByteInvalid[i];
            int idx = i;
            assertWireFormat(() -> JsonReader.of(badBytes).readFloat(), "UTF-8 signed byte float #" + idx);
            assertWireFormat(() -> JsonReader.of(badBytes).readDouble(), "UTF-8 signed byte double #" + idx);
        }
    }

    @Test
    void readInt64Utf8AndStrBoundaryParity() {
        record LongCase(String json, long expected) {
        }
        LongCase[] validCases = {
            new LongCase("0", 0L),
            new LongCase("-0", 0L),
            new LongCase("\"0\"", 0L),
            new LongCase("\"-0\"", 0L),
            new LongCase("1", 1L),
            new LongCase("-1", -1L),
            new LongCase("\"1\"", 1L),
            new LongCase("\"-1\"", -1L),
            // 18-digit fast-path max boundary
            new LongCase("999999999999999999", 999_999_999_999_999_999L),
            new LongCase("-999999999999999999", -999_999_999_999_999_999L),
            new LongCase("\"999999999999999999\"", 999_999_999_999_999_999L),
            new LongCase("\"-999999999999999999\"", -999_999_999_999_999_999L),
            // 19-digit slow-path boundary & Long.MIN_VALUE / Long.MAX_VALUE
            new LongCase("1000000000000000000", 1_000_000_000_000_000_000L),
            new LongCase("-1000000000000000000", -1_000_000_000_000_000_000L),
            new LongCase("9223372036854775807", Long.MAX_VALUE),
            new LongCase("-9223372036854775808", Long.MIN_VALUE),
            new LongCase("\"9223372036854775807\"", Long.MAX_VALUE),
            new LongCase("\"-9223372036854775808\"", Long.MIN_VALUE),
            // Exact integers via exponent/fraction slow path
            new LongCase("1e5", 100_000L),
            new LongCase("1.0", 1L),
            new LongCase("-2.5e1", -25L),
            new LongCase("\"1e5\"", 100_000L),
        };

        for (LongCase tc : validCases) {
            JsonReader rStr = JsonReader.of(tc.json);
            long strVal = rStr.readInt64();
            rStr.ensureEnd();

            byte[] raw = utf8(tc.json);
            JsonReader rUtf8 = JsonReader.of(raw);
            long utf8Val = rUtf8.readInt64();
            rUtf8.ensureEnd();

            byte[] padded = new byte[4 + raw.length + 4];
            System.arraycopy(raw, 0, padded, 4, raw.length);
            JsonReader rSlice = JsonReader.of(padded, 4, raw.length);
            long sliceVal = rSlice.readInt64();
            rSlice.ensureEnd();

            assertEquals(tc.expected, strVal, "String int64: " + tc.json);
            assertEquals(tc.expected, utf8Val, "UTF-8 int64: " + tc.json);
            assertEquals(strVal, utf8Val, "UTF-8 vs String int64: " + tc.json);
            assertEquals(utf8Val, sliceVal, "UTF-8 slice int64: " + tc.json);
        }

        // Delimiter contexts (',', ']', '}', whitespace) in both modes
        String container = "[0,-0,999999999999999999,\"-9223372036854775808\",{\"max\":\"9223372036854775807\"\t\r\n}]";
        for (boolean stringMode : new boolean[]{false, true}) {
            String mode = stringMode ? "String" : "UTF-8";
            JsonReader r = stringMode ? JsonReader.of(container) : JsonReader.of(utf8(container));
            r.beginArray();
            assertTrue(r.nextElement());
            assertEquals(0L, r.readInt64(), mode);
            assertTrue(r.nextElement());
            assertEquals(0L, r.readInt64(), mode);
            assertTrue(r.nextElement());
            assertEquals(999_999_999_999_999_999L, r.readInt64(), mode);
            assertTrue(r.nextElement());
            assertEquals(Long.MIN_VALUE, r.readInt64(), mode);
            assertTrue(r.nextElement());
            r.beginObject();
            assertTrue(r.nextField());
            assertEquals("max", r.fieldName(), mode);
            assertEquals(Long.MAX_VALUE, r.readInt64(), mode);
            assertFalse(r.nextField());
            r.endObject();
            assertFalse(r.nextElement());
            r.endArray();
            r.ensureEnd();
        }

        // All 6 fast-path fallback exits + overflow & malformed inputs rejected symmetrically
        String[] rejected = {
            "", "   ",
            "\"", " \"",
            "-", "\"-",
            "+1", "\"+1\"", "abc", "\"abc\"", ".5", "\"\"", "\" \"",
            "\"123", "\"01\"", "\"-01\"", "\"123 \"", "\"123x\"",
            "00", "01", "-01", "123x", "123é", "1.5",
            "9223372036854775808", "-9223372036854775809",
            "\"9223372036854775808\"", "\"-9223372036854775809\"",
            "99999999999999999999"
        };
        for (String bad : rejected) {
            assertWireFormat(() -> JsonReader.of(bad).readInt64(), "String int64 bad: " + bad);
            assertWireFormat(() -> JsonReader.of(utf8(bad)).readInt64(), "UTF-8 int64 bad: " + bad);
        }
    }

    // ---- Helpers ----

    private static void assertSlicedWireFormatAtByte(
        String json, int baseOffset, int expectedOffset, String label, java.util.function.Consumer<JsonReader> action) {
        byte[] raw = utf8(json);
        byte[] padded = new byte[baseOffset + raw.length + 5];
        System.arraycopy(raw, 0, padded, baseOffset, raw.length);
        assertWireFormatAtByte(() -> action.accept(JsonReader.of(padded, baseOffset, raw.length)), expectedOffset, label);
    }

    private static void consumeAny(String json) {
        JsonReader r = JsonReader.of(json);
        switch (r.peek()) {
            case BEGIN_OBJECT -> {
                r.beginObject();
                while (r.nextField()) {
                    r.skipValue();
                }
                r.endObject();
            }
            case BEGIN_ARRAY -> {
                r.beginArray();
                while (r.nextElement()) {
                    r.skipValue();
                }
                r.endArray();
            }
            case STRING -> r.readString();
            case NUMBER -> r.readDouble();
            case BOOLEAN -> r.readBool();
            case NULL -> assertTrue(r.tryConsumeNull());
            case END_OBJECT, END_ARRAY, EOF -> throw ProtoException.decodeError("unexpected token");
        }
        r.ensureEnd();
    }

    private static void assertWireFormat(Executable action) {
        ProtoException ex = assertThrows(ProtoException.class, action);
        assertEquals(ProtoException.Kind.DECODE_ERROR, ex.kind(), ex.getMessage());
    }

    private static void assertWireFormat(Executable action, String label) {
        ProtoException ex = assertThrows(ProtoException.class, action, label);
        assertEquals(ProtoException.Kind.DECODE_ERROR, ex.kind(), label + ": " + ex.getMessage());
    }

    private static void assertWireFormatAtByte(Executable action, int expectedOffset, String label) {
        ProtoException ex = assertThrows(ProtoException.class, action, label);
        assertEquals(ProtoException.Kind.DECODE_ERROR, ex.kind(), label + ": " + ex.getMessage());
        assertTrue(
            ex.getMessage().contains("at byte " + expectedOffset),
            label + ": expected 'at byte " + expectedOffset + "' in '" + ex.getMessage() + "'");
    }

    private static void assertLimitExceeded(Executable action) {
        ProtoException ex = assertThrows(ProtoException.class, action);
        assertEquals(ProtoException.Kind.LIMIT_EXCEEDED, ex.kind(), ex.getMessage());
    }

    private static byte[] utf8(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }
}
