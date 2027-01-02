# Protovia Architecture

Protovia is a compile-time Protobuf library for Java 21 built around one core thesis: **the Java entity is the schema**. Users annotate POJOs, immutable classes, records, and enums directly; annotation processing generates zero-reflection `ProtoCodec` implementations speaking official proto3 wire format, alongside standard `.proto` files for cross-language consumers.

```text
@ProtoMessage / @ProtoEnum (Java entity)
        │
        │  javac + APT (protovia-processor, Isolating)
        ├───────────────────────────────────────►  SOURCE_OUTPUT/proto/<path>.proto (+ optional -Aprotovia.protoOut)
        ├───────────────────────────────────────►  CLASS_OUTPUT/META-INF/native-image/io.github.rawvoid.protovia/.../reflect-config.json (opt-out: -Aprotovia.nativeMetadata=false)
        ├───────────────────────────────────────►  CLASS_OUTPUT/META-INF/native-image/io.github.rawvoid.protovia.json/.../reflect-config.json (when JSON enabled, opt-out: -Aprotovia.nativeMetadata=false)
        │
        ├───────────────────────────────────────►  <pkg>.<Type>JsonCodec.INSTANCE  (optional, when protovia-json is on compile classpath)
        │                                                 │
        │                                                 ▼
        │                                          JsonWriter / JsonReader  (pure Java 21 Proto3 JSON engine)
        ▼
  <pkg>.<Type>ProtoCodec.INSTANCE  (zero entity reflection, zero Unsafe)
        │
        ▼
  ProtoWriter / ProtoReader / Utf8 / SizeCache  (hand-written proto3 wire engine)
        │
        ▼
  Official proto3 wire bytes (interoperable with protoc Java, Go, Python, C++, …)
```

---

## 1. Modules

| Module | Responsibility | Runtime Dependencies |
|---|---|---|
| `protovia-core` | Annotations, `ProtoType`, `ProtoCodec`, `ProtoAdapter`, wire engine (`ProtoReader`/`ProtoWriter`/`CodedSize`/`WireSpi`/`PackedWire`/`SizeCache`), runtime SPI (`runtime.GeneratedProtoCodec`, `ProtoMaps`, `ProtoLists`, `UnknownFieldsSupport`), internal cross-module support (`internal.CodecLookupSupport`, `internal.StreamIoSupport`), package-private `CodecLookup` / `ProtoCodecOperations`, unboxed primitive lists + `collect.CollectSpi`, well-known types (`*ProtoCodec` / `WrapperProtoCodecs`), 28 opt-in built-in adapters, `UnknownFields`, `Protovia` | None (zero third-party deps) |
| `protovia-json` | Optional Proto3 JSON runtime: `JsonCodec`, `JsonOptions`, `JsonTypeRegistry`, `JsonAdapter`/`JsonStringAdapter`, `@JsonField`/`@JsonUseAdapters`, WKT JSON codecs (`TimestampJsonCodec`, `DurationJsonCodec`, `AnyJsonCodec`, `WrapperJsonCodecs`), `JsonWriter`/`JsonReader`/`JsonSpi`/`JsonToken`, `json.runtime.GeneratedJsonCodec`/`JsonRuntime`, package-private `JsonCodecLookup`/`JsonCodecOperations`, `ProtoviaJson` | `protovia-core` (zero third-party deps) |
| `protovia-processor` | Isolating APT (`ProtoviaProcessor`): parses Java models, validates proto3 schema rules, emits `*ProtoCodec` sources (via JavaPoet), per-type `.proto` files, conditional GraalVM `reflect-config.json`, and optional `*JsonCodec` sources when `protovia-json` is on the compile classpath | `protovia-core`, `javapoet` (compile-time only for users) |
| `protovia-itest` | End-to-end tests + bidirectional wire and Proto3 JSON interoperability against official `protobuf-java`, `protobuf-java-util`, `DynamicMessage`, and WKT classes | Test-only (`protobuf-java`, `protobuf-java-util`, JUnit, Lombok) |
| `protovia-bench` | JMH benchmarks comparing Protovia wire and Proto3 JSON codecs against `protobuf-java`, `protobuf-java-util`, Jackson, Blackbird, and Fastjson2 | Benchmark only (not published) |

User projects depend on `protovia-core` at runtime and `protovia-processor` as an annotation processor (`provided` / `annotationProcessor`).

---

## 2. Runtime Entry Points & Codec Lookup

- **`ProtoCodec<T>` & `ProtoLimits`**:
  - `ProtoCodec<T>` is an `abstract class` serving as the primary zero-reflection API: all safety-limit and high-level operations (`limits`, `withLimits`, `toBytes`, `fromBytes`, `fromByteBuffer`, `mergeFrom`, `write`, `read`, `writeDelimited`, `readDelimited`, `pack`, `unpack`) are `public final` methods delegating to package-private `ProtoCodecOperations` (single source of truth), so subclasses cannot bypass `withLimits(...)`. Hand-written codecs only implement the 6 core hooks (`type`, `computeSize`, `writeTo`, `readFrom`, and optional `protoFullName` / `mergeFrom`). `ProtoCodec` does not reference `Protovia` or `CodecLookup`, ensuring pure static dispatch and complete GraalVM Native Image tree-shaking.
  - Compile-time generated codecs extend `runtime.GeneratedProtoCodec<T>` (carrying the `SizeCache` SPI: `public boolean needsSizeCache()` defaulting to `false` and `public int computeSize(T, SizeCache)`), keeping `SizeCache` completely off `ProtoCodec`'s public contract. Symmetrically, compile-time generated JSON codecs extend `json.runtime.GeneratedJsonCodec<T>` (carrying `public int estimateJsonSize(T, int)`). Generated `INSTANCE` fields are declared as `ProtoCodec<T>` / `JsonCodec<T>` (with checked narrowing casts to `GeneratedProtoCodec<T>` / `GeneratedJsonCodec<T>` on nested size/hint calls).
  - Stream operations (`read`, `write`, `readDelimited`, `writeDelimited`, `mergeFrom(InputStream, ...)`) propagate `IOException` directly so transport faults are separated from unchecked `ProtoException`s.
  - `ProtoException` exposes a non-null `Kind` enum (`DECODE_ERROR`, `LIMIT_EXCEEDED`, `TYPE_MISMATCH`, `CODEC_NOT_FOUND`, `ENCODE_ERROR`, `OTHER`) so callers can distinguish malformed input, safety-limit rejections, type mismatches, missing/broken codecs, and encoding errors programmatically across binary, JSON, and future formats. Programming argument errors (`ProtoReader` bad slices, `ProtoWriter.of(negative)`, pre-tag nulls) throw standard JDK exceptions (`NullPointerException`, `IndexOutOfBoundsException`, `IllegalArgumentException`).
  - Safety limits (default 64 MiB max message size, nesting depth 100) are immutable `ProtoLimits` values applied per trust domain via `codec.withLimits(...)` (backed by non-nesting package-private `BoundedProtoCodec`, which forwards the 6 core hooks and unwraps back to the delegate when reset) and passed directly to `ProtoReader.of(..., ProtoLimits)`. There are no global mutable limit setters.
  - `ProtoCodec.protoFullName()` defaults to `<javaPackage>.<simpleName>` via `Class#getPackageName()`, matching `@ProtoMessage` defaults; `ProtoCodec.mergeFrom(ProtoReader, T)` defaults to throwing `UnsupportedOperationException` (Fail-Fast).
- **`Protovia`**:
  - Compact `Class<T>` static facade delegating to `CodecLookup.get(...)` and applying the resolved codec's `limits()` (`ProtoLimits.DEFAULT` for built-in and generated codecs; no duplicate `ProtoCodec` overloads, no `toByteBuffer`, no `Protovia.is`).
- **Package-private `CodecLookup` & `internal` package**:
  - `io.github.rawvoid.protovia.CodecLookup` (package-private, backing `Protovia`) delegates to `internal.CodecLookupSupport<ProtoCodec<?>>`, resolving built-in well-known types (`Instant`, `Duration`, `ProtoAny`, and the 9 `wkt.*Value` wrappers) from its immutable `builtins` map and compile-time generated codecs (`com.example.User` → `com.example.UserProtoCodec.INSTANCE`; nested types: `com.example.Outer$InnerProtoCodec`) via a `ClassValue<Object>` cache (`generated`). Symmetrically, `io.github.rawvoid.protovia.json.JsonCodecLookup` is package-private backing `ProtoviaJson`.
  - Shared bounded stream and non-heap `ByteBuffer` helpers live in `internal.StreamIoSupport`, reused by `ProtoCodecOperations` and `JsonCodecOperations`.
  - Only `ClassNotFoundException` is cached as a private `NONE` sentinel inside `CodecLookupSupport`; `ReflectiveOperationException` and malformed `INSTANCE` fields fail fast with `ProtoException` without poisoning the cache.
  - Custom fallback codecs for unannotated third-party types registered via `Protovia.register(type, codec)` (removed via `unregister`) live in `CodecLookupSupport`'s separate `custom` `ConcurrentHashMap` consulted only when `ClassValue` returns `NONE`. Overriding built-in or generated codecs is rejected with `IllegalArgumentException`, eliminating top-level vs. nested dispatch divergence and keeping hot-path reads lock-free with zero volatile override flag.
- **JPMS module names & generated-code SPI**:
  - `protovia-core` declares `Automatic-Module-Name: io.github.rawvoid.protovia`; `protovia-json` declares `Automatic-Module-Name: io.github.rawvoid.protovia.json`; `protovia-processor` declares `Automatic-Module-Name: io.github.rawvoid.protovia.processor`.
  - Generated-code runtime SPI classes (invoked directly by generated codecs: `runtime.GeneratedProtoCodec`, `wire.WireSpi`, `wire.PackedWire`, `wire.SizeCache`, `runtime.ProtoMaps`, `runtime.ProtoLists`, `runtime.UnknownFieldsSupport`, plus `json.runtime.GeneratedJsonCodec`, `json.runtime.JsonRuntime`, and `json.io.JsonSpi`) require matching `protovia-core`, `protovia-json`, and `protovia-processor` versions.
  - Internal cross-package / cross-module support classes (not called by generated codecs): `collect.CollectSpi` (pure static leaf SPI breaking any `collect <-> wire` cycle), `internal.CodecLookupSupport`, and `internal.StreamIoSupport`.
- **Static dispatch**:
  - Generated parent codecs invoke child `XxxProtoCodec.INSTANCE` statically rather than going through `CodecLookup`.
  - No global aggregated registry class is generated, preserving Gradle Isolating incremental compilation.
- **`ProtoCodec.protoFullName()`**:
  - Used by `ProtoAny` `type_url` (`type.googleapis.com/<protoFullName>`) and `.proto` export.
  - Defaults `packageName` to the Java package when blank; well-known types return fixed `google.protobuf.*` names.

---

## 3. Wire Engine & Hot-Path Design

- **Exact two-pass encoding & `SizeCache`**:
  - `ProtoCodec.toBytes` (backed by `ProtoCodecOperations.toBytes`) runs `computeSize(msg, sizes)` first, allocates an exact-size `byte[]` (or returns a shared `EMPTY_BYTES` singleton when size is `0`), then runs `writeTo(writer, msg)`.
  - `SizeCache` records nested message lengths, packed repeated byte lengths, map entry lengths (skipping cache entries for plain non-`String`/non-message maps whose entry sizes are cheap to compute inline, and pre-sizing capacity in bulk via `SizeCache.ensureAdditional`), and cached deterministic map snapshots in strict pre-order so `writeTo` never recomputes nested sizes.
  - Flat messages (no nested messages, maps, packed repeated fields, message repeated fields, or non-empty-message oneofs) inherit `GeneratedProtoCodec.needsSizeCache() == false` and omit `computeSize(T, SizeCache)` completely, allowing `toBytes` to avoid allocating a `SizeCache`. Structured messages override `public boolean needsSizeCache()` to return `true`.
  - All codecs are stateless and thread-safe; `ProtoReader`, `ProtoWriter`, and `SizeCache` are single-threaded per operation.
- **Primitive & varint hot paths**:
  - `CodedSize` uses branchless `Integer.numberOfLeadingZeros` / `Long.numberOfLeadingZeros` formulas matching `protobuf-java` 4.36.2.
  - `ProtoReader` uses unrolled varint32/varint64 fast paths with 10-byte varint continuation-bit validation (matching `protobuf-java` on non-canonical 10th-byte payloads while rejecting >10-byte varints), overflow-safe `require(int)` / `pushLimit`, and little-endian `VarHandle` views for `fixed32`/`fixed64`/`float`/`double`.
  - Generated codecs emit fused `WireSpi.writeTag1*` / `WireSpi.writeTag2*` calls for compile-time 1-byte tags (all scalars) and high-frequency 2-byte tags (`bool`, `int32`/`enum`, `fixed64`/`sfixed64`, `double`), falling back to `writer.writeRawByte` / `WireSpi.writeRawShort` for remaining 1–2 byte tags; `ProtoWriter` keeps slow paths `private static` so HotSpot C2 keeps hot writer entry points compact and avoids `InlineSmallCode` bloat, writes `ByteBuffer` payloads zero-copy via `ByteBuffer.get(pos, buf, off, len)`, and uses `VarHandle` for fixed-width and fused writes.
- **UTF-8 (`Utf8`)**:
  - Encoding takes an ASCII fast path and writes directly into the target `ProtoWriter` buffer, replacing unpaired surrogates with `'?'` (`0x3F`), matching `String.getBytes(UTF_8)` and `protobuf-java`.
  - Decoding uses JDK `new String(..., UTF_8)` SIMD decoding for short strings (`< 32` bytes, validating strictly via `decodeNonAscii` only if `U+FFFD` appears) and an 8-byte SWAR ASCII prefix scan (`scanAsciiPrefix`) with zero-validation `ISO_8859_1` construction (or single-pass strict RFC 3629 `decodeNonAscii` with a per-reader `char[]` scratch buffer for non-ASCII payloads) for longer strings (`>= 32` bytes).
- **Unboxed collections & mutability**:
  - `protovia-core` provides 5 specialized `RandomAccess` primitive lists (`IntArrayList`, `LongArrayList`, `FloatArrayList`, `DoubleArrayList`, `BooleanArrayList`) with lazy empty backing arrays, O(1) `clear()`, O(N) `removeRange`, and zero-boxing `equals`/`hashCode`/`indexOf`/`lastIndexOf`/`contains`.
  - `ProtoLists` supplies PECS-bounded `ensureMutableList`/`Set`/`Collection`/`Map` and `ensureMutablePrimitiveList` across standard interfaces (`List`, `Set`, `SortedSet`, `NavigableSet`, `Collection`, `Map`, `SortedMap`, `NavigableMap`, `ConcurrentMap`, `ConcurrentNavigableMap`) and concrete mutable implementations with an accessible no-arg constructor (`ArrayList`, `LinkedList`, `HashSet`, `TreeSet`, `HashMap`, `LinkedHashMap`, `TreeMap`, `*ArrayList`, …).
  - Decoded collections are mutable and owned by the entity; absent repeated/map fields decode to empty collections rather than `null` (array fields remain `null`).
- **Packed validation & anti-amplification**:
  - Fixed-width packed repeated fields validate alignment before reading (`(_rem & 3) != 0` for 4-byte types, `(_rem & 7) != 0` for 8-byte types → `ProtoException` (`DECODE_ERROR`)) and pre-allocate exact element counts (`_rem >>> 2`, `_rem >>> 3`; `bool` uses `remaining`).
  - Packed scalar varint repeated fields (`int32`, `uint32`, `sint32`, `int64`, `uint64`, `sint64`) pre-count exact varint terminators (`(b & 0x80) == 0`) via an 8-byte SWAR pass (`PackedWireReader.countPackedVarints`) before sizing primitive list backing arrays, avoiding both geometric resizing and 6×–8× multi-byte memory amplification DoS; packed enum repeated fields grow lists geometrically.
  - Generated POJO decoders cache lazy mutable collection/map locals (`_col_<n>`) across loop iterations (at most one getter/ensure/setter per present field) and delegate bulk packed scalar encode/decode/size directly to `PackedWire`.
- **Deterministic maps (`@ProtoDeterministic`)**:
  - Resolution priority (first match wins): member → leaf `@ProtoMessage` → mixin superclasses (near to far) → leaf `package-info` → `false`.
  - `ProtoMaps.sortedEntriesArray` (unadapted keys) and `ProtoMaps.sortedAdaptedEntries` (single-pass Schwartzian transform into `KeyedEntry<W, V>[]`, invoking `adapter.toWire` once per entry) sort once during `computeSize` and push the snapshot into `SizeCache` for reuse in `writeTo` (with automatic fallback when `writeTo` is called without a cache).
  - String keys use Java `String::compareTo` (UTF-16 code units); unsigned integer keys (`uint32`/`fixed32`/`uint64`/`fixed64`) use unsigned comparison.
- **Unknown fields & unknown enums**:
  - Opt-in `@ProtoUnknown UnknownFields` captures raw tags via `UnknownFields.Builder` (lazily allocated private growable byte buffer fed by `WireSpi.captureField`, amortized O(N) capture, 64-bit `presentMask` for O(1) miss checks on `removeField`/`removeFields`).
  - Singular and oneof unknown enum values captured in `UnknownFields` are stripped both on wire overwrite (`_ub.removeField`/`removeFields` during decode/`mergeFrom`) and on application-layer mutation (`UnknownFieldsSupport.serializedSizeExcluding`/`writeToExcluding` during `computeSize`/`writeTo`), preventing stale unknown enums from resurrecting.
  - Closed enums receiving an unknown value clear the Java field to `null` / `Optional.empty()` so untouched round-trips preserve the captured varint.
  - Map entries whose enum value is unknown are never coerced to `0`: when `@ProtoUnknown` is present, the entry bytes are read via `reader.readBytes()`, parsed via `reader.subReader(_entryBytes)` (inheriting limits and nesting depth), and captured raw via `_ub.mergeLengthDelimited(...)`; otherwise the entry is dropped cleanly on the zero-copy `pushLengthDelimited()` path.

---

## 4. Annotation Processor & Code Generation

### Parse Pipeline (`protovia-processor/.../parse`)

1. **`ProtoviaProcessor`**: Isolating processor (`SupportedAnnotationTypes`: `@ProtoMessage`, `@ProtoEnum`), supporting multi-round Lombok deferral when `@Builder` / `@SuperBuilder` / `@Value` / `@Data` / constructor annotations have not yet materialized methods.
2. **`SchemaParser` / `MemberScanner` / `Roles` / `MessageScope`**:
   - Rejects `@ProtoMessage` in the default (unnamed) package.
   - Uses `LinkedHashMap` and declaration-order method lists so member ordering is deterministic across JVMs.
   - Flattens non-`@ProtoMessage` superclasses (MappedSuperclass) via `Types.asMemberOf` (specializing generic bases; rejecting raw/wildcard bases, `@ProtoMessage` superclasses, interface mixins, and any number / proto-name / Java-property collision).
   - Enforces explicit field numbers in `[1, 536870911]` excluding `[19000, 19999]`, plus `@ProtoReserved` number/range/name checks.
3. **`FieldResolver` / `OneofParser` / `AdapterResolver` / `TypeEnv` / `ConstructionResolver`**:
   - Resolves adapters in strict precedence (highest to lowest): field (`adapter`, or `keyAdapter` / `valueAdapter` for maps) / oneof case → leaf `@ProtoMessage` `@ProtoUseAdapters` → mixin superclasses (near to far) → leaf `package-info` `@ProtoUseAdapters` → `@ProtoAdapted` on `J` → built-in WKT/scalar mapping.
   - Resolves `@ProtoOneof.Case` solely from member annotations (`sealed`/`permits` is optional syntax sugar only), enforcing non-overlapping case types and throwing `ProtoException` on unmatched runtime values.
   - Binds immutable construction paths in order: `@ProtoCreator` → `@ProtoBuilder` → `builder()`/`build()` → accessible all-args constructor/factory. Without `-parameters`, positional binding is allowed only when parameter-to-field type assignment is unambiguous (rejecting silent cross-position swaps).

### Code Generation (`protovia-processor/.../gen`)

- **Shared `gen/` infrastructure**: `CommonGenTypes` (shared JavaPoet `ClassName`s and type/expression helpers), `EmitSupport` (shared assignment, immutable instantiation, chunking, `_enumNumber_<Enum>` emission, and static field compaction), `ReadMode` (format-agnostic addressing mode shared by both wire and JSON), and `NativeMetadataWriter` (`writeProto` / `writeJson`). Shared `javax.lang.model` hierarchy and annotation helpers live in `parse/ModelElements`.
- **Binary wire pipeline (`gen/wire/`)**: **`WireCodecGenerator`** builds an immutable **`WireMessagePlan`** (single source of truth for tag/LE constants, `SizeCache` requirements, lazy unknown-field policy, wide-DTO splits, speculative matching steps, and list traversal strategies) and orchestrates `WireSizeEmitter`, `WireWriteEmitter`, `WireReadEmitter` (delegating to `WirePojoReadEmitter`, `WireImmutableReadEmitter`, and `WireFieldReadEmitter`), `WireHelperEmitter`, `WireGenTypes`, and `WireExprs`.
- **GraalVM Native Image metadata (`NativeMetadataWriter`)**:
  - For each `@ProtoMessage`, `writeProto` emits an Isolating-safe per-type `reflect-config.json` into `CLASS_OUTPUT/META-INF/native-image/io.github.rawvoid.protovia/<pkgPath>/<CodecSimpleName>/reflect-config.json` with `originatingElement = type` (compatible with GraalVM 21–25 and Gradle Isolating incremental builds).
  - Registers only the generated codec class and its `INSTANCE` field, guarded by `"condition": { "typeReachable": "io.github.rawvoid.protovia.CodecLookup" }` so pure direct-codec native executables tree-shake all reflection entries. Disable with `-Aprotovia.nativeMetadata=false`.
- **Wide-DTO method splitting**:
  - To keep every generated method below HotSpot's `HugeMethodLimit` (8,000 bytecode bytes so C2 JIT always compiles it), `WireMessagePlan` computes a bytecode-weighted unit count per message (`EmitSupport.SPLIT_THRESHOLD = 80`, `EmitSupport.CHUNK_SIZE = 40`):
    - Weight `1`: scalars, enums, messages, plain maps, non-packable non-message lists, non-enum oneof cases
    - Weight `2`: non-packable arrays (`String[]`, `byte[][]`, `Msg[]`), `List<Message>`, `@ProtoDeterministic` maps, enum oneof cases
    - Weight `3`: packable repeated fields (alignment checks + bulk/unpacked loops)
    - Weight `4`: packable enum arrays (`Status[]`)
  - Normal messages (`<= 80` units) emit flat unsplit methods with zero helper-state allocation and full POJO `_col_<n>` caching.
  - Wide messages (`> 80` units) split into private static chunk helpers (`_computeSize_<k>`, `_writeTo_<k>`, `_readChunk_<k>`, `_collectExcludedEnums_<k>`, `_finalizeArrays_<k>`, `_fillAbsent_<k>`, `_initState_<k>`), backed by private `_ArrayState` (wide POJOs with arrays) or `_ReadState` (wide records/immutables, shared name across both Proto and JSON).
- **Namespace isolation**:
  - All user field/component/`@ProtoUnknown` locals are prefixed with `f_` (`Names.safeLocal`).
  - All generated internal locals (`_size`, `_tag`, `_item`, `_entrySize`, `_entrySlot`, `_oldLimit`, `_k`, `_v`, `_opts`, `_est`, `_seen`, …) and every generated private helper method use `_`-prefixed names across both Proto and JSON.
  - Per-field helpers are keyed by field number (`_packedSize_<n>`, `_sizeList_<n>`, `_writeList_<n>`, `_sizeMapEntry_<n>`, `_writeMapEntry_<n>`, `_readMapEntry_<n>`, `_writeMap_<n>`, `_readMap_<n>`, `_readRepeated_<n>`); enum helpers use injective FQN sanitization (`_enumNumber_<Enum>`, `_enumFrom_<Enum>`, `_enumName_<Enum>`, `_writeEnum_<Enum>`, `_readEnum_<Enum>`).

### `.proto` Export (`protovia-processor/.../proto`)

- `ProtoPrinter` + `ProtoFileWriter` emit one `.proto` per `@ProtoMessage` / `@ProtoEnum` under `SOURCE_OUTPUT/proto/` using `lower_snake_case` filenames (`example.v1.FlightOffer` → `example/v1/flight_offer.proto`), rejecting path collisions in the same compilation.
- Optional `-Aprotovia.protoOut=<dir>` mirrors the tree for external tooling (`buf`, Go, Python). Files are not written to `CLASS_OUTPUT` and do not enter application jars.
- Emits valid proto3 accepted directly by `protoc`: enum `0` value first, `UPPER_SNAKE_CASE` prefixed enum constants, leading `.` on WKT and cross-package references, flattened oneof wrappers, adapted fields as their scalar wire types, `@ProtoReserved` declarations, and no redundant `optional` on message fields.

---

## 5. Optional Proto3 JSON Pipeline

- **Zero compile dependency from `protovia-processor` on `protovia-json`**:
  - `protovia-processor` has no compile/runtime dependency on `protovia-json` (`test`-scoped only for processor unit tests).
  - `ProtoviaProcessor` auto-detects `io.github.rawvoid.protovia.json.JsonCodec` via `Elements.getTypeElement(...)`. Controlled by `-Aprotovia.json=auto|true|false` (defaults to `auto`; `true` fails the compile if `protovia-json` is absent).
- **Mirrored `gen/json/` codegen pipeline**:
  - Mirrors `gen/wire/` cleanly without affecting the binary pipeline (`SchemaParser`, `MessageModel`, `WireCodecGenerator`, `ProtoPrinter`).
  - Under `protovia-processor/.../gen/json/`: `JsonBindingResolver` (reusing `parse/ModelElements`) validates `@JsonField` / `@JsonUseAdapters` and resolves `JsonAdapter` / `JsonStringAdapter` bindings (`JsonAdapterRef`) into an immutable `JsonMessagePlan` paired with precomputed `JsonSlots`.
  - `JsonCodecGenerator` (using shared `CommonGenTypes`, `EmitSupport`, `ReadMode`, and thin `JsonGenTypes`) orchestrates `JsonWriteEmitter`, `JsonSizeHintEmitter`, `JsonReadEmitter`, and `JsonHelperEmitter` to emit `<pkg>.<Type>JsonCodec`.
- **Pure Java 21 runtime engine**:
  - `JsonWriter`, `JsonReader`, `JsonToken`, `JsonNumbers`, `JsonStrings`, and `JsonBase64` in `protovia-json` use pure Java 21 APIs with zero third-party dependencies and zero `Unsafe`.
- **Codegen optimizations & Native Image support**:
  - Pre-encodes field key, field name, and ASCII enum constant literals via `JsonRuntime.ascii(...)` / `JsonRuntime.utf8(...)` and sorts UTF-8 string map keys via `JsonRuntime.UTF8_COMPARATOR` (eliminating per-codec `_ascii` / `_utf8` / `_compareUtf8` boilerplate).
  - Dispatches incoming JSON keys with an FNV-1a 32-bit `switch` (`FNV1A_OFFSET_BASIS = 0x811c9dc5`, `FNV1A_PRIME = 0x01000193`) computed over UTF-8 bytes in `JsonSlots` and accessed via `JsonSpi.fieldNameHash(reader)` / `JsonSpi.fieldNameEquals(reader, ...)`.
  - Splits wide-DTO JSON codecs using `EmitSupport.SPLIT_THRESHOLD = 80`, `EmitSupport.CHUNK_SIZE = 40`, and `JsonSlots.MATCH_SPLIT_THRESHOLD = 60` (with `_ReadState` for wide records/immutables) to keep generated methods C2-JIT-friendly.
  - Resolves dynamic `ProtoAny` payloads through `JsonTypeRegistry`.
  - Emits Isolating-safe per-type `CLASS_OUTPUT/META-INF/native-image/io.github.rawvoid.protovia.json/<pkg>/<JsonCodec>/reflect-config.json` via `NativeMetadataWriter.writeJson(...)`, guarded by `"condition": { "typeReachable": "io.github.rawvoid.protovia.json.JsonCodecLookup" }`.
- For user-facing configuration, options, and adapter usage, see [`docs/json-guide.md`](json-guide.md).

---

## 6. Design Boundaries & Intentional Non-Goals

These constraints are locked architectural decisions:

- **Java stays the schema**: no `.proto`-to-Java import inside Protovia.
- **Explicit field numbers only**: field numbers are never auto-assigned.
- **Zero third-party runtime dependencies & zero `Unsafe`**: `protovia-core` runs on pure Java 21 standard library APIs.
- **Isolating APT**: no global registry generation and no whole-package `.proto` aggregation during `javac`.
- **No runtime schema reflection / `ProtoCodec.schema()`**: external tooling consumes the emitted `.proto` files; breaking-change checks belong to `buf breaking` / CI.
- **Proto3 scope**: no proto2 `required`/custom defaults, no extensions, no group generation (wire groups are skipped or preserved in `UnknownFields`).
