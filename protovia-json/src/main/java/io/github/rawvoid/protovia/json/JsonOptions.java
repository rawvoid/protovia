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
 *   <li>{@link #includeDefaultValues()} matches Proto3 {@code alwaysPrintFieldsWithNoPresence}:
 *       it prints implicit-presence scalars, empty arrays ({@code []}), and empty maps ({@code {}}),
 *       while never printing unset {@code optional}, {@code oneof}, or message/well-known-type fields.</li>
 *   <li>{@link #prettyPrint()} defaults to {@code false} (compact output with no insignificant
 *       whitespace).</li>
 *   <li>{@link #sortMapKeys()} sorts map keys canonically: string keys (and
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
    private final boolean includeDefaultValues;
    private final boolean preserveProtoFieldNames;
    private final boolean printEnumsAsInts;
    private final boolean ignoreUnknownFields;
    private final boolean prettyPrint;
    private final boolean sortMapKeys;
    private final JsonTypeRegistry typeRegistry;

    private JsonOptions(
        ProtoLimits limits,
        boolean includeDefaultValues,
        boolean preserveProtoFieldNames,
        boolean printEnumsAsInts,
        boolean ignoreUnknownFields,
        boolean prettyPrint,
        boolean sortMapKeys,
        JsonTypeRegistry typeRegistry) {
        this.limits = Objects.requireNonNull(limits, "limits");
        this.includeDefaultValues = includeDefaultValues;
        this.preserveProtoFieldNames = preserveProtoFieldNames;
        this.printEnumsAsInts = printEnumsAsInts;
        this.ignoreUnknownFields = ignoreUnknownFields;
        this.prettyPrint = prettyPrint;
        this.sortMapKeys = sortMapKeys;
        this.typeRegistry = Objects.requireNonNull(typeRegistry, "typeRegistry");
    }

    private static JsonOptions of(
        ProtoLimits limits,
        boolean includeDefaultValues,
        boolean preserveProtoFieldNames,
        boolean printEnumsAsInts,
        boolean ignoreUnknownFields,
        boolean prettyPrint,
        boolean sortMapKeys,
        JsonTypeRegistry typeRegistry) {
        if (!includeDefaultValues
            && !preserveProtoFieldNames
            && !printEnumsAsInts
            && !ignoreUnknownFields
            && !prettyPrint
            && !sortMapKeys
            && limits.equals(ProtoLimits.DEFAULT)
            && typeRegistry.equals(JsonTypeRegistry.EMPTY)) {
            return DEFAULT;
        }
        return new JsonOptions(
            limits,
            includeDefaultValues,
            preserveProtoFieldNames,
            printEnumsAsInts,
            ignoreUnknownFields,
            prettyPrint,
            sortMapKeys,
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
    public boolean includeDefaultValues() {
        return includeDefaultValues;
    }

    /**
     * @return {@code true} if snake_case proto field names are preserved instead of lowerCamelCase
     */
    public boolean preserveProtoFieldNames() {
        return preserveProtoFieldNames;
    }

    /**
     * @return {@code true} if enum values are printed as integer numbers instead of names
     */
    public boolean printEnumsAsInts() {
        return printEnumsAsInts;
    }

    /**
     * @return {@code true} if unknown JSON object fields are skipped during decoding
     */
    public boolean ignoreUnknownFields() {
        return ignoreUnknownFields;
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
    public boolean sortMapKeys() {
        return sortMapKeys;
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
            includeDefaultValues,
            preserveProtoFieldNames,
            printEnumsAsInts,
            ignoreUnknownFields,
            prettyPrint,
            sortMapKeys,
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
     * Returns options with {@code includeDefaultValues}, returning {@code this} if unchanged.
     *
     * @param includeDefaultValues whether to print implicit-presence defaults, empty lists, and empty maps
     * @return options instance
     */
    public JsonOptions withIncludeDefaultValues(boolean includeDefaultValues) {
        if (this.includeDefaultValues == includeDefaultValues) {
            return this;
        }
        return of(
            limits,
            includeDefaultValues,
            preserveProtoFieldNames,
            printEnumsAsInts,
            ignoreUnknownFields,
            prettyPrint,
            sortMapKeys,
            typeRegistry);
    }

    /**
     * Returns options with {@code preserveProtoFieldNames}, returning {@code this} if unchanged.
     *
     * @param preserveProtoFieldNames whether to preserve proto field names
     * @return options instance
     */
    public JsonOptions withPreserveProtoFieldNames(boolean preserveProtoFieldNames) {
        if (this.preserveProtoFieldNames == preserveProtoFieldNames) {
            return this;
        }
        return of(
            limits,
            includeDefaultValues,
            preserveProtoFieldNames,
            printEnumsAsInts,
            ignoreUnknownFields,
            prettyPrint,
            sortMapKeys,
            typeRegistry);
    }

    /**
     * Returns options with {@code printEnumsAsInts}, returning {@code this} if unchanged.
     *
     * @param printEnumsAsInts whether to print enums as integers
     * @return options instance
     */
    public JsonOptions withPrintEnumsAsInts(boolean printEnumsAsInts) {
        if (this.printEnumsAsInts == printEnumsAsInts) {
            return this;
        }
        return of(
            limits,
            includeDefaultValues,
            preserveProtoFieldNames,
            printEnumsAsInts,
            ignoreUnknownFields,
            prettyPrint,
            sortMapKeys,
            typeRegistry);
    }

    /**
     * Returns options with {@code ignoreUnknownFields}, returning {@code this} if unchanged.
     *
     * @param ignoreUnknownFields whether to ignore unknown fields while decoding
     * @return options instance
     */
    public JsonOptions withIgnoreUnknownFields(boolean ignoreUnknownFields) {
        if (this.ignoreUnknownFields == ignoreUnknownFields) {
            return this;
        }
        return of(
            limits,
            includeDefaultValues,
            preserveProtoFieldNames,
            printEnumsAsInts,
            ignoreUnknownFields,
            prettyPrint,
            sortMapKeys,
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
            includeDefaultValues,
            preserveProtoFieldNames,
            printEnumsAsInts,
            ignoreUnknownFields,
            prettyPrint,
            sortMapKeys,
            typeRegistry);
    }

    /**
     * Returns options with {@code sortMapKeys}, returning {@code this} if unchanged.
     *
     * @param sortMapKeys whether to sort map keys canonically (unsigned UTF-8 / Unicode code
     *                       point order for strings, unsigned order for unsigned integers;
     *                       matching canonical Protobuf / C++ {@code JsonFormat}, whereas Java
     *                       {@code protobuf-java-util}'s {@code JsonFormat} uses raw
     *                       {@code TreeMap} UTF-16 and signed integer order)
     * @return options instance
     */
    public JsonOptions withSortMapKeys(boolean sortMapKeys) {
        if (this.sortMapKeys == sortMapKeys) {
            return this;
        }
        return of(
            limits,
            includeDefaultValues,
            preserveProtoFieldNames,
            printEnumsAsInts,
            ignoreUnknownFields,
            prettyPrint,
            sortMapKeys,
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
            includeDefaultValues,
            preserveProtoFieldNames,
            printEnumsAsInts,
            ignoreUnknownFields,
            prettyPrint,
            sortMapKeys,
            typeRegistry);
    }

    @Override
    public boolean equals(Object obj) {
        return obj instanceof JsonOptions other
            && includeDefaultValues == other.includeDefaultValues
            && preserveProtoFieldNames == other.preserveProtoFieldNames
            && printEnumsAsInts == other.printEnumsAsInts
            && ignoreUnknownFields == other.ignoreUnknownFields
            && prettyPrint == other.prettyPrint
            && sortMapKeys == other.sortMapKeys
            && limits.equals(other.limits)
            && typeRegistry.equals(other.typeRegistry);
    }

    @Override
    public int hashCode() {
        return Objects.hash(
            limits,
            includeDefaultValues,
            preserveProtoFieldNames,
            printEnumsAsInts,
            ignoreUnknownFields,
            prettyPrint,
            sortMapKeys,
            typeRegistry);
    }

    @Override
    public String toString() {
        return "JsonOptions{"
            + "limits=" + limits
            + ", includeDefaultValues=" + includeDefaultValues
            + ", preserveProtoFieldNames=" + preserveProtoFieldNames
            + ", printEnumsAsInts=" + printEnumsAsInts
            + ", ignoreUnknownFields=" + ignoreUnknownFields
            + ", prettyPrint=" + prettyPrint
            + ", sortMapKeys=" + sortMapKeys
            + ", typeRegistry=" + typeRegistry
            + "}";
    }

    /**
     * Mutable builder for {@link JsonOptions}.
     */
    public static final class Builder {

        private ProtoLimits limits;
        private boolean includeDefaultValues;
        private boolean preserveProtoFieldNames;
        private boolean printEnumsAsInts;
        private boolean ignoreUnknownFields;
        private boolean prettyPrint;
        private boolean sortMapKeys;
        private JsonTypeRegistry typeRegistry;

        private Builder() {
            this.limits = ProtoLimits.DEFAULT;
            this.typeRegistry = JsonTypeRegistry.EMPTY;
        }

        private Builder(JsonOptions options) {
            this.limits = options.limits;
            this.includeDefaultValues = options.includeDefaultValues;
            this.preserveProtoFieldNames = options.preserveProtoFieldNames;
            this.printEnumsAsInts = options.printEnumsAsInts;
            this.ignoreUnknownFields = options.ignoreUnknownFields;
            this.prettyPrint = options.prettyPrint;
            this.sortMapKeys = options.sortMapKeys;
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
         * @param includeDefaultValues whether to print implicit-presence defaults, empty lists, and empty maps
         * @return this builder
         */
        public Builder includeDefaultValues(boolean includeDefaultValues) {
            this.includeDefaultValues = includeDefaultValues;
            return this;
        }

        /**
         * @param preserveProtoFieldNames whether to preserve proto field names
         * @return this builder
         */
        public Builder preserveProtoFieldNames(boolean preserveProtoFieldNames) {
            this.preserveProtoFieldNames = preserveProtoFieldNames;
            return this;
        }

        /**
         * @param printEnumsAsInts whether to print enums as integers
         * @return this builder
         */
        public Builder printEnumsAsInts(boolean printEnumsAsInts) {
            this.printEnumsAsInts = printEnumsAsInts;
            return this;
        }

        /**
         * @param ignoreUnknownFields whether to ignore unknown fields while decoding
         * @return this builder
         */
        public Builder ignoreUnknownFields(boolean ignoreUnknownFields) {
            this.ignoreUnknownFields = ignoreUnknownFields;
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
         * @param sortMapKeys whether to sort map keys canonically (unsigned UTF-8 / Unicode code
         *                       point order for strings, unsigned order for unsigned integers;
         *                       matching canonical Protobuf / C++ {@code JsonFormat}, whereas Java
         *                       {@code protobuf-java-util}'s {@code JsonFormat} uses raw
         *                       {@code TreeMap} UTF-16 and signed integer order)
         * @return this builder
         */
        public Builder sortMapKeys(boolean sortMapKeys) {
            this.sortMapKeys = sortMapKeys;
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
                includeDefaultValues,
                preserveProtoFieldNames,
                printEnumsAsInts,
                ignoreUnknownFields,
                prettyPrint,
                sortMapKeys,
                typeRegistry);
        }
    }
}
