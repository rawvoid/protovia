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

package io.github.rawvoid.protovia.bench;

import io.github.rawvoid.protovia.ProtoCodec;
import io.github.rawvoid.protovia.Protovia;
import io.github.rawvoid.protovia.bench.model.CjkMapPayload;
import io.github.rawvoid.protovia.runtime.GeneratedProtoCodec;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies round-trip wire correctness and length constraints for {@link WireMapBench} CJK payloads.
 *
 * @author Rawvoid
 */
class WireMapParityTest {

    @Test
    void shortCjkMapRoundTripAndBounds() {
        CjkMapPayload payload = WireMapBench.shortCjkMapPayload();
        assertEquals(6, payload.entries.size());
        for (Map.Entry<String, String> entry : payload.entries.entrySet()) {
            int kLen = entry.getKey().length();
            int vLen = entry.getValue().length();
            assertTrue(kLen >= 3 && kLen <= 6, "key length out of range: " + kLen);
            assertTrue(vLen >= 6 && vLen <= 14, "value length out of range: " + vLen);
            assertTrue(kLen + vLen <= 41, "kLen + vLen exceeds 41: " + (kLen + vLen));
        }

        ProtoCodec<CjkMapPayload> codec = Protovia.codec(CjkMapPayload.class);
        assertTrue(((GeneratedProtoCodec<?>) codec).needsSizeCache());
        byte[] wire = codec.toBytes(payload);
        CjkMapPayload decoded = codec.fromBytes(wire);
        assertEquals(payload.entries, decoded.entries);
    }

    @Test
    void longCjkMapRoundTripAndBounds() {
        CjkMapPayload payload = WireMapBench.longCjkMapPayload();
        assertEquals(6, payload.entries.size());
        for (Map.Entry<String, String> entry : payload.entries.entrySet()) {
            int kLen = entry.getKey().length();
            int vLen = entry.getValue().length();
            assertEquals(12, kLen, "key length must be 12");
            assertEquals(60, vLen, "value length must be 60");
            assertTrue(kLen + vLen > 41);
        }

        ProtoCodec<CjkMapPayload> codec = Protovia.codec(CjkMapPayload.class);
        assertTrue(((GeneratedProtoCodec<?>) codec).needsSizeCache());
        byte[] wire = codec.toBytes(payload);
        CjkMapPayload decoded = codec.fromBytes(wire);
        assertEquals(payload.entries, decoded.entries);
    }
}
