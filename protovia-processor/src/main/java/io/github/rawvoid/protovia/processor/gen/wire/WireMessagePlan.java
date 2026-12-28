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

package io.github.rawvoid.protovia.processor.gen.wire;

import com.palantir.javapoet.ClassName;
import com.palantir.javapoet.TypeName;
import io.github.rawvoid.protovia.processor.gen.EmitSupport;
import io.github.rawvoid.protovia.processor.model.CollectionKind;
import io.github.rawvoid.protovia.processor.model.FieldKind;
import io.github.rawvoid.protovia.processor.model.FieldModel;
import io.github.rawvoid.protovia.processor.model.MessageModel;
import io.github.rawvoid.protovia.processor.model.Names;
import io.github.rawvoid.protovia.processor.model.OneofCaseModel;
import io.github.rawvoid.protovia.processor.model.PrimitiveListSpec;
import io.github.rawvoid.protovia.wire.WireType;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.ARRAY_LIST;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.LINKED_LIST;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.javaType;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.messageType;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.primitiveListType;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.rawTypeName;
import static io.github.rawvoid.protovia.processor.gen.EmitSupport.CHUNK_SIZE;
import static io.github.rawvoid.protovia.processor.gen.EmitSupport.SPLIT_THRESHOLD;

/**
 * Immutable two-phase planning model for binary protobuf codec generation ({@code XxxProtoCodec}),
 * mirroring {@link io.github.rawvoid.protovia.processor.gen.json.JsonMessagePlan}.
 *
 * <p>Computes all wire codegen policy once per {@link MessageModel}—including tag constants,
 * 2-byte little-endian tag eligibility, {@code SizeCache} requirements, lazy unknown-field
 * capture, wide-DTO chunk splits, speculative POJO matching steps, and list traversal
 * strategies—so every emitter consumes a single source of truth.
 *
 * @author Rawvoid
 */
public final class WireMessagePlan {

    /**
     * Traversal strategy for unpacked repeated fields during {@code computeSize} / {@code writeTo}.
     */
    public enum ListRandomAccessStrategy {
        /** Known {@code RandomAccess} list ({@code ArrayList} or concrete {@code *ArrayList}): direct indexed loop. */
        DIRECT_RANDOM_ACCESS,
        /** Non-list, array, or known sequential list ({@code LinkedList}): direct enhanced-for loop. */
        DIRECT_SEQUENTIAL,
        /** Polymorphic {@code List}: {@code instanceof RandomAccess} fast loop + outlined fallback helper. */
        DISPATCH_WITH_FALLBACK,
        /** Not an unpacked repeated field (packed repeated or non-repeated). */
        NONE
    }

    /**
     * Precomputed wire policy for a single {@code @ProtoOneof.Case}.
     *
     * @param oneofCase     underlying case model
     * @param number        protobuf field number
     * @param tag           full protobuf wire tag
     * @param tagConst      constant name ({@code TAG_<n>})
     * @param tagLeConst    2-byte LE constant name ({@code TAG_<n>_LE}), or {@code null} when not emitted
     * @param cachesIntSize {@code true} if case caches a nested message length in {@code SizeCache}
     * @param cachesObject  {@code true} if case caches an adapted reference wire value in {@code SizeCache}
     */
    public record WireOneofCasePlan(
        OneofCaseModel oneofCase,
        int number,
        int tag,
        String tagConst,
        String tagLeConst,
        boolean cachesIntSize,
        boolean cachesObject) {

        /**
         * @return {@code true} if encoding this case uses {@code SizeCache}
         */
        public boolean needsSizeCache() {
            return cachesIntSize || cachesObject;
        }
    }

    /**
     * Precomputed wire policy for a single {@link FieldModel}.
     *
     * @param field                    underlying field model
     * @param writesPacked             {@code true} when serialized as a packed LEN chunk
     * @param unpackedTag              unpacked wire tag ({@code 0} for oneofs)
     * @param packedTag                packed LEN wire tag ({@code 0} when not packable)
     * @param unpackedTagConst         {@code TAG_<n>} constant name ({@code null} for oneofs)
     * @param packedTagConst           {@code TAG_<n>_PACKED} constant name ({@code null} when not packable)
     * @param unpackedLeConst          {@code TAG_<n>_LE} constant name, or {@code null} when not emitted
     * @param packedLeConst            {@code TAG_<n>_PACKED_LE} constant name, or {@code null} when not emitted
     * @param usesPackedWire           {@code true} when {@code PackedWire} bulk kernels apply
     * @param cachesPackedSize         {@code true} when packed byte length is variable and cached in {@code SizeCache}
     * @param cachesIntSize            {@code true} when field reserves/pushes int sizes in {@code SizeCache}
     * @param cachesObject             {@code true} when field pushes cached objects into {@code SizeCache}
     * @param listFallbackNeedsCache   {@code true} when {@code _sizeList_<n>} fallback needs {@code SizeCache}
     * @param listRandomAccessStrategy unpacked repeated traversal strategy
     * @param oneofCasePlans           immutable case plans (empty for non-oneofs)
     * @param oneofEnumNumbers         field numbers of enum cases within a oneof (empty for non-oneofs)
     */
    public record WireFieldPlan(
        FieldModel field,
        boolean writesPacked,
        int unpackedTag,
        int packedTag,
        String unpackedTagConst,
        String packedTagConst,
        String unpackedLeConst,
        String packedLeConst,
        boolean usesPackedWire,
        boolean cachesPackedSize,
        boolean cachesIntSize,
        boolean cachesObject,
        boolean listFallbackNeedsCache,
        ListRandomAccessStrategy listRandomAccessStrategy,
        List<WireOneofCasePlan> oneofCasePlans,
        List<Integer> oneofEnumNumbers) {

        /**
         * @return {@code true} if encoding this field uses {@code SizeCache}
         */
        public boolean needsSizeCache() {
            return cachesIntSize || cachesObject;
        }

        /**
         * @return {@code true} if this repeated field accepts packed wire input
         */
        public boolean acceptsPacked() {
            return packedTagConst != null;
        }
    }

    /**
     * One canonical ascending wire-number step in speculative POJO decoding.
     *
     * @param number         wire field number
     * @param fieldPlan      owning field plan
     * @param oneofCasePlan  oneof case plan, or {@code null} for regular fields
     */
    public record SpecStep(int number, WireFieldPlan fieldPlan, WireOneofCasePlan oneofCasePlan) {
    }

    private final MessageModel model;
    private final TypeName msgType;
    private final ClassName codecType;
    private final List<WireFieldPlan> fieldPlans;
    private final boolean split;
    private final boolean splitRead;
    private final List<List<WireFieldPlan>> fieldChunks;
    private final List<List<WireFieldPlan>> readChunks;
    private final boolean outlineUnknown;
    private final int maxUnknownExclusions;
    private final List<WireFieldPlan> unknownExclusionFields;
    private final boolean usesLazyUnknown;
    private final boolean needsSizeCache;
    private final boolean speculativePojo;
    private final List<SpecStep> specSteps;
    private final List<WireFieldPlan> arrayFields;
    private final List<WireFieldPlan> collectionFields;
    private final boolean hasArrays;

    private WireMessagePlan(
        MessageModel model,
        TypeName msgType,
        ClassName codecType,
        List<WireFieldPlan> fieldPlans,
        boolean split,
        boolean splitRead,
        List<List<WireFieldPlan>> fieldChunks,
        List<List<WireFieldPlan>> readChunks,
        boolean outlineUnknown,
        int maxUnknownExclusions,
        List<WireFieldPlan> unknownExclusionFields,
        boolean usesLazyUnknown,
        boolean needsSizeCache,
        boolean speculativePojo,
        List<SpecStep> specSteps,
        List<WireFieldPlan> arrayFields,
        List<WireFieldPlan> collectionFields) {
        this.model = model;
        this.msgType = msgType;
        this.codecType = codecType;
        this.fieldPlans = fieldPlans;
        this.split = split;
        this.splitRead = splitRead;
        this.fieldChunks = fieldChunks;
        this.readChunks = readChunks;
        this.outlineUnknown = outlineUnknown;
        this.maxUnknownExclusions = maxUnknownExclusions;
        this.unknownExclusionFields = unknownExclusionFields;
        this.usesLazyUnknown = usesLazyUnknown;
        this.needsSizeCache = needsSizeCache;
        this.speculativePojo = speculativePojo;
        this.specSteps = specSteps;
        this.arrayFields = arrayFields;
        this.collectionFields = collectionFields;
        this.hasArrays = !arrayFields.isEmpty();
    }

    /**
     * Builds an immutable {@link WireMessagePlan} for {@code model}.
     *
     * @param model parsed message model
     * @return precomputed wire codegen plan
     */
    public static WireMessagePlan of(MessageModel model) {
        TypeName msgType = messageType(model);
        ClassName codecType = ClassName.get(model.packageName, model.protoCodecSimpleName);

        List<WireFieldPlan> fieldPlans = new ArrayList<>(model.fields.size());
        List<WireFieldPlan> arrayFields = new ArrayList<>();
        List<WireFieldPlan> collectionFields = new ArrayList<>();
        List<WireFieldPlan> unknownExclusionFields = new ArrayList<>();
        int maxUnknownExclusions = 0;
        int totalUnits = 0;

        for (FieldModel field : model.fields) {
            WireFieldPlan fp = planField(field);
            fieldPlans.add(fp);
            totalUnits += fieldUnits(field);
            if (field.array) {
                arrayFields.add(fp);
            }
            if (EmitSupport.isCollection(field)) {
                collectionFields.add(fp);
            }
            if (field.kind == FieldKind.ENUM) {
                unknownExclusionFields.add(fp);
                maxUnknownExclusions++;
            } else if (field.kind == FieldKind.ONEOF && !fp.oneofEnumNumbers().isEmpty()) {
                unknownExclusionFields.add(fp);
                maxUnknownExclusions += fp.oneofEnumNumbers().size();
            }
        }

        List<WireFieldPlan> immutableFieldPlans = List.copyOf(fieldPlans);
        boolean split = totalUnits > SPLIT_THRESHOLD;
        boolean splitRead = split || (model.record && model.recordComponents.size() > SPLIT_THRESHOLD);
        List<List<WireFieldPlan>> chunks = (split || splitRead)
            ? chunkFieldPlans(immutableFieldPlans)
            : List.of();
        List<List<WireFieldPlan>> fieldChunks = split ? chunks : List.of();
        List<List<WireFieldPlan>> readChunks = splitRead ? chunks : List.of();

        boolean outlineUnknown = model.unknown != null && (split || maxUnknownExclusions > 0);
        boolean usesLazyUnknown = model.unknown != null && (model.instantiation.usesLocals() || !splitRead);
        boolean needsSizeCache = immutableFieldPlans.stream().anyMatch(WireFieldPlan::needsSizeCache);

        List<SpecStep> specSteps = buildSpecSteps(immutableFieldPlans);
        boolean speculativePojo = !model.instantiation.usesLocals()
            && !splitRead
            && !immutableFieldPlans.isEmpty()
            && arrayFields.isEmpty()
            && allStepsOneOrTwoByte(specSteps);

        return new WireMessagePlan(
            model,
            msgType,
            codecType,
            immutableFieldPlans,
            split,
            splitRead,
            fieldChunks,
            readChunks,
            outlineUnknown,
            maxUnknownExclusions,
            List.copyOf(unknownExclusionFields),
            usesLazyUnknown,
            needsSizeCache,
            speculativePojo,
            specSteps,
            List.copyOf(arrayFields),
            List.copyOf(collectionFields));
    }

    private static WireFieldPlan planField(FieldModel field) {
        if (field.kind == FieldKind.ONEOF) {
            List<WireOneofCasePlan> casePlans = new ArrayList<>(field.oneofCases.size());
            List<Integer> enumNums = new ArrayList<>();
            boolean cachesInt = false;
            boolean cachesObj = false;
            for (OneofCaseModel c : field.oneofCases) {
                int tag = WireType.tag(c.number, WireExprs.oneofWire(c));
                String leConst = WireExprs.isTwoByteTag(tag) ? c.tagConstant + "_LE" : null;
                boolean cInt = !c.empty()
                    && c.payload.kind == FieldKind.MESSAGE
                    && WireExprs.cachesMessageSize(c.payload);
                boolean cObj = !c.empty()
                    && c.payload.kind == FieldKind.SCALAR
                    && WireExprs.cachesAdaptedWire(c.payload);
                casePlans.add(new WireOneofCasePlan(c, c.number, tag, c.tagConstant, leConst, cInt, cObj));
                if (c.payload != null && c.payload.kind == FieldKind.ENUM) {
                    enumNums.add(c.number);
                }
                cachesInt |= cInt;
                cachesObj |= cObj;
            }
            return new WireFieldPlan(
                field,
                false,
                0,
                0,
                null,
                null,
                null,
                null,
                false,
                false,
                cachesInt,
                cachesObj,
                false,
                ListRandomAccessStrategy.NONE,
                List.copyOf(casePlans),
                List.copyOf(enumNums));
        }

        boolean acceptsPacked = field.kind == FieldKind.REPEATED && field.packable();
        boolean writesPacked = acceptsPacked && field.packed;
        int unpackedTag = WireType.tag(field.number, WireExprs.unpackedWire(field));
        int packedTag = acceptsPacked ? WireType.tag(field.number, WireType.LEN) : 0;
        String unpackedTagConst = Names.tagConstant(field.number);
        String packedTagConst = acceptsPacked ? unpackedTagConst + "_PACKED" : null;
        String unpackedLeConst = !writesPacked && WireExprs.isTwoByteTag(unpackedTag)
            ? unpackedTagConst + "_LE"
            : null;
        String packedLeConst = writesPacked && WireExprs.isTwoByteTag(packedTag)
            ? packedTagConst + "_LE"
            : null;
        boolean usesPackedWire = WireExprs.usesPackedWire(field);
        boolean cachesPackedSize = writesPacked && WireExprs.cachesPackedSize(field);

        ListRandomAccessStrategy strategy = listRandomAccessStrategy(field, writesPacked);
        boolean cachesInt = computeCachesIntSize(field, cachesPackedSize);
        boolean cachesObj = computeCachesObject(field);
        boolean listFallbackNeedsCache = strategy == ListRandomAccessStrategy.DISPATCH_WITH_FALLBACK
            && (cachesInt || cachesObj);

        return new WireFieldPlan(
            field,
            writesPacked,
            unpackedTag,
            packedTag,
            unpackedTagConst,
            packedTagConst,
            unpackedLeConst,
            packedLeConst,
            usesPackedWire,
            cachesPackedSize,
            cachesInt,
            cachesObj,
            listFallbackNeedsCache,
            strategy,
            List.of(),
            List.of());
    }

    private static ListRandomAccessStrategy listRandomAccessStrategy(FieldModel field, boolean writesPacked) {
        if (field.kind != FieldKind.REPEATED || writesPacked) {
            return ListRandomAccessStrategy.NONE;
        }
        if (field.collectionKind == CollectionKind.LIST && !field.array) {
            if (isKnownRandomAccessList(field)) {
                return ListRandomAccessStrategy.DIRECT_RANDOM_ACCESS;
            }
            if (isKnownNonRandomAccessList(field)) {
                return ListRandomAccessStrategy.DIRECT_SEQUENTIAL;
            }
            return ListRandomAccessStrategy.DISPATCH_WITH_FALLBACK;
        }
        return ListRandomAccessStrategy.DIRECT_SEQUENTIAL;
    }

    private static boolean isKnownRandomAccessList(FieldModel field) {
        TypeName raw = rawTypeName(javaType(field));
        if (ARRAY_LIST.equals(raw)) {
            return true;
        }
        PrimitiveListSpec spec = PrimitiveListSpec.of(field);
        return spec != null && primitiveListType(spec).equals(raw);
    }

    private static boolean isKnownNonRandomAccessList(FieldModel field) {
        return LINKED_LIST.equals(rawTypeName(javaType(field)));
    }

    private static boolean computeCachesIntSize(FieldModel field, boolean cachesPackedSize) {
        return switch (field.kind) {
            case MESSAGE -> WireExprs.cachesMessageSize(field);
            case MAP -> true;
            case REPEATED -> cachesPackedSize
                || (field.element.kind == FieldKind.MESSAGE && WireExprs.cachesMessageSize(field.element));
            case SCALAR, ENUM, ONEOF -> false;
        };
    }

    private static boolean computeCachesObject(FieldModel field) {
        return switch (field.kind) {
            case SCALAR -> WireExprs.cachesAdaptedWire(field);
            case REPEATED -> field.element.kind == FieldKind.SCALAR && WireExprs.cachesAdaptedWire(field.element);
            case MAP -> field.deterministic
                || WireExprs.cachesAdaptedWire(field.mapKey)
                || (field.mapValue.kind == FieldKind.SCALAR && WireExprs.cachesAdaptedWire(field.mapValue));
            case MESSAGE, ENUM, ONEOF -> false;
        };
    }

    private static List<SpecStep> buildSpecSteps(List<WireFieldPlan> fieldPlans) {
        List<SpecStep> steps = new ArrayList<>();
        for (WireFieldPlan fp : fieldPlans) {
            if (fp.field().kind == FieldKind.ONEOF) {
                for (WireOneofCasePlan cp : fp.oneofCasePlans()) {
                    steps.add(new SpecStep(cp.number(), fp, cp));
                }
            } else {
                steps.add(new SpecStep(fp.field().number, fp, null));
            }
        }
        steps.sort(Comparator.comparingInt(SpecStep::number));
        return List.copyOf(steps);
    }

    private static boolean allStepsOneOrTwoByte(List<SpecStep> steps) {
        for (SpecStep step : steps) {
            int tag = step.oneofCasePlan() != null
                ? step.oneofCasePlan().tag()
                : (step.fieldPlan().writesPacked() ? step.fieldPlan().packedTag() : step.fieldPlan().unpackedTag());
            if (!WireExprs.isOneOrTwoByteTag(tag)) {
                return false;
            }
        }
        return true;
    }

    static List<List<WireFieldPlan>> chunkFieldPlans(List<WireFieldPlan> plans) {
        List<List<WireFieldPlan>> chunks = new ArrayList<>();
        List<WireFieldPlan> current = new ArrayList<>();
        int currentUnits = 0;
        for (WireFieldPlan fp : plans) {
            int units = fieldUnits(fp.field());
            if (!current.isEmpty() && currentUnits + units > CHUNK_SIZE) {
                chunks.add(List.copyOf(current));
                current = new ArrayList<>();
                currentUnits = 0;
            }
            current.add(fp);
            currentUnits += units;
        }
        if (!current.isEmpty()) {
            chunks.add(List.copyOf(current));
        }
        return List.copyOf(chunks);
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
                if (field.packable()) {
                    yield field.array && field.element.kind == FieldKind.ENUM ? 4 : 3;
                }
                yield field.array || (field.element != null && field.element.kind == FieldKind.MESSAGE) ? 2 : 1;
            }
            case MAP -> field.deterministic ? 2 : 1;
            case SCALAR, ENUM, MESSAGE -> 1;
        };
    }

    /** @return source message model */
    public MessageModel model() {
        return model;
    }

    /** @return JavaPoet type name of the entity message */
    public TypeName msgType() {
        return msgType;
    }

    /** @return JavaPoet class name of the generated {@code XxxProtoCodec} */
    public ClassName codecType() {
        return codecType;
    }

    /** @return per-field wire plans in model order */
    public List<WireFieldPlan> fieldPlans() {
        return fieldPlans;
    }

    /** @return {@code true} if {@code computeSize} and {@code writeTo} are split into chunks */
    public boolean split() {
        return split;
    }

    /** @return {@code true} if {@code mergeFrom} is split into chunks */
    public boolean splitRead() {
        return splitRead;
    }

    /** @return chunked field plans for split {@code computeSize} / {@code writeTo} */
    public List<List<WireFieldPlan>> fieldChunks() {
        return fieldChunks;
    }

    /** @return chunked field plans for split {@code mergeFrom} */
    public List<List<WireFieldPlan>> readChunks() {
        return readChunks;
    }

    /**
     * @return {@code true} if unknown-field sizing/writing is outlined into {@code _unknownSize} /
     *     {@code _writeUnknown}
     */
    public boolean outlineUnknown() {
        return outlineUnknown;
    }

    /** @return upper bound on excluded unknown enum field numbers */
    public int maxUnknownExclusions() {
        return maxUnknownExclusions;
    }

    /** @return enum and enum-bearing oneof field plans participating in unknown-field exclusion */
    public List<WireFieldPlan> unknownExclusionFields() {
        return unknownExclusionFields;
    }

    /**
     * Single authoritative policy for lazy {@code UnknownFields.Builder} allocation during decode.
     *
     * @return {@code true} if {@code UnknownFields.Builder} is lazily instantiated on first capture
     */
    public boolean usesLazyUnknown() {
        return usesLazyUnknown;
    }

    /**
     * Derived directly from {@link #fieldPlans()} so {@code needsSizeCache()} cannot drift from
     * {@code WireSizeEmitter} or {@code WireWriteEmitter}.
     *
     * @return {@code true} if any field or oneof case uses {@code SizeCache}
     */
    public boolean needsSizeCache() {
        return needsSizeCache;
    }

    /** @return {@code true} if POJO {@code mergeFrom} emits the speculative ordered-tag fast path */
    public boolean speculativePojo() {
        return speculativePojo;
    }

    /** @return flattened field/oneof-case steps sorted in ascending canonical wire-number order */
    public List<SpecStep> specSteps() {
        return specSteps;
    }

    /** @return repeated array field plans */
    public List<WireFieldPlan> arrayFields() {
        return arrayFields;
    }

    /** @return non-array repeated collection and map field plans */
    public List<WireFieldPlan> collectionFields() {
        return collectionFields;
    }

    /** @return {@code true} if the message has any array fields */
    public boolean hasArrays() {
        return hasArrays;
    }
}
