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

package io.github.rawvoid.protovia.json;

import io.github.rawvoid.protovia.ProtoLimits;

import java.util.Objects;

/**
 * Immutable, thread-safe configuration controlling Proto3 JSON encoding, decoding, safety limits,
 * and {@code google.protobuf.Any} type resolution.
 *
 * <p>Instances are intended to be shared across threads and applied to codecs via
 * {@link JsonCodec#withOptions(JsonOptions)}.
 *
 * <ul>
 *   <li>{@link #includingDefaultValues()} matches Proto3 {@code alwaysPrintFieldsWithNoPresence}:
 *       it prints implicit-presence scalars, empty arrays ({@code []}), and empty maps ({@code {}}),
 *       while never printing unset {@code optional}, {@code oneof}, or message/well-known-type fields.</li>
 *   <li>{@link #prettyPrint()} defaults to {@code false} (compact output with no insignificant
 *       whitespace).</li>
 *   <li>{@link #sortingMapKeys()} sorts map keys canonically: string keys (and
 *       {@code JsonStringAdapter} keys) in unsigned UTF-8 / Unicode code point order and unsigned
 *       integer keys in unsigned order (matching canonical Protobuf / C++ {@code JsonFormat}; note
 *       that Java {@code protobuf-java-util}'s {@code JsonFormat} uses raw {@code TreeMap} order:
 *       UTF-16 for strings and signed {@code Integer}/{@code Long} for unsigned integers).</li>
 * </ul>
 *
 * @author Rawvoid
 */
public final class JsonOptions {

    /** Default Proto3 JSON options. */
    public static final JsonOptions DEFAULT = new JsonOptions(
        ProtoLimits.DEFAULT,
        false,
        false,
        false,
        false,
        false,
        false,
        JsonTypeRegistry.EMPTY);

    private final ProtoLimits limits;
    private final boolean includingDefaultValues;
    private final boolean preservingProtoFieldNames;
    private final boolean printingEnumsAsInts;
    private final boolean ignoringUnknownFields;
    private final boolean prettyPrint;
    private final boolean sortingMapKeys;
    private final JsonTypeRegistry typeRegistry;

    private JsonOptions(
        ProtoLimits limits,
        boolean includingDefaultValues,
        boolean preservingProtoFieldNames,
        boolean printingEnumsAsInts,
        boolean ignoringUnknownFields,
        boolean prettyPrint,
        boolean sortingMapKeys,
        JsonTypeRegistry typeRegistry) {
        this.limits = Objects.requireNonNull(limits, "limits");
        this.includingDefaultValues = includingDefaultValues;
        this.preservingProtoFieldNames = preservingProtoFieldNames;
        this.printingEnumsAsInts = printingEnumsAsInts;
        this.ignoringUnknownFields = ignoringUnknownFields;
        this.prettyPrint = prettyPrint;
        this.sortingMapKeys = sortingMapKeys;
        this.typeRegistry = Objects.requireNonNull(typeRegistry, "typeRegistry");
    }

    private static JsonOptions of(
        ProtoLimits limits,
        boolean includingDefaultValues,
        boolean preservingProtoFieldNames,
        boolean printingEnumsAsInts,
        boolean ignoringUnknownFields,
        boolean prettyPrint,
        boolean sortingMapKeys,
        JsonTypeRegistry typeRegistry) {
        if (!includingDefaultValues
            && !preservingProtoFieldNames
            && !printingEnumsAsInts
            && !ignoringUnknownFields
            && !prettyPrint
            && !sortingMapKeys
            && limits.equals(ProtoLimits.DEFAULT)
            && typeRegistry.equals(JsonTypeRegistry.EMPTY)) {
            return DEFAULT;
        }
        return new JsonOptions(
            limits,
            includingDefaultValues,
            preservingProtoFieldNames,
            printingEnumsAsInts,
            ignoringUnknownFields,
            prettyPrint,
            sortingMapKeys,
            typeRegistry);
    }

    /**
     * @return a new builder initialized with default values
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * @return a new builder initialized with this instance's values
     */
    public Builder toBuilder() {
        return new Builder(this);
    }

    /**
     * @return non-null safety limits for JSON and embedded binary operations
     */
    public ProtoLimits limits() {
        return limits;
    }

    /**
     * Returns whether fields with no presence are printed even when set to their default value.
     * Matches Proto3 {@code alwaysPrintFieldsWithNoPresence}: prints implicit-presence scalars,
     * empty {@code []}, and empty {@code {}}; never prints unset {@code optional}, {@code oneof},
     * or message/well-known-type fields.
     *
     * @return {@code true} if no-presence default values are printed
     */
    public boolean includingDefaultValues() {
        return includingDefaultValues;
    }

    /**
     * @return {@code true} if snake_case proto field names are preserved instead of lowerCamelCase
     */
    public boolean preservingProtoFieldNames() {
        return preservingProtoFieldNames;
    }

    /**
     * @return {@code true} if enum values are printed as integer numbers instead of names
     */
    public boolean printingEnumsAsInts() {
        return printingEnumsAsInts;
    }

    /**
     * @return {@code true} if unknown JSON object fields are skipped during decoding
     */
    public boolean ignoringUnknownFields() {
        return ignoringUnknownFields;
    }

    /**
     * Returns whether output is formatted with indentation and newlines.
     * Defaults to {@code false} (compact output with no insignificant whitespace).
     *
     * @return {@code true} if pretty-printing is enabled
     */
    public boolean prettyPrint() {
        return prettyPrint;
    }

    /**
     * Returns whether map keys are sorted canonically: string keys (and {@code JsonStringAdapter}
     * keys) by unsigned UTF-8 / Unicode code point order and unsigned integer keys in unsigned
     * order (matching canonical Protobuf / C++ {@code JsonFormat}; note that Java
     * {@code protobuf-java-util}'s {@code JsonFormat} uses raw {@code TreeMap} order: UTF-16 for
     * strings and signed {@code Integer}/{@code Long} for unsigned integers).
     *
     * @return {@code true} if map keys are sorted
     */
    public boolean sortingMapKeys() {
        return sortingMapKeys;
    }

    /**
     * @return non-null registry used to resolve {@code google.protobuf.Any} payload types
     */
    public JsonTypeRegistry typeRegistry() {
        return typeRegistry;
    }

    /**
     * Returns options with {@code limits}, returning {@code this} if unchanged.
     *
     * @param limits non-null safety limits
     * @return options instance
     */
    public JsonOptions withLimits(ProtoLimits limits) {
        Objects.requireNonNull(limits, "limits");
        if (this.limits.equals(limits)) {
            return this;
        }
        return of(
            limits,
            includingDefaultValues,
            preservingProtoFieldNames,
            printingEnumsAsInts,
            ignoringUnknownFields,
            prettyPrint,
            sortingMapKeys,
            typeRegistry);
    }

    /**
     * Returns options with {@link ProtoLimits#of(int, int)}, returning {@code this} if unchanged.
     *
     * @param maxMessageSize positive byte cap
     * @param maxDepth       positive nesting depth cap
     * @return options instance
     */
    public JsonOptions withLimits(int maxMessageSize, int maxDepth) {
        return withLimits(ProtoLimits.of(maxMessageSize, maxDepth));
    }

    /**
     * Returns options with {@code includingDefaultValues}, returning {@code this} if unchanged.
     *
     * @param includingDefaultValues whether to print implicit-presence defaults, empty lists, and empty maps
     * @return options instance
     */
    public JsonOptions withIncludingDefaultValues(boolean includingDefaultValues) {
        if (this.includingDefaultValues == includingDefaultValues) {
            return this;
        }
        return of(
            limits,
            includingDefaultValues,
            preservingProtoFieldNames,
            printingEnumsAsInts,
            ignoringUnknownFields,
            prettyPrint,
            sortingMapKeys,
            typeRegistry);
    }

    /**
     * Returns options with {@code preservingProtoFieldNames}, returning {@code this} if unchanged.
     *
     * @param preservingProtoFieldNames whether to preserve proto field names
     * @return options instance
     */
    public JsonOptions withPreservingProtoFieldNames(boolean preservingProtoFieldNames) {
        if (this.preservingProtoFieldNames == preservingProtoFieldNames) {
            return this;
        }
        return of(
            limits,
            includingDefaultValues,
            preservingProtoFieldNames,
            printingEnumsAsInts,
            ignoringUnknownFields,
            prettyPrint,
            sortingMapKeys,
            typeRegistry);
    }

    /**
     * Returns options with {@code printingEnumsAsInts}, returning {@code this} if unchanged.
     *
     * @param printingEnumsAsInts whether to print enums as integers
     * @return options instance
     */
    public JsonOptions withPrintingEnumsAsInts(boolean printingEnumsAsInts) {
        if (this.printingEnumsAsInts == printingEnumsAsInts) {
            return this;
        }
        return of(
            limits,
            includingDefaultValues,
            preservingProtoFieldNames,
            printingEnumsAsInts,
            ignoringUnknownFields,
            prettyPrint,
            sortingMapKeys,
            typeRegistry);
    }

    /**
     * Returns options with {@code ignoringUnknownFields}, returning {@code this} if unchanged.
     *
     * @param ignoringUnknownFields whether to ignore unknown fields while decoding
     * @return options instance
     */
    public JsonOptions withIgnoringUnknownFields(boolean ignoringUnknownFields) {
        if (this.ignoringUnknownFields == ignoringUnknownFields) {
            return this;
        }
        return of(
            limits,
            includingDefaultValues,
            preservingProtoFieldNames,
            printingEnumsAsInts,
            ignoringUnknownFields,
            prettyPrint,
            sortingMapKeys,
            typeRegistry);
    }

    /**
     * Returns options with {@code prettyPrint}, returning {@code this} if unchanged.
     *
     * @param prettyPrint whether to emit formatted JSON with indentation and newlines
     * @return options instance
     */
    public JsonOptions withPrettyPrint(boolean prettyPrint) {
        if (this.prettyPrint == prettyPrint) {
            return this;
        }
        return of(
            limits,
            includingDefaultValues,
            preservingProtoFieldNames,
            printingEnumsAsInts,
            ignoringUnknownFields,
            prettyPrint,
            sortingMapKeys,
            typeRegistry);
    }

    /**
     * Returns options with {@code sortingMapKeys}, returning {@code this} if unchanged.
     *
     * @param sortingMapKeys whether to sort map keys canonically (unsigned UTF-8 / Unicode code
     *                       point order for strings, unsigned order for unsigned integers;
     *                       matching canonical Protobuf / C++ {@code JsonFormat}, whereas Java
     *                       {@code protobuf-java-util}'s {@code JsonFormat} uses raw
     *                       {@code TreeMap} UTF-16 and signed integer order)
     * @return options instance
     */
    public JsonOptions withSortingMapKeys(boolean sortingMapKeys) {
        if (this.sortingMapKeys == sortingMapKeys) {
            return this;
        }
        return of(
            limits,
            includingDefaultValues,
            preservingProtoFieldNames,
            printingEnumsAsInts,
            ignoringUnknownFields,
            prettyPrint,
            sortingMapKeys,
            typeRegistry);
    }

    /**
     * Returns options with {@code typeRegistry}, returning {@code this} if unchanged.
     *
     * @param typeRegistry non-null type registry for {@code google.protobuf.Any}
     * @return options instance
     */
    public JsonOptions withTypeRegistry(JsonTypeRegistry typeRegistry) {
        Objects.requireNonNull(typeRegistry, "typeRegistry");
        if (this.typeRegistry.equals(typeRegistry)) {
            return this;
        }
        return of(
            limits,
            includingDefaultValues,
            preservingProtoFieldNames,
            printingEnumsAsInts,
            ignoringUnknownFields,
            prettyPrint,
            sortingMapKeys,
            typeRegistry);
    }

    @Override
    public boolean equals(Object obj) {
        return obj instanceof JsonOptions other
            && includingDefaultValues == other.includingDefaultValues
            && preservingProtoFieldNames == other.preservingProtoFieldNames
            && printingEnumsAsInts == other.printingEnumsAsInts
            && ignoringUnknownFields == other.ignoringUnknownFields
            && prettyPrint == other.prettyPrint
            && sortingMapKeys == other.sortingMapKeys
            && limits.equals(other.limits)
            && typeRegistry.equals(other.typeRegistry);
    }

    @Override
    public int hashCode() {
        return Objects.hash(
            limits,
            includingDefaultValues,
            preservingProtoFieldNames,
            printingEnumsAsInts,
            ignoringUnknownFields,
            prettyPrint,
            sortingMapKeys,
            typeRegistry);
    }

    @Override
    public String toString() {
        return "JsonOptions{"
            + "limits=" + limits
            + ", includingDefaultValues=" + includingDefaultValues
            + ", preservingProtoFieldNames=" + preservingProtoFieldNames
            + ", printingEnumsAsInts=" + printingEnumsAsInts
            + ", ignoringUnknownFields=" + ignoringUnknownFields
            + ", prettyPrint=" + prettyPrint
            + ", sortingMapKeys=" + sortingMapKeys
            + ", typeRegistry=" + typeRegistry
            + "}";
    }

    /**
     * Mutable builder for {@link JsonOptions}.
     */
    public static final class Builder {

        private ProtoLimits limits;
        private boolean includingDefaultValues;
        private boolean preservingProtoFieldNames;
        private boolean printingEnumsAsInts;
        private boolean ignoringUnknownFields;
        private boolean prettyPrint;
        private boolean sortingMapKeys;
        private JsonTypeRegistry typeRegistry;

        private Builder() {
            this.limits = ProtoLimits.DEFAULT;
            this.typeRegistry = JsonTypeRegistry.EMPTY;
        }

        private Builder(JsonOptions options) {
            this.limits = options.limits;
            this.includingDefaultValues = options.includingDefaultValues;
            this.preservingProtoFieldNames = options.preservingProtoFieldNames;
            this.printingEnumsAsInts = options.printingEnumsAsInts;
            this.ignoringUnknownFields = options.ignoringUnknownFields;
            this.prettyPrint = options.prettyPrint;
            this.sortingMapKeys = options.sortingMapKeys;
            this.typeRegistry = options.typeRegistry;
        }

        /**
         * @param limits non-null safety limits
         * @return this builder
         */
        public Builder limits(ProtoLimits limits) {
            this.limits = Objects.requireNonNull(limits, "limits");
            return this;
        }

        /**
         * @param maxMessageSize positive byte cap
         * @param maxDepth       positive nesting depth cap
         * @return this builder
         */
        public Builder limits(int maxMessageSize, int maxDepth) {
            return limits(ProtoLimits.of(maxMessageSize, maxDepth));
        }

        /**
         * @param includingDefaultValues whether to print implicit-presence defaults, empty lists, and empty maps
         * @return this builder
         */
        public Builder includingDefaultValues(boolean includingDefaultValues) {
            this.includingDefaultValues = includingDefaultValues;
            return this;
        }

        /**
         * @param preservingProtoFieldNames whether to preserve proto field names
         * @return this builder
         */
        public Builder preservingProtoFieldNames(boolean preservingProtoFieldNames) {
            this.preservingProtoFieldNames = preservingProtoFieldNames;
            return this;
        }

        /**
         * @param printingEnumsAsInts whether to print enums as integers
         * @return this builder
         */
        public Builder printingEnumsAsInts(boolean printingEnumsAsInts) {
            this.printingEnumsAsInts = printingEnumsAsInts;
            return this;
        }

        /**
         * @param ignoringUnknownFields whether to ignore unknown fields while decoding
         * @return this builder
         */
        public Builder ignoringUnknownFields(boolean ignoringUnknownFields) {
            this.ignoringUnknownFields = ignoringUnknownFields;
            return this;
        }

        /**
         * @param prettyPrint whether to emit formatted JSON with indentation and newlines
         * @return this builder
         */
        public Builder prettyPrint(boolean prettyPrint) {
            this.prettyPrint = prettyPrint;
            return this;
        }

        /**
         * @param sortingMapKeys whether to sort map keys canonically (unsigned UTF-8 / Unicode code
         *                       point order for strings, unsigned order for unsigned integers;
         *                       matching canonical Protobuf / C++ {@code JsonFormat}, whereas Java
         *                       {@code protobuf-java-util}'s {@code JsonFormat} uses raw
         *                       {@code TreeMap} UTF-16 and signed integer order)
         * @return this builder
         */
        public Builder sortingMapKeys(boolean sortingMapKeys) {
            this.sortingMapKeys = sortingMapKeys;
            return this;
        }

        /**
         * @param typeRegistry non-null type registry for {@code google.protobuf.Any}
         * @return this builder
         */
        public Builder typeRegistry(JsonTypeRegistry typeRegistry) {
            this.typeRegistry = Objects.requireNonNull(typeRegistry, "typeRegistry");
            return this;
        }

        /**
         * Builds an immutable {@link JsonOptions} instance, returning {@link JsonOptions#DEFAULT}
         * when all settings match the defaults.
         *
         * @return options instance
         */
        public JsonOptions build() {
            return of(
                limits,
                includingDefaultValues,
                preservingProtoFieldNames,
                printingEnumsAsInts,
                ignoringUnknownFields,
                prettyPrint,
                sortingMapKeys,
                typeRegistry);
        }
    }
}
