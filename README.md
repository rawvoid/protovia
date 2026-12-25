# Protovia

English | [简体中文](README_CN.md)

[![CI](https://github.com/rawvoid/protovia/actions/workflows/ci.yml/badge.svg)](https://github.com/rawvoid/protovia/actions/workflows/ci.yml)
[![Maven Central](https://img.shields.io/maven-central/v/io.github.rawvoid/protovia-core)](https://central.sonatype.com/artifact/io.github.rawvoid/protovia-core)
[![Java 21+](https://img.shields.io/badge/Java-21%2B-orange)](https://openjdk.org/projects/jdk/21/)
[![License](https://img.shields.io/badge/License-Apache%202.0-blue.svg)](LICENSE)

Lightweight compile-time Protobuf for Java 21. **The Java entity is the schema** — annotate POJOs, immutable classes, or records, and `javac` generates zero-reflection, zero-`Unsafe` `ProtoCodec` classes alongside standard proto3 `.proto` files.

## Why Protovia?

- **Java-first schema**: Annotate existing Java models (`record`, POJO, Lombok `@Builder`, mixin superclasses); `.proto` files are emitted automatically for Go, Python, `buf`, or `protoc`.
- **Zero reflection & zero `Unsafe`**: Compile-time codegen (`XxxProtoCodec`) built on pure Java 21 (`VarHandle`); `protovia-core` has zero third-party runtime dependencies.
- **Official proto3 wire compatibility**: Bidirectionally tested against `protobuf-java` — supports `oneof`, `Map` (with optional `@ProtoDeterministic`), `Optional<T>`, Well-Known Types (`Timestamp`, `Duration`, `Any`, wrappers), proto3 `mergeFrom`, and `@ProtoUnknown UnknownFields`.
- **28 opt-in built-in adapters + custom `ProtoAdapter`**: Map `java.time.*`, `BigDecimal`, `UUID`, `InetAddress`, `URI`, or domain types to proto scalars, including independent `keyAdapter` / `valueAdapter` on `Map` fields.
- **GraalVM Native Image & Isolating APT**: Per-type codecs and conditional `reflect-config.json` (no global registry), plus direct `ProtoCodec` methods (`UserProtoCodec.INSTANCE.toBytes(user)`) for 100% reflection-free tree-shaking.

## Installation

See the Maven Central badge above for the latest released version. Keep `protovia-core` and `protovia-processor` on the **same version**.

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

`protovia-processor` is auto-discovered via `META-INF/services` once it is on the compiler classpath (`provided` in Maven is enough).

<details>
<summary>Compiler options (<code>-Aprotovia.protoOut</code>, <code>-Aprotovia.nativeMetadata</code>)</summary>

By default, `.proto` files are written to `SOURCE_OUTPUT/proto/` (Maven: `target/generated-sources/annotations/proto/…`) and are not packaged into the jar. Pass `-Aprotovia.protoOut` to mirror them into a directory for `buf` or other languages:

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

To disable emitting per-type GraalVM `reflect-config.json` files under `CLASS_OUTPUT/META-INF/native-image/…`, pass `-Aprotovia.nativeMetadata=false`.

</details>

## Quick Start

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
  private Address address;               // nested @ProtoMessage
  @ProtoField(number = 4)
  private List<String> tags;             // repeated
  @ProtoField(number = 5)
  private Map<String, Integer> scores;
  @ProtoField(number = 6)
  private Status status;                 // @ProtoEnum
  @ProtoField(number = 7, optional = true)
  private Integer level;
  // getters / setters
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

Serialize, deserialize, and merge:

```java
byte[] bytes = Protovia.toBytes(user);
User back = Protovia.fromBytes(bytes, User.class);
User merged = Protovia.mergeFrom(patchBytes, user);

// Zero-reflection direct codec API (ideal for GraalVM Native Image)
byte[] direct = UserProtoCodec.INSTANCE.toBytes(user);
User parsed = UserProtoCodec.INSTANCE.fromBytes(direct);

// Isolated per-trust-domain safety limits
ProtoCodec<User> strict = UserProtoCodec.INSTANCE.withLimits(1024 * 1024, 32);
User untrusted = strict.fromBytes(direct);
```

Compiling emits `target/generated-sources/annotations/proto/example/v1/user.proto` (not copied into the jar):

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

## How It Works

1. Annotate types with `@ProtoMessage` / `@ProtoEnum` and members with `@ProtoField(number = N)`.
2. At compile time, `protovia-processor` generates `<Type>ProtoCodec` in the same package (`Outer$InnerProtoCodec` for nested types), per-type GraalVM `reflect-config.json` under `CLASS_OUTPUT/META-INF/native-image/…`, and `.proto` files under `SOURCE_OUTPUT/proto/`.
3. At runtime, `Protovia.*(…, User.class)` resolves `UserProtoCodec.INSTANCE` via `ClassValue` (no entity-field reflection), or call methods directly on `UserProtoCodec.INSTANCE` (e.g. `UserProtoCodec.INSTANCE.toBytes(user)`) for static zero-reflection dispatch. The `.proto` files are for other languages and docs; the runtime codec never reads them.

## Core Capabilities at a Glance

- **Schema modeling & entity rules** — `record`, POJO, immutable builders / Lombok, mixin superclasses, `oneof`, `@ProtoReserved`, `@ProtoDeterministic`, `@ProtoUnknown`, mutable decoded collections & unboxed primitive lists → [`docs/schema-guide.md`](docs/schema-guide.md)
- **Type adapters** — 28 opt-in adapters, custom `ProtoAdapter<J, W>`, independent map `keyAdapter` / `valueAdapter`, discovery precedence → [`docs/adapters.md`](docs/adapters.md)
- **Runtime API, merge & Native Image** — `ProtoCodec` first-class API, `ProtoLimits`, `Protovia` facade, zero-copy heap `ByteBuffer`, streams (`throws IOException`), delimited framing, proto3 `mergeFrom`, `ProtoAny`, GraalVM Native Image → [`docs/runtime-guide.md`](docs/runtime-guide.md)

## Common Runtime API

```java
// Zero-reflection direct codec API (recommended for Native Image and custom limits)
byte[] bytes = UserProtoCodec.INSTANCE.toBytes(user);
User back = UserProtoCodec.INSTANCE.fromBytes(bytes);
User fromBuf = UserProtoCodec.INSTANCE.fromByteBuffer(byteBuffer);   // zero-copy for heap buffers
User merged = UserProtoCodec.INSTANCE.mergeFrom(bytes, existing);    // also accepts ByteBuffer / InputStream
UserProtoCodec.INSTANCE.write(out, user);                            // throws IOException
User fromStream = UserProtoCodec.INSTANCE.read(in);                  // throws IOException
UserProtoCodec.INSTANCE.writeDelimited(out, user);                   // varint32 length-prefixed framing
User framed = UserProtoCodec.INSTANCE.readDelimited(in);             // null on clean EOF; throws IOException
ProtoAny packed = UserProtoCodec.INSTANCE.pack(user);                // google.protobuf.Any
boolean isUser = packed.is(UserProtoCodec.INSTANCE);
User unpacked = UserProtoCodec.INSTANCE.unpack(packed);

// Isolated per-trust-domain safety limits
ProtoCodec<User> strict = UserProtoCodec.INSTANCE.withLimits(1024 * 1024, 32);
User untrusted = strict.fromBytes(bytes);
User untrustedAny = strict.unpack(packed);

// Convenience Class<T> static facade (uses each codec's limits(); ProtoLimits.DEFAULT for built-in/generated)
byte[] b = Protovia.toBytes(user);
User u = Protovia.fromBytes(b, User.class);
Protovia.register(ThirdParty.class, thirdPartyCodec);                // fallback for unannotated types only
Protovia.unregister(ThirdParty.class);
```

See [`docs/runtime-guide.md`](docs/runtime-guide.md) for the complete API list, `ProtoLimits`, `mergeFrom` rules, `IOException` separation, `register` contract, and Native Image details.

## Modules

| Artifact | Role |
|---|---|
| `protovia-core` | Annotations, wire engine, codecs, built-in adapters, `Protovia` facade |
| `protovia-processor` | Isolating annotation processor generating `XxxProtoCodec` and `.proto` files |
| `protovia-itest` | End-to-end + official `protobuf-java` interop tests |
| `protovia-bench` | JMH benchmarks against official `protobuf-java` |

`protovia-core` has **zero third-party runtime dependencies** and uses **no `sun.misc.Unsafe`**. JPMS `Automatic-Module-Name` headers are `io.github.rawvoid.protovia` and `io.github.rawvoid.protovia.processor`.

## Documentation

| Guide | Contents |
|---|---|
| [`docs/schema-guide.md`](docs/schema-guide.md) | Type mapping, POJO/immutable/record rules, presence, collection mutability, mixin inheritance, `oneof`, enums, `@ProtoUnknown`, `@ProtoDeterministic`, `.proto` export, `@ProtoReserved` |
| [`docs/adapters.md`](docs/adapters.md) | 28 built-in adapters, custom `ProtoAdapter`, discovery precedence, map `keyAdapter`/`valueAdapter`, adapter presence semantics |
| [`docs/runtime-guide.md`](docs/runtime-guide.md) | `ProtoCodec` & `Protovia` API, `ProtoLimits`, `ProtoAny`, proto3 `mergeFrom` rules, `IOException` separation, fallback `register`, GraalVM Native Image, JPMS & SPI compatibility |
| [`docs/architecture.md`](docs/architecture.md) | Wire engine hot paths, `SizeCache`, UTF-8, Isolating APT pipeline, wide-DTO splitting, design boundaries |
| [`docs/roadmap.md`](docs/roadmap.md) | Planned features and locked architectural invariants |

## Current Scope & Non-Goals

On the [roadmap](docs/roadmap.md): `google.protobuf.Struct` / `Value` / `ListValue`, proto3 JSON mapping (`protovia-json` module), and streaming `InputStream` refill.

Intentional non-goals: `.proto`-to-Java import (Java stays the schema) and proto2 `required` / custom defaults.

## Build & Benchmarks

```bash
mvn test
```

Requires Java 21. Interop tests verify Protovia bytes against `protobuf-java` `DynamicMessage` in both directions.

`protovia-bench` compares Protovia against `protobuf-java` **4.37.1 generated** messages (not `DynamicMessage`):

```bash
mvn -pl protovia-bench -am package
java -jar protovia-bench/target/benchmarks.jar
```

## License

Apache License 2.0. See [LICENSE](LICENSE).
