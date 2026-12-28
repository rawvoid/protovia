# Proto3 JSON Guide

← [Back to README](../README.md)

This guide covers the optional `protovia-json` module: installation and compiler activation, the `JsonCodec<T>` and `ProtoviaJson` runtime APIs, `JsonOptions`, Proto3 JSON mapping and well-known types, custom `JsonAdapter` / `JsonStringAdapter` bindings, `@JsonField` name overrides, GraalVM Native Image metadata, and JMH benchmarks.

## Installation & Auto-Activation

Add `io.github.rawvoid:protovia-json` on the **same version** as `protovia-core` and `protovia-processor`:

**Maven**

```xml
<dependency>
  <groupId>io.github.rawvoid</groupId>
  <artifactId>protovia-json</artifactId>
  <version>${protovia.version}</version>
</dependency>
```

**Gradle (Kotlin DSL)**

```kotlin
dependencies {
    implementation("io.github.rawvoid:protovia-json:$protoviaVersion")
}
```

- `protovia-json` declares `Automatic-Module-Name: io.github.rawvoid.protovia.json`.
- It depends only on `protovia-core` — zero third-party runtime dependencies and zero `sun.misc.Unsafe`.

### Compiler Option (`-Aprotovia.json`)

| Value | Behavior |
|---|---|
| omitted / blank / `auto` | Default. Generates `XxxJsonCodec` whenever `io.github.rawvoid.protovia.json.JsonCodec` is on the compile classpath. |
| `true` | Requires `protovia-json` on the compile classpath; fails compilation if absent. |
| `false` | Disables `XxxJsonCodec` generation even when `protovia-json` is on the classpath. |

Any other value fails compilation. In multi-module builds, non-adapted nested `@ProtoMessage` dependencies must either be compiled in the same compilation or already have their generated `XxxJsonCodec` on the classpath (otherwise compilation fails with an error directing you to enable `protovia-json` on the upstream module or pass `-Aprotovia.json=false`).

## Runtime API

### `JsonCodec<T>` API (Primary, Zero-Reflection Path)

Calling methods directly on generated codecs (e.g. `UserJsonCodec.INSTANCE`) bypasses `ProtoviaJson` and `JsonCodecLookup` completely, enabling static dispatch, per-caller `JsonOptions`, and full tree-shaking under GraalVM Native Image.

```java
JsonCodec<User> codec = UserJsonCodec.INSTANCE;

String json = codec.toJson(user);
User back = codec.fromJson(json);

byte[] utf8 = codec.toBytes(user);                   // UTF-8 encoded JSON bytes
User fromBytes = codec.fromBytes(utf8);
User fromSlice = codec.fromBytes(utf8, offset, length);
User fromBuf = codec.fromByteBuffer(byteBuffer);   // position/limit unchanged; zero-copy for heap buffers

codec.write(outputStream, user);                   // throws IOException
User fromStream = codec.read(inputStream);         // capped at limits().maxMessageSize(); throws IOException

JsonCodec<User> configured = codec.withOptions(options);
JsonCodec<User> limited = codec.withLimits(1024 * 1024, 32);  // preserves all other options
JsonCodec<User> bounded = codec.withLimits(ProtoLimits.of(1024 * 1024, 32));
JsonOptions active = configured.options();
Class<User> javaType = codec.type();
String fullName = codec.protoFullName();           // @ProtoMessage(packageName, name); google.protobuf.* for WKTs

// Low-level streaming hooks implemented by generated and hand-written codecs:
codec.writeTo(jsonWriter, user);
User decoded = codec.readFrom(jsonReader);
```

- `fromByteBuffer(ByteBuffer)` leaves `position` and `limit` unchanged: heap-backed buffers are decoded zero-copy, while direct and read-only buffers are bounds-checked against `options().limits().maxMessageSize()` before copying.
- `JsonCodec<T>` is an `abstract class` whose option and high-level encode/decode/stream methods are `final`, so subclasses cannot bypass `withOptions(JsonOptions)`. Hand-written codecs implement `type()`, `writeTo(JsonWriter, T)`, and `readFrom(JsonReader)` (and optionally override `protoFullName()` and `hasSpecialJsonMapping()`).
- Calling `withOptions(...)` with equal options returns `this`; resetting back to the root codec's options unwraps without nesting.

### `ProtoviaJson` Static Facade (`Class<T>` Lookup)

`ProtoviaJson` provides a convenience facade backed by `JsonCodecLookup`. Each operation uses the resolved codec's `options()` (`JsonOptions.DEFAULT` for all built-in and generated codecs, or custom options if configured on a fallback codec).

```java
JsonCodec<User> codec = ProtoviaJson.codec(User.class);
String json = ProtoviaJson.toJson(user);
byte[] utf8 = ProtoviaJson.toBytes(user);                  // UTF-8 encoded JSON bytes
ProtoviaJson.write(outputStream, user);                          // throws IOException

User a = ProtoviaJson.fromJson(json, User.class);
User b = ProtoviaJson.fromBytes(utf8, User.class);
User c = ProtoviaJson.fromBytes(utf8, offset, length, User.class);
User d = ProtoviaJson.fromByteBuffer(byteBuffer, User.class);
User e = ProtoviaJson.read(inputStream, User.class);             // throws IOException

ProtoviaJson.register(ThirdParty.class, thirdPartyCodec);        // fallback for unannotated types only
ProtoviaJson.unregister(ThirdParty.class);
```

- Instance-taking methods (`toJson`, `toBytes`, `write`) look up by exact runtime `getClass()`. Unwrap dynamic proxy subclasses (e.g. Spring, Hibernate, Mockito) or invoke `XxxJsonCodec.INSTANCE` directly.
- `register(type, codec)` is strictly for **unannotated third-party types** without a built-in or generated codec. It throws `IllegalArgumentException` if `codec.type()` does not match `type` or if `type` already has a built-in well-known or compile-time generated codec, preventing divergence between top-level lookup and statically dispatched nested calls.

### Error Handling (`IOException` vs. `ProtoException`)

- Stream methods (`write`, `read`) declare `throws IOException` so underlying transport failures propagate directly as `IOException`.
- Malformed JSON, invalid UTF-8/Base64/WKT values, unknown or duplicate fields, safety-limit violations, missing codecs, and encode errors throw unchecked `ProtoException` with a non-null `kind()` (`DECODE_ERROR`, `LIMIT_EXCEEDED`, `TYPE_MISMATCH`, `CODEC_NOT_FOUND`, `ENCODE_ERROR`, or `OTHER`).
- `String`, `byte[]`, and `ByteBuffer` methods remain completely unchecked.

## `JsonOptions`

`JsonOptions` is immutable and thread-safe. Share instances across threads and apply them via `codec.withOptions(options)`.

| Option | Default | Behavior |
|---|---|---|
| `limits` | `ProtoLimits.DEFAULT` (64 MiB / depth 100) | Safety caps for JSON input/output, embedded `Any` binary payloads, and nesting depth. Also settable via `withLimits(int, int)` / `builder().limits(int, int)`. |
| `includeDefaultValues` | `false` | Matches Proto3 `alwaysPrintFieldsWithNoPresence`: prints implicit-presence scalars (including enum zero), empty `[]`, and empty `{}`. Never prints unset `optional`, `oneof`, or message/WKT fields. |
| `preserveProtoFieldNames` | `false` | Writes snake_case proto field names instead of lowerCamelCase (or `@JsonField.name`). Reading accepts both effective JSON names and proto names regardless of this setting. |
| `printEnumsAsInts` | `false` | Writes enum values as integer numbers instead of exported enum names. |
| `ignoreUnknownFields` | `false` | Skips unknown JSON object fields (and yields `null` for unknown enum string names) during decoding. |
| `prettyPrint` | `false` | Formats output with 2-space indentation, `": "` after colons, `'\n'` line endings, and compact `{}` / `[]` for empty containers. Default is compact output. |
| `sortMapKeys` | `false` | Sorts map keys canonically on write (see sorting note below). |
| `typeRegistry` | `JsonTypeRegistry.EMPTY` | Registry used to resolve `google.protobuf.Any` payload types (always includes all 12 built-in WKTs). |

**`sortMapKeys` ordering:** String map keys (and `JsonStringAdapter` keys) are sorted by unsigned UTF-8 / Unicode code point order (surrogate-adjusted UTF-16 comparison so supplementary characters `U+10000+` sort after `U+E000..U+FFFF`), `uint32`/`fixed32` via `Integer.compareUnsigned`, `uint64`/`fixed64` via `Long.compareUnsigned`, `int32`/`sint32`/`sfixed32` via `Integer.compare`, `int64`/`sint64`/`sfixed64` via `Long.compare`, and `bool` via `Boolean.compare`. This matches canonical Protobuf/C++ `JsonFormat`, unlike Java `protobuf-java-util`, whose raw `TreeMap` compares `String` in UTF-16 code-unit order and unsigned integer keys (`uint32`/`fixed32`, `uint64`/`fixed64`) as signed `Integer`/`Long`.

```java
JsonOptions options = JsonOptions.builder()
    .limits(1024 * 1024, 32)
    .includeDefaultValues(true)
    .preserveProtoFieldNames(true)
    .printEnumsAsInts(true)
    .ignoreUnknownFields(true)
    .prettyPrint(true)
    .sortMapKeys(true)
    .typeRegistry(registry)
    .build();

// Or adjust from DEFAULT / an existing instance:
JsonOptions compact = options.withPrettyPrint(false).withLimits(512 * 1024, 16);
JsonOptions tweaked = compact.toBuilder().ignoreUnknownFields(false).build();

String out = UserJsonCodec.INSTANCE.withOptions(compact).toJson(user);
User in = UserJsonCodec.INSTANCE.withOptions(compact).fromJson(out);
```

## Proto3 JSON Mapping & Well-Known Types

### Scalars & Enums

- **64-bit integers (`int64`, `sint64`, `sfixed64`, `uint64`, `fixed64`)**: Encoded as quoted decimal strings.
- **Unsigned integers (`uint32`/`fixed32`, `uint64`/`fixed64`)**: Formatted and parsed as unsigned values (`uint32` as JSON number, `uint64` as decimal string).
- **Floating point (`float`, `double`)**: Preserves `-0.0`; non-finite values encode and decode as `"NaN"`, `"Infinity"`, and `"-Infinity"`.
- **`bytes`**: Encoded as standard RFC 4648 Base64 with padding (`+/` and `=`). Decoding accepts standard `+/` or URL-safe `-_`, padded or unpadded, while rejecting mixed alphabets, partial padding, whitespace, invalid characters, and non-zero trailing pad bits.
- **Enums**:
  - Encoded as exported prefixed names (e.g. `STATUS_ACTIVE`) by default, or as integer numbers when `printEnumsAsInts(true)`.
  - Decoding accepts both string names and `int32` numbers.
  - Unknown numeric values map to the `@ProtoUnrecognized` constant (e.g. `UNRECOGNIZED`) if declared, or `null` otherwise.
  - Unknown string names throw `ProtoException` (`DECODE_ERROR`), or yield `null` when `ignoreUnknownFields(true)`.
  - Repeated enum elements and map entries whose enum value decodes as `null` or `@ProtoUnrecognized` are skipped rather than coerced to `0`.

### Presence, `null`, `oneof`, Repeated & Maps

- **Explicit JSON `null`**: Top-level JSON `null` is rejected by `readFrom`. Field-level JSON `null` is treated as absent (skipped via `tryConsumeNull()`, while still counting toward duplicate-field detection). JSON `null` inside repeated elements or map values is passed through to element/value readers (and rejected with `DECODE_ERROR` if an adapter returns `null`).
- **`Optional<T>` / `optional` presence**: Present values (including zero/empty defaults) are always emitted; `Optional.empty()` / `null` is always omitted even when `includeDefaultValues(true)`.
- **Implicit-presence fields**: Default values (`0`, `false`, `""`, empty `bytes`, enum zero) and empty `[]` / `{}` are omitted by default and printed when `includeDefaultValues(true)`.
- **`oneof`**: Active branch writes its case field (empty marker record cases encode and decode as `{}`). Unset `oneof` is always omitted.
- **Repeated & maps**: Maps annotated with `@ProtoDeterministic` always sort keys canonically on write even when `sortMapKeys()` is `false`.

### Well-Known Types (12 Built-ins)

| Protobuf Type | Java Type | JSON Representation |
|---|---|---|
| `google.protobuf.Timestamp` | `java.time.Instant` | Canonical RFC 3339 UTC string with `Z` and 0, 3, 6, or 9 fractional digits on write. Read accepts strict RFC 3339 (`Z` or `±HH:MM`) within `[0001-01-01T00:00:00Z, 9999-12-31T23:59:59.999999999Z]`. |
| `google.protobuf.Duration` | `java.time.Duration` | Signed decimal seconds with `s` suffix and 0, 3, 6, or 9 fractional digits on write, within `[-315576000000.999999999s, 315576000000.999999999s]`. |
| `google.protobuf.*Value` (9 wrappers) | `DoubleValue`, `FloatValue`, `Int64Value`, `UInt64Value`, `Int32Value`, `UInt32Value`, `BoolValue`, `StringValue`, `BytesValue` (in `io.github.rawvoid.protovia.wkt`) | Unwrapped JSON scalar value (e.g. `0`, `"0"`, `false`, `""`). Because wrapper fields are message references, absent (`null` / omitted) stays distinct from a present zero value (e.g. `new Int32Value(0)`). |
| `google.protobuf.Any` | `ProtoAny` | Object with `"@type"` plus inlined message fields for regular messages, or `"@type"` + `"value"` for types with `hasSpecialJsonMapping() == true` (the 12 built-in WKTs). Empty `ProtoAny("", new byte[0])` encodes/decodes as `{}`. |

### `JsonTypeRegistry` for `ProtoAny`

`JsonTypeRegistry` is immutable and thread-safe. All 12 built-in well-known types are always registered and cannot be overridden by proto name or Java class.

```java
JsonTypeRegistry registry = JsonTypeRegistry.builder()
    .add(UserProtoCodec.INSTANCE, UserJsonCodec.INSTANCE)  // explicit pair (zero reflection)
    .add(Order.class)                                      // resolves via CodecLookup & JsonCodecLookup
    .addAll(otherRegistry)                                 // merges custom entries with conflict checks
    .build();

JsonOptions options = JsonOptions.DEFAULT.withTypeRegistry(registry);
String json = AnyJsonCodec.INSTANCE.withOptions(options).toJson(packed);
ProtoAny back = AnyJsonCodec.INSTANCE.withOptions(options).fromJson(json);
```

- `JsonTypeRegistry` also exposes `EMPTY`, `toBuilder()`, `find(String protoFullName)` (returning `JsonTypeRegistry.Entry<T>(protoCodec, jsonCodec)` or `null`), and `contains(String protoFullName)`.
- `Builder.add(protoCodec, jsonCodec)` validates matching Java types and non-blank matching `protoFullName` values, rejects overriding built-ins or conflicting duplicates, and unwraps `ConfiguredJsonCodec` views from `withOptions(...)` to their root codec.
- `AnyJsonCodec` applies the active `JsonOptions` and enforces active `ProtoLimits` (including remaining nesting depth) when encoding and decoding packed payloads.

## Custom JSON Adapters & Field Name Overrides

### `JsonAdapter<T>` and `JsonStringAdapter<T>`

Implement `JsonAdapter<T>` for arbitrary non-null JSON values, or `JsonStringAdapter<T>` (which extends `JsonAdapter<T>`) for string-encoded values and **map keys**. Both follow the `public static final INSTANCE` singleton convention:

```java
public final class MoneyJsonAdapter implements JsonAdapter<Money> {
    public static final MoneyJsonAdapter INSTANCE = new MoneyJsonAdapter();
    private MoneyJsonAdapter() {}

    @Override
    public void writeTo(JsonWriter writer, Money value) {
        writer.beginObject();
        writer.writeFieldName("amount");
        writer.writeInt64(value.cents());
        writer.writeFieldName("currency");
        writer.writeString(value.currency());
        writer.endObject();
    }

    @Override
    public Money readFrom(JsonReader reader) {
        long cents = 0;
        String currency = "";
        reader.beginObject();
        while (reader.nextField()) {
            switch (reader.fieldName()) {
                case "amount" -> cents = reader.readInt64();
                case "currency" -> currency = reader.readString();
                default -> {
                    if (reader.options().ignoreUnknownFields()) {
                        reader.skipValue();
                    } else {
                        throw ProtoException.decodeError("unknown field: " + reader.fieldName());
                    }
                }
            }
        }
        reader.endObject();
        return new Money(cents, currency);
    }
}

public final class LocalDateJsonAdapter implements JsonStringAdapter<LocalDate> {
    public static final LocalDateJsonAdapter INSTANCE = new LocalDateJsonAdapter();
    private LocalDateJsonAdapter() {}

    @Override public String toJsonString(LocalDate value) { return value.toString(); }
    @Override public LocalDate fromJsonString(String value) {
        try {
            return LocalDate.parse(value);
        } catch (DateTimeParseException e) {
            throw ProtoException.decodeError("invalid date: " + value);
        }
    }
}
```

- `JsonAdapter.writeTo` must write exactly one non-null JSON value and **never** call `writer.writeNull()`.
- `JsonAdapter.readFrom` must return a non-null value (returning `null` throws `ProtoException` with kind `DECODE_ERROR`).
- When used as a JSON map key adapter, `JsonStringAdapter.toJsonString` must be injective, and generated codecs invoke `toJsonString` / `fromJsonString` directly (ignoring any overridden `writeTo` / `readFrom`).

### `@JsonField` & `@JsonUseAdapters`

- `@JsonField(name, adapter, keyAdapter, valueAdapter)` overrides a single `@ProtoField` member.
  - `name`: overrides the canonical `jsonName` (aligned with Proto3 `[json_name]`): used on write when `preserveProtoFieldNames` is `false`; `protoName` is used on write when `true`; reading accepts both. Empty string keeps the default derived `jsonName`.
  - `adapter`: applies to singular, `Optional<T>`, and repeated element types.
  - `keyAdapter` / `valueAdapter`: applies to `Map` fields only (`keyAdapter` must implement `JsonStringAdapter`).
- `@JsonUseAdapters({...})` declares scoped adapters on a `@ProtoMessage` class, mixin superclass, or `package-info.java`.

### Discovery Precedence

Highest priority wins:

1. `@JsonField` (`adapter`, or `keyAdapter` / `valueAdapter` for maps)
2. `@JsonUseAdapters` on the leaf `@ProtoMessage`
3. `@JsonUseAdapters` on mixin superclasses (near to far)
4. `@JsonUseAdapters` on the leaf type's `package-info.java`
5. Standard Proto3 JSON mapping / `ProtoAdapter`

Matching a non-`JsonStringAdapter` to a `Map` key fails compilation immediately. Empty `oneof` marker records are not adapted.

### Compile-Time Validation Rules

- **Adapter class**: must be a `public` concrete top-level or `public static` nested class in a named package, with no type parameters, implementing `JsonAdapter<T>` (not `JsonAdapter`, `JsonStringAdapter`, or `*.Unset`).
- **Singleton field**: must declare a `public static final INSTANCE` field whose type is a public, non-raw class assignable to the adapter.
- **Target type `T`**: must be non-parameterized, non-raw (including enclosing types), not `Void`, not a container (`Collection`, `Map`, `Optional`), and not a non-`byte[]` array (`byte[]` is allowed).
- **Duplicate scope entry**: declaring two adapters for the same target type `T` in the same `@JsonUseAdapters` is rejected.
- **`@JsonField` placement**: must sit on the same member as `@ProtoField` (rejected on `@ProtoOneof`, `@ProtoUnknown`, unannotated members, and interface members; duplicate `@JsonField` on a record component and its explicit accessor is rejected).
- **Field-kind restrictions**: `Map` fields must use `keyAdapter` / `valueAdapter` (not `adapter`); non-map fields cannot use `keyAdapter` / `valueAdapter`; `JsonAdapter` cannot target primitive fields or non-`byte[]` primitive arrays.
- **`@JsonField.name`**: non-empty names must not be blank-only whitespace, must not be `"@type"`, must not contain control characters (`< 0x20`), and must not contain unpaired UTF-16 surrogates.
- **Name collisions**: collisions across effective JSON names and preserved proto field names (including `oneof` cases) fail compilation.

### Dual-Track Coexistence Example (`ProtoAdapter` + `JsonAdapter`)

Binary protobuf and JSON adapters are configured independently on the same entity:

```java
@ProtoMessage
@JsonUseAdapters({LocalDateJsonAdapter.class})
public record Invoice(
    @ProtoField(number = 1)
    @JsonField(name = "invoice_id")
    String id,

    @ProtoField(number = 2, adapter = LocalDateEpochDayAdapter.class) // binary: int32 epoch day
    LocalDate issuedOn,                                                // JSON: "2026-08-18" via @JsonUseAdapters

    @ProtoField(number = 3, adapter = MoneyCentsAdapter.class)        // binary: int64 cents
    @JsonField(adapter = MoneyJsonAdapter.class)                       // JSON: {"amount":1234,"currency":"USD"}
    Money total,

    @ProtoField(
        number = 4,
        keyAdapter = UuidStringAdapter.class,                          // binary map key: string
        valueAdapter = LocalDateEpochDayAdapter.class)                 // binary map value: int32
    @JsonField(
        keyAdapter = CompactUuidJsonAdapter.class,                     // JSON map key: custom JsonStringAdapter
        valueAdapter = LocalDateJsonAdapter.class)                     // JSON map value: "2026-08-18"
    Map<UUID, LocalDate> milestones
) {}
```

### Presence Semantics for Adapted Fields

Adapted singular reference fields use Java null-based presence on write:

- Non-null values are **always written**, even if equal to a proto default and `includeDefaultValues` is `false`.
- `null` (or `Optional.empty()`) is **always omitted**, even when `includeDefaultValues` is `true`.

> [!WARNING]
> **Compatibility Boundary:** Binding a `JsonAdapter` or `JsonStringAdapter` completely bypasses `ProtoAdapter`, well-known type codecs, `@ProtoEnum` rules (ignoring `printEnumsAsInts`), and nested `XxxJsonCodec`. Fields using custom JSON adapters produce custom JSON that is **not** compatible with canonical `JsonFormat` or cross-language `google.protobuf.Any` consumers.

## GraalVM Native Image & Benchmarks

### GraalVM Native Image

- **Zero-reflection direct path (`UserJsonCodec.INSTANCE.*`):** Never references `ProtoviaJson` or `JsonCodecLookup`, allowing Native Image to tree-shake all generated reflection entries and unused codecs.
- **Convention lookup path (`ProtoviaJson.fromJson(json, User.class)`):** For each generated `XxxJsonCodec`, the processor writes an Isolating-APT-safe `META-INF/native-image/io.github.rawvoid.protovia.json/<pkg>/<JsonCodecSimpleName>/reflect-config.json` into `CLASS_OUTPUT`. Each entry registers only the codec class and its `INSTANCE` field, guarded by:

  ```json
  "condition": {
    "typeReachable": "io.github.rawvoid.protovia.json.JsonCodecLookup"
  }
  ```

- Pass `-Aprotovia.nativeMetadata=false` to disable emitting per-type `reflect-config.json` files (shared with binary codec metadata).

### Benchmarks

`protovia-bench` includes two JMH suites comparing Protovia against `protobuf-java-util`, Jackson Databind, Jackson with Blackbird, and Fastjson2:

- `JsonBench` — UTF-8 `byte[]` encode/decode
- `JsonStringBench` — `String` encode/decode

```bash
mvn -pl protovia-bench -am package
java -jar protovia-bench/target/benchmarks.jar "JsonBench|JsonStringBench"
```
