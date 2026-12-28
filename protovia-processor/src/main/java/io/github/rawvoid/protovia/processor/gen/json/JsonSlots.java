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

package io.github.rawvoid.protovia.processor.gen.json;

import com.palantir.javapoet.CodeBlock;
import io.github.rawvoid.protovia.processor.gen.EmitSupport;
import io.github.rawvoid.protovia.processor.model.EnumModel;
import io.github.rawvoid.protovia.processor.model.FieldKind;
import io.github.rawvoid.protovia.processor.model.FieldModel;
import io.github.rawvoid.protovia.processor.model.MessageModel;
import io.github.rawvoid.protovia.processor.model.Names;
import io.github.rawvoid.protovia.processor.model.OneofCaseModel;
import io.github.rawvoid.protovia.processor.model.PrimitiveListSpec;
import io.github.rawvoid.protovia.processor.model.ProtoIdent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.UNKNOWN_FIELDS;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.defaultValue;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.javaType;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.primitiveListType;
import static io.github.rawvoid.protovia.processor.gen.EmitSupport.CHUNK_SIZE;
import static io.github.rawvoid.protovia.processor.gen.EmitSupport.SPLIT_THRESHOLD;

/**
 * Precomputed JSON field slots, FNV-1a dispatch buckets, feature queries, chunking limits,
 * and shared JSON-specific helpers for a {@link MessageModel}.
 *
 * @author Rawvoid
 */
final class JsonSlots {

    static final int MATCH_SPLIT_THRESHOLD = 60;

    private static final int FNV1A_OFFSET_BASIS = 0x811c9dc5;
    private static final int FNV1A_PRIME = 0x01000193;
    private static final char[] HEX_DIGITS = "0123456789abcdef".toCharArray();

    private final List<Slot> slots;
    private final Map<Integer, Slot> slotsByNumber;
    private final List<HashBucket> hashBuckets;
    private final int oneofCount;
    private final List<EnumModel> uniqueEnums;
    private final List<FieldModel> mapFields;
    private final Set<Integer> adaptedFieldNumbers;
    private final Set<Integer> adaptedElementNumbers;
    private final Set<Integer> adaptedOneofCaseNumbers;

    JsonSlots(
        MessageModel model,
        Map<Integer, String> customJsonNames,
        Set<Integer> adaptedFieldNumbers,
        Set<Integer> adaptedElementNumbers,
        Set<Integer> adaptedMapKeyNumbers,
        Set<Integer> adaptedMapValueNumbers,
        Set<Integer> adaptedOneofCaseNumbers) {
        this.adaptedFieldNumbers = Set.copyOf(adaptedFieldNumbers);
        this.adaptedElementNumbers = Set.copyOf(adaptedElementNumbers);
        this.adaptedOneofCaseNumbers = Set.copyOf(adaptedOneofCaseNumbers);

        List<Slot> builtSlots = new ArrayList<>();
        Map<Integer, Slot> byNumber = new HashMap<>();
        Map<String, EnumModel> enums = new LinkedHashMap<>();
        List<FieldModel> maps = new ArrayList<>();
        int oneofs = 0;

        for (FieldModel field : model.fields) {
            if (field.kind == FieldKind.ONEOF) {
                int oneofIdx = oneofs++;
                for (OneofCaseModel c : field.oneofCases) {
                    String protoName = c.exportName();
                    String jsonName = ProtoIdent.toJsonName(protoName);
                    Slot slot = new Slot(
                        builtSlots.size(),
                        c.number,
                        field,
                        c,
                        oneofIdx,
                        protoName,
                        jsonName,
                        fnv1a32(jsonName),
                        fnv1a32(protoName));
                    builtSlots.add(slot);
                    byNumber.put(c.number, slot);
                    if (!this.adaptedOneofCaseNumbers.contains(c.number)
                        && c.payload != null
                        && c.payload.kind == FieldKind.ENUM
                        && c.payload.enumModel != null) {
                        recordEnum(enums, c.payload.enumModel);
                    }
                }
            } else {
                String protoName = field.exportName();
                String custom = customJsonNames.get(field.number);
                String jsonName = (custom != null && !custom.isEmpty())
                    ? custom
                    : ProtoIdent.toJsonName(protoName);
                Slot slot = new Slot(
                    builtSlots.size(),
                    field.number,
                    field,
                    null,
                    -1,
                    protoName,
                    jsonName,
                    fnv1a32(jsonName),
                    fnv1a32(protoName));
                builtSlots.add(slot);
                byNumber.put(field.number, slot);
                switch (field.kind) {
                    case ENUM -> {
                        if (!this.adaptedFieldNumbers.contains(field.number) && field.enumModel != null) {
                            recordEnum(enums, field.enumModel);
                        }
                    }
                    case REPEATED -> {
                        if (!this.adaptedElementNumbers.contains(field.number)
                            && field.element != null
                            && field.element.kind == FieldKind.ENUM
                            && field.element.enumModel != null) {
                            recordEnum(enums, field.element.enumModel);
                        }
                    }
                    case MAP -> {
                        maps.add(field);
                        if (!adaptedMapValueNumbers.contains(field.number)
                            && field.mapValue != null
                            && field.mapValue.kind == FieldKind.ENUM
                            && field.mapValue.enumModel != null) {
                            recordEnum(enums, field.mapValue.enumModel);
                        }
                    }
                    case SCALAR, MESSAGE, ONEOF -> {
                    }
                }
            }
        }

        this.slots = List.copyOf(builtSlots);
        this.slotsByNumber = Map.copyOf(byNumber);
        this.hashBuckets = buildHashBuckets(this.slots);
        this.oneofCount = oneofs;
        this.uniqueEnums = List.copyOf(enums.values());
        this.mapFields = List.copyOf(maps);
    }

    static JsonSlots of(
        MessageModel model,
        Map<Integer, String> customJsonNames,
        Set<Integer> adaptedFieldNumbers,
        Set<Integer> adaptedElementNumbers,
        Set<Integer> adaptedMapKeyNumbers,
        Set<Integer> adaptedMapValueNumbers,
        Set<Integer> adaptedOneofCaseNumbers) {
        return new JsonSlots(
            model,
            customJsonNames,
            adaptedFieldNumbers,
            adaptedElementNumbers,
            adaptedMapKeyNumbers,
            adaptedMapValueNumbers,
            adaptedOneofCaseNumbers);
    }

    private static void recordEnum(Map<String, EnumModel> enums, EnumModel enumModel) {
        enums.putIfAbsent(enumModel.type.getQualifiedName().toString(), enumModel);
    }

    private static List<HashBucket> buildHashBuckets(List<Slot> slots) {
        Map<Integer, List<HashEntry>> byHash = new HashMap<>();
        for (Slot slot : slots) {
            byHash.computeIfAbsent(slot.jsonHash(), ignored -> new ArrayList<>())
                .add(new HashEntry(slot.jsonHash(), slot.nameJsonConst(), slot.index()));
            if (slot.hasDistinctProtoName()) {
                byHash.computeIfAbsent(slot.protoHash(), ignored -> new ArrayList<>())
                    .add(new HashEntry(slot.protoHash(), slot.nameProtoConst(), slot.index()));
            }
        }
        List<Integer> sortedHashes = new ArrayList<>(byHash.keySet());
        sortedHashes.sort(Integer::compare);
        List<HashBucket> buckets = new ArrayList<>(sortedHashes.size());
        for (int hash : sortedHashes) {
            buckets.add(new HashBucket(hash, List.copyOf(byHash.get(hash))));
        }
        return List.copyOf(buckets);
    }

    /**
     * Computes FNV-1a 32-bit hash over the UTF-8 bytes of {@code name}, matching
     * {@code JsonReader.hashFieldName(String)} exactly (including multi-byte UTF-8 and
     * unpaired-surrogate {@code '?'} replacement).
     */
    static int fnv1a32(String name) {
        int h = FNV1A_OFFSET_BASIS;
        int len = name.length();
        for (int i = 0; i < len; i++) {
            char c = name.charAt(i);
            if (c < 0x80) {
                h ^= c;
                h *= FNV1A_PRIME;
            } else if (c < 0x800) {
                h ^= (0xC0 | (c >>> 6));
                h *= FNV1A_PRIME;
                h ^= (0x80 | (c & 0x3F));
                h *= FNV1A_PRIME;
            } else if (Character.isSurrogate(c)) {
                if (Character.isHighSurrogate(c)
                    && i + 1 < len
                    && Character.isLowSurrogate(name.charAt(i + 1))) {
                    int cp = Character.toCodePoint(c, name.charAt(++i));
                    h ^= (0xF0 | (cp >>> 18));
                    h *= FNV1A_PRIME;
                    h ^= (0x80 | ((cp >>> 12) & 0x3F));
                    h *= FNV1A_PRIME;
                    h ^= (0x80 | ((cp >>> 6) & 0x3F));
                    h *= FNV1A_PRIME;
                    h ^= (0x80 | (cp & 0x3F));
                    h *= FNV1A_PRIME;
                } else {
                    h ^= '?';
                    h *= FNV1A_PRIME;
                }
            } else {
                h ^= (0xE0 | (c >>> 12));
                h *= FNV1A_PRIME;
                h ^= (0x80 | ((c >>> 6) & 0x3F));
                h *= FNV1A_PRIME;
                h ^= (0x80 | (c & 0x3F));
                h *= FNV1A_PRIME;
            }
        }
        return h;
    }

    /**
     * Returns {@code true} iff every UTF-16 code unit in {@code s} is US-ASCII ({@code < 0x80}).
     */
    static boolean isAscii(String s) {
        for (int i = 0, len = s.length(); i < len; i++) {
            if (s.charAt(i) >= 0x80) {
                return false;
            }
        }
        return true;
    }

    /**
     * Returns {@code true} iff {@code s} contains no unpaired UTF-16 surrogates.
     */
    static boolean hasValidUtf16(String s) {
        int len = s.length();
        for (int i = 0; i < len; i++) {
            char c = s.charAt(i);
            if (Character.isSurrogate(c)) {
                if (!Character.isHighSurrogate(c)
                    || i + 1 >= len
                    || !Character.isLowSurrogate(s.charAt(i + 1))) {
                    return false;
                }
                i++;
            }
        }
        return true;
    }

    /**
     * Escapes {@code s} as JSON string content per RFC 8259 (without surrounding quotes).
     */
    static String escapeJsonString(String s) {
        int len = s.length();
        StringBuilder sb = null;
        int last = 0;
        for (int i = 0; i < len; i++) {
            char c = s.charAt(i);
            String esc = switch (c) {
                case '"' -> "\\\"";
                case '\\' -> "\\\\";
                case '\b' -> "\\b";
                case '\f' -> "\\f";
                case '\n' -> "\\n";
                case '\r' -> "\\r";
                case '\t' -> "\\t";
                default -> c < 0x20 ? unicodeEscape(c) : null;
            };
            if (esc != null) {
                if (sb == null) {
                    sb = new StringBuilder(len + 8);
                }
                sb.append(s, last, i).append(esc);
                last = i + 1;
            }
        }
        if (sb == null) {
            return s;
        }
        return sb.append(s, last, len).toString();
    }

    private static String unicodeEscape(char c) {
        return "\\u00" + HEX_DIGITS[(c >>> 4) & 0xF] + HEX_DIGITS[c & 0xF];
    }

    List<Slot> slots() {
        return slots;
    }

    Slot slotByNumber(int fieldNumber) {
        return slotsByNumber.get(fieldNumber);
    }

    List<HashBucket> hashBuckets() {
        return hashBuckets;
    }

    int oneofCount() {
        return oneofCount;
    }

    List<EnumModel> uniqueEnums() {
        return uniqueEnums;
    }

    List<FieldModel> mapFields() {
        return mapFields;
    }

    boolean shouldSplitWrite(MessageModel model) {
        int units = 0;
        for (FieldModel field : model.fields) {
            units += fieldUnits(field);
            if (units > SPLIT_THRESHOLD) {
                return true;
            }
        }
        return false;
    }

    boolean shouldSplitRead(MessageModel model) {
        if (shouldSplitWrite(model)) {
            return true;
        }
        if (model.record && model.recordComponents.size() > SPLIT_THRESHOLD) {
            return true;
        }
        return slots.size() > SPLIT_THRESHOLD;
    }

    List<List<FieldModel>> chunkFields(List<FieldModel> fields) {
        List<List<FieldModel>> chunks = new ArrayList<>();
        List<FieldModel> current = new ArrayList<>();
        int currentUnits = 0;
        for (FieldModel field : fields) {
            int units = fieldUnits(field);
            if (!current.isEmpty() && currentUnits + units > CHUNK_SIZE) {
                chunks.add(current);
                current = new ArrayList<>();
                currentUnits = 0;
            }
            current.add(field);
            currentUnits += units;
        }
        if (!current.isEmpty()) {
            chunks.add(current);
        }
        return chunks;
    }

    private int fieldUnits(FieldModel field) {
        return switch (field.kind) {
            case ONEOF -> {
                int units = 0;
                for (OneofCaseModel c : field.oneofCases) {
                    boolean heavy = adaptedOneofCaseNumbers.contains(c.number)
                        || (c.payload != null && c.payload.kind == FieldKind.ENUM);
                    units += heavy ? 2 : 1;
                }
                yield Math.max(1, units);
            }
            case REPEATED -> {
                PrimitiveListSpec spec = PrimitiveListSpec.ofPacked(field);
                boolean dualLoop = spec != null && !field.array
                    && !javaType(field).equals(primitiveListType(spec));
                boolean adapted = adaptedElementNumbers.contains(field.number)
                    || (field.element != null && field.element.adapterType != null);
                yield (dualLoop || adapted) ? 3 : 2;
            }
            case SCALAR -> (adaptedFieldNumbers.contains(field.number)
                || (!field.optional && !field.javaOptional && field.adapterType != null)) ? 2 : 1;
            case ENUM, MESSAGE -> adaptedFieldNumbers.contains(field.number) ? 2 : 1;
            case MAP -> 1;
        };
    }

    static void instantiate(CodeBlock.Builder b, MessageModel model, boolean splitLocals) {
        Map<String, MessageModel.RecordComponentModel> recordByLocal = recordComponentsByLocal(model);
        EmitSupport.instantiate(
            b,
            model,
            (localName, unknown) -> slotExpr(localName, unknown, recordByLocal, splitLocals));
    }

    private static Map<String, MessageModel.RecordComponentModel> recordComponentsByLocal(MessageModel model) {
        if (!model.record || model.recordComponents.isEmpty()) {
            return Map.of();
        }
        Map<String, MessageModel.RecordComponentModel> map = new HashMap<>(model.recordComponents.size() * 2);
        for (MessageModel.RecordComponentModel component : model.recordComponents) {
            map.put(Names.safeLocal(component.name()), component);
        }
        return map;
    }

    private static CodeBlock slotExpr(
        String localName,
        boolean unknown,
        Map<String, MessageModel.RecordComponentModel> recordByLocal,
        boolean splitLocals) {
        if (unknown) {
            return CodeBlock.of("$T.EMPTY", UNKNOWN_FIELDS);
        }
        MessageModel.RecordComponentModel component = recordByLocal.get(localName);
        if (component != null && component.field() == null) {
            return defaultValue(component.type());
        }
        return CodeBlock.of("$L", splitLocals ? "_s." + localName : localName);
    }

    record Slot(
        int index,
        int fieldNumber,
        FieldModel field,
        OneofCaseModel oneofCase,
        int oneofIndex,
        String protoName,
        String jsonName,
        int jsonHash,
        int protoHash) {

        boolean isOneof() {
            return oneofCase != null;
        }

        boolean hasDistinctProtoName() {
            return !jsonName.equals(protoName);
        }

        String keyJsonConst() {
            return "KEY_" + fieldNumber + "_JSON";
        }

        String keyProtoConst() {
            return "KEY_" + fieldNumber + "_PROTO";
        }

        String nameJsonConst() {
            return "NAME_" + fieldNumber + "_JSON";
        }

        String nameProtoConst() {
            return "NAME_" + fieldNumber + "_PROTO";
        }

        String keyJsonLiteral() {
            return "\"" + escapeJsonString(jsonName) + "\":";
        }

        String keyProtoLiteral() {
            return "\"" + protoName + "\":";
        }
    }

    record HashEntry(int hash, String nameConst, int slotIndex) {
    }

    record HashBucket(int hash, List<HashEntry> entries) {
    }
}
