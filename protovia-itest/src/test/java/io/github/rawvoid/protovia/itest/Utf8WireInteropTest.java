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

import com.google.protobuf.CodedOutputStream;
import com.google.protobuf.DescriptorProtos;
import com.google.protobuf.Descriptors;
import com.google.protobuf.DynamicMessage;
import io.github.rawvoid.protovia.Protovia;
import io.github.rawvoid.protovia.itest.model.User;
import io.github.rawvoid.protovia.wire.CodedSize;
import io.github.rawvoid.protovia.wire.ProtoReader;
import io.github.rawvoid.protovia.wire.ProtoWriter;
import io.github.rawvoid.protovia.wkt.StringValue;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Byte-for-byte {@code protobuf-java} interoperability tests for UTF-8 string encoding/decoding
 * across short scalar ({@code <= 31}), long SWAR8 ({@code >= 32}), varint-widening ({@code 127/128},
 * {@code 5461/5462}), mixed multibyte, valid surrogate pair, and unpaired surrogate trap cases.
 *
 * @author Rawvoid
 */
class Utf8WireInteropTest {

    private static final int[] MATRIX_LENGTHS = {0, 1, 15, 31, 32, 33, 64, 127, 128, 4096, 5461, 5462};
    private static final int[] PROBE_INDICES = {0, 6, 7, 8, 9, 31, 32};

    @Test
    void stringMatrixMatchesProtobufJavaByteForByte() throws Exception {
        for (int len : MATRIX_LENGTHS) {
            verifyAgainstOfficial("len=" + len + "/pureAscii", asciiOfLength(len));
            if (len >= 2) {
                verifyAgainstOfficial("len=" + len + "/nulDelAscii", withCharsAt(len, 0, '\u0000', '\u007F'));
            }
            if (len >= 1) {
                verifyAgainstOfficial("len=" + len + "/allCjk", "\u4E2D".repeat(len));
                verifyAgainstOfficial("len=" + len + "/tail-2B", withCharAt(len, len - 1, '\u00E9'));
                verifyAgainstOfficial("len=" + len + "/tail-3B", withCharAt(len, len - 1, '\u4E2D'));
                verifyAgainstOfficial("len=" + len + "/tail-unpairedHigh", withCharAt(len, len - 1, '\uD800'));
                verifyAgainstOfficial("len=" + len + "/tail-unpairedLow", withCharAt(len, len - 1, '\uDFFF'));
            }
            if (len >= 2) {
                verifyAgainstOfficial("len=" + len + "/idx0-4B", withCharsAt(len, 0, '\uD83D', '\uDE00'));
                verifyAgainstOfficial("len=" + len + "/tail-4B", withCharsAt(len, len - 2, '\uD83D', '\uDE00'));
            }
            for (int idx : PROBE_INDICES) {
                if (idx < len) {
                    verifyAgainstOfficial("len=" + len + "/idx" + idx + "-2B", withCharAt(len, idx, '\u00E9'));
                    verifyAgainstOfficial("len=" + len + "/idx" + idx + "-3B", withCharAt(len, idx, '\u4E2D'));
                    verifyAgainstOfficial("len=" + len + "/idx" + idx + "-unpairedHigh",
                        withCharAt(len, idx, '\uD861'));
                    verifyAgainstOfficial("len=" + len + "/idx" + idx + "-unpairedLow",
                        withCharAt(len, idx, '\uDC62'));
                }
                if (idx + 1 < len) {
                    verifyAgainstOfficial("len=" + len + "/idx" + idx + "-4B",
                        withCharsAt(len, idx, '\uD83D', '\uDE00'));
                }
            }
            if (len >= 32) {
                verifyAgainstOfficial("len=" + len + "/mixed-prefix0", mixedOfLength(len, 0));
                verifyAgainstOfficial("len=" + len + "/mixed-prefix7", mixedOfLength(len, 7));
                verifyAgainstOfficial("len=" + len + "/mixed-prefix8", mixedOfLength(len, 8));
                verifyAgainstOfficial("len=" + len + "/mixed-prefix9", mixedOfLength(len, 9));
                verifyAgainstOfficial("len=" + len + "/mixed-prefix32", mixedOfLength(len, 32));
            }
        }
    }

    @Test
    void longUnpairedSurrogateUtf8EqUtf16TrapMatchesProtobufJavaByteForByte() throws Exception {
        int[] trapLengths = {32, 33, 64, 127, 128, 4096, 5462};
        char[] traps = {'\uD800', '\uD861', '\uDC62', '\uDFFF'};
        for (int len : trapLengths) {
            for (char trap : traps) {
                for (int idx : new int[]{0, 7, 8, 9, 31, 32, len - 1}) {
                    if (idx < len) {
                        String s = withCharAt(len, idx, trap);
                        assertEquals(len, s.getBytes(StandardCharsets.UTF_8).length,
                            "trap must satisfy utf8Len == utf16Len");
                        verifyAgainstOfficial("trap/len=" + len + "/idx=" + idx + "/u+" + Integer.toHexString(trap), s);
                    }
                }
            }
            // Reversed surrogate pair: low then high -> two '?' bytes, still utf8Len == utf16Len
            String reversed = withCharsAt(len, 8, '\uDC62', '\uD861');
            assertEquals(len, reversed.getBytes(StandardCharsets.UTF_8).length);
            verifyAgainstOfficial("trap/len=" + len + "/reversed-8-9", reversed);
        }
    }

    @Test
    void generatedPojoCodecStringFieldsMatchDynamicMessageByteForByte() throws Exception {
        DescriptorProtos.DescriptorProto userProto = DescriptorProtos.DescriptorProto.newBuilder()
            .setName("User")
            .addField(DescriptorProtos.FieldDescriptorProto.newBuilder()
                .setName("name")
                .setNumber(1)
                .setLabel(DescriptorProtos.FieldDescriptorProto.Label.LABEL_OPTIONAL)
                .setType(DescriptorProtos.FieldDescriptorProto.Type.TYPE_STRING))
            .addField(DescriptorProtos.FieldDescriptorProto.newBuilder()
                .setName("tags")
                .setNumber(4)
                .setLabel(DescriptorProtos.FieldDescriptorProto.Label.LABEL_REPEATED)
                .setType(DescriptorProtos.FieldDescriptorProto.Type.TYPE_STRING))
            .addField(DescriptorProtos.FieldDescriptorProto.newBuilder()
                .setName("scores")
                .setNumber(6)
                .setLabel(DescriptorProtos.FieldDescriptorProto.Label.LABEL_REPEATED)
                .setType(DescriptorProtos.FieldDescriptorProto.Type.TYPE_MESSAGE)
                .setTypeName(".io.github.rawvoid.protovia.itest.model.User.ScoresEntry"))
            .addNestedType(DescriptorProtos.DescriptorProto.newBuilder()
                .setName("ScoresEntry")
                .setOptions(DescriptorProtos.MessageOptions.newBuilder().setMapEntry(true))
                .addField(DescriptorProtos.FieldDescriptorProto.newBuilder()
                    .setName("key")
                    .setNumber(1)
                    .setLabel(DescriptorProtos.FieldDescriptorProto.Label.LABEL_OPTIONAL)
                    .setType(DescriptorProtos.FieldDescriptorProto.Type.TYPE_STRING))
                .addField(DescriptorProtos.FieldDescriptorProto.newBuilder()
                    .setName("value")
                    .setNumber(2)
                    .setLabel(DescriptorProtos.FieldDescriptorProto.Label.LABEL_OPTIONAL)
                    .setType(DescriptorProtos.FieldDescriptorProto.Type.TYPE_INT32)))
            .build();
        Descriptors.FileDescriptor fd = Descriptors.FileDescriptor.buildFrom(
            DescriptorProtos.FileDescriptorProto.newBuilder()
                .setName("utf8_user.proto")
                .setSyntax("proto3")
                .setPackage("io.github.rawvoid.protovia.itest.model")
                .addMessageType(userProto)
                .build(),
            new Descriptors.FileDescriptor[0]);
        Descriptors.Descriptor userDesc = fd.findMessageTypeByName("User");
        Descriptors.Descriptor entryDesc = userDesc.findNestedTypeByName("ScoresEntry");

        List<String> tagSamples = new ArrayList<>();
        tagSamples.add("");
        tagSamples.add("short-ascii");
        tagSamples.add(asciiOfLength(31));
        tagSamples.add(asciiOfLength(32));
        tagSamples.add(asciiOfLength(127));
        tagSamples.add(asciiOfLength(128));
        tagSamples.add(asciiOfLength(4096));
        tagSamples.add("\u4E2D".repeat(48));
        tagSamples.add(mixedOfLength(64, 7));
        tagSamples.add(mixedOfLength(64, 8));
        tagSamples.add(withCharAt(64, 31, '\uD861')); // unpaired surrogate trap
        tagSamples.add(withCharAt(4096, 4000, '\uDC62')); // long unpaired surrogate trap

        Map<String, Integer> scores = new LinkedHashMap<>();
        scores.put(asciiOfLength(40), 1);
        scores.put("\u4E2D".repeat(40), 2);
        scores.put(withCharAt(40, 8, '\uD800'), 3);

        User user = new User();
        user.setName(asciiOfLength(128));
        user.setTags(tagSamples);
        user.setScores(scores);

        byte[] protoviaBytes = Protovia.toBytes(user);

        DynamicMessage.Builder expected = DynamicMessage.newBuilder(userDesc)
            .setField(userDesc.findFieldByName("name"), user.getName())
            .setField(userDesc.findFieldByName("tags"), tagSamples);
        for (Map.Entry<String, Integer> e : scores.entrySet()) {
            expected.addRepeatedField(userDesc.findFieldByName("scores"),
                DynamicMessage.newBuilder(entryDesc)
                    .setField(entryDesc.findFieldByName("key"), e.getKey())
                    .setField(entryDesc.findFieldByName("value"), e.getValue())
                    .build());
        }
        byte[] officialBytes = expected.build().toByteArray();
        assertArrayEquals(officialBytes, protoviaBytes);

        // Bidirectional decode parity (unpaired surrogates normalize to '?')
        DynamicMessage parsedByOfficial = DynamicMessage.parseFrom(userDesc, protoviaBytes);
        User parsedByProtovia = Protovia.fromBytes(officialBytes, User.class);
        assertEquals(user.getName(), parsedByOfficial.getField(userDesc.findFieldByName("name")));
        assertEquals(user.getName(), parsedByProtovia.getName());

        List<String> normalizedTags = tagSamples.stream()
            .map(s -> new String(s.getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8))
            .toList();
        assertEquals(normalizedTags, parsedByOfficial.getField(userDesc.findFieldByName("tags")));
        assertEquals(normalizedTags, parsedByProtovia.getTags());
        assertEquals(3, parsedByProtovia.getScores().size());
        assertTrue(parsedByProtovia.getScores().containsKey(withCharAt(40, 8, '?')));
    }

    private static void verifyAgainstOfficial(String label, String sample) throws Exception {
        String expectedDecoded = new String(sample.getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8);

        // 1. writeStringNoTag byte-for-byte vs protobuf-java CodedOutputStream
        int officialNoTagSize = CodedOutputStream.computeStringSizeNoTag(sample);
        assertEquals(officialNoTagSize, CodedSize.stringNoTag(sample), label + " stringNoTag size");

        byte[] officialNoTag = new byte[officialNoTagSize];
        CodedOutputStream cosNoTag = CodedOutputStream.newInstance(officialNoTag);
        cosNoTag.writeStringNoTag(sample);
        cosNoTag.checkNoSpaceLeft();

        ProtoWriter pwNoTag = ProtoWriter.of(CodedSize.stringNoTag(sample));
        pwNoTag.writeStringNoTag(sample);
        byte[] protoviaNoTag = pwNoTag.finish();
        assertArrayEquals(officialNoTag, protoviaNoTag, label + " writeStringNoTag");

        ProtoReader reader = ProtoReader.of(officialNoTag);
        assertEquals(expectedDecoded, reader.readString(), label + " readString");
        assertEquals(0, reader.remaining(), label + " readString remaining");

        // 2. writeString(1, s) byte-for-byte vs protobuf-java CodedOutputStream
        int officialFieldSize = CodedOutputStream.computeStringSize(1, sample);
        assertEquals(officialFieldSize, CodedSize.string(1, sample), label + " string(1) size");

        byte[] officialField = new byte[officialFieldSize];
        CodedOutputStream cosField = CodedOutputStream.newInstance(officialField);
        cosField.writeString(1, sample);
        cosField.checkNoSpaceLeft();

        ProtoWriter pwField = ProtoWriter.of(CodedSize.string(1, sample));
        pwField.writeString(1, sample);
        byte[] protoviaField = pwField.finish();
        assertArrayEquals(officialField, protoviaField, label + " writeString(1)");

        // 3. StringValue WKT bidirectional wire interop
        byte[] officialWkt = com.google.protobuf.StringValue.of(sample).toByteArray();
        byte[] protoviaWkt = Protovia.toBytes(new StringValue(sample));
        assertArrayEquals(officialWkt, protoviaWkt, label + " StringValue bytes");
        assertEquals(expectedDecoded, com.google.protobuf.StringValue.parseFrom(protoviaWkt).getValue(),
            label + " official parse StringValue");
        assertEquals(expectedDecoded, Protovia.fromBytes(officialWkt, StringValue.class).value(),
            label + " protovia parse StringValue");
    }

    private static String asciiOfLength(int len) {
        char[] chars = new char[len];
        for (int i = 0; i < len; i++) {
            chars[i] = (char) ('a' + (i % 26));
        }
        return new String(chars);
    }

    private static String withCharAt(int len, int index, char c) {
        char[] chars = asciiOfLength(len).toCharArray();
        chars[index] = c;
        return new String(chars);
    }

    private static String withCharsAt(int len, int index, char c0, char c1) {
        char[] chars = asciiOfLength(len).toCharArray();
        chars[index] = c0;
        chars[index + 1] = c1;
        return new String(chars);
    }

    private static String mixedOfLength(int len, int asciiPrefixLen) {
        String unit = "a\u00E9\u4E2D\uD83D\uDE00"; // 5 UTF-16 chars: 1B + 2B + 3B + 4B
        StringBuilder sb = new StringBuilder(len);
        sb.append(asciiOfLength(Math.min(len, asciiPrefixLen)));
        while (sb.length() + unit.length() <= len) {
            sb.append(unit);
        }
        while (sb.length() < len) {
            sb.append('\u4E2D');
        }
        return sb.toString();
    }
}
