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
import io.github.rawvoid.protovia.ProtoException;
import io.github.rawvoid.protovia.collect.BooleanArrayList;
import io.github.rawvoid.protovia.collect.DoubleArrayList;
import io.github.rawvoid.protovia.collect.FloatArrayList;
import io.github.rawvoid.protovia.collect.IntArrayList;
import io.github.rawvoid.protovia.collect.LongArrayList;
import io.github.rawvoid.protovia.json.JsonCodec;
import io.github.rawvoid.protovia.json.JsonOptions;
import io.github.rawvoid.protovia.json.runtime.GeneratedJsonCodec;
import org.junit.jupiter.api.Test;

import javax.tools.JavaFileObject;
import javax.tools.StandardLocation;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.AbstractSequentialList;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.ListIterator;
import java.util.Map;
import java.util.Set;
import java.util.Vector;

import static com.google.testing.compile.CompilationSubject.assertThat;
import static com.google.testing.compile.Compiler.javac;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Compile-time source inspection and runtime end-to-end verification for JSON write-side
 * optimizations: {@code RandomAccess} indexed loops, outlined {@code _writeList_<n>} sequential
 * fallback helpers, batch {@code JsonSpi.write*Array} primitive list/array emission, and
 * iterator-free {@code estimateJsonSize} hints.
 *
 * @author Rawvoid
 */
class JsonWriteOptimizationTest {

    private static final int HOTSPOT_HUGE_METHOD_LIMIT = 8000;

    @Test
    void generatedSourceUsesBatchSpiRandomAccessDispatchAndOutlinedListFallbacks() throws Exception {
        LoadedBundle bundle = compileAndLoad(
            colorEnumSource(),
            childMessageSource(),
            intHashAdapterSource(),
            allRepeatedStrategiesSource());

        String src = bundle.generatedSource("demo.AllRepeatedJsonCodec");

        // PRIMITIVE_LIST: concrete *ArrayList & primitive arrays call JsonSpi.write*Array directly.
        assertTrue(src.contains("JsonSpi.writeInt32Array(writer, f_intArr);"), src);
        assertTrue(src.contains("JsonSpi.writeUInt32Array(writer, f_uintList);"), src);
        assertTrue(src.contains("JsonSpi.writeInt64Array(writer, f_longList);"), src);
        assertTrue(src.contains("JsonSpi.writeUInt64Array(writer, f_uint64List);"), src);
        assertTrue(src.contains("JsonSpi.writeFloatArray(writer, f_floatList);"), src);
        assertTrue(src.contains("JsonSpi.writeDoubleArray(writer, f_doubleList);"), src);
        assertTrue(src.contains("JsonSpi.writeBoolArray(writer, f_boolList);"), src);
        assertTrue(src.contains("JsonSpi.writeInt32Array(writer, f_intArrSigned);"), src);
        assertTrue(src.contains("JsonSpi.writeUInt64Array(writer, f_fixed64Arr);"), src);
        assertTrue(src.contains("JsonSpi.writeFloatArray(writer, f_floatArr);"), src);
        assertTrue(src.contains("JsonSpi.writeDoubleArray(writer, f_doubleArr);"), src);
        assertTrue(src.contains("JsonSpi.writeBoolArray(writer, f_boolArr);"), src);
        assertFalse(src.contains("f_uintList instanceof IntArrayList"), src);
        assertFalse(src.contains("_writeList_1("), src);
        assertFalse(src.contains("_writeList_2("), src);

        // RANDOM_ACCESS_DISPATCH + PrimitiveBatchOp (List<Integer>): writeTo calls _writeList_13;
        // _writeList_13 dispatches batch SPI -> RandomAccess indexed loop -> sequential foreach.
        String writeTo = extractOverrideMethod(src, "public void writeTo(JsonWriter writer, AllRepeated value)");
        assertFalse(writeTo.contains("f_polyIntList instanceof"), writeTo);
        assertTrue(writeTo.contains("_writeList_13(writer, f_polyIntList);"), writeTo);
        String writeList13 = extractMethod(src, "private static void _writeList_13(JsonWriter writer, List<Integer> values)");
        assertTrue(writeList13.contains("if (values instanceof IntArrayList _prim)"), writeList13);
        assertTrue(writeList13.contains("JsonSpi.writeInt32Array(writer, _prim);"), writeList13);
        assertTrue(writeList13.contains("else if (values instanceof RandomAccess)"), writeList13);
        assertTrue(writeList13.contains("for (int _i = 0, _n = values.size(); _i < _n; _i++)"), writeList13);
        assertTrue(writeList13.contains("for (Integer _item : values)"), writeList13);

        // RANDOM_ACCESS_DISPATCH without primitive batch: List<String>, List<Child>, List<Color>, adapted List<Integer>.
        assertFalse(writeTo.contains("f_polyStringList instanceof"), writeTo);
        assertTrue(writeTo.contains("_writeList_14(writer, f_polyStringList);"), writeTo);
        String writeList14 = extractMethod(src, "private static void _writeList_14(JsonWriter writer, List<String> values)");
        assertTrue(writeList14.contains("if (values instanceof RandomAccess)"), writeList14);

        assertFalse(writeTo.contains("f_polyChildList instanceof"), writeTo);
        assertTrue(writeTo.contains("_writeList_15(writer, f_polyChildList);"), writeTo);
        String writeList15 = extractMethod(src, "private static void _writeList_15(JsonWriter writer, List<Child> values)");
        assertTrue(writeList15.contains("if (values instanceof RandomAccess)"), writeList15);

        assertFalse(writeTo.contains("f_polyColorList instanceof"), writeTo);
        assertTrue(writeTo.contains("_writeList_16(writer, f_polyColorList);"), writeTo);
        String writeList16 = extractMethod(src, "private static void _writeList_16(JsonWriter writer, List<Color> values)");
        assertTrue(writeList16.contains("if (values instanceof RandomAccess)"), writeList16);

        assertFalse(writeTo.contains("f_adaptedPolyList instanceof"), writeTo);
        assertTrue(writeTo.contains("_writeList_17(writer, f_adaptedPolyList);"), writeTo);
        String writeList17 = extractMethod(src, "private static void _writeList_17(JsonWriter writer, List<Integer> values)");
        assertTrue(writeList17.contains("if (values instanceof RandomAccess)"), writeList17);

        // DIRECT_RANDOM_ACCESS: ArrayList<String>, ArrayList<Integer>, adapted IntArrayList (no instanceof / no fallback).
        assertTrue(src.contains("for (int _i = 0, _n = f_arrayListStrings.size(); _i < _n; _i++)"), src);
        assertFalse(src.contains("f_arrayListStrings instanceof RandomAccess"), src);
        assertFalse(src.contains("_writeList_18("), src);

        assertTrue(src.contains("for (int _i = 0, _n = f_arrayListInts.size(); _i < _n; _i++)"), src);
        assertFalse(src.contains("f_arrayListInts instanceof IntArrayList"), src);
        assertFalse(src.contains("f_arrayListInts instanceof RandomAccess"), src);
        assertFalse(src.contains("_writeList_19("), src);

        assertTrue(src.contains("for (int _i = 0, _n = f_adaptedConcrete.size(); _i < _n; _i++)"), src);
        assertFalse(src.contains("f_adaptedConcrete instanceof RandomAccess"), src);
        assertFalse(src.contains("_writeList_20("), src);

        // ITERABLE + PrimitiveBatchOp (Collection<Double>): batch SPI check + foreach fallback, no _writeList_21.
        assertTrue(src.contains("if (f_doubleCol instanceof DoubleArrayList _prim)"), src);
        assertTrue(src.contains("JsonSpi.writeDoubleArray(writer, _prim);"), src);
        assertFalse(src.contains("_writeList_21("), src);

        // ITERABLE without batch: Set<String>, LinkedList<String>, String[], Integer[] (no instanceof / no fallback).
        assertFalse(src.contains("f_tagSet instanceof RandomAccess"), src);
        assertFalse(src.contains("_writeList_22("), src);
        assertFalse(src.contains("f_linkedStrings instanceof RandomAccess"), src);
        assertFalse(src.contains("_writeList_23("), src);
        assertFalse(src.contains("_writeList_24("), src);
        assertFalse(src.contains("_writeList_25("), src);

        // estimateJsonSize remains completely loop-free (O(1) size()/length/get(0) only).
        int estStart = src.indexOf("public int estimateJsonSize(");
        assertTrue(estStart >= 0, src);
        int estEnd = src.indexOf("\n    @Override", estStart + 1);
        String estMethod = estEnd > estStart ? src.substring(estStart, estEnd) : src.substring(estStart);
        assertFalse(estMethod.contains("for ("), "estimateJsonSize must not contain loops:\n" + estMethod);
        assertFalse(estMethod.contains(".isEmpty()"), "estimateJsonSize should avoid double isEmpty()+size():\n" + estMethod);

        assertAllMethodsUnderLimit(bundle.compilation(), "demo/AllRepeatedJsonCodec.class");
    }

    @Test
    void runtimeListTraversalDispatchAndOptionsWorkAcrossAllListImplementations() throws Exception {
        LoadedBundle bundle = compileAndLoad(
            colorEnumSource(),
            childMessageSource(),
            intHashAdapterSource(),
            allRepeatedStrategiesSource());

        JsonCodec<Object> compact = bundle.jsonCodec("demo.AllRepeatedJsonCodec");
        JsonCodec<Object> incDef = compact.withOptions(JsonOptions.builder().includeDefaultValues(true).build());
        JsonCodec<Object> pretty = compact.withOptions(JsonOptions.builder().prettyPrint(true).build());
        JsonCodec<Object> prettyIncDef = compact.withOptions(
            JsonOptions.builder().prettyPrint(true).includeDefaultValues(true).build());
        JsonCodec<Object> presNames = compact.withOptions(
            JsonOptions.builder().preserveProtoFieldNames(true).build());

        Class<?> colorCls = bundle.loadClass("demo.Color");
        Object colorRed = Enum.valueOf(colorCls.asSubclass(Enum.class), "RED");
        Object colorBlue = Enum.valueOf(colorCls.asSubclass(Enum.class), "BLUE");

        Object child1 = newChild(bundle, 1, "alpha");
        Object child2 = newChild(bundle, 2, "beta");

        // 1. Null and empty lists: omitted under DEFAULT, emitted as [] under includeDefaultValues.
        Object allNull = bundle.newInstance("demo.AllRepeated");
        assertEquals("{}", compact.toJson(allNull));
        assertEquals("{}", new String(compact.toBytes(allNull), StandardCharsets.UTF_8));
        String incDefNullJson = incDef.toJson(allNull);
        assertEquals(incDefNullJson, new String(incDef.toBytes(allNull), StandardCharsets.UTF_8));
        assertTrue(incDefNullJson.contains("\"intArr\":[]"), incDefNullJson);
        assertTrue(incDefNullJson.contains("\"uintList\":[]"), incDefNullJson);
        assertTrue(incDefNullJson.contains("\"polyIntList\":[]"), incDefNullJson);
        assertTrue(incDefNullJson.contains("\"polyStringList\":[]"), incDefNullJson);
        assertTrue(incDefNullJson.contains("\"tagSet\":[]"), incDefNullJson);

        Object allEmpty = bundle.newInstance("demo.AllRepeated");
        setField(allEmpty, "intArr", new int[0]);
        setField(allEmpty, "uintList", new IntArrayList());
        setField(allEmpty, "longList", new LongArrayList());
        setField(allEmpty, "uint64List", new LongArrayList());
        setField(allEmpty, "floatList", new FloatArrayList());
        setField(allEmpty, "doubleList", new DoubleArrayList());
        setField(allEmpty, "boolList", new BooleanArrayList());
        setField(allEmpty, "intArrSigned", new int[0]);
        setField(allEmpty, "fixed64Arr", new long[0]);
        setField(allEmpty, "floatArr", new float[0]);
        setField(allEmpty, "doubleArr", new double[0]);
        setField(allEmpty, "boolArr", new boolean[0]);
        setField(allEmpty, "polyIntList", List.of());
        setField(allEmpty, "polyStringList", new LinkedList<>());
        setField(allEmpty, "polyChildList", new ArrayList<>());
        setField(allEmpty, "polyColorList", List.of());
        setField(allEmpty, "adaptedPolyList", new LinkedList<>());
        setField(allEmpty, "arrayListStrings", new ArrayList<>());
        setField(allEmpty, "arrayListInts", new ArrayList<>());
        setField(allEmpty, "adaptedConcrete", new IntArrayList());
        setField(allEmpty, "doubleCol", new DoubleArrayList());
        setField(allEmpty, "tagSet", Set.of());
        setField(allEmpty, "linkedStrings", new LinkedList<>());
        setField(allEmpty, "strArr", new String[0]);
        setField(allEmpty, "boxedIntArr", new Integer[0]);

        assertEquals("{}", compact.toJson(allEmpty));
        assertEquals(incDefNullJson, incDef.toJson(allEmpty));
        assertEquals(prettyIncDef.toJson(allNull), prettyIncDef.toJson(allEmpty));

        // 2. RandomAccess variants (ArrayList, List.of, IntArrayList) + non-RandomAccess LinkedList
        //    + custom sequential list that throws if indexed get() is ever called.
        List<String> noIndexStrings = new NoRandomAccessList<>(List.of("seq-a", "seq-b"), false);
        List<Integer> noIndexInts = new NoRandomAccessList<>(List.of(7, -8, 9), false);
        List<Object> noIndexChildren = new NoRandomAccessList<>(List.of(child1, child2), true);
        List<Object> noIndexColors = new NoRandomAccessList<>(List.of(colorRed, colorBlue), false);
        List<Integer> noIndexAdapted = new NoRandomAccessList<>(List.of(100, 200), false);

        // Baseline using ArrayList / List.of (RandomAccess fast path).
        Object raMsg = populateBaseMessage(bundle, colorRed, colorBlue, child1, child2);
        setField(raMsg, "polyIntList", new ArrayList<>(List.of(7, -8, 9)));
        setField(raMsg, "polyStringList", List.of("seq-a", "seq-b"));
        setField(raMsg, "polyChildList", List.of(child1, child2));
        setField(raMsg, "polyColorList", new ArrayList<>(List.of(colorRed, colorBlue)));
        setField(raMsg, "adaptedPolyList", List.of(100, 200));
        setField(raMsg, "doubleCol", new DoubleArrayList(List.of(1.5, Double.NaN, Double.NEGATIVE_INFINITY)));

        // Identical payload via IntArrayList batch SPI for polyIntList & LinkedHashSet for doubleCol.
        Object batchMsg = populateBaseMessage(bundle, colorRed, colorBlue, child1, child2);
        setField(batchMsg, "polyIntList", new IntArrayList(List.of(7, -8, 9)));
        setField(batchMsg, "polyStringList", new ArrayList<>(List.of("seq-a", "seq-b")));
        setField(batchMsg, "polyChildList", new ArrayList<>(List.of(child1, child2)));
        setField(batchMsg, "polyColorList", List.of(colorRed, colorBlue));
        setField(batchMsg, "adaptedPolyList", new ArrayList<>(List.of(100, 200)));
        setField(batchMsg, "doubleCol", new LinkedHashSet<>(List.of(1.5, Double.NaN, Double.NEGATIVE_INFINITY)));

        // Identical payload via LinkedList & NoRandomAccessList (must route to _writeList_<n> without calling get()).
        Object seqMsg = populateBaseMessage(bundle, colorRed, colorBlue, child1, child2);
        setField(seqMsg, "polyIntList", noIndexInts);
        setField(seqMsg, "polyStringList", noIndexStrings);
        setField(seqMsg, "polyChildList", noIndexChildren);
        setField(seqMsg, "polyColorList", noIndexColors);
        setField(seqMsg, "adaptedPolyList", noIndexAdapted);
        setField(seqMsg, "doubleCol", new LinkedList<>(List.of(1.5, Double.NaN, Double.NEGATIVE_INFINITY)));

        for (JsonCodec<Object> codec : List.of(compact, incDef, pretty, prettyIncDef, presNames)) {
            String raJson = codec.toJson(raMsg);
            String batchJson = codec.toJson(batchMsg);
            String seqJson = codec.toJson(seqMsg);

            assertEquals(raJson, batchJson, "batch SPI and RandomAccess must emit identical JSON");
            assertEquals(raJson, seqJson, "RandomAccess and _writeList_* fallback must emit identical JSON");

            // toBytes (UTF-8) must match toJson byte-for-byte across all variants.
            assertEquals(raJson, new String(codec.toBytes(raMsg), StandardCharsets.UTF_8));
            assertEquals(batchJson, new String(codec.toBytes(batchMsg), StandardCharsets.UTF_8));
            assertEquals(seqJson, new String(codec.toBytes(seqMsg), StandardCharsets.UTF_8));
        }

        // Verify exact special-value formatting in compact JSON.
        String compactJson = compact.toJson(raMsg);
        assertTrue(compactJson.contains("\"intArr\":[-2147483648,0,2147483647]"), compactJson);
        assertTrue(compactJson.contains("\"uintList\":[0,4294967295]"), compactJson);
        assertTrue(compactJson.contains("\"longList\":[\"-9223372036854775808\",\"0\",\"9223372036854775807\"]"), compactJson);
        assertTrue(compactJson.contains("\"uint64List\":[\"0\",\"18446744073709551615\"]"), compactJson);
        assertTrue(compactJson.contains("\"floatList\":[-0.0,\"NaN\",\"Infinity\",\"-Infinity\",1.5]"), compactJson);
        assertTrue(compactJson.contains("\"doubleList\":[-0.0,\"NaN\",\"Infinity\",\"-Infinity\",2.25]"), compactJson);
        assertTrue(compactJson.contains("\"boolList\":[true,false,true]"), compactJson);
        assertTrue(compactJson.contains("\"fixed64Arr\":[\"1\",\"18446744073709551615\"]"), compactJson);
        assertTrue(compactJson.contains("\"adaptedPolyList\":[\"#100\",\"#200\"]"), compactJson);
        assertTrue(compactJson.contains("\"adaptedConcrete\":[\"#5\",\"#-6\"]"), compactJson);
        assertTrue(compactJson.contains("\"polyColorList\":[\"COLOR_RED\",\"COLOR_BLUE\"]"), compactJson);

        // Verify preserveProtoFieldNames uses snake_case keys.
        String presJson = presNames.toJson(raMsg);
        assertTrue(presJson.contains("\"poly_int_list\":[7,-8,9]"), presJson);
        assertTrue(presJson.contains("\"uint_list\":[0,4294967295]"), presJson);

        // Round-trip decode verifies full compatibility with reader.
        Object decoded = compact.fromJson(compactJson);
        assertArrayEquals(new int[]{Integer.MIN_VALUE, 0, Integer.MAX_VALUE}, (int[]) getField(decoded, "intArr"));
        assertEquals(new IntArrayList(List.of(0, -1)), getField(decoded, "uintList"));
        assertEquals(new LongArrayList(List.of(Long.MIN_VALUE, 0L, Long.MAX_VALUE)), getField(decoded, "longList"));
        assertEquals(new LongArrayList(List.of(0L, -1L)), getField(decoded, "uint64List"));
        FloatArrayList decFloats = (FloatArrayList) getField(decoded, "floatList");
        assertEquals(5, decFloats.size());
        assertEquals(Float.floatToRawIntBits(-0.0f), Float.floatToRawIntBits(decFloats.getFloat(0)));
        assertTrue(Float.isNaN(decFloats.getFloat(1)));
        assertEquals(Float.POSITIVE_INFINITY, decFloats.getFloat(2));
        assertEquals(Float.NEGATIVE_INFINITY, decFloats.getFloat(3));
        assertEquals(1.5f, decFloats.getFloat(4));
        DoubleArrayList decDoubles = (DoubleArrayList) getField(decoded, "doubleList");
        assertEquals(5, decDoubles.size());
        assertEquals(Double.doubleToRawLongBits(-0.0d), Double.doubleToRawLongBits(decDoubles.getDouble(0)));
        assertTrue(Double.isNaN(decDoubles.getDouble(1)));
        assertEquals(Double.POSITIVE_INFINITY, decDoubles.getDouble(2));
        assertEquals(Double.NEGATIVE_INFINITY, decDoubles.getDouble(3));
        assertEquals(2.25d, decDoubles.getDouble(4));
        assertEquals(new BooleanArrayList(List.of(true, false, true)), getField(decoded, "boolList"));
        assertEquals(List.of(7, -8, 9), getField(decoded, "polyIntList"));
        assertEquals(List.of("seq-a", "seq-b"), getField(decoded, "polyStringList"));
        assertEquals(List.of(colorRed, colorBlue), getField(decoded, "polyColorList"));
        assertEquals(List.of(100, 200), getField(decoded, "adaptedPolyList"));
        assertEquals(new IntArrayList(List.of(5, -6)), getField(decoded, "adaptedConcrete"));

        // Verify estimateJsonSize runs cleanly and stays within bounds across all shapes.
        Method estimate = GeneratedJsonCodec.class.getDeclaredMethod("estimateJsonSize", Object.class, int.class);
        estimate.setAccessible(true);
        for (Object sample : List.of(allNull, allEmpty, raMsg, batchMsg, seqMsg)) {
            int est = (int) estimate.invoke(compact, sample, 0);
            assertTrue(est > 0 && est <= 262_144, "unexpected estimate: " + est);
        }
    }

    @Test
    void nullElementsThrowEncodeErrorAcrossAllTraversalStrategies() throws Exception {
        LoadedBundle bundle = compileAndLoad(
            colorEnumSource(),
            childMessageSource(),
            intHashAdapterSource(),
            allRepeatedStrategiesSource());

        JsonCodec<Object> codec = bundle.jsonCodec("demo.AllRepeatedJsonCodec");

        // RANDOM_ACCESS_DISPATCH (RandomAccess ArrayList) with null Integer.
        Object raNullInt = bundle.newInstance("demo.AllRepeated");
        setField(raNullInt, "polyIntList", Arrays.asList(1, null, 3));
        assertThrows(ProtoException.class, () -> codec.toJson(raNullInt));
        assertThrows(ProtoException.class, () -> codec.toBytes(raNullInt));

        // RANDOM_ACCESS_DISPATCH (non-RandomAccess LinkedList -> _writeList_*) with null Integer.
        Object seqNullInt = bundle.newInstance("demo.AllRepeated");
        LinkedList<Integer> llInts = new LinkedList<>();
        llInts.add(1);
        llInts.add(null);
        setField(seqNullInt, "polyIntList", llInts);
        assertThrows(ProtoException.class, () -> codec.toJson(seqNullInt));

        // RANDOM_ACCESS_DISPATCH (non-RandomAccess LinkedList -> _writeList_*) with null String.
        Object seqNullStr = bundle.newInstance("demo.AllRepeated");
        LinkedList<String> llStrs = new LinkedList<>();
        llStrs.add("ok");
        llStrs.add(null);
        setField(seqNullStr, "polyStringList", llStrs);
        assertThrows(ProtoException.class, () -> codec.toJson(seqNullStr));

        // DIRECT_RANDOM_ACCESS (ArrayList<String>) with null String.
        Object directNull = bundle.newInstance("demo.AllRepeated");
        ArrayList<String> alStrs = new ArrayList<>();
        alStrs.add(null);
        setField(directNull, "arrayListStrings", alStrs);
        assertThrows(ProtoException.class, () -> codec.toJson(directNull));

        // ITERABLE (Collection<Double> non-DoubleArrayList) with null Double.
        Object colNull = bundle.newInstance("demo.AllRepeated");
        LinkedHashSet<Double> dSet = new LinkedHashSet<>();
        dSet.add(1.0);
        dSet.add(null);
        setField(colNull, "doubleCol", dSet);
        assertThrows(ProtoException.class, () -> codec.toJson(colNull));

        // ITERABLE (boxed Integer[]) with null Integer.
        Object arrNull = bundle.newInstance("demo.AllRepeated");
        setField(arrNull, "boxedIntArr", new Integer[]{1, null});
        assertThrows(ProtoException.class, () -> codec.toJson(arrNull));
    }

    @Test
    void splitWideRepeatedMessageStaysUnderHotSpotHugeMethodLimitAndRoundTrips() throws Exception {
        StringBuilder sb = new StringBuilder();
        sb.append("package demo;\n")
            .append("import io.github.rawvoid.protovia.annotation.ProtoField;\n")
            .append("import io.github.rawvoid.protovia.annotation.ProtoMessage;\n")
            .append("import java.util.List;\n")
            .append("@ProtoMessage\n")
            .append("public class WideLists {\n");
        for (int i = 1; i <= 34; i++) {
            if (i % 2 == 1) {
                sb.append("  @ProtoField(number = ").append(i).append(") public List<Integer> ints").append(i).append(";\n");
            } else {
                sb.append("  @ProtoField(number = ").append(i).append(") public List<String> strs").append(i).append(";\n");
            }
        }
        sb.append("}\n");

        LoadedBundle bundle = compileAndLoad(src("demo.WideLists", sb.toString()));
        String genSrc = bundle.generatedSource("demo.WideListsJsonCodec");
        assertTrue(genSrc.contains("_writeTo_0("), genSrc);
        assertTrue(genSrc.contains("_writeList_1("), genSrc);
        assertTrue(genSrc.contains("_writeList_34("), genSrc);

        assertAllMethodsUnderLimit(bundle.compilation(), "demo/WideListsJsonCodec.class");

        JsonCodec<Object> codec = bundle.jsonCodec("demo.WideListsJsonCodec");
        Object msg = bundle.newInstance("demo.WideLists");
        setField(msg, "ints1", new IntArrayList(List.of(10, 20)));
        setField(msg, "strs2", new LinkedList<>(List.of("a", "b")));
        setField(msg, "ints33", List.of(33, -33));
        setField(msg, "strs34", List.of("end"));

        String json = codec.toJson(msg);
        assertEquals(json, new String(codec.toBytes(msg), StandardCharsets.UTF_8));
        Object decoded = codec.fromJson(json);
        assertEquals(List.of(10, 20), getField(decoded, "ints1"));
        assertEquals(List.of("a", "b"), getField(decoded, "strs2"));
        assertEquals(List.of(33, -33), getField(decoded, "ints33"));
        assertEquals(List.of("end"), getField(decoded, "strs34"));
    }

    @Test
    void compilesAndRoundTripsFinalCustomAndStandardCollectionTypesWithoutJlsErrors() throws Exception {
        LoadedBundle bundle = compileAndLoad(
            src("demo.MyFinalSeqList", """
                package demo;
                import java.util.AbstractSequentialList;
                import java.util.LinkedList;
                import java.util.ListIterator;
                public final class MyFinalSeqList<E> extends AbstractSequentialList<E> {
                  private final LinkedList<E> delegate = new LinkedList<>();
                  public MyFinalSeqList() {}
                  @Override public int size() { return delegate.size(); }
                  @Override public E get(int index) {
                    throw new AssertionError("unexpected indexed get(" + index + ") on MyFinalSeqList");
                  }
                  @Override public ListIterator<E> listIterator(int index) { return delegate.listIterator(index); }
                }
                """),
            src("demo.MyFinalRaList", """
                package demo;
                import java.util.ArrayList;
                public final class MyFinalRaList<E> extends ArrayList<E> {
                  public MyFinalRaList() {}
                }
                """),
            src("demo.JlsEdgeCollections", """
                package demo;
                import io.github.rawvoid.protovia.annotation.ProtoField;
                import io.github.rawvoid.protovia.annotation.ProtoMessage;
                import java.util.ArrayList;
                import java.util.Collection;
                import java.util.HashSet;
                import java.util.LinkedHashSet;
                import java.util.LinkedList;
                import java.util.List;
                import java.util.Set;
                import java.util.Vector;
                @ProtoMessage
                public class JlsEdgeCollections {
                  @ProtoField(number = 1) public MyFinalSeqList<Integer> finalSeqInts;
                  @ProtoField(number = 2) public MyFinalSeqList<String> finalSeqStrings;
                  @ProtoField(number = 3) public MyFinalRaList<Integer> finalRaInts;
                  @ProtoField(number = 4) public MyFinalRaList<String> finalRaStrings;
                  @ProtoField(number = 5) public Set<Integer> intSet;
                  @ProtoField(number = 6) public HashSet<Integer> hashSetInts;
                  @ProtoField(number = 7) public LinkedHashSet<Integer> linkedHashSetInts;
                  @ProtoField(number = 8) public LinkedList<Integer> linkedListInts;
                  @ProtoField(number = 9) public ArrayList<Integer> arrayListInts;
                  @ProtoField(number = 10) public Vector<Integer> vectorInts;
                  @ProtoField(number = 11) public Collection<Integer> collectionInts;
                  @ProtoField(number = 12) public List<Integer> listInts;
                }
                """));

        String src = bundle.generatedSource("demo.JlsEdgeCollectionsJsonCodec");

        // Final sequential list: no instanceof RandomAccess, no instanceof IntArrayList, no _writeList_*.
        assertFalse(src.contains("f_finalSeqInts instanceof"), src);
        assertFalse(src.contains("f_finalSeqStrings instanceof"), src);
        assertFalse(src.contains("_writeList_1("), src);
        assertFalse(src.contains("_writeList_2("), src);

        // Final RandomAccess list, ArrayList, Vector: direct indexed loop, no instanceof, no _writeList_*.
        for (String name : List.of("f_finalRaInts", "f_finalRaStrings", "f_arrayListInts", "f_vectorInts")) {
            assertTrue(src.contains("for (int _i = 0, _n = " + name + ".size(); _i < _n; _i++)"), src);
            assertFalse(src.contains(name + " instanceof"), src);
        }

        // Set / HashSet / LinkedHashSet / LinkedList: no instanceof IntArrayList or RandomAccess.
        for (String name : List.of("f_intSet", "f_hashSetInts", "f_linkedHashSetInts", "f_linkedListInts")) {
            assertFalse(src.contains(name + " instanceof"), src);
        }

        // Collection<Integer> and List<Integer>: legal IntArrayList supertypes keep batch SPI dispatch
        // (with List<Integer> outlined into _writeList_12).
        String writeTo = extractOverrideMethod(src, "public void writeTo(JsonWriter writer, JlsEdgeCollections value)");
        assertTrue(writeTo.contains("if (f_collectionInts instanceof IntArrayList _prim)"), writeTo);
        assertFalse(writeTo.contains("f_collectionInts instanceof RandomAccess"), writeTo);
        assertFalse(writeTo.contains("f_listInts instanceof"), writeTo);
        assertTrue(writeTo.contains("_writeList_12(writer, f_listInts);"), writeTo);
        String writeList12 = extractMethod(src, "private static void _writeList_12(JsonWriter writer, List<Integer> values)");
        assertTrue(writeList12.contains("if (values instanceof IntArrayList _prim)"), writeList12);
        assertTrue(writeList12.contains("else if (values instanceof RandomAccess)"), writeList12);

        // Populate every field and verify compact JSON, UTF-8 bytes, and round-trip fidelity.
        @SuppressWarnings("unchecked")
        List<Integer> finalSeqInts = (List<Integer>) bundle.newInstance("demo.MyFinalSeqList");
        finalSeqInts.addAll(List.of(-10, 0, 10));
        @SuppressWarnings("unchecked")
        List<String> finalSeqStrings = (List<String>) bundle.newInstance("demo.MyFinalSeqList");
        finalSeqStrings.addAll(List.of("seq1", "seq2"));
        @SuppressWarnings("unchecked")
        List<Integer> finalRaInts = (List<Integer>) bundle.newInstance("demo.MyFinalRaList");
        finalRaInts.addAll(List.of(1, 2, 3));
        @SuppressWarnings("unchecked")
        List<String> finalRaStrings = (List<String>) bundle.newInstance("demo.MyFinalRaList");
        finalRaStrings.addAll(List.of("ra1", "ra2"));

        Object msg = bundle.newInstance("demo.JlsEdgeCollections");
        setField(msg, "finalSeqInts", finalSeqInts);
        setField(msg, "finalSeqStrings", finalSeqStrings);
        setField(msg, "finalRaInts", finalRaInts);
        setField(msg, "finalRaStrings", finalRaStrings);
        setField(msg, "intSet", new LinkedHashSet<>(List.of(5, 6)));
        setField(msg, "hashSetInts", new HashSet<>(List.of(7)));
        setField(msg, "linkedHashSetInts", new LinkedHashSet<>(List.of(8, 9)));
        setField(msg, "linkedListInts", new LinkedList<>(List.of(11, 12)));
        setField(msg, "arrayListInts", new ArrayList<>(List.of(13, 14)));
        setField(msg, "vectorInts", new Vector<>(List.of(15, 16)));
        setField(msg, "collectionInts", new IntArrayList(List.of(17, 18)));
        setField(msg, "listInts", new IntArrayList(List.of(19, 20)));

        JsonCodec<Object> codec = bundle.jsonCodec("demo.JlsEdgeCollectionsJsonCodec");
        String json = codec.toJson(msg);
        byte[] utf8 = codec.toBytes(msg);
        assertEquals(json, new String(utf8, StandardCharsets.UTF_8));

        for (Object decoded : List.of(codec.fromJson(json), codec.fromBytes(utf8))) {
            assertEquals(bundle.loadClass("demo.MyFinalSeqList"), getField(decoded, "finalSeqInts").getClass());
            assertEquals(List.of(-10, 0, 10), getField(decoded, "finalSeqInts"));
            assertEquals(bundle.loadClass("demo.MyFinalSeqList"), getField(decoded, "finalSeqStrings").getClass());
            assertEquals(List.of("seq1", "seq2"), getField(decoded, "finalSeqStrings"));
            assertEquals(bundle.loadClass("demo.MyFinalRaList"), getField(decoded, "finalRaInts").getClass());
            assertEquals(List.of(1, 2, 3), getField(decoded, "finalRaInts"));
            assertEquals(bundle.loadClass("demo.MyFinalRaList"), getField(decoded, "finalRaStrings").getClass());
            assertEquals(List.of("ra1", "ra2"), getField(decoded, "finalRaStrings"));
            assertEquals(Set.of(5, 6), getField(decoded, "intSet"));
            assertEquals(Set.of(7), getField(decoded, "hashSetInts"));
            assertEquals(HashSet.class, getField(decoded, "hashSetInts").getClass());
            assertEquals(new LinkedHashSet<>(List.of(8, 9)), getField(decoded, "linkedHashSetInts"));
            assertEquals(LinkedHashSet.class, getField(decoded, "linkedHashSetInts").getClass());
            assertEquals(List.of(11, 12), getField(decoded, "linkedListInts"));
            assertEquals(LinkedList.class, getField(decoded, "linkedListInts").getClass());
            assertEquals(List.of(13, 14), getField(decoded, "arrayListInts"));
            assertEquals(ArrayList.class, getField(decoded, "arrayListInts").getClass());
            assertEquals(List.of(15, 16), getField(decoded, "vectorInts"));
            assertEquals(Vector.class, getField(decoded, "vectorInts").getClass());
            assertEquals(new IntArrayList(List.of(17, 18)), getField(decoded, "collectionInts"));
            assertEquals(new IntArrayList(List.of(19, 20)), getField(decoded, "listInts"));
        }

        // Non-IntArrayList runtime values for Collection<Integer> and List<Integer> emit identical JSON.
        setField(msg, "collectionInts", new LinkedHashSet<>(List.of(17, 18)));
        setField(msg, "listInts", new LinkedList<>(List.of(19, 20)));
        assertEquals(json, codec.toJson(msg));
    }

    // ---- Test model sources & helpers ----

    private static Object populateBaseMessage(
        LoadedBundle bundle, Object colorRed, Object colorBlue, Object child1, Object child2) throws Exception {
        Object msg = bundle.newInstance("demo.AllRepeated");
        setField(msg, "intArr", new int[]{Integer.MIN_VALUE, 0, Integer.MAX_VALUE});
        setField(msg, "uintList", new IntArrayList(List.of(0, -1)));
        setField(msg, "longList", new LongArrayList(List.of(Long.MIN_VALUE, 0L, Long.MAX_VALUE)));
        setField(msg, "uint64List", new LongArrayList(List.of(0L, -1L)));
        FloatArrayList floats = new FloatArrayList();
        floats.addFloat(-0.0f);
        floats.addFloat(Float.NaN);
        floats.addFloat(Float.POSITIVE_INFINITY);
        floats.addFloat(Float.NEGATIVE_INFINITY);
        floats.addFloat(1.5f);
        setField(msg, "floatList", floats);
        DoubleArrayList doubles = new DoubleArrayList();
        doubles.addDouble(-0.0d);
        doubles.addDouble(Double.NaN);
        doubles.addDouble(Double.POSITIVE_INFINITY);
        doubles.addDouble(Double.NEGATIVE_INFINITY);
        doubles.addDouble(2.25d);
        setField(msg, "doubleList", doubles);
        BooleanArrayList bools = new BooleanArrayList();
        bools.addBoolean(true);
        bools.addBoolean(false);
        bools.addBoolean(true);
        setField(msg, "boolList", bools);
        setField(msg, "intArrSigned", new int[]{-42, 42});
        setField(msg, "fixed64Arr", new long[]{1L, -1L});
        setField(msg, "floatArr", new float[]{Float.NaN, 3.5f});
        setField(msg, "doubleArr", new double[]{Double.POSITIVE_INFINITY, -4.5d});
        setField(msg, "boolArr", new boolean[]{false, true});
        setField(msg, "arrayListStrings", new ArrayList<>(List.of("al-1", "al-2")));
        setField(msg, "arrayListInts", new ArrayList<>(List.of(11, 22)));
        setField(msg, "adaptedConcrete", new IntArrayList(List.of(5, -6)));
        setField(msg, "tagSet", new LinkedHashSet<>(List.of("t1", "t2")));
        setField(msg, "linkedStrings", new LinkedList<>(List.of("ll-1", "ll-2")));
        setField(msg, "strArr", new String[]{"sa-1", "sa-2"});
        setField(msg, "boxedIntArr", new Integer[]{99, -99});
        return msg;
    }

    private static Object newChild(LoadedBundle bundle, int id, String name) throws Exception {
        Object c = bundle.newInstance("demo.Child");
        setField(c, "id", id);
        setField(c, "name", name);
        return c;
    }

    private static JavaFileObject colorEnumSource() {
        return src("demo.Color", """
            package demo;
            import io.github.rawvoid.protovia.annotation.ProtoEnum;
            import io.github.rawvoid.protovia.annotation.ProtoEnumValue;
            @ProtoEnum
            public enum Color {
              @ProtoEnumValue(0) UNKNOWN,
              @ProtoEnumValue(1) RED,
              @ProtoEnumValue(2) BLUE
            }
            """);
    }

    private static JavaFileObject childMessageSource() {
        return src("demo.Child", """
            package demo;
            import io.github.rawvoid.protovia.annotation.ProtoField;
            import io.github.rawvoid.protovia.annotation.ProtoMessage;
            @ProtoMessage
            public class Child {
              @ProtoField(number = 1) public int id;
              @ProtoField(number = 2) public String name;
            }
            """);
    }

    private static JavaFileObject intHashAdapterSource() {
        return src("demo.IntHashAdapter", """
            package demo;
            import io.github.rawvoid.protovia.json.JsonAdapter;
            import io.github.rawvoid.protovia.json.io.JsonReader;
            import io.github.rawvoid.protovia.json.io.JsonWriter;
            public final class IntHashAdapter implements JsonAdapter<Integer> {
              public static final IntHashAdapter INSTANCE = new IntHashAdapter();
              @Override public void writeTo(JsonWriter writer, Integer value) {
                writer.writeString("#" + value);
              }
              @Override public Integer readFrom(JsonReader reader) {
                return Integer.parseInt(reader.readString().substring(1));
              }
            }
            """);
    }

    private static JavaFileObject allRepeatedStrategiesSource() {
        return src("demo.AllRepeated", """
            package demo;
            import io.github.rawvoid.protovia.ProtoType;
            import io.github.rawvoid.protovia.annotation.ProtoField;
            import io.github.rawvoid.protovia.annotation.ProtoMessage;
            import io.github.rawvoid.protovia.collect.BooleanArrayList;
            import io.github.rawvoid.protovia.collect.DoubleArrayList;
            import io.github.rawvoid.protovia.collect.FloatArrayList;
            import io.github.rawvoid.protovia.collect.IntArrayList;
            import io.github.rawvoid.protovia.collect.LongArrayList;
            import io.github.rawvoid.protovia.json.annotation.JsonField;
            import java.util.ArrayList;
            import java.util.Collection;
            import java.util.LinkedList;
            import java.util.List;
            import java.util.Set;
            @ProtoMessage
            public class AllRepeated {
              @ProtoField(number = 1, name = "int_arr") public int[] intArr;
              @ProtoField(number = 2, name = "uint_list", type = ProtoType.UINT32) public IntArrayList uintList;
              @ProtoField(number = 3, name = "long_list") public LongArrayList longList;
              @ProtoField(number = 4, name = "uint64_list", type = ProtoType.UINT64) public LongArrayList uint64List;
              @ProtoField(number = 5, name = "float_list") public FloatArrayList floatList;
              @ProtoField(number = 6, name = "double_list") public DoubleArrayList doubleList;
              @ProtoField(number = 7, name = "bool_list") public BooleanArrayList boolList;
              @ProtoField(number = 8, name = "int_arr_signed", type = ProtoType.SINT32) public int[] intArrSigned;
              @ProtoField(number = 9, name = "fixed64_arr", type = ProtoType.FIXED64) public long[] fixed64Arr;
              @ProtoField(number = 10, name = "float_arr") public float[] floatArr;
              @ProtoField(number = 11, name = "double_arr") public double[] doubleArr;
              @ProtoField(number = 12, name = "bool_arr") public boolean[] boolArr;
              @ProtoField(number = 13, name = "poly_int_list") public List<Integer> polyIntList;
              @ProtoField(number = 14, name = "poly_string_list") public List<String> polyStringList;
              @ProtoField(number = 15, name = "poly_child_list") public List<Child> polyChildList;
              @ProtoField(number = 16, name = "poly_color_list") public List<Color> polyColorList;
              @ProtoField(number = 17, name = "adapted_poly_list")
              @JsonField(adapter = IntHashAdapter.class)
              public List<Integer> adaptedPolyList;
              @ProtoField(number = 18, name = "array_list_strings") public ArrayList<String> arrayListStrings;
              @ProtoField(number = 19, name = "array_list_ints") public ArrayList<Integer> arrayListInts;
              @ProtoField(number = 20, name = "adapted_concrete")
              @JsonField(adapter = IntHashAdapter.class)
              public IntArrayList adaptedConcrete;
              @ProtoField(number = 21, name = "double_col") public Collection<Double> doubleCol;
              @ProtoField(number = 22, name = "tag_set") public Set<String> tagSet;
              @ProtoField(number = 23, name = "linked_strings") public LinkedList<String> linkedStrings;
              @ProtoField(number = 24, name = "str_arr") public String[] strArr;
              @ProtoField(number = 25, name = "boxed_int_arr") public Integer[] boxedIntArr;
            }
            """);
    }

    /**
     * Non-{@link java.util.RandomAccess} {@link List} that fails fast if indexed {@link #get(int)}
     * is called for any index {@code > 0}, proving {@code _writeList_<n>} iterates sequentially.
     */
    private static final class NoRandomAccessList<E> extends AbstractSequentialList<E> {

        private final List<E> delegate;
        private final boolean allowIndexZero;

        NoRandomAccessList(List<E> delegate, boolean allowIndexZero) {
            this.delegate = List.copyOf(delegate);
            this.allowIndexZero = allowIndexZero;
        }

        @Override
        public int size() {
            return delegate.size();
        }

        @Override
        public E get(int index) {
            if (!allowIndexZero || index != 0) {
                throw new AssertionError("unexpected indexed get(" + index + ") on non-RandomAccess list");
            }
            return delegate.get(0);
        }

        @Override
        public ListIterator<E> listIterator(int index) {
            return Collections.unmodifiableList(delegate).listIterator(index);
        }
    }

    private static String extractMethod(String src, String signature) {
        int start = src.indexOf(signature);
        assertTrue(start >= 0, "missing method signature: " + signature + "\n" + src);
        int end = src.indexOf("\n    private static ", start + signature.length());
        return end > start ? src.substring(start, end) : src.substring(start);
    }

    private static String extractOverrideMethod(String src, String signature) {
        int start = src.indexOf(signature);
        assertTrue(start >= 0, "missing method signature: " + signature + "\n" + src);
        int end = src.indexOf("\n    @Override", start + signature.length());
        return end > start ? src.substring(start, end) : src.substring(start);
    }

    private static JavaFileObject src(String fqcn, String content) {
        return JavaFileObjects.forSourceString(fqcn, content);
    }

    private static LoadedBundle compileAndLoad(JavaFileObject... sources) {
        Compilation compilation = javac()
            .withOptions("--release", "21", "-Xlint:unchecked", "-Werror")
            .withProcessors(new ProtoviaProcessor())
            .compile(sources);
        assertThat(compilation).succeededWithoutWarnings();
        return new LoadedBundle(compilation);
    }

    private static void setField(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getField(name);
        field.set(target, value);
    }

    private static Object getField(Object target, String name) throws Exception {
        Field field = target.getClass().getField(name);
        return field.get(target);
    }

    private static void assertAllMethodsUnderLimit(Compilation compilation, String classPath) throws IOException {
        JavaFileObject classFile = compilation.generatedFile(StandardLocation.CLASS_OUTPUT, classPath).orElseThrow();
        byte[] bytes;
        try (InputStream in = classFile.openInputStream()) {
            bytes = in.readAllBytes();
        }
        Map<String, Integer> lengths = readMethodCodeLengths(bytes);
        assertFalse(lengths.isEmpty(), "expected methods in " + classPath);
        for (Map.Entry<String, Integer> entry : lengths.entrySet()) {
            assertTrue(entry.getValue() < HOTSPOT_HUGE_METHOD_LIMIT,
                classPath + " " + entry.getKey() + " code_length=" + entry.getValue()
                    + " >= " + HOTSPOT_HUGE_METHOD_LIMIT);
        }
    }

    private static Map<String, Integer> readMethodCodeLengths(byte[] classBytes) throws IOException {
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(classBytes));
        assertEquals(0xCAFEBABE, in.readInt());
        in.readUnsignedShort();
        in.readUnsignedShort();
        int cpCount = in.readUnsignedShort();
        String[] utf8 = new String[cpCount];
        for (int i = 1; i < cpCount; i++) {
            int tag = in.readUnsignedByte();
            switch (tag) {
                case 1 -> utf8[i] = in.readUTF();
                case 3, 4, 9, 10, 11, 12, 17, 18 -> in.skipBytes(4);
                case 5, 6 -> {
                    in.skipBytes(8);
                    i++;
                }
                case 7, 8, 16, 19, 20 -> in.skipBytes(2);
                case 15 -> in.skipBytes(3);
                default -> throw new IllegalStateException("unknown cp tag " + tag);
            }
        }
        in.skipBytes(6);
        int interfacesCount = in.readUnsignedShort();
        in.skipBytes(interfacesCount * 2);
        int fieldsCount = in.readUnsignedShort();
        for (int i = 0; i < fieldsCount; i++) {
            in.skipBytes(6);
            skipAttributes(in);
        }
        int methodsCount = in.readUnsignedShort();
        Map<String, Integer> lengths = new LinkedHashMap<>();
        for (int i = 0; i < methodsCount; i++) {
            in.skipBytes(2);
            String name = utf8[in.readUnsignedShort()];
            String desc = utf8[in.readUnsignedShort()];
            int attrCount = in.readUnsignedShort();
            for (int j = 0; j < attrCount; j++) {
                String attrName = utf8[in.readUnsignedShort()];
                int attrLen = in.readInt();
                if ("Code".equals(attrName)) {
                    in.skipBytes(4);
                    int codeLen = in.readInt();
                    lengths.put(name + desc, codeLen);
                    in.skipBytes(attrLen - 8);
                } else {
                    in.skipBytes(attrLen);
                }
            }
        }
        return lengths;
    }

    private static void skipAttributes(DataInputStream in) throws IOException {
        int count = in.readUnsignedShort();
        for (int i = 0; i < count; i++) {
            in.skipBytes(2);
            int len = in.readInt();
            in.skipBytes(len);
        }
    }

    private static final class LoadedBundle {

        private final Compilation compilation;
        private final ClassLoader loader;

        private LoadedBundle(Compilation compilation) {
            this.compilation = compilation;
            this.loader = new ClassLoader(JsonWriteOptimizationTest.class.getClassLoader()) {
                @Override
                protected Class<?> findClass(String name) throws ClassNotFoundException {
                    String path = name.replace('.', '/') + ".class";
                    JavaFileObject file = compilation.generatedFile(StandardLocation.CLASS_OUTPUT, path).orElse(null);
                    if (file == null) {
                        throw new ClassNotFoundException(name);
                    }
                    try (InputStream in = file.openInputStream()) {
                        byte[] bytes = in.readAllBytes();
                        return defineClass(name, bytes, 0, bytes.length);
                    } catch (IOException e) {
                        throw new ClassNotFoundException(name, e);
                    }
                }
            };
        }

        Compilation compilation() {
            return compilation;
        }

        String generatedSource(String fqcn) throws IOException {
            JavaFileObject file = compilation
                .generatedFile(StandardLocation.SOURCE_OUTPUT, fqcn.replace('.', '/') + ".java")
                .orElseThrow();
            return file.getCharContent(false).toString();
        }

        Class<?> loadClass(String fqcn) throws ClassNotFoundException {
            return Class.forName(fqcn, true, loader);
        }

        Object newInstance(String fqcn) throws Exception {
            return loadClass(fqcn).getDeclaredConstructor().newInstance();
        }

        @SuppressWarnings("unchecked")
        JsonCodec<Object> jsonCodec(String codecFqcn) throws Exception {
            Class<?> cls = loadClass(codecFqcn);
            Object instance = cls.getField("INSTANCE").get(null);
            assertNotNull(instance);
            return (JsonCodec<Object>) instance;
        }
    }
}
