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
import com.palantir.javapoet.MethodSpec;
import com.palantir.javapoet.TypeName;
import com.palantir.javapoet.TypeSpec;
import io.github.rawvoid.protovia.processor.gen.EmitSupport;
import io.github.rawvoid.protovia.processor.gen.json.JsonMessagePlan.HashBucket;
import io.github.rawvoid.protovia.processor.gen.json.JsonMessagePlan.HashEntry;
import io.github.rawvoid.protovia.processor.model.FieldModel;

import javax.lang.model.element.Modifier;
import java.util.List;

import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.JSON_READER;
import static io.github.rawvoid.protovia.processor.gen.json.JsonGenTypes.JSON_SPI;

/**
 * Emits {@code _matchField} hash dispatch, hosts shared JSON read-shell helpers, and delegates
 * {@code readFrom} emission to POJO or immutable read emitters, mirroring
 * {@link io.github.rawvoid.protovia.processor.gen.wire.WireReadEmitter}.
 *
 * @author Rawvoid
 */
final class JsonReadEmitter {

    private JsonReadEmitter() {
    }

    static void emit(TypeSpec.Builder type, JsonMessagePlan plan) {
        for (JsonReadMode ioMode : JsonReadMode.values()) {
            emitMatchField(type, plan, ioMode);
        }
        type.addMethod(readFromDispatchSpec(plan.msgType()));
        if (plan.model().instantiation.usesLocals()) {
            JsonImmutableReadEmitter.emit(type, plan);
        } else {
            JsonPojoReadEmitter.emit(type, plan);
        }
    }

    // ---- Field name hash matching ----

    private static void emitMatchField(
        TypeSpec.Builder type, JsonMessagePlan plan, JsonReadMode ioMode) {
        List<HashBucket> buckets = plan.hashBuckets();
        MethodSpec.Builder m = MethodSpec.methodBuilder(ioMode.matchFieldMethod())
            .addModifiers(Modifier.PRIVATE, Modifier.STATIC)
            .returns(TypeName.INT)
            .addParameter(JSON_READER, "reader");
        if (buckets.isEmpty()) {
            m.addStatement("return -1");
            type.addMethod(m.build());
            return;
        }
        if (buckets.size() <= JsonMessagePlan.MATCH_SPLIT_THRESHOLD) {
            m.addCode(matchSwitch(CodeBlock.of("$T.fieldNameHash(reader)", JSON_SPI), buckets, ioMode));
            type.addMethod(m.build());
            return;
        }
        List<List<HashBucket>> chunks = EmitSupport.chunkList(buckets);
        CodeBlock.Builder b = CodeBlock.builder();
        b.addStatement("int _h = $T.fieldNameHash(reader)", JSON_SPI);
        for (int i = 0; i < chunks.size() - 1; i++) {
            b.beginControlFlow("if (_h <= $L)", chunks.get(i).getLast().hash());
            b.addStatement("return $L(reader, _h)", ioMode.matchFieldChunkMethod(i));
            b.endControlFlow();
        }
        b.addStatement("return $L(reader, _h)", ioMode.matchFieldChunkMethod(chunks.size() - 1));
        m.addCode(b.build());
        type.addMethod(m.build());

        for (int i = 0; i < chunks.size(); i++) {
            type.addMethod(matchFieldChunk(i, chunks.get(i), ioMode));
        }
    }

    private static MethodSpec matchFieldChunk(
        int index, List<HashBucket> buckets, JsonReadMode ioMode) {
        return MethodSpec.methodBuilder(ioMode.matchFieldChunkMethod(index))
            .addModifiers(Modifier.PRIVATE, Modifier.STATIC)
            .returns(TypeName.INT)
            .addParameter(JSON_READER, "reader")
            .addParameter(TypeName.INT, "_h")
            .addCode(matchSwitch(CodeBlock.of("_h"), buckets, ioMode))
            .build();
    }

    private static CodeBlock matchSwitch(
        CodeBlock hashExpr, List<HashBucket> buckets, JsonReadMode ioMode) {
        CodeBlock.Builder b = CodeBlock.builder();
        b.add("return switch ($L) {\n", hashExpr).indent();
        for (HashBucket bucket : buckets) {
            b.addStatement("case $L -> $L", bucket.hash(), bucketMatchExpr(bucket, ioMode));
        }
        b.addStatement("default -> -1");
        b.unindent().add("};\n");
        return b.build();
    }

    private static CodeBlock bucketMatchExpr(HashBucket bucket, JsonReadMode ioMode) {
        List<HashEntry> entries = bucket.entries();
        CodeBlock.Builder b = CodeBlock.builder();
        for (int i = 0; i < entries.size(); i++) {
            HashEntry entry = entries.get(i);
            if (i > 0) {
                b.add(" : ");
            }
            b.add("$L ? $L", ioMode.fieldNameEqualsExpr(entry), entry.slotIndex());
        }
        b.add(" : -1");
        return b.build();
    }

    // ---- Shared read-shell helpers ----

    static MethodSpec readFromDispatchSpec(TypeName msgType) {
        return MethodSpec.methodBuilder("readFrom")
            .addAnnotation(Override.class)
            .addModifiers(Modifier.PUBLIC)
            .returns(msgType)
            .addParameter(JSON_READER, "reader")
            .addStatement("return $T.isUtf8(reader) ? readFromUtf8(reader) : readFromStr(reader)", JSON_SPI)
            .build();
    }

    static MethodSpec readFromSpec(TypeName msgType, JsonReadMode ioMode, CodeBlock body) {
        return MethodSpec.methodBuilder(ioMode.readFromMethod())
            .addAnnotation(Override.class)
            .addModifiers(Modifier.PUBLIC)
            .returns(msgType)
            .addParameter(JSON_READER, "reader")
            .addCode(body)
            .build();
    }

    static void emitReadPrologue(
        CodeBlock.Builder b,
        int slotCount,
        int oneofCount,
        boolean declareOneofs) {
        b.addStatement("boolean _ignoreUnknown = reader.options().ignoreUnknownFields()");
        if (slotCount > 0 && slotCount <= 64) {
            b.addStatement("long _seen = 0L");
        } else if (slotCount > 64) {
            b.addStatement("long[] _seen = new long[$L]", bitsetWords(slotCount));
        }
        if (declareOneofs && oneofCount > 0) {
            if (oneofCount <= 64) {
                b.addStatement("long _oneofs = 0L");
            } else {
                b.addStatement("long[] _oneofs = new long[$L]", bitsetWords(oneofCount));
            }
        }
    }

    static List<List<FieldModel>> chunkCollections(JsonMessagePlan plan) {
        List<FieldModel> collections = plan.collectionFields();
        return collections.isEmpty() ? List.of() : EmitSupport.chunkList(collections);
    }

    static int bitsetWords(int bitCount) {
        return (bitCount + 63) >>> 6;
    }
}
