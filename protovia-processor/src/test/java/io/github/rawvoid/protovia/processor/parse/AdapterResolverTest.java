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

package io.github.rawvoid.protovia.processor.parse;

import com.google.testing.compile.Compilation;
import com.google.testing.compile.JavaFileObjects;
import org.junit.jupiter.api.Test;

import javax.annotation.processing.AbstractProcessor;
import javax.annotation.processing.RoundEnvironment;
import javax.lang.model.SourceVersion;
import javax.lang.model.element.TypeElement;
import javax.tools.JavaFileObject;
import java.util.Set;

import static com.google.testing.compile.CompilationSubject.assertThat;
import static com.google.testing.compile.Compiler.javac;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Package-local direct unit tests for {@link AdapterResolver#validateAdapter}, exercising guard
 * branches that {@code javac} or {@code SchemaParser} would otherwise intercept earlier.
 *
 * @author Rawvoid
 */
class AdapterResolverTest {

    @Test
    void rejectsGenericAdapter() {
        ValidateResult result = validateDirectly(
            "demo.GenericAdapter",
            JavaFileObjects.forSourceString("demo.GenericAdapter", """
                package demo;
                import io.github.rawvoid.protovia.ProtoAdapter;
                import io.github.rawvoid.protovia.ProtoType;
                import io.github.rawvoid.protovia.annotation.ProtoScalar;
                import java.time.LocalDate;
                @ProtoScalar(ProtoType.INT32)
                public final class GenericAdapter<T> implements ProtoAdapter<LocalDate, Integer> {
                  public static final GenericAdapter<?> INSTANCE = new GenericAdapter<>();
                  public Integer toWire(LocalDate value) { return (int) value.toEpochDay(); }
                  public LocalDate fromWire(Integer wire) { return LocalDate.ofEpochDay(wire); }
                }
                """));

        assertTrue(result.invoked());
        assertNull(result.resolved());
        assertThat(result.compilation()).failed();
        assertThat(result.compilation()).hadErrorCount(1);
        assertThat(result.compilation()).hadErrorContaining(
            "adapter GenericAdapter cannot declare type parameters");
    }

    @Test
    void rejectsUnnamedPackageAdapter() {
        ValidateResult result = validateDirectly(
            "UnnamedAdapter",
            JavaFileObjects.forSourceString("UnnamedAdapter", """
                import io.github.rawvoid.protovia.ProtoAdapter;
                import io.github.rawvoid.protovia.ProtoType;
                import io.github.rawvoid.protovia.annotation.ProtoScalar;
                import java.time.LocalDate;
                @ProtoScalar(ProtoType.INT32)
                public final class UnnamedAdapter implements ProtoAdapter<LocalDate, Integer> {
                  public static final UnnamedAdapter INSTANCE = new UnnamedAdapter();
                  public Integer toWire(LocalDate value) { return (int) value.toEpochDay(); }
                  public LocalDate fromWire(Integer wire) { return LocalDate.ofEpochDay(wire); }
                }
                """));

        assertTrue(result.invoked());
        assertNull(result.resolved());
        assertThat(result.compilation()).failed();
        assertThat(result.compilation()).hadErrorCount(1);
        assertThat(result.compilation()).hadErrorContaining(
            "adapter UnnamedAdapter cannot be in the unnamed package");
    }

    @Test
    void rejectsAbstractAdapter() {
        ValidateResult result = validateDirectly(
            "demo.AbsAdapter",
            JavaFileObjects.forSourceString("demo.AbsAdapter", """
                package demo;
                import io.github.rawvoid.protovia.ProtoAdapter;
                import io.github.rawvoid.protovia.ProtoType;
                import io.github.rawvoid.protovia.annotation.ProtoScalar;
                import java.time.LocalDate;
                @ProtoScalar(ProtoType.INT32)
                public abstract class AbsAdapter implements ProtoAdapter<LocalDate, Integer> {
                  public static final AbsAdapter INSTANCE = null;
                }
                """));

        assertTrue(result.invoked());
        assertNull(result.resolved());
        assertThat(result.compilation()).failed();
        assertThat(result.compilation()).hadErrorCount(1);
        assertThat(result.compilation()).hadErrorContaining(
            "adapter AbsAdapter must be a concrete class");
    }

    @Test
    void rejectsNonPublicAndRawInstanceTypesAndAcceptsParameterizedSubtype() {
        ValidateResult nonPublic = validateDirectly(
            "demo.NonPublicInst",
            JavaFileObjects.forSourceString("demo.NonPublicInst", """
                package demo;
                import io.github.rawvoid.protovia.ProtoAdapter;
                import io.github.rawvoid.protovia.ProtoType;
                import io.github.rawvoid.protovia.annotation.ProtoScalar;
                import java.time.LocalDate;
                @ProtoScalar(ProtoType.INT32)
                public class NonPublicInst implements ProtoAdapter<LocalDate, Integer> {
                  static final class Hidden extends NonPublicInst {}
                  public static final Hidden INSTANCE = new Hidden();
                  public Integer toWire(LocalDate value) { return (int) value.toEpochDay(); }
                  public LocalDate fromWire(Integer wire) { return LocalDate.ofEpochDay(wire); }
                }
                """));
        assertTrue(nonPublic.invoked());
        assertNull(nonPublic.resolved());
        assertThat(nonPublic.compilation()).hadErrorCount(1);
        assertThat(nonPublic.compilation()).hadErrorContaining(
            "adapter NonPublicInst INSTANCE field type Hidden must be a public type");

        ValidateResult raw = validateDirectly(
            "demo.RawInst",
            JavaFileObjects.forSourceString("demo.RawInst", """
                package demo;
                import io.github.rawvoid.protovia.ProtoAdapter;
                import io.github.rawvoid.protovia.ProtoType;
                import io.github.rawvoid.protovia.annotation.ProtoScalar;
                import java.time.LocalDate;
                @ProtoScalar(ProtoType.INT32)
                public class RawInst implements ProtoAdapter<LocalDate, Integer> {
                  public static final class Sub<X> extends RawInst {}
                  public static final Sub INSTANCE = new Sub();
                  public Integer toWire(LocalDate value) { return (int) value.toEpochDay(); }
                  public LocalDate fromWire(Integer wire) { return LocalDate.ofEpochDay(wire); }
                }
                """));
        assertTrue(raw.invoked());
        assertNull(raw.resolved());
        assertThat(raw.compilation()).hadErrorCount(1);
        assertThat(raw.compilation()).hadErrorContaining(
            "adapter RawInst INSTANCE field type cannot be a raw generic type: Sub");

        ValidateResult param = validateDirectly(
            "demo.ParamInst",
            JavaFileObjects.forSourceString("demo.ParamInst", """
                package demo;
                import io.github.rawvoid.protovia.ProtoAdapter;
                import io.github.rawvoid.protovia.ProtoType;
                import io.github.rawvoid.protovia.annotation.ProtoScalar;
                import java.time.LocalDate;
                @ProtoScalar(ProtoType.INT32)
                public class ParamInst implements ProtoAdapter<LocalDate, Integer> {
                  public static final class Sub<X> extends ParamInst {}
                  public static final Sub<String> INSTANCE = new Sub<>();
                  public Integer toWire(LocalDate value) { return (int) value.toEpochDay(); }
                  public LocalDate fromWire(Integer wire) { return LocalDate.ofEpochDay(wire); }
                }
                """));
        assertTrue(param.invoked());
        assertNotNull(param.resolved());
        assertThat(param.compilation()).succeeded();
    }

    private static ValidateResult validateDirectly(String adapterFqcn, JavaFileObject... sources) {
        boolean[] invoked = new boolean[1];
        ResolvedAdapter[] resolved = new ResolvedAdapter[1];
        Compilation compilation = javac()
            .withOptions("--release", "21")
            .withProcessors(new AbstractProcessor() {
                @Override
                public SourceVersion getSupportedSourceVersion() {
                    return SourceVersion.latestSupported();
                }

                @Override
                public Set<String> getSupportedAnnotationTypes() {
                    return Set.of("*");
                }

                @Override
                public boolean process(Set<? extends TypeElement> annotations, RoundEnvironment roundEnv) {
                    if (!invoked[0]) {
                        TypeElement adapter = processingEnv.getElementUtils().getTypeElement(adapterFqcn);
                        if (adapter != null) {
                            invoked[0] = true;
                            TypeEnv env = new TypeEnv(processingEnv.getTypeUtils(), processingEnv.getElementUtils());
                            Diagnostics diag = new Diagnostics(processingEnv.getMessager());
                            ReservedParser reserved = new ReservedParser(diag);
                            EnumParser enums = new EnumParser(diag, reserved);
                            TypeClassifier classifier = new TypeClassifier(env, diag, enums);
                            AdapterResolver resolver = new AdapterResolver(env, diag, classifier);
                            resolved[0] = resolver.validateAdapter(adapter, adapter);
                        }
                    }
                    return false;
                }
            })
            .compile(sources);
        return new ValidateResult(compilation, invoked[0], resolved[0]);
    }

    private record ValidateResult(Compilation compilation, boolean invoked, ResolvedAdapter resolved) {
    }
}
