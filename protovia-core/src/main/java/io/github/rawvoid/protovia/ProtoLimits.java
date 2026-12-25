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

import io.github.rawvoid.protovia.wire.ProtoReader;

/**
 * Immutable safety limits applied by {@link io.github.rawvoid.protovia.codec.ProtoCodec}
 * high-level encoding and decoding operations.
 *
 * <p>Instances are thread-safe and intended to be reused across codecs via
 * {@link io.github.rawvoid.protovia.codec.ProtoCodec#withLimits(ProtoLimits)}.
 *
 * @author Rawvoid
 */
public final class ProtoLimits {

    public static final int DEFAULT_MAX_MESSAGE_SIZE = ProtoReader.DEFAULT_MAX_MESSAGE_SIZE;
    public static final int DEFAULT_MAX_DEPTH = ProtoReader.DEFAULT_MAX_DEPTH;
    public static final ProtoLimits DEFAULT = new ProtoLimits(DEFAULT_MAX_MESSAGE_SIZE, DEFAULT_MAX_DEPTH);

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

    /**
     * Returns {@link #DEFAULT} when the values match the defaults, otherwise a new instance.
     *
     * @param maxMessageSize positive byte cap
     * @param maxDepth       positive nesting depth cap
     * @return limits instance
     */
    public static ProtoLimits of(int maxMessageSize, int maxDepth) {
        if (maxMessageSize == DEFAULT_MAX_MESSAGE_SIZE && maxDepth == DEFAULT_MAX_DEPTH) {
            return DEFAULT;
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
