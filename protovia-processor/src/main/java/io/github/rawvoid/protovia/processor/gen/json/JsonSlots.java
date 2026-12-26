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
import com.palantir.javapoet.TypeName;
import io.github.rawvoid.protovia.ProtoType;
import io.github.rawvoid.protovia.processor.model.AccessKind;
import io.github.rawvoid.protovia.processor.model.EnumModel;
import io.github.rawvoid.protovia.processor.model.FieldKind;
import io.github.rawvoid.protovia.processor.model.FieldModel;
import io.github.rawvoid.protovia.processor.model.Instantiation;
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

import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.UNKNOWN_FIELDS;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.defaultValue;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.javaType;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.messageType;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.primitiveListType;

/**
 * Precomputed JSON field slots, FNV-1a dispatch buckets, feature queries, chunking limits,
 * and shared codegen helpers for a {@link MessageModel}.
 *
 * @author Rawvoid
 */
final class JsonSlots {

    static final int SPLIT_THRESHOLD = 80;
    static final int CHUNK_SIZE = 40;
    static final int MATCH_SPLIT_THRESHOLD = 60;

    private static final int FNV1A_OFFSET_BASIS = 0x811c9dc5;
    private static final int FNV1A_PRIME = 0x01000193;

    private final List<Slot> slots;
    private final List<HashBucket> hashBuckets;
    private final int oneofCount;
    private final boolean hasStringKeyMap;
    private final List<EnumModel> uniqueEnums;
    private final List<FieldModel> mapFields;

    JsonSlots(MessageModel model) {
        List<Slot> builtSlots = new ArrayList<>();
        Map<String, EnumModel> enums = new LinkedHashMap<>();
        List<FieldModel> maps = new ArrayList<>();
        int oneofs = 0;
        boolean stringKeyMap = false;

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
                    if (c.payload != null && c.payload.kind == FieldKind.ENUM && c.payload.enumModel != null) {
                        recordEnum(enums, c.payload.enumModel);
                    }
                }
            } else {
                String protoName = field.exportName();
                String jsonName = ProtoIdent.toJsonName(protoName);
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
                switch (field.kind) {
                    case ENUM -> {
                        if (field.enumModel != null) {
                            recordEnum(enums, field.enumModel);
                        }
                    }
                    case REPEATED -> {
                        if (field.element != null && field.element.kind == FieldKind.ENUM
                            && field.element.enumModel != null) {
                            recordEnum(enums, field.element.enumModel);
                        }
                    }
                    case MAP -> {
                        maps.add(field);
                        if (field.mapKey != null && field.mapKey.protoType == ProtoType.STRING) {
                            stringKeyMap = true;
                        }
                        if (field.mapValue != null && field.mapValue.kind == FieldKind.ENUM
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
        this.hashBuckets = buildHashBuckets(this.slots);
        this.oneofCount = oneofs;
        this.hasStringKeyMap = stringKeyMap;
        this.uniqueEnums = List.copyOf(enums.values());
        this.mapFields = List.copyOf(maps);
    }

    static JsonSlots of(MessageModel model) {
        return new JsonSlots(model);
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

    List<Slot> slots() {
        return slots;
    }

    List<HashBucket> hashBuckets() {
        return hashBuckets;
    }

    int oneofCount() {
        return oneofCount;
    }

    boolean hasEnum() {
        return !uniqueEnums.isEmpty();
    }

    boolean hasStringKeyMap() {
        return hasStringKeyMap;
    }

    boolean hasAnyAsciiConstants() {
        return !slots.isEmpty() || hasEnum();
    }

    List<EnumModel> uniqueEnums() {
        return uniqueEnums;
    }

    List<FieldModel> mapFields() {
        return mapFields;
    }

    static boolean shouldSplitWrite(MessageModel model) {
        int units = 0;
        for (FieldModel field : model.fields) {
            units += fieldUnits(field);
            if (units > SPLIT_THRESHOLD) {
                return true;
            }
        }
        return false;
    }

    static boolean shouldSplitRead(MessageModel model) {
        if (shouldSplitWrite(model)) {
            return true;
        }
        if (model.record && model.recordComponents.size() > SPLIT_THRESHOLD) {
            return true;
        }
        return countSlots(model) > SPLIT_THRESHOLD;
    }

    static List<List<FieldModel>> chunkFields(List<FieldModel> fields) {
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

    static List<List<Slot>> chunkSlots(List<Slot> slots) {
        return chunkList(slots);
    }

    static <T> List<List<T>> chunkList(List<T> items) {
        List<List<T>> chunks = new ArrayList<>();
        for (int i = 0; i < items.size(); i += CHUNK_SIZE) {
            chunks.add(items.subList(i, Math.min(i + CHUNK_SIZE, items.size())));
        }
        return chunks;
    }

    private static int fieldUnits(FieldModel field) {
        return switch (field.kind) {
            case ONEOF -> {
                int units = 0;
                for (OneofCaseModel c : field.oneofCases) {
                    units += (c.payload != null && c.payload.kind == FieldKind.ENUM) ? 2 : 1;
                }
                yield Math.max(1, units);
            }
            case REPEATED -> {
                PrimitiveListSpec spec = PrimitiveListSpec.ofPacked(field);
                boolean dualLoop = spec != null && !field.array
                    && !javaType(field).equals(primitiveListType(spec));
                boolean adapted = field.element != null && field.element.adapterType != null;
                yield (dualLoop || adapted) ? 3 : 2;
            }
            case SCALAR -> (!field.optional && !field.javaOptional && field.adapterType != null) ? 2 : 1;
            case ENUM, MAP, MESSAGE -> 1;
        };
    }

    private static int countSlots(MessageModel model) {
        int count = 0;
        for (FieldModel field : model.fields) {
            count += field.kind == FieldKind.ONEOF ? field.oneofCases.size() : 1;
        }
        return count;
    }

    static boolean isCollection(FieldModel field) {
        return (field.kind == FieldKind.REPEATED && !field.array) || field.kind == FieldKind.MAP;
    }

    static void assign(CodeBlock.Builder b, FieldModel field, String target, Object expr) {
        if (field.accessKind == AccessKind.FIELD) {
            b.addStatement("$L = $L", field.accessOn(target), expr);
        } else {
            b.addStatement("$L.$L($L)", target, field.setterName, expr);
        }
    }

    static void instantiate(CodeBlock.Builder b, MessageModel model, boolean splitLocals) {
        TypeName msgType = messageType(model);
        Map<String, MessageModel.RecordComponentModel> recordByLocal = recordComponentsByLocal(model);
        switch (model.instantiation) {
            case Instantiation.Constructor(var ctorSlots) -> {
                List<CodeBlock> args = new ArrayList<>(ctorSlots.size());
                for (Instantiation.Slot slot : ctorSlots) {
                    args.add(slotExpr(slot.localName(), slot.unknown(), recordByLocal, splitLocals));
                }
                b.addStatement("return new $T($L)", msgType, CodeBlock.join(args, ", "));
            }
            case Instantiation.Factory(var method, var factorySlots) -> {
                List<CodeBlock> args = new ArrayList<>(factorySlots.size());
                for (Instantiation.Slot slot : factorySlots) {
                    args.add(slotExpr(slot.localName(), slot.unknown(), recordByLocal, splitLocals));
                }
                b.addStatement("return $T.$L($L)", msgType, method, CodeBlock.join(args, ", "));
            }
            case Instantiation.Builder(var factory, var nested, var build, var bindings) -> {
                if (factory != null && !factory.isEmpty()) {
                    b.addStatement("var builder = $T.$L()", msgType, factory);
                } else {
                    b.addStatement("var builder = new $T.$L()", msgType, nested);
                }
                for (Instantiation.BuilderBinding binding : bindings) {
                    b.addStatement("builder.$L($L)",
                        binding.setterName(),
                        slotExpr(binding.localName(), binding.unknown(), recordByLocal, splitLocals));
                }
                b.addStatement("return builder.$L()", build);
            }
            case Instantiation.Mutable() -> throw new IllegalStateException(
                "locals path requires a constructor, factory, or builder");
        }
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
            return "\"" + jsonName + "\":";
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
