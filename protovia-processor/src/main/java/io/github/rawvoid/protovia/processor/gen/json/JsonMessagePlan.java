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

import com.palantir.javapoet.ClassName;
import com.palantir.javapoet.TypeName;
import io.github.rawvoid.protovia.processor.gen.EmitSupport;
import io.github.rawvoid.protovia.processor.model.EnumModel;
import io.github.rawvoid.protovia.processor.model.FieldKind;
import io.github.rawvoid.protovia.processor.model.FieldModel;
import io.github.rawvoid.protovia.processor.model.MessageModel;
import io.github.rawvoid.protovia.processor.model.OneofCaseModel;
import io.github.rawvoid.protovia.processor.model.PrimitiveListSpec;
import io.github.rawvoid.protovia.processor.model.ProtoIdent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.messageType;
import static io.github.rawvoid.protovia.processor.gen.EmitSupport.CHUNK_SIZE;
import static io.github.rawvoid.protovia.processor.gen.EmitSupport.SPLIT_THRESHOLD;

/**
 * Immutable two-phase planning model for Proto3 JSON codec generation ({@code XxxJsonCodec}),
 * mirroring {@link io.github.rawvoid.protovia.processor.gen.wire.WireMessagePlan}.
 *
 * <p>Precomputes all JSON codegen metadata and policy once per validated {@link MessageModel}—
 * including field slots, FNV-1a hash dispatch buckets, unique enums, map/collection inventories,
 * wide-DTO write/read chunk splits, write option flags, speculative read eligibility, and
 * resolved {@code JsonAdapter} / {@code JsonStringAdapter} bindings—so every emitter consumes
 * a single source of truth.
 *
 * @author Rawvoid
 */
public final class JsonMessagePlan {

    static final int MATCH_SPLIT_THRESHOLD = 60;
    static final int SPEC_MAX_SLOTS = 64;
    static final int SPEC_MAX_UNITS = 64;

    private static final int FNV1A_OFFSET_BASIS = 0x811c9dc5;
    private static final int FNV1A_PRIME = 0x01000193;
    private static final char[] HEX_DIGITS = "0123456789abcdef".toCharArray();

    /**
     * Precomputed JSON dispatch slot representing either a regular field or a single oneof case.
     */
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

    /**
     * Single field-name candidate within a {@link HashBucket}.
     */
    record HashEntry(int hash, String nameConst, int slotIndex) {
    }

    /**
     * Collision bucket for a single FNV-1a 32-bit field-name hash.
     */
    record HashBucket(int hash, List<HashEntry> entries) {
    }

    /**
     * Precomputed flags indicating which {@code JsonOptions} fields a {@code writeTo} method or
     * chunk needs to read.
     */
    record WriteFlags(boolean needIncDef, boolean needPresNames) {

        boolean needOpts() {
            return needIncDef || needPresNames;
        }
    }

    /**
     * Precomputed chunk of fields and its corresponding {@link WriteFlags} for split write paths.
     */
    record WriteChunk(List<FieldModel> fields, WriteFlags flags) {
    }

    private final MessageModel model;
    private final TypeName msgType;
    private final ClassName codecType;
    private final List<Slot> slots;
    private final Map<Integer, Slot> slotsByNumber;
    private final List<HashBucket> hashBuckets;
    private final int oneofCount;
    private final List<EnumModel> uniqueEnums;
    private final List<FieldModel> mapFields;
    private final List<FieldModel> collectionFields;
    private final boolean splitWrite;
    private final boolean splitRead;
    private final List<WriteChunk> writeChunks;
    private final List<List<Slot>> readChunks;
    private final WriteFlags writeFlags;
    private final boolean speculative;
    private final Map<Integer, JsonAdapterRef> fieldAdapters;
    private final Map<Integer, JsonAdapterRef> elementAdapters;
    private final Map<Integer, JsonAdapterRef> mapKeyAdapters;
    private final Map<Integer, JsonAdapterRef> mapValueAdapters;
    private final Map<Integer, JsonAdapterRef> oneofCaseAdapters;

    private JsonMessagePlan(
        MessageModel model,
        Map<Integer, String> customJsonNames,
        Map<Integer, JsonAdapterRef> fieldAdapters,
        Map<Integer, JsonAdapterRef> elementAdapters,
        Map<Integer, JsonAdapterRef> mapKeyAdapters,
        Map<Integer, JsonAdapterRef> mapValueAdapters,
        Map<Integer, JsonAdapterRef> oneofCaseAdapters) {
        this.model = model;
        this.msgType = messageType(model);
        this.codecType = ClassName.get(model.packageName, model.jsonCodecSimpleName);
        this.fieldAdapters = Map.copyOf(fieldAdapters);
        this.elementAdapters = Map.copyOf(elementAdapters);
        this.mapKeyAdapters = Map.copyOf(mapKeyAdapters);
        this.mapValueAdapters = Map.copyOf(mapValueAdapters);
        this.oneofCaseAdapters = Map.copyOf(oneofCaseAdapters);

        List<Slot> builtSlots = new ArrayList<>();
        Map<Integer, Slot> byNumber = new HashMap<>();
        Map<String, EnumModel> enums = new LinkedHashMap<>();
        List<FieldModel> maps = new ArrayList<>();
        List<FieldModel> collections = new ArrayList<>();
        int oneofs = 0;
        int totalUnits = 0;

        for (FieldModel field : model.fields) {
            if (field.isCollection()) {
                collections.add(field);
            }
            totalUnits += fieldUnits(field);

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
                    if (!this.oneofCaseAdapters.containsKey(c.number)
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
                        if (!this.fieldAdapters.containsKey(field.number) && field.enumModel != null) {
                            recordEnum(enums, field.enumModel);
                        }
                    }
                    case REPEATED -> {
                        if (!this.elementAdapters.containsKey(field.number)
                            && field.element != null
                            && field.element.kind == FieldKind.ENUM
                            && field.element.enumModel != null) {
                            recordEnum(enums, field.element.enumModel);
                        }
                    }
                    case MAP -> {
                        maps.add(field);
                        if (!this.mapValueAdapters.containsKey(field.number)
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
        this.collectionFields = List.copyOf(collections);
        this.splitWrite = totalUnits > SPLIT_THRESHOLD;
        this.splitRead = this.splitWrite
            || (model.record && model.recordComponents.size() > SPLIT_THRESHOLD)
            || this.slots.size() > SPLIT_THRESHOLD;
        this.writeFlags = computeWriteFlags(model.fields);
        this.writeChunks = this.splitWrite ? buildWriteChunks(model.fields) : List.of();
        this.readChunks = this.splitRead ? chunkSlots(this.slots) : List.of();
        this.speculative = computeSpeculative(this.splitRead, this.slots);
    }

    static JsonMessagePlan of(MessageModel model) {
        return of(model, Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of());
    }

    static JsonMessagePlan of(
        MessageModel model,
        Map<Integer, String> customJsonNames,
        Map<Integer, JsonAdapterRef> fieldAdapters,
        Map<Integer, JsonAdapterRef> elementAdapters,
        Map<Integer, JsonAdapterRef> mapKeyAdapters,
        Map<Integer, JsonAdapterRef> mapValueAdapters,
        Map<Integer, JsonAdapterRef> oneofCaseAdapters) {
        return new JsonMessagePlan(model, customJsonNames, fieldAdapters, elementAdapters,
            mapKeyAdapters, mapValueAdapters, oneofCaseAdapters);
    }

    // ---- Pure compile-time JSON hashing & encoding helpers ----

    /**
     * Computes FNV-1a 32-bit hash over the UTF-8 bytes of {@code name}, matching
     * {@code JsonSpi.hashFieldName(String)} exactly (including multi-byte UTF-8 and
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

    // ---- Planning helpers ----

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

    private WriteFlags computeWriteFlags(List<FieldModel> fields) {
        boolean needIncDef = false;
        boolean needPresNames = false;
        for (FieldModel field : fields) {
            if (field.kind == FieldKind.ONEOF) {
                for (OneofCaseModel c : field.oneofCases) {
                    if (slotsByNumber.get(c.number).hasDistinctProtoName()) {
                        needPresNames = true;
                    }
                }
                continue;
            }
            if (slotsByNumber.get(field.number).hasDistinctProtoName()) {
                needPresNames = true;
            }
            switch (field.kind) {
                case REPEATED, MAP -> needIncDef = true;
                case SCALAR, ENUM -> {
                    if (!field.optional && !field.javaOptional && !fieldAdapters.containsKey(field.number)) {
                        needIncDef = true;
                    }
                }
                case MESSAGE, ONEOF -> {
                }
            }
        }
        return new WriteFlags(needIncDef, needPresNames);
    }

    private List<WriteChunk> buildWriteChunks(List<FieldModel> fields) {
        List<WriteChunk> chunks = new ArrayList<>();
        List<FieldModel> current = new ArrayList<>();
        int currentUnits = 0;
        for (FieldModel field : fields) {
            int units = fieldUnits(field);
            if (!current.isEmpty() && currentUnits + units > CHUNK_SIZE) {
                List<FieldModel> chunkFields = List.copyOf(current);
                chunks.add(new WriteChunk(chunkFields, computeWriteFlags(chunkFields)));
                current = new ArrayList<>();
                currentUnits = 0;
            }
            current.add(field);
            currentUnits += units;
        }
        if (!current.isEmpty()) {
            List<FieldModel> chunkFields = List.copyOf(current);
            chunks.add(new WriteChunk(chunkFields, computeWriteFlags(chunkFields)));
        }
        return List.copyOf(chunks);
    }

    private static List<List<Slot>> chunkSlots(List<Slot> slots) {
        return EmitSupport.chunkList(slots).stream().map(List::copyOf).toList();
    }

    private int fieldUnits(FieldModel field) {
        return switch (field.kind) {
            case ONEOF -> {
                int units = 0;
                for (OneofCaseModel c : field.oneofCases) {
                    boolean heavy = oneofCaseAdapters.containsKey(c.number)
                        || (c.payload != null && c.payload.kind == FieldKind.ENUM);
                    units += heavy ? 2 : 1;
                }
                yield Math.max(1, units);
            }
            case REPEATED -> {
                PrimitiveListSpec spec = PrimitiveListSpec.ofPacked(field);
                boolean dualLoop = spec != null && !field.array && !PrimitiveListSpec.isConcreteList(field);
                boolean adapted = elementAdapters.containsKey(field.number)
                    || (field.element != null && field.element.adapterType != null);
                yield (dualLoop || adapted) ? 3 : 2;
            }
            case SCALAR -> (fieldAdapters.containsKey(field.number)
                || (!field.optional && !field.javaOptional && field.adapterType != null)) ? 2 : 1;
            case ENUM, MESSAGE -> fieldAdapters.containsKey(field.number) ? 2 : 1;
            case MAP -> 1;
        };
    }

    private static boolean computeSpeculative(boolean splitRead, List<Slot> slots) {
        if (splitRead || slots.isEmpty() || slots.size() > SPEC_MAX_SLOTS) {
            return false;
        }
        int units = 0;
        for (Slot slot : slots) {
            units += slot.isOneof() ? 2 : 1;
            if (units > SPEC_MAX_UNITS) {
                return false;
            }
        }
        return true;
    }

    // ---- Package-private SSOT accessors ----

    MessageModel model() {
        return model;
    }

    TypeName msgType() {
        return msgType;
    }

    ClassName codecType() {
        return codecType;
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

    List<FieldModel> collectionFields() {
        return collectionFields;
    }

    boolean splitWrite() {
        return splitWrite;
    }

    boolean splitRead() {
        return splitRead;
    }

    List<WriteChunk> writeChunks() {
        return writeChunks;
    }

    List<List<Slot>> readChunks() {
        return readChunks;
    }

    WriteFlags writeFlags() {
        return writeFlags;
    }

    boolean speculative() {
        return speculative;
    }

    JsonAdapterRef fieldAdapter(FieldModel field) {
        return fieldAdapters.get(field.number);
    }

    JsonAdapterRef elementAdapter(FieldModel field) {
        return elementAdapters.get(field.number);
    }

    JsonAdapterRef mapKeyAdapter(FieldModel field) {
        return mapKeyAdapters.get(field.number);
    }

    JsonAdapterRef mapValueAdapter(FieldModel field) {
        return mapValueAdapters.get(field.number);
    }

    JsonAdapterRef oneofCaseAdapter(OneofCaseModel c) {
        return oneofCaseAdapters.get(c.number);
    }
}
