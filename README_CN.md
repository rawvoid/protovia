# Protovia

[English](README.md) | 简体中文

[![CI](https://github.com/rawvoid/protovia/actions/workflows/ci.yml/badge.svg)](https://github.com/rawvoid/protovia/actions/workflows/ci.yml)
[![Maven Central](https://img.shields.io/maven-central/v/io.github.rawvoid/protovia-core)](https://central.sonatype.com/artifact/io.github.rawvoid/protovia-core)
[![Java 21+](https://img.shields.io/badge/Java-21%2B-orange)](https://openjdk.org/projects/jdk/21/)
[![License](https://img.shields.io/badge/License-Apache%202.0-blue.svg)](LICENSE)

面向 Java 21 的轻量级编译期 Protobuf 序列化库。**Java 实体即 Schema** — 只需给 POJO、不可变类或 Record 加上注解，`javac` 即可在编译期生成零反射、零 `Unsafe` 的 `ProtoCodec` 以及标准的 proto3 `.proto` 文件。

## 为什么选择 Protovia？

- **Java 优先的 Schema**：直接注解现有 Java 模型（`record`、POJO、Lombok `@Builder`、Mixin 父类），自动导出 `.proto` 供 Go、Python、`buf` 或 `protoc` 使用。
- **零反射、零 `Unsafe`**：编译期生成 `XxxProtoCodec`，基于纯 Java 21（`VarHandle`）；`protovia-core` 运行时零第三方依赖。
- **官方 proto3 二进制兼容**：与 `protobuf-java` 双向互通测试验证，支持 `oneof`、`Map`（可选 `@ProtoDeterministic`）、`Optional<T>`、Well-Known Types（`Timestamp`、`Duration`、`Any` 及包装类型）、proto3 `mergeFrom` 与 `@ProtoUnknown UnknownFields`。
- **28 个按需启用的内置适配器 + 自定义 `ProtoAdapter`**：将 `java.time.*`、`BigDecimal`、`UUID`、`InetAddress`、`URI` 或业务领域类型映射到 proto 标量，并支持在 `Map` 字段上独立配置 `keyAdapter` / `valueAdapter`。
- **GraalVM Native Image 与 Isolating APT**：按类型独立生成 codec 和带条件的 `reflect-config.json`（无全局注册表），并提供直传 `ProtoCodec` 的重载以实现 100% 零反射裁剪。

## 安装

最新已发布版本请参见上方 Maven Central 徽章，请保持 `protovia-core` 与 `protovia-processor` **版本一致**。

**Maven**

```xml
<dependency>
  <groupId>io.github.rawvoid</groupId>
  <artifactId>protovia-core</artifactId>
  <version>${protovia.version}</version>
</dependency>
<dependency>
  <groupId>io.github.rawvoid</groupId>
  <artifactId>protovia-processor</artifactId>
  <version>${protovia.version}</version>
  <scope>provided</scope>
</dependency>
```

**Gradle (Kotlin DSL)**

```kotlin
val protoviaVersion = "<latest-version>"

dependencies {
    implementation("io.github.rawvoid:protovia-core:$protoviaVersion")
    annotationProcessor("io.github.rawvoid:protovia-processor:$protoviaVersion")
}
```

只要 `protovia-processor` 位于编译期类路径（Maven 中 `provided` 作用域即可），就会通过 `META-INF/services` 自动发现。

<details>
<summary>编译期参数（<code>-Aprotovia.protoOut</code>、<code>-Aprotovia.nativeMetadata</code>）</summary>

默认情况下，`.proto` 文件输出至 `SOURCE_OUTPUT/proto/`（Maven：`target/generated-sources/annotations/proto/…`），不会打入 jar 包。传入 `-Aprotovia.protoOut` 可将其同步复制到指定目录，便于 `buf` 或其他语言消费：

**Maven**

```xml
<plugin>
  <artifactId>maven-compiler-plugin</artifactId>
  <configuration>
    <compilerArgs>
      <arg>-Aprotovia.protoOut=${project.basedir}/src/main/proto</arg>
    </compilerArgs>
  </configuration>
</plugin>
```

**Gradle (Kotlin DSL)**

```kotlin
tasks.compileJava {
    options.compilerArgs.add("-Aprotovia.protoOut=${layout.projectDirectory.dir("src/main/proto")}")
}
```

如需关闭按类型生成的 GraalVM `reflect-config.json`（位于 `CLASS_OUTPUT/META-INF/native-image/…`），可传入 `-Aprotovia.nativeMetadata=false`。

</details>

## 快速开始

```java
package example.v1;

import io.github.rawvoid.protovia.annotation.ProtoEnum;
import io.github.rawvoid.protovia.annotation.ProtoEnumValue;
import io.github.rawvoid.protovia.annotation.ProtoField;
import io.github.rawvoid.protovia.annotation.ProtoMessage;

import java.util.List;
import java.util.Map;

@ProtoMessage
public class User {
  @ProtoField(number = 1)
  private String name;
  @ProtoField(number = 2)
  private int age;
  @ProtoField(number = 3)
  private Address address;               // 嵌套 @ProtoMessage
  @ProtoField(number = 4)
  private List<String> tags;             // repeated 列表
  @ProtoField(number = 5)
  private Map<String, Integer> scores;
  @ProtoField(number = 6)
  private Status status;                 // @ProtoEnum 枚举
  @ProtoField(number = 7, optional = true)
  private Integer level;
  // getter / setter
}

@ProtoMessage
public record Address(
  @ProtoField(number = 1) String city,
  @ProtoField(number = 2) String street) {
}

@ProtoEnum
public enum Status {
  @ProtoEnumValue(0) UNKNOWN,
  @ProtoEnumValue(1) ACTIVE
}
```

序列化、反序列化与合并：

```java
byte[] bytes = Protovia.toBytes(user);
User back = Protovia.fromBytes(bytes, User.class);
User merged = Protovia.mergeFrom(patchBytes, user);

// 零反射直传 codec 重载（推荐用于 GraalVM Native Image）
byte[] direct = Protovia.toBytes(user, UserProtoCodec.INSTANCE);
```

编译后会生成 `target/generated-sources/annotations/proto/example/v1/user.proto`（不会打入 jar 包）：

```protobuf
syntax = "proto3";

package example.v1;

import "example/v1/address.proto";
import "example/v1/status.proto";

message User {
  string name = 1;
  int32 age = 2;
  Address address = 3;
  repeated string tags = 4;
  map<string, int32> scores = 5;
  Status status = 6;
  optional int32 level = 7;
}
```

## 工作原理

1. 使用 `@ProtoMessage` / `@ProtoEnum` 标注类型，使用 `@ProtoField(number = N)` 标注成员。
2. 编译期 `protovia-processor` 在同包生成 `<Type>ProtoCodec`（内部类为 `Outer$InnerProtoCodec`），在 `CLASS_OUTPUT/META-INF/native-image/…` 下生成按类型隔离的 GraalVM `reflect-config.json`，并在 `SOURCE_OUTPUT/proto/` 下导出 `.proto` 文件。
3. 运行时 `Protovia.*(…, User.class)` 通过 `ClassValue` 定位并缓存 `UserProtoCodec.INSTANCE`（不反射实体字段）；也可直接传入 `UserProtoCodec.INSTANCE` 走纯静态零反射分发。`.proto` 仅用于跨语言协作与文档，运行时 codec 不会读取它。

## 核心能力概览

> 注：以下详细参考文档目前为英文版。

- **Schema 建模与实体规则** — `record`、POJO、不可变类构建器 / Lombok、Mixin 父类继承、`oneof`、`@ProtoReserved`、`@ProtoDeterministic`、`@ProtoUnknown`、可变解码集合与无装箱原始类型列表 → [`docs/schema-guide.md`](docs/schema-guide.md)
- **类型适配器** — 28 个按需启用的内置适配器、自定义 `ProtoAdapter<J, W>`、`Map` 的 `keyAdapter` / `valueAdapter`、发现优先级 → [`docs/adapters.md`](docs/adapters.md)
- **运行时 API、合并与 Native Image** — `byte[]`、堆 `ByteBuffer` 零拷贝、流式与定界编解码、proto3 `mergeFrom`、`ProtoAny`、安全上限与 GraalVM Native Image → [`docs/runtime-guide.md`](docs/runtime-guide.md)

## 常用运行时 API

```java
Protovia.toBytes(user);
Protovia.fromBytes(bytes, User.class);
Protovia.toByteBuffer(user);
Protovia.fromByteBuffer(byteBuffer, User.class);       // 堆 ByteBuffer 零拷贝
Protovia.mergeFrom(bytes, existingUser);               // 也支持 ByteBuffer / InputStream
Protovia.write(out, user);
Protovia.read(in, User.class);
Protovia.writeDelimited(out, user);                    // varint32 长度前缀分帧
Protovia.readDelimited(in, User.class);                // 正常 EOF 返回 null
Protovia.pack(user);                                   // google.protobuf.Any
Protovia.unpack(any, User.class);
Protovia.is(any, User.class);
Protovia.register(User.class, customCodec);            // 顶层查找覆盖
Protovia.unregister(User.class);

// 所有操作均提供直传 ProtoCodec<T> 的零反射重载：
Protovia.fromBytes(bytes, UserProtoCodec.INSTANCE);
```

完整 API 列表、`mergeFrom` 语义、安全上限、`register` 作用域与 Native Image 细节见 [`docs/runtime-guide.md`](docs/runtime-guide.md)。

## 模块说明

| 模块 | 职责 |
|---|---|
| `protovia-core` | 注解、wire 引擎、codec、内置适配器、`Protovia` 门面 |
| `protovia-processor` | Isolating 注解处理器，生成 `XxxProtoCodec` 与 `.proto` 文件 |
| `protovia-itest` | 端到端测试与官方 `protobuf-java` 双向互通测试 |
| `protovia-bench` | 对比官方 `protobuf-java` 的 JMH 基准测试 |

`protovia-core` 运行时**零第三方依赖**且**不使用 `sun.misc.Unsafe`**。JPMS `Automatic-Module-Name` 分别为 `io.github.rawvoid.protovia` 与 `io.github.rawvoid.protovia.processor`。

## 文档索引

| 文档 | 内容说明（英文） |
|---|---|
| [`docs/schema-guide.md`](docs/schema-guide.md) | 类型映射、POJO / 不可变类 / record 规则、存在性、集合可变性、Mixin 继承、`oneof`、枚举、`@ProtoUnknown`、`@ProtoDeterministic`、`.proto` 导出与 `@ProtoReserved` |
| [`docs/adapters.md`](docs/adapters.md) | 28 个内置适配器、自定义 `ProtoAdapter`、发现优先级、`Map` 的 `keyAdapter`/`valueAdapter` 与适配器存在性语义 |
| [`docs/runtime-guide.md`](docs/runtime-guide.md) | 完整 `Protovia` API、`ProtoAny`、proto3 `mergeFrom` 规则、`register` 作用域、安全上限、GraalVM Native Image、JPMS 与 SPI 兼容性 |
| [`docs/architecture.md`](docs/architecture.md) | Wire 引擎热路径、`SizeCache`、UTF-8、Isolating APT 流水线、宽 DTO 拆分与设计边界 |
| [`docs/roadmap.md`](docs/roadmap.md) | 后续规划与已锁定的架构不变量 |

## 当前范围与非目标

[路线图](docs/roadmap.md)中的待办项：`google.protobuf.Struct` / `Value` / `ListValue`、proto3 JSON 映射（独立模块 `protovia-json`）、流式 `InputStream` 分块重填。

明确的非目标：导入 `.proto` 生成 Java（坚持 Java 为单一 Schema）以及 proto2 `required` / 自定义默认值。

## 构建与基准测试

```bash
mvn test
```

需要 Java 21。互通测试会与 `protobuf-java` 的 `DynamicMessage` 进行双向字节比对。

`protovia-bench` 用于对比 Protovia 与 `protobuf-java` **4.37.1 生成代码**（非 `DynamicMessage`）的性能：

```bash
mvn -pl protovia-bench -am package
java -jar protovia-bench/target/benchmarks.jar
```

## 许可证

Apache License 2.0，详见 [LICENSE](LICENSE)。
