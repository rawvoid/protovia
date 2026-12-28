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

package io.github.rawvoid.protovia.processor.gen;

import com.palantir.javapoet.CodeBlock;
import com.palantir.javapoet.MethodSpec;
import com.palantir.javapoet.TypeName;
import io.github.rawvoid.protovia.processor.model.*;
import io.github.rawvoid.protovia.wire.WireType;

import javax.lang.model.element.Modifier;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static io.github.rawvoid.protovia.processor.gen.GenTypes.*;
import static io.github.rawvoid.protovia.processor.gen.WireCodegen.*;
import static io.github.rawvoid.protovia.processor.gen.WireTypes.packedFixedWidth;
import static io.github.rawvoid.protovia.processor.gen.WireTypes.unpackedWire;
import static io.github.rawvoid.protovia.processor.model.Names.*;

/**
 * Builds enum / packed-size / map-entry helper methods for a codec.
 *
 * @author Rawvoid
 */
final class HelperEmitter {

    private HelperEmitter() {
    }

    static List<MethodSpec> helpers(MessageModel model, TypeName msgType) {
        List<MethodSpec> methods = new ArrayList<>();
        collectEnumHelpers(model, methods);
        collectPackedSizeHelpers(model, methods);
        collectUnpackedListHelpers(model, methods);
        collectMapHelpers(model, methods);
        collectUnknownExclusionHelpers(model, msgType, methods);
        collectLazyUnknownHelpers(model, methods);
        return methods;
    }

    private static void collectEnumHelpers(MessageModel model, List<MethodSpec> methods) {
        Set<String> seen = new LinkedHashSet<>();
        for (FieldModel field : model.fields) {
            collectEnums(field, seen, methods);
        }
    }

    private static void collectEnums(FieldModel field, Set<String> seen, List<MethodSpec> methods) {
        if (field.kind == FieldKind.ENUM && field.enumModel != null) {
            addEnumHelper(field.enumModel, seen, methods);
        }
        if (field.element != null) {
            collectEnums(field.element, seen, methods);
        }
        if (field.oneofCases != null) {
            for (OneofCaseModel c : field.oneofCases) {
                if (c.payload != null) {
                    collectEnums(c.payload, seen, methods);
                }
            }
        }
        if (field.mapKey != null) {
            collectEnums(field.mapKey, seen, methods);
        }
        if (field.mapValue != null) {
            collectEnums(field.mapValue, seen, methods);
        }
    }

    private static void addEnumHelper(EnumModel model, Set<String> seen, List<MethodSpec> methods) {
        String key = model.type.getQualifiedName().toString();
        if (!seen.add(key)) {
            return;
        }
        methods.add(buildEnumNumberOf(model));
        methods.add(buildEnumFrom(model));
    }

    private static MethodSpec buildEnumNumberOf(EnumModel model) {
        CodeBlock.Builder body = CodeBlock.builder();
        body.add("return switch (value) {\n");
        body.indent();
        for (EnumModel.Constant c : model.constants) {
            body.addStatement("case $L -> $L", c.name(), c.number());
        }
        if (model.unrecognized != null) {
            body.addStatement("case $L -> throw $T.encodeError($S)",
                model.unrecognized,
                PROTO_EXCEPTION,
                model.typeName + "." + model.unrecognized + " has no wire number");
        }
        body.unindent();
        body.add("};\n");
        return MethodSpec.methodBuilder(enumNumberOf(model))
            .addModifiers(Modifier.PRIVATE, Modifier.STATIC)
            .returns(TypeName.INT)
            .addParameter(enumType(model), "value")
            .addCode(body.build())
            .build();
    }

    private static MethodSpec buildEnumFrom(EnumModel model) {
        CodeBlock.Builder body = CodeBlock.builder();
        body.add("return switch (number) {\n");
        body.indent();
        for (EnumModel.Constant c : model.constants) {
            body.addStatement("case $L -> $L", c.number(), enumConstant(model, c.name()));
        }
        if (model.unrecognized != null) {
            body.addStatement("default -> $L", enumConstant(model, model.unrecognized));
        } else {
            body.addStatement("default -> null");
        }
        body.unindent();
        body.add("};\n");
        return MethodSpec.methodBuilder(enumFrom(model))
            .addModifiers(Modifier.PRIVATE, Modifier.STATIC)
            .returns(enumType(model))
            .addParameter(TypeName.INT, "number")
            .addCode(body.build())
            .build();
    }

    private static void collectPackedSizeHelpers(MessageModel model, List<MethodSpec> methods) {
        for (FieldModel field : model.fields) {
            if (field.kind != FieldKind.REPEATED || !field.packed || !field.packable() || usesPackedWire(field)) {
                continue;
            }
            CodeBlock.Builder body = CodeBlock.builder();
            int width = packedFixedWidth(field.element);
            if (width > 0) {
                if (!field.element.primitive) {
                    packedElements(body, field, false);
                }
                String count = field.array ? "values.length" : "values.size()";
                body.addStatement("return $L * $L", count, width);
            } else {
                body.addStatement("int packed = 0");
                packedElements(body, field, false);
                body.addStatement("return packed");
            }
            methods.add(MethodSpec.methodBuilder(packedSizeOf(field))
                .addModifiers(Modifier.PRIVATE, Modifier.STATIC)
                .returns(TypeName.INT)
                .addParameter(javaType(field), "values")
                .addCode(body.build())
                .build());
        }
    }

    private static void collectUnpackedListHelpers(MessageModel model, List<MethodSpec> methods) {
        for (FieldModel field : model.fields) {
            if (!needsRandomAccessDispatch(field)) {
                continue;
            }
            boolean needsCache = listSizeFallbackNeedsCache(field);
            CodeBlock.Builder sizeBody = CodeBlock.builder();
            sizeBody.addStatement("int size = 0");
            sizeBody.beginControlFlow("for ($T item : values)", javaType(field.element));
            emitUnpackedElementSize(sizeBody, field);
            sizeBody.endControlFlow();
            sizeBody.addStatement("return size");
            MethodSpec.Builder sizeMethod = MethodSpec.methodBuilder(unpackedListSizeHelper(field))
                .addModifiers(Modifier.PRIVATE, Modifier.STATIC)
                .returns(TypeName.INT)
                .addParameter(javaType(field), "values");
            if (needsCache) {
                sizeMethod.addParameter(SIZE_CACHE, "cache");
            }
            methods.add(sizeMethod.addCode(sizeBody.build()).build());

            String tag = Names.tagConstant(field.number);
            int tagValue = WireType.tag(field.number, unpackedWire(field));
            CodeBlock.Builder writeBody = CodeBlock.builder();
            writeBody.beginControlFlow("for ($T item : values)", javaType(field.element));
            emitUnpackedElementWrite(writeBody, field, tagValue, tag);
            writeBody.endControlFlow();
            methods.add(MethodSpec.methodBuilder(unpackedListWriteHelper(field))
                .addModifiers(Modifier.PRIVATE, Modifier.STATIC)
                .returns(TypeName.VOID)
                .addParameter(PROTO_WRITER, "writer")
                .addParameter(javaType(field), "values")
                .addCode(writeBody.build())
                .build());
        }
    }

    private static void collectMapHelpers(MessageModel model, List<MethodSpec> methods) {
        boolean captureUnknown = model.unknown != null;
        boolean lazyUnknown = usesLazyUnknown(model);
        for (FieldModel field : model.fields) {
            if (field.kind != FieldKind.MAP) {
                continue;
            }
            methods.add(mapEntrySize(field));
            methods.add(mapEntryWriteMethod(field));
            methods.add(mapEntryReadMethod(field, captureUnknown, lazyUnknown));
        }
    }

    private static MethodSpec mapEntrySize(FieldModel field) {
        boolean preAdaptedKey = isDeterministicAdaptedKey(field);
        CodeBlock.Builder body = CodeBlock.builder();
        body.beginControlFlow("if (k == null || v == null)");
        body.addStatement("throw $T.encodeError($S)",
            PROTO_EXCEPTION, "map entry for field " + field.name + " cannot contain null");
        body.endControlFlow();
        body.addStatement("int entrySlot = cache.reserve()");
        body.addStatement("int entrySize = 0");
        mapEntrySizeAdd(body, field.mapKey, "k", 1, "entrySize", preAdaptedKey);
        mapEntrySizeAdd(body, field.mapValue, "v", 2, "entrySize", false);
        body.addStatement("cache.set(entrySlot, entrySize)");
        body.addStatement("return entrySize");
        return MethodSpec.methodBuilder(mapEntrySizeOf(field))
            .addModifiers(Modifier.PRIVATE, Modifier.STATIC)
            .returns(TypeName.INT)
            .addParameter(mapEntryKeyParamType(field), "k")
            .addParameter(boxedType(field.mapValue), "v")
            .addParameter(SIZE_CACHE, "cache")
            .addCode(body.build())
            .build();
    }

    private static MethodSpec mapEntryWriteMethod(FieldModel field) {
        boolean preAdaptedKey = isDeterministicAdaptedKey(field);
        CodeBlock.Builder body = CodeBlock.builder();
        body.beginControlFlow("if (k == null || v == null)");
        body.addStatement("throw $T.encodeError($S)",
            PROTO_EXCEPTION, "map entry for field " + field.name + " cannot contain null");
        body.endControlFlow();
        body.addStatement("int entrySize = $T.takeSizeOrNegative(writer)", WIRE_SPI);
        body.beginControlFlow("if (entrySize < 0)");
        body.addStatement("entrySize = $L(k, v, $T.NOOP)", mapEntrySizeOf(field), SIZE_CACHE);
        body.endControlFlow();
        writeTag(body, WireType.tag(field.number, WireType.LEN), Names.tagConstant(field.number));
        body.addStatement("writer.writeUInt32NoTag(entrySize)");
        mapEntryPartWrite(body, field.mapKey, "k", 1, preAdaptedKey);
        mapEntryPartWrite(body, field.mapValue, "v", 2, false);
        return MethodSpec.methodBuilder(mapEntryWrite(field))
            .addModifiers(Modifier.PRIVATE, Modifier.STATIC)
            .returns(TypeName.VOID)
            .addParameter(PROTO_WRITER, "writer")
            .addParameter(mapEntryKeyParamType(field), "k")
            .addParameter(boxedType(field.mapValue), "v")
            .addCode(body.build())
            .build();
    }

    private static MethodSpec mapEntryReadMethod(FieldModel field, boolean captureUnknown, boolean lazyUnknown) {
        FieldModel key = field.mapKey;
        FieldModel value = field.mapValue;
        boolean keyAdapted = key.adapterType != null;
        boolean valueAdapted = value.adapterType != null;
        boolean valueEnum = value.kind == FieldKind.ENUM;
        boolean valueLazy = isLazyMapValue(value);
        boolean captureEnumUnknown = valueEnum && captureUnknown;
        boolean lazyCapture = captureEnumUnknown && lazyUnknown;
        String kLoop = keyAdapted ? "kWire" : "k";
        String vLoop = valueAdapted ? "vWire" : "v";
        CodeBlock.Builder body = CodeBlock.builder();
        body.addStatement("$T $L = $L", wireLocalType(key), kLoop, mapMissingDefault(key));
        if (valueLazy) {
            body.addStatement("$T $L = null", mapReadLocalType(value), vLoop);
        } else {
            body.addStatement("$T $L = $L", mapReadLocalType(value), vLoop, mapMissingDefault(value));
        }
        if (valueEnum) {
            body.addStatement("boolean _unknownEnum = false");
        }
        if (captureEnumUnknown) {
            body.addStatement("byte[] _entryBytes = reader.readBytes()");
            body.addStatement("reader = reader.subReader(_entryBytes)");
        } else {
            body.addStatement("int oldLimit = reader.pushLengthDelimited()");
        }
        int kTag = WireType.tag(1, unpackedWire(key));
        int vTag = WireType.tag(2, unpackedWire(value));
        body.beginControlFlow("if ($T.matchTag1(reader, $L))", WIRE_SPI, kTag);
        mapPartAssign(body, key, kLoop, false);
        body.endControlFlow();
        body.beginControlFlow("if ($T.matchTag1(reader, $L))", WIRE_SPI, vTag);
        mapPartAssign(body, value, vLoop, true);
        body.endControlFlow();
        body.beginControlFlow("if (reader.remaining() > 0)");
        body.addStatement("int tag");
        body.beginControlFlow("while ((tag = reader.readTag()) != 0)");
        body.beginControlFlow("switch (tag)");
        body.beginControlFlow("case $L ->", kTag);
        mapPartAssign(body, key, kLoop, false);
        body.endControlFlow();
        body.beginControlFlow("case $L ->", vTag);
        mapPartAssign(body, value, vLoop, false);
        body.endControlFlow();
        body.addStatement("default -> reader.skipField()");
        body.endControlFlow();
        body.endControlFlow();
        body.endControlFlow();
        if (value.kind == FieldKind.MESSAGE) {
            body.beginControlFlow("if (v == null)");
            body.addStatement("v = $L.readFrom(reader)", codecInstance(value));
            body.endControlFlow();
        }
        if (!captureEnumUnknown) {
            body.addStatement("reader.popLimit(oldLimit)");
        }
        if (valueEnum) {
            body.beginControlFlow("if (_unknownEnum)");
            if (lazyCapture) {
                body.beginControlFlow("if (_ub == null)");
                body.addStatement("_ub = $T.newBuilder(_existingUnknown)", UNKNOWN_FIELDS);
                body.endControlFlow();
                body.addStatement("_ub.mergeLengthDelimited($L, _entryBytes)",
                    Names.tagConstant(field.number));
                body.addStatement("return _ub");
            } else if (captureEnumUnknown) {
                body.addStatement("_ub.mergeLengthDelimited($L, _entryBytes)",
                    Names.tagConstant(field.number));
                body.addStatement("return");
            } else {
                body.addStatement("return");
            }
            body.endControlFlow();
        }
        if (keyAdapted) {
            body.addStatement("$T k = $L", boxedType(key), fromWire(key, CodeBlock.of("kWire")));
        }
        if (valueLazy && value.kind != FieldKind.MESSAGE) {
            body.beginControlFlow("if ($L == null)", vLoop);
            body.addStatement("$L = $L", vLoop, mapMissingDefault(value));
            body.endControlFlow();
        }
        if (valueAdapted && keyAdapted) {
            body.addStatement("$T v = $L", boxedType(value), fromWire(value, CodeBlock.of("vWire")));
            body.addStatement("target.put(k, v)");
        } else if (valueAdapted) {
            body.addStatement("target.put(k, $L)", fromWire(value, CodeBlock.of("vWire")));
        } else {
            body.addStatement("target.put(k, v)");
        }
        if (lazyCapture) {
            body.addStatement("return _ub");
        }
        MethodSpec.Builder method = MethodSpec.methodBuilder(mapEntryRead(field))
            .addModifiers(Modifier.PRIVATE, Modifier.STATIC)
            .returns(lazyCapture ? UNKNOWN_FIELDS_BUILDER : TypeName.VOID)
            .addParameter(PROTO_READER, "reader")
            .addParameter(javaType(field), "target");
        if (captureEnumUnknown) {
            method.addParameter(UNKNOWN_FIELDS_BUILDER, "_ub");
        }
        if (lazyCapture) {
            method.addParameter(UNKNOWN_FIELDS, "_existingUnknown");
        }
        return method.addCode(body.build()).build();
    }

    private static void collectUnknownExclusionHelpers(
        MessageModel model, TypeName msgType, List<MethodSpec> methods) {
        if (model.unknown == null || countUnknownEnumExclusions(model) == 0) {
            return;
        }
        List<FieldModel> exclFields = unknownExclusionFields(model);
        List<List<FieldModel>> chunks = chunkFields(exclFields);
        if (chunks.size() <= 1) {
            CodeBlock.Builder body = CodeBlock.builder();
            body.addStatement("int _exclN = 0");
            emitUnknownExclusionChecks(body, exclFields, true);
            body.addStatement("return _exclN");
            methods.add(MethodSpec.methodBuilder("_collectExcludedEnums")
                .addModifiers(Modifier.PRIVATE, Modifier.STATIC)
                .returns(TypeName.INT)
                .addParameter(msgType, "value")
                .addParameter(INT_ARRAY, "_excl")
                .addCode(body.build())
                .build());
            return;
        }
        CodeBlock.Builder main = CodeBlock.builder();
        main.addStatement("int _exclN = 0");
        for (int i = 0; i < chunks.size(); i++) {
            main.addStatement("_exclN = _collectExcludedEnums_$L(value, _excl, _exclN)", i);
        }
        main.addStatement("return _exclN");
        methods.add(MethodSpec.methodBuilder("_collectExcludedEnums")
            .addModifiers(Modifier.PRIVATE, Modifier.STATIC)
            .returns(TypeName.INT)
            .addParameter(msgType, "value")
            .addParameter(INT_ARRAY, "_excl")
            .addCode(main.build())
            .build());
        for (int i = 0; i < chunks.size(); i++) {
            CodeBlock.Builder chunkBody = CodeBlock.builder();
            emitUnknownExclusionChecks(chunkBody, chunks.get(i), true);
            chunkBody.addStatement("return _exclN");
            methods.add(MethodSpec.methodBuilder("_collectExcludedEnums_" + i)
                .addModifiers(Modifier.PRIVATE, Modifier.STATIC)
                .returns(TypeName.INT)
                .addParameter(msgType, "value")
                .addParameter(INT_ARRAY, "_excl")
                .addParameter(TypeName.INT, "_exclN")
                .addCode(chunkBody.build())
                .build());
        }
    }

    private static void collectLazyUnknownHelpers(MessageModel model, List<MethodSpec> methods) {
        if (!usesLazyUnknown(model)) {
            return;
        }
        boolean needsMergeVarint = false;
        boolean needsRemoveField = false;
        boolean needsRemoveFields = false;
        for (FieldModel field : model.fields) {
            if (field.kind == FieldKind.ENUM) {
                needsMergeVarint = true;
                needsRemoveField = true;
            } else if (field.kind == FieldKind.REPEATED && field.element.kind == FieldKind.ENUM) {
                needsMergeVarint = true;
            } else if (field.kind == FieldKind.ONEOF) {
                int enumCount = oneofEnumNumbers(field).size();
                if (enumCount > 0) {
                    needsMergeVarint = true;
                }
                if (enumCount == 1 || enumCount == 2) {
                    needsRemoveField = true;
                }
                if (enumCount >= 2) {
                    needsRemoveFields = true;
                }
            }
        }
        if (needsMergeVarint) {
            CodeBlock.Builder body = CodeBlock.builder();
            body.beginControlFlow("if (ub == null)");
            body.addStatement("ub = $T.newBuilder(existing)", UNKNOWN_FIELDS);
            body.endControlFlow();
            body.addStatement("return ub.mergeVarint(tag, value)");
            methods.add(MethodSpec.methodBuilder("_mergeUnknownVarint")
                .addModifiers(Modifier.PRIVATE, Modifier.STATIC)
                .returns(UNKNOWN_FIELDS_BUILDER)
                .addParameter(UNKNOWN_FIELDS_BUILDER, "ub")
                .addParameter(UNKNOWN_FIELDS, "existing")
                .addParameter(TypeName.INT, "tag")
                .addParameter(TypeName.INT, "value")
                .addCode(body.build())
                .build());
        }
        if (needsRemoveField) {
            CodeBlock.Builder body = CodeBlock.builder();
            body.beginControlFlow("if (ub == null)");
            body.beginControlFlow("if (existing == null || existing.isEmpty())");
            body.addStatement("return null");
            body.endControlFlow();
            body.addStatement("ub = $T.newBuilder(existing)", UNKNOWN_FIELDS);
            body.endControlFlow();
            body.addStatement("return ub.removeField(fieldNumber)");
            methods.add(MethodSpec.methodBuilder("_removeUnknownField")
                .addModifiers(Modifier.PRIVATE, Modifier.STATIC)
                .returns(UNKNOWN_FIELDS_BUILDER)
                .addParameter(UNKNOWN_FIELDS_BUILDER, "ub")
                .addParameter(UNKNOWN_FIELDS, "existing")
                .addParameter(TypeName.INT, "fieldNumber")
                .addCode(body.build())
                .build());
        }
        if (needsRemoveFields) {
            CodeBlock.Builder body = CodeBlock.builder();
            body.beginControlFlow("if (ub == null)");
            body.beginControlFlow("if (existing == null || existing.isEmpty())");
            body.addStatement("return null");
            body.endControlFlow();
            body.addStatement("ub = $T.newBuilder(existing)", UNKNOWN_FIELDS);
            body.endControlFlow();
            body.addStatement("return ub.removeFields(fieldNumbers)");
            methods.add(MethodSpec.methodBuilder("_removeUnknownFields")
                .addModifiers(Modifier.PRIVATE, Modifier.STATIC)
                .returns(UNKNOWN_FIELDS_BUILDER)
                .addParameter(UNKNOWN_FIELDS_BUILDER, "ub")
                .addParameter(UNKNOWN_FIELDS, "existing")
                .addParameter(INT_ARRAY, "fieldNumbers")
                .addCode(body.build())
                .build());
        }
    }
}
