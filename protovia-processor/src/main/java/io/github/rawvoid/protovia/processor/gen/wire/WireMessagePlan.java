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
import io.github.rawvoid.protovia.ProtoType;
import io.github.rawvoid.protovia.processor.model.CollectionKind;
import io.github.rawvoid.protovia.processor.model.FieldKind;
import io.github.rawvoid.protovia.processor.model.FieldModel;
import io.github.rawvoid.protovia.processor.model.MessageModel;
import io.github.rawvoid.protovia.processor.model.OneofCaseModel;
import io.github.rawvoid.protovia.processor.model.PrimitiveListSpec;
import io.github.rawvoid.protovia.wire.WireType;

import javax.lang.model.element.TypeElement;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.ARRAY_LIST;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.canBeRandomAccess;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.declaredTypeElement;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.implementsRandomAccess;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.javaType;
import static io.github.rawvoid.protovia.processor.gen.CommonGenTypes.messageType;
import static io.github.rawvoid.protovia.processor.gen.EmitSupport.CHUNK_SIZE;
import static io.github.rawvoid.protovia.processor.gen.EmitSupport.SPLIT_THRESHOLD;
import static io.github.rawvoid.protovia.processor.gen.wire.WireGenTypes.LINKED_LIST;
import static io.github.rawvoid.protovia.processor.gen.wire.WireGenTypes.rawTypeName;

/**
 * Immutable two-phase planning model for binary protobuf codec generation ({@code XxxProtoCodec}),
 * mirroring {@link io.github.rawvoid.protovia.processor.gen.json.JsonMessagePlan}.
 *
 * <p>Computes all wire codegen policy once per {@link MessageModel}—including tag constants,
 * 2-byte little-endian tag eligibility, {@code SizeCache} requirements, map-entry layout, lazy
 * unknown-field capture, wide-DTO chunk splits, speculative matching steps, and list
 * traversal strategies—so every emitter consumes a single source of truth.
 *
 * @author Rawvoid
 */
public final class WireMessagePlan {

    /**
     * Maximum field-unit budget for speculative ordered tag matching on immutable
     * ({@code ReadMode.LOCALS}) messages, keeping {@code readFrom} well below HotSpot's
     * {@code HugeMethodLimit}.
     */
    static final int IMMUTABLE_SPEC_MAX_UNITS = 36;

    /**
     * Traversal strategy for unpacked repeated fields during {@code computeSize} / {@code writeTo}.
     */
    enum ListRandomAccessStrategy {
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
     * Precomputed wire policy for a {@code map<K, V>} entry.
     *
     * @param keyTag            wire tag of map entry key (field 1)
     * @param valueTag          wire tag of map entry value (field 2)
     * @param preAdaptedKey     {@code true} when deterministic sorting pre-converts adapted keys
     * @param cachesEntrySize   {@code true} when {@code _sizeMapEntry} caches the entry length in {@code SizeCache}
     * @param cachesKeyObject   {@code true} when {@code _sizeMapEntry} caches adapted key in {@code SizeCache}
     * @param cachesValueSize   {@code true} when nested message map value caches its size in {@code SizeCache}
     * @param cachesValueObject {@code true} when map value caches an adapted wire object in {@code SizeCache}
     * @param pureScalarOrEnum  {@code true} when key is non-{@code string} and value is scalar/enum (never {@code string}/{@code bytes}/{@code message}), guaranteeing entry size {@code <= 22} bytes
     * @param lazyValue         {@code true} when map read defers missing-value allocation after entry loop
     */
    record MapEntryPlan(
        int keyTag,
        int valueTag,
        boolean preAdaptedKey,
        boolean cachesEntrySize,
        boolean cachesKeyObject,
        boolean cachesValueSize,
        boolean cachesValueObject,
        boolean pureScalarOrEnum,
        boolean lazyValue) {

        boolean sizeHelperNeedsCache() {
            return cachesEntrySize || cachesValueSize || cachesKeyObject || cachesValueObject;
        }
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
    record WireOneofCasePlan(
        OneofCaseModel oneofCase,
        int number,
        int tag,
        String tagConst,
        String tagLeConst,
        boolean cachesIntSize,
        boolean cachesObject) {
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
     * @param mapEntryPlan             precomputed map-entry policy, or {@code null} for non-map fields
     * @param oneofCasePlans           immutable case plans (empty for non-oneofs)
     * @param oneofEnumNumbers         field numbers of enum cases within a oneof (empty for non-oneofs)
     */
    record WireFieldPlan(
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
        MapEntryPlan mapEntryPlan,
        List<WireOneofCasePlan> oneofCasePlans,
        List<Integer> oneofEnumNumbers) {

        boolean needsSizeCache() {
            return cachesIntSize || cachesObject;
        }

        boolean acceptsPacked() {
            return packedTagConst != null;
        }
    }

    /**
     * One canonical ascending wire-number step in speculative decoding.
     *
     * @param number        wire field number
     * @param fieldPlan     owning field plan
     * @param oneofCasePlan oneof case plan, or {@code null} for regular fields
     */
    record SpecStep(int number, WireFieldPlan fieldPlan, WireOneofCasePlan oneofCasePlan) {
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
    private final boolean speculativeImmutable;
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
        boolean speculativeImmutable,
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
        this.speculativeImmutable = speculativeImmutable;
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
            if (field.isCollection()) {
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
        boolean speculativeBase = !splitRead
            && !immutableFieldPlans.isEmpty()
            && arrayFields.isEmpty()
            && allStepsOneOrTwoByte(specSteps);
        boolean speculativePojo = !model.instantiation.usesLocals() && speculativeBase;
        boolean speculativeImmutable = model.instantiation.usesLocals()
            && speculativeBase
            && totalUnits <= IMMUTABLE_SPEC_MAX_UNITS;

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
            speculativeImmutable,
            specSteps,
            List.copyOf(arrayFields),
            List.copyOf(collectionFields));
    }

    // ---- Wire layout & SizeCache policy predicates ----

    static int oneofWire(OneofCaseModel c) {
        if (c.empty() || c.selfMessage) {
            return WireType.LEN;
        }
        return unpackedWire(c.payload);
    }

    static int unpackedWire(FieldModel field) {
        if (field.kind == FieldKind.MAP || field.kind == FieldKind.MESSAGE) {
            return WireType.LEN;
        }
        FieldModel target = field.kind == FieldKind.REPEATED ? field.element : field;
        if (target != null && target.kind == FieldKind.ENUM) {
            return WireType.VARINT;
        }
        if (target == null || target.kind == FieldKind.MESSAGE || target.protoType == null
            || target.protoType == ProtoType.STRING || target.protoType == ProtoType.BYTES) {
            return WireType.LEN;
        }
        return switch (target.protoType) {
            case FIXED32, SFIXED32, FLOAT -> WireType.I32;
            case FIXED64, SFIXED64, DOUBLE -> WireType.I64;
            default -> WireType.VARINT;
        };
    }

    static int packedFixedWidth(FieldModel element) {
        if (element.kind != FieldKind.SCALAR || element.protoType == null) {
            return 0;
        }
        return switch (element.protoType) {
            case BOOL -> 1;
            case FIXED32, SFIXED32, FLOAT -> 4;
            case FIXED64, SFIXED64, DOUBLE -> 8;
            default -> 0;
        };
    }

    static boolean isOneOrTwoByteTag(int tagValue) {
        return (tagValue & ~0x3FFF) == 0;
    }

    static boolean isTwoByteTag(int tagValue) {
        return (tagValue & ~0x7F) != 0 && (tagValue & ~0x3FFF) == 0;
    }

    static int encodeTwoByteVarintLe(int tagValue) {
        return ((tagValue & 0x7F) | 0x80) | ((tagValue >>> 7) << 8);
    }

    static boolean cachesMessageSize(FieldModel field) {
        if (field.wellKnownType == null) {
            return true;
        }
        return switch (field.wellKnownType) {
            case STRING_VALUE, ANY -> true;
            case TIMESTAMP, DURATION, DOUBLE_VALUE, FLOAT_VALUE, INT64_VALUE, UINT64_VALUE,
                 INT32_VALUE, UINT32_VALUE, BOOL_VALUE, BYTES_VALUE -> false;
        };
    }

    static boolean passesSizeCache(FieldModel field) {
        if (field.wellKnownType == null) {
            return true;
        }
        return switch (field.wellKnownType) {
            case TIMESTAMP, DURATION, ANY, DOUBLE_VALUE, FLOAT_VALUE, INT64_VALUE, UINT64_VALUE,
                 INT32_VALUE, UINT32_VALUE, BOOL_VALUE, STRING_VALUE, BYTES_VALUE -> false;
        };
    }

    static boolean cachesPackedSize(FieldModel field) {
        return packedFixedWidth(field.element) == 0;
    }

    static boolean cachesAdaptedWire(FieldModel field) {
        return field.adapterType != null
            && (field.protoType == ProtoType.STRING || field.protoType == ProtoType.BYTES);
    }

    static boolean usesPackedWire(FieldModel field) {
        if (field.kind != FieldKind.REPEATED || !field.packable()) {
            return false;
        }
        FieldModel el = field.element;
        if (el.kind != FieldKind.SCALAR || el.adapterType != null) {
            return false;
        }
        return !field.array || el.primitive;
    }

    // ---- Field planning ----

    private static WireFieldPlan planField(FieldModel field) {
        if (field.kind == FieldKind.ONEOF) {
            List<WireOneofCasePlan> casePlans = new ArrayList<>(field.oneofCases.size());
            List<Integer> enumNums = new ArrayList<>();
            boolean cachesInt = false;
            boolean cachesObj = false;
            for (OneofCaseModel c : field.oneofCases) {
                int tag = WireType.tag(c.number, oneofWire(c));
                String tagConst = WireNames.tagConstant(c.number);
                String leConst = isTwoByteTag(tag) ? WireNames.twoByteLeConstant(tagConst) : null;
                boolean cInt = !c.empty()
                    && c.payload.kind == FieldKind.MESSAGE
                    && cachesMessageSize(c.payload);
                boolean cObj = !c.empty()
                    && c.payload.kind == FieldKind.SCALAR
                    && cachesAdaptedWire(c.payload);
                casePlans.add(new WireOneofCasePlan(c, c.number, tag, tagConst, leConst, cInt, cObj));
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
                null,
                List.copyOf(casePlans),
                List.copyOf(enumNums));
        }

        boolean acceptsPacked = field.kind == FieldKind.REPEATED && field.packable();
        boolean writesPacked = acceptsPacked && field.packed;
        int unpackedTag = WireType.tag(field.number, unpackedWire(field));
        int packedTag = acceptsPacked ? WireType.tag(field.number, WireType.LEN) : 0;
        String unpackedTagConst = WireNames.tagConstant(field.number);
        String packedTagConst = acceptsPacked ? WireNames.packedTagConstant(field.number) : null;
        String unpackedLeConst = !writesPacked && isTwoByteTag(unpackedTag)
            ? WireNames.twoByteLeConstant(unpackedTagConst)
            : null;
        String packedLeConst = writesPacked && isTwoByteTag(packedTag)
            ? WireNames.twoByteLeConstant(packedTagConst)
            : null;
        boolean usesPackedWire = usesPackedWire(field);
        boolean cachesPackedSize = writesPacked && cachesPackedSize(field);

        ListRandomAccessStrategy strategy = listRandomAccessStrategy(field, writesPacked);
        MapEntryPlan mapEntryPlan = field.kind == FieldKind.MAP ? planMapEntry(field) : null;
        boolean cachesInt = computeCachesIntSize(field, cachesPackedSize, mapEntryPlan);
        boolean cachesObj = computeCachesObject(field, mapEntryPlan);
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
            mapEntryPlan,
            List.of(),
            List.of());
    }

    private static MapEntryPlan planMapEntry(FieldModel field) {
        int keyTag = WireType.tag(1, unpackedWire(field.mapKey));
        int valueTag = WireType.tag(2, unpackedWire(field.mapValue));
        boolean preAdaptedKey = field.deterministic && field.mapKey.adapterType != null;
        boolean cachesKeyObject = !preAdaptedKey && cachesAdaptedWire(field.mapKey);
        boolean cachesValueSize = field.mapValue.kind == FieldKind.MESSAGE && cachesMessageSize(field.mapValue);
        boolean cachesValueObject = field.mapValue.kind == FieldKind.SCALAR && cachesAdaptedWire(field.mapValue);
        boolean hasStringPart = field.mapKey.protoType == ProtoType.STRING
            || field.mapValue.protoType == ProtoType.STRING;
        boolean cachesEntrySize = cachesValueSize || cachesKeyObject || cachesValueObject || hasStringPart;
        boolean pureScalarOrEnum = field.mapKey.protoType != ProtoType.STRING
            && field.mapValue.kind != FieldKind.MESSAGE
            && field.mapValue.protoType != ProtoType.STRING
            && field.mapValue.protoType != ProtoType.BYTES;
        boolean lazyValue = field.mapValue.kind == FieldKind.MESSAGE
            || field.mapValue.protoType == ProtoType.BYTES;
        return new MapEntryPlan(
            keyTag,
            valueTag,
            preAdaptedKey,
            cachesEntrySize,
            cachesKeyObject,
            cachesValueSize,
            cachesValueObject,
            pureScalarOrEnum,
            lazyValue);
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
        return PrimitiveListSpec.isConcreteList(field)
            || ARRAY_LIST.equals(rawTypeName(javaType(field)))
            || implementsRandomAccess(declaredTypeElement(field));
    }

    private static boolean isKnownNonRandomAccessList(FieldModel field) {
        if (LINKED_LIST.equals(rawTypeName(javaType(field)))) {
            return true;
        }
        TypeElement te = declaredTypeElement(field);
        return te != null && !canBeRandomAccess(te);
    }

    private static boolean computeCachesIntSize(
        FieldModel field, boolean cachesPackedSize, MapEntryPlan mapEntryPlan) {
        return switch (field.kind) {
            case MESSAGE -> cachesMessageSize(field);
            case MAP -> mapEntryPlan.cachesEntrySize() || mapEntryPlan.cachesValueSize();
            case REPEATED -> cachesPackedSize
                || (field.element.kind == FieldKind.MESSAGE && cachesMessageSize(field.element));
            case SCALAR, ENUM, ONEOF -> false;
        };
    }

    private static boolean computeCachesObject(FieldModel field, MapEntryPlan mapEntryPlan) {
        return switch (field.kind) {
            case SCALAR -> cachesAdaptedWire(field);
            case REPEATED -> field.element.kind == FieldKind.SCALAR && cachesAdaptedWire(field.element);
            case MAP -> field.deterministic
                || mapEntryPlan.cachesKeyObject()
                || mapEntryPlan.cachesValueObject();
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
            if (!isOneOrTwoByteTag(tag)) {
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

    MessageModel model() {
        return model;
    }

    TypeName msgType() {
        return msgType;
    }

    ClassName codecType() {
        return codecType;
    }

    List<WireFieldPlan> fieldPlans() {
        return fieldPlans;
    }

    boolean split() {
        return split;
    }

    boolean splitRead() {
        return splitRead;
    }

    List<List<WireFieldPlan>> fieldChunks() {
        return fieldChunks;
    }

    List<List<WireFieldPlan>> readChunks() {
        return readChunks;
    }

    boolean outlineUnknown() {
        return outlineUnknown;
    }

    int maxUnknownExclusions() {
        return maxUnknownExclusions;
    }

    List<WireFieldPlan> unknownExclusionFields() {
        return unknownExclusionFields;
    }

    boolean usesLazyUnknown() {
        return usesLazyUnknown;
    }

    boolean needsSizeCache() {
        return needsSizeCache;
    }

    boolean speculativePojo() {
        return speculativePojo;
    }

    boolean speculativeImmutable() {
        return speculativeImmutable;
    }

    List<SpecStep> specSteps() {
        return specSteps;
    }

    List<WireFieldPlan> arrayFields() {
        return arrayFields;
    }

    List<WireFieldPlan> collectionFields() {
        return collectionFields;
    }

    boolean hasArrays() {
        return hasArrays;
    }
}
