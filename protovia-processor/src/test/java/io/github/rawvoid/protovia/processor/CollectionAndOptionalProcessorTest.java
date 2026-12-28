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

package io.github.rawvoid.protovia.processor;

import com.google.testing.compile.Compilation;
import com.google.testing.compile.JavaFileObjects;
import org.junit.jupiter.api.Test;

import static com.google.testing.compile.CompilationSubject.assertThat;
import static com.google.testing.compile.Compiler.javac;

/**
 * Tests validation and code generation for collection, array, map, optional, and binary field types on POJOs and records.
 *
 * @author Rawvoid
 */
class CollectionAndOptionalProcessorTest {

    @Test
    void packedIntegerListWritesViaIntArrayList() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(JavaFileObjects.forSourceLines(
                "demo.Nums",
                "package demo;",
                "import io.github.rawvoid.protovia.annotation.ProtoField;",
                "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                "import java.util.List;",
                "@ProtoMessage",
                "public class Nums {",
                "  @ProtoField(number = 1) public List<Integer> ranks;",
                "}"));
        assertThat(compilation).succeeded();
        assertThat(compilation)
            .generatedSourceFile("demo.NumsProtoCodec")
            .contentsAsUtf8String()
            .contains("import io.github.rawvoid.protovia.collect.IntArrayList");
        assertThat(compilation)
            .generatedSourceFile("demo.NumsProtoCodec")
            .contentsAsUtf8String()
            .contains("ProtoLists.ensureIntList(msg.ranks)");
        assertThat(compilation)
            .generatedSourceFile("demo.NumsProtoCodec")
            .contentsAsUtf8String()
            .contains("PackedWire.sizeInt32(f_ranks, \"ranks\")");
        assertThat(compilation)
            .generatedSourceFile("demo.NumsProtoCodec")
            .contentsAsUtf8String()
            .contains("PackedWire.writeInt32(writer, f_ranks, \"ranks\")");
        assertThat(compilation)
            .generatedSourceFile("demo.NumsProtoCodec")
            .contentsAsUtf8String()
            .contains("PackedWire.readInt32(reader, _col_1)");
    }

    @Test
    void boxedIntegerArrayUsesToArrayNotToIntArray() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(JavaFileObjects.forSourceLines(
                "demo.Nums",
                "package demo;",
                "import io.github.rawvoid.protovia.annotation.ProtoField;",
                "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                "@ProtoMessage",
                "public class Nums {",
                "  @ProtoField(number = 1) public int[] primitive;",
                "  @ProtoField(number = 2) public Integer[] boxed;",
                "}"));
        assertThat(compilation).succeeded();
        assertThat(compilation)
            .generatedSourceFile("demo.NumsProtoCodec")
            .contentsAsUtf8String()
            .contains("toIntArray()");
        assertThat(compilation)
            .generatedSourceFile("demo.NumsProtoCodec")
            .contentsAsUtf8String()
            .contains("toArray(Integer[]::new)");
    }

    @Test
    void optionalByteArrayAndJavaOptionalByteArrayCompile() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                JavaFileObjects.forSourceLines(
                    "demo.BlobPojo",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import java.util.Optional;",
                    "@ProtoMessage",
                    "public class BlobPojo {",
                    "  @ProtoField(number = 1, optional = true) public byte[] raw;",
                    "  @ProtoField(number = 2) public Optional<byte[]> opt = Optional.empty();",
                    "}"),
                JavaFileObjects.forSourceLines(
                    "demo.BlobRecord",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import java.util.Optional;",
                    "@ProtoMessage",
                    "public record BlobRecord(",
                    "  @ProtoField(number = 1, optional = true) byte[] raw,",
                    "  @ProtoField(number = 2) Optional<byte[]> opt) {}"));
        assertThat(compilation).succeeded();
        assertThat(compilation)
            .generatedSourceFile("demo.BlobPojoProtoCodec")
            .contentsAsUtf8String()
            .contains("if (f_raw != null)");
        assertThat(compilation)
            .generatedSourceFile("demo.BlobPojoProtoCodec")
            .contentsAsUtf8String()
            .doesNotContain("f_raw.length != 0");
        assertThat(compilation)
            .generatedSourceFile("demo.BlobPojoProtoCodec")
            .contentsAsUtf8String()
            .contains("if (f_opt != null && f_opt.isPresent())");
        assertThat(compilation)
            .generatedSourceFile("demo.BlobPojoProtoCodec")
            .contentsAsUtf8String()
            .contains("Optional.of(reader.readBytes())");
        assertThat(compilation)
            .generatedSourceFile("demo.BlobRecordProtoCodec")
            .contentsAsUtf8String()
            .contains("Optional.of(reader.readBytes())");
    }

    @Test
    void unsupportedAbstractCollectionsAndMapsFail() {
        Compilation queue = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(JavaFileObjects.forSourceLines(
                "demo.BadQueue",
                "package demo;",
                "import io.github.rawvoid.protovia.annotation.ProtoField;",
                "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                "import java.util.Queue;",
                "@ProtoMessage public class BadQueue {",
                "  @ProtoField(number = 1) public Queue<String> items;",
                "}"));
        assertThat(queue).hadErrorContaining("unsupported collection type Queue");

        Compilation deque = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(JavaFileObjects.forSourceLines(
                "demo.BadDeque",
                "package demo;",
                "import io.github.rawvoid.protovia.annotation.ProtoField;",
                "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                "import java.util.Deque;",
                "@ProtoMessage public class BadDeque {",
                "  @ProtoField(number = 1) public Deque<String> items;",
                "}"));
        assertThat(deque).hadErrorContaining("unsupported collection type Deque");

        Compilation customMap = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                JavaFileObjects.forSourceLines(
                    "demo.MyMap",
                    "package demo;",
                    "import java.util.Map;",
                    "public interface MyMap<K, V> extends Map<K, V> {}"),
                JavaFileObjects.forSourceLines(
                    "demo.BadMap",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "@ProtoMessage public class BadMap {",
                    "  @ProtoField(number = 1) public MyMap<String, Integer> scores;",
                    "}"));
        assertThat(customMap).hadErrorContaining("unsupported map type MyMap");

        Compilation noDefaultCtor = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                JavaFileObjects.forSourceLines(
                    "demo.NoDefaultList",
                    "package demo;",
                    "import java.util.ArrayList;",
                    "public class NoDefaultList<E> extends ArrayList<E> {",
                    "  public NoDefaultList(int cap) { super(cap); }",
                    "}"),
                JavaFileObjects.forSourceLines(
                    "demo.BadList",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "@ProtoMessage public class BadList {",
                    "  @ProtoField(number = 1) public NoDefaultList<String> items;",
                    "}"));
        assertThat(noDefaultCtor).hadErrorContaining("must have an accessible no-arg constructor");

        Compilation localList = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                JavaFileObjects.forSourceLines(
                    "demo.LocalList",
                    "package demo;",
                    "import java.util.ArrayList;",
                    "class LocalList extends ArrayList<String> {}"),
                JavaFileObjects.forSourceLines(
                    "demo.WithLocalList",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "@ProtoMessage public class WithLocalList {",
                    "  @ProtoField(number = 1) LocalList items;",
                    "}"));
        assertThat(localList).succeeded();
        assertThat(localList).generatedSourceFile("demo.WithLocalListProtoCodec");

        Compilation privateList = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                JavaFileObjects.forSourceLines(
                    "demo.BadHidden",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import java.util.ArrayList;",
                    "@ProtoMessage public class BadHidden {",
                    "  private static class HiddenList extends ArrayList<String> {}",
                    "  @ProtoField(number = 1) HiddenList items;",
                    "}"));
        assertThat(privateList).hadErrorContaining("is not accessible from demo");
    }

    @Test
    void concreteSortedAndPrimitiveCollectionsCompileOnPojoAndRecord() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                JavaFileObjects.forSourceLines(
                    "demo.StringList",
                    "package demo;",
                    "import java.util.ArrayList;",
                    "public class StringList extends ArrayList<String> {}"),
                JavaFileObjects.forSourceLines(
                    "demo.ScoreMap",
                    "package demo;",
                    "import java.util.HashMap;",
                    "public class ScoreMap extends HashMap<String, Integer> {}"),
                JavaFileObjects.forSourceLines(
                    "demo.AllCollectionsPojo",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import io.github.rawvoid.protovia.collect.BooleanArrayList;",
                    "import io.github.rawvoid.protovia.collect.DoubleArrayList;",
                    "import io.github.rawvoid.protovia.collect.FloatArrayList;",
                    "import io.github.rawvoid.protovia.collect.IntArrayList;",
                    "import io.github.rawvoid.protovia.collect.LongArrayList;",
                    "import java.util.*;",
                    "import java.util.concurrent.*;",
                    "@ProtoMessage",
                    "public class AllCollectionsPojo {",
                    "  @ProtoField(number = 1) public ArrayList<String> arrayList;",
                    "  @ProtoField(number = 2) public LinkedList<String> linkedList;",
                    "  @ProtoField(number = 3) public LinkedList<Integer> linkedInts;",
                    "  @ProtoField(number = 4) public HashSet<String> hashSet;",
                    "  @ProtoField(number = 5) public LinkedHashSet<String> linkedHashSet;",
                    "  @ProtoField(number = 6) public TreeSet<String> treeSet;",
                    "  @ProtoField(number = 7) public SortedSet<String> sortedSet;",
                    "  @ProtoField(number = 8) public NavigableSet<String> navigableSet;",
                    "  @ProtoField(number = 9) public Collection<String> collection;",
                    "  @ProtoField(number = 10) public Collection<Integer> intCollection;",
                    "  @ProtoField(number = 11) public ArrayDeque<String> arrayDeque;",
                    "  @ProtoField(number = 12) public IntArrayList ints;",
                    "  @ProtoField(number = 13) public LongArrayList longs;",
                    "  @ProtoField(number = 14) public FloatArrayList floats;",
                    "  @ProtoField(number = 15) public DoubleArrayList doubles;",
                    "  @ProtoField(number = 16) public BooleanArrayList bools;",
                    "  @ProtoField(number = 17) public HashMap<String, Integer> hashMap;",
                    "  @ProtoField(number = 18) public LinkedHashMap<String, Integer> linkedHashMap;",
                    "  @ProtoField(number = 19) public TreeMap<String, Integer> treeMap;",
                    "  @ProtoField(number = 20) public SortedMap<String, Integer> sortedMap;",
                    "  @ProtoField(number = 21) public NavigableMap<String, Integer> navigableMap;",
                    "  @ProtoField(number = 22) public ConcurrentMap<String, Integer> concurrentMap;",
                    "  @ProtoField(number = 23) public ConcurrentNavigableMap<String, Integer> concurrentNavigableMap;",
                    "  @ProtoField(number = 24) public ConcurrentHashMap<String, Integer> concurrentHashMap;",
                    "  @ProtoField(number = 25) public StringList customList;",
                    "  @ProtoField(number = 26) public ScoreMap customMap;",
                    "}"),
                JavaFileObjects.forSourceLines(
                    "demo.AllCollectionsRecord",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import io.github.rawvoid.protovia.collect.IntArrayList;",
                    "import java.util.*;",
                    "import java.util.concurrent.*;",
                    "@ProtoMessage",
                    "public record AllCollectionsRecord(",
                    "  @ProtoField(number = 1) ArrayList<String> arrayList,",
                    "  @ProtoField(number = 2) LinkedList<String> linkedList,",
                    "  @ProtoField(number = 3) HashSet<String> hashSet,",
                    "  @ProtoField(number = 4) TreeSet<String> treeSet,",
                    "  @ProtoField(number = 5) SortedSet<String> sortedSet,",
                    "  @ProtoField(number = 6) NavigableSet<String> navigableSet,",
                    "  @ProtoField(number = 7) Collection<String> collection,",
                    "  @ProtoField(number = 8) Collection<Integer> intCollection,",
                    "  @ProtoField(number = 9) IntArrayList ints,",
                    "  @ProtoField(number = 10) HashMap<String, Integer> hashMap,",
                    "  @ProtoField(number = 11) LinkedHashMap<String, Integer> linkedHashMap,",
                    "  @ProtoField(number = 12) TreeMap<String, Integer> treeMap,",
                    "  @ProtoField(number = 13) SortedMap<String, Integer> sortedMap,",
                    "  @ProtoField(number = 14) NavigableMap<String, Integer> navigableMap,",
                    "  @ProtoField(number = 15) StringList customList,",
                    "  @ProtoField(number = 16) ScoreMap customMap) {}"));
        assertThat(compilation).succeeded();
        assertThat(compilation)
            .generatedSourceFile("demo.AllCollectionsPojoProtoCodec")
            .contentsAsUtf8String()
            .contains("ProtoLists.ensureMutableCollection(_cur, ArrayList::new)");
        assertThat(compilation)
            .generatedSourceFile("demo.AllCollectionsPojoProtoCodec")
            .contentsAsUtf8String()
            .contains("ProtoLists.ensureMutableCollection(_cur, IntArrayList::new)");
        assertThat(compilation)
            .generatedSourceFile("demo.AllCollectionsPojoProtoCodec")
            .contentsAsUtf8String()
            .contains("ProtoLists.ensureMutableSet(_cur, TreeSet::new)");
        assertThat(compilation)
            .generatedSourceFile("demo.AllCollectionsPojoProtoCodec")
            .contentsAsUtf8String()
            .contains("_col_12 = _cur != null ? _cur : new IntArrayList()");
        assertThat(compilation)
            .generatedSourceFile("demo.AllCollectionsPojoProtoCodec")
            .contentsAsUtf8String()
            .contains("ProtoLists.ensureMutableMap(_cur, TreeMap::new)");
        assertThat(compilation)
            .generatedSourceFile("demo.AllCollectionsRecordProtoCodec")
            .contentsAsUtf8String()
            .contains("new TreeSet<>(existing.sortedSet())");
        assertThat(compilation)
            .generatedSourceFile("demo.AllCollectionsRecordProtoCodec")
            .contentsAsUtf8String()
            .contains("customList.addAll(existing.customList())");
        assertThat(compilation)
            .generatedSourceFile("demo.AllCollectionsRecordProtoCodec")
            .contentsAsUtf8String()
            .contains("customMap.putAll(existing.customMap())");
    }

    @Test
    void nonCollectionOneArgConstructorIsNotTreatedAsCopyConstructor() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                JavaFileObjects.forSourceLines(
                    "demo.TaggedList",
                    "package demo;",
                    "import java.io.Serializable;",
                    "import java.util.ArrayList;",
                    "public class TaggedList extends ArrayList<String> {",
                    "  public TaggedList() {}",
                    "  public TaggedList(Object tag) {}",
                    "  public TaggedList(Serializable tag) {}",
                    "  public TaggedList(Iterable<String> it) {}",
                    "}"),
                JavaFileObjects.forSourceLines(
                    "demo.TaggedMap",
                    "package demo;",
                    "import java.util.HashMap;",
                    "public class TaggedMap extends HashMap<String, Integer> {",
                    "  public TaggedMap() {}",
                    "  public TaggedMap(Object tag) {}",
                    "}"),
                JavaFileObjects.forSourceLines(
                    "demo.Holder",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "@ProtoMessage",
                    "public record Holder(",
                    "  @ProtoField(number = 1) TaggedList items,",
                    "  @ProtoField(number = 2) TaggedMap entries) {}"));
        assertThat(compilation).succeeded();
        assertThat(compilation)
            .generatedSourceFile("demo.HolderProtoCodec")
            .contentsAsUtf8String()
            .contains("items.addAll(existing.items())");
        assertThat(compilation)
            .generatedSourceFile("demo.HolderProtoCodec")
            .contentsAsUtf8String()
            .contains("entries.putAll(existing.entries())");
        assertThat(compilation)
            .generatedSourceFile("demo.HolderProtoCodec")
            .contentsAsUtf8String()
            .doesNotContain("new TaggedList(existing.items())");
        assertThat(compilation)
            .generatedSourceFile("demo.HolderProtoCodec")
            .contentsAsUtf8String()
            .doesNotContain("new TaggedMap(existing.entries())");
    }

    @Test
    void optionalMessageAndOptionalEnumCompileOnPojoAndRecord() {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                JavaFileObjects.forSourceLines(
                    "demo.Addr",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "@ProtoMessage public record Addr(@ProtoField(number = 1) String city) {}"),
                JavaFileObjects.forSourceLines(
                    "demo.Status",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoEnum;",
                    "import io.github.rawvoid.protovia.annotation.ProtoEnumValue;",
                    "import io.github.rawvoid.protovia.annotation.ProtoUnrecognized;",
                    "@ProtoEnum public enum Status {",
                    "  @ProtoEnumValue(0) UNKNOWN,",
                    "  @ProtoEnumValue(1) ACTIVE,",
                    "  @ProtoUnrecognized UNRECOGNIZED",
                    "}"),
                JavaFileObjects.forSourceLines(
                    "demo.Kind",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoEnum;",
                    "import io.github.rawvoid.protovia.annotation.ProtoEnumValue;",
                    "@ProtoEnum public enum Kind { @ProtoEnumValue(0) NONE, @ProtoEnumValue(1) ONE }"),
                JavaFileObjects.forSourceLines(
                    "demo.OptPojo",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import java.time.Instant;",
                    "import java.util.Optional;",
                    "@ProtoMessage",
                    "public class OptPojo {",
                    "  @ProtoField(number = 1) public Optional<Addr> addr = Optional.empty();",
                    "  @ProtoField(number = 2) public Optional<Status> status = Optional.empty();",
                    "  @ProtoField(number = 3) public Optional<Kind> kind = Optional.empty();",
                    "  @ProtoField(number = 4) public Optional<Instant> at = Optional.empty();",
                    "}"),
                JavaFileObjects.forSourceLines(
                    "demo.OptRecord",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import java.time.Instant;",
                    "import java.util.Optional;",
                    "@ProtoMessage",
                    "public record OptRecord(",
                    "  @ProtoField(number = 1) Optional<Addr> addr,",
                    "  @ProtoField(number = 2) Optional<Status> status,",
                    "  @ProtoField(number = 3) Optional<Kind> kind,",
                    "  @ProtoField(number = 4) Optional<Instant> at) {}"));
        assertThat(compilation).succeeded();
        assertThat(compilation)
            .generatedSourceFile("demo.OptPojoProtoCodec")
            .contentsAsUtf8String()
            .contains("if (f_addr != null && f_addr.isPresent())");
        assertThat(compilation)
            .generatedSourceFile("demo.OptPojoProtoCodec")
            .contentsAsUtf8String()
            .contains("if (f_status != null && f_status.isPresent())");
        assertThat(compilation)
            .generatedSourceFile("demo.OptPojoProtoCodec")
            .contentsAsUtf8String()
            .contains("if (_ev_2 != Status.UNRECOGNIZED)");
        assertThat(compilation)
            .generatedSourceFile("demo.OptRecordProtoCodec")
            .contentsAsUtf8String()
            .contains("Instant _msg_4 = f_at.get()");
    }

    @Test
    void mapOfByteBufferAndByteArrayArrayCompileOnPojoAndRecord() throws Exception {
        Compilation compilation = javac()
            .withProcessors(new ProtoviaProcessor())
            .compile(
                JavaFileObjects.forSourceLines(
                    "demo.BytesPojo",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import java.nio.ByteBuffer;",
                    "import java.util.Map;",
                    "@ProtoMessage",
                    "public class BytesPojo {",
                    "  @ProtoField(number = 1) public Map<String, ByteBuffer> buffers;",
                    "  @ProtoField(number = 2) public byte[][] chunks;",
                    "}"),
                JavaFileObjects.forSourceLines(
                    "demo.BytesRecord",
                    "package demo;",
                    "import io.github.rawvoid.protovia.annotation.ProtoField;",
                    "import io.github.rawvoid.protovia.annotation.ProtoMessage;",
                    "import java.nio.ByteBuffer;",
                    "import java.util.Map;",
                    "@ProtoMessage",
                    "public record BytesRecord(",
                    "  @ProtoField(number = 1) Map<String, ByteBuffer> buffers,",
                    "  @ProtoField(number = 2) byte[][] chunks) {}"));
        assertThat(compilation).succeeded();
        String pojoSrc = compilation.generatedSourceFile("demo.BytesPojoProtoCodec")
            .orElseThrow()
            .getCharContent(false)
            .toString();
        int pojoPop = pojoSrc.indexOf("reader.popLimit(_oldLimit)");
        int pojoAlloc = pojoSrc.indexOf("ByteBuffer.allocate(0)");
        if (!pojoSrc.contains("ByteBuffer _v = null;")
            || !pojoSrc.contains("if (_v == null)")
            || !pojoSrc.contains("_v = ByteBuffer.allocate(0);")
            || !(pojoPop >= 0 && pojoPop < pojoAlloc)) {
            throw new AssertionError("expected lazy ByteBuffer init after popLimit in BytesPojoProtoCodec:\n" + pojoSrc);
        }
        assertThat(compilation)
            .generatedSourceFile("demo.BytesPojoProtoCodec")
            .contentsAsUtf8String()
            .contains("toArray(byte[][]::new)");
        String recordSrc = compilation.generatedSourceFile("demo.BytesRecordProtoCodec")
            .orElseThrow()
            .getCharContent(false)
            .toString();
        int recordPop = recordSrc.indexOf("reader.popLimit(_oldLimit)");
        int recordAlloc = recordSrc.indexOf("ByteBuffer.allocate(0)");
        if (!recordSrc.contains("ByteBuffer _v = null;")
            || !recordSrc.contains("if (_v == null)")
            || !recordSrc.contains("_v = ByteBuffer.allocate(0);")
            || !(recordPop >= 0 && recordPop < recordAlloc)) {
            throw new AssertionError("expected lazy ByteBuffer init after popLimit in BytesRecordProtoCodec:\n" + recordSrc);
        }
        assertThat(compilation)
            .generatedSourceFile("demo.BytesRecordProtoCodec")
            .contentsAsUtf8String()
            .contains("toArray(byte[][]::new)");
    }
}
