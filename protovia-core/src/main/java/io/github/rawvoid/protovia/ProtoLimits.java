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

package io.github.rawvoid.protovia;

/**
 * Immutable safety limits applied by {@link ProtoCodec}
 * high-level encoding and decoding operations and {@link io.github.rawvoid.protovia.wire.ProtoReader}.
 *
 * <p>Instances are thread-safe and intended to be reused across codecs via
 * {@link ProtoCodec#withLimits(ProtoLimits)}.
 *
 * @author Rawvoid
 */
public final class ProtoLimits {

    public static final int DEFAULT_MAX_MESSAGE_SIZE = 64 * 1024 * 1024;
    public static final int DEFAULT_MAX_DEPTH = 100;
    public static final ProtoLimits DEFAULT = new ProtoLimits(DEFAULT_MAX_MESSAGE_SIZE, DEFAULT_MAX_DEPTH);
    private static final ProtoLimits[] DEFAULT_SIZE_BY_DEPTH = createDefaultSizeByDepth();

    private final int maxMessageSize;
    private final int maxDepth;

    private ProtoLimits(int maxMessageSize, int maxDepth) {
        if (maxMessageSize <= 0) {
            throw new IllegalArgumentException("maxMessageSize must be positive: " + maxMessageSize);
        }
        if (maxDepth <= 0) {
            throw new IllegalArgumentException("maxDepth must be positive: " + maxDepth);
        }
        this.maxMessageSize = maxMessageSize;
        this.maxDepth = maxDepth;
    }

    private static ProtoLimits[] createDefaultSizeByDepth() {
        ProtoLimits[] table = new ProtoLimits[DEFAULT_MAX_DEPTH];
        for (int depth = 1; depth < DEFAULT_MAX_DEPTH; depth++) {
            table[depth - 1] = new ProtoLimits(DEFAULT_MAX_MESSAGE_SIZE, depth);
        }
        table[DEFAULT_MAX_DEPTH - 1] = DEFAULT;
        return table;
    }

    /**
     * Returns {@link #DEFAULT} when the values match the defaults, a cached instance for
     * {@link #DEFAULT_MAX_MESSAGE_SIZE} with {@code maxDepth} in {@code [1, DEFAULT_MAX_DEPTH]},
     * or a new instance otherwise.
     *
     * @param maxMessageSize positive byte cap
     * @param maxDepth       positive nesting depth cap
     * @return limits instance
     */
    public static ProtoLimits of(int maxMessageSize, int maxDepth) {
        if (maxMessageSize == DEFAULT_MAX_MESSAGE_SIZE
            && maxDepth >= 1
            && maxDepth <= DEFAULT_MAX_DEPTH) {
            return DEFAULT_SIZE_BY_DEPTH[maxDepth - 1];
        }
        return new ProtoLimits(maxMessageSize, maxDepth);
    }

    /**
     * @return positive byte cap for serialized size, input length, and nested length-delimited fields
     */
    public int maxMessageSize() {
        return maxMessageSize;
    }

    /**
     * @return positive cap on nested message and group depth while decoding
     */
    public int maxDepth() {
        return maxDepth;
    }

    /**
     * Returns limits with {@code maxMessageSize} and this instance's {@link #maxDepth()}.
     * Returns {@code this} when unchanged.
     *
     * @param maxMessageSize positive byte cap
     * @return limits instance
     */
    public ProtoLimits withMaxMessageSize(int maxMessageSize) {
        if (this.maxMessageSize == maxMessageSize) {
            return this;
        }
        return of(maxMessageSize, this.maxDepth);
    }

    /**
     * Returns limits with this instance's {@link #maxMessageSize()} and {@code maxDepth}.
     * Returns {@code this} when unchanged.
     *
     * @param maxDepth positive nesting depth cap
     * @return limits instance
     */
    public ProtoLimits withMaxDepth(int maxDepth) {
        if (this.maxDepth == maxDepth) {
            return this;
        }
        return of(this.maxMessageSize, maxDepth);
    }

    @Override
    public boolean equals(Object obj) {
        return obj instanceof ProtoLimits other
            && maxMessageSize == other.maxMessageSize
            && maxDepth == other.maxDepth;
    }

    @Override
    public int hashCode() {
        return 31 * maxMessageSize + maxDepth;
    }

    @Override
    public String toString() {
        return "ProtoLimits{maxMessageSize=" + maxMessageSize + ", maxDepth=" + maxDepth + "}";
    }
}
