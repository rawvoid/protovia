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
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Guardrail JMH benchmarks measuring wire serialization of short and long CJK
 * {@code Map<String, String>} entries across the 1-byte vs multi-byte varint length boundary.
 *
 * @author Rawvoid
 */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@State(Scope.Thread)
@Fork(1)
@Warmup(iterations = 3, time = 1)
@Measurement(iterations = 5, time = 1)
public class WireMapBench {

    private ProtoCodec<CjkMapPayload> codec;
    private CjkMapPayload shortCjkMap;
    private CjkMapPayload longCjkMap;

    @Setup
    public void setup() {
        codec = Protovia.codec(CjkMapPayload.class);
        shortCjkMap = shortCjkMapPayload();
        longCjkMap = longCjkMapPayload();
    }

    static CjkMapPayload shortCjkMapPayload() {
        Map<String, String> map = new LinkedHashMap<>();
        map.put("用户名", "张伟明先生来自北京");
        map.put("所在城市", "中华人民共和国上海市");
        map.put("业务部门名称", "基础架构与分布式存储研发中心");
        map.put("当前状态", "服务运行正常且稳定");
        map.put("系统标签", "核心链路高性能协议");
        map.put("备注信息", "序列化基准测试样例");
        return new CjkMapPayload(map);
    }

    static CjkMapPayload longCjkMapPayload() {
        Map<String, String> map = new LinkedHashMap<>();
        String[] suffixes = {"一", "二", "三", "四", "五", "六"};
        String keyPrefix = "分布式系统链路追踪指标";
        String valPrefix = "本条中文长文本用于评估跨边界映射条目在重算与回填路径下的序列化性能表现并确保多字节字符编码长度计算与缓冲区写入完全一致";
        for (String suffix : suffixes) {
            map.put(keyPrefix + suffix, valPrefix + suffix);
        }
        return new CjkMapPayload(map);
    }

    @Benchmark
    public byte[] protoviaSerializeShortCjkMap() {
        return codec.toBytes(shortCjkMap);
    }

    @Benchmark
    public byte[] protoviaSerializeLongCjkMap() {
        return codec.toBytes(longCjkMap);
    }
}
