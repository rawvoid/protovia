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

package io.github.rawvoid.protovia.processor.gen.json;

import io.github.rawvoid.protovia.processor.model.FieldKind;
import io.github.rawvoid.protovia.processor.model.FieldModel;
import io.github.rawvoid.protovia.processor.model.MessageModel;
import io.github.rawvoid.protovia.processor.model.ModelElements;

import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.RecordComponentElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.ElementFilter;
import javax.lang.model.util.Elements;
import javax.lang.model.util.Types;
import java.lang.annotation.ElementType;
import java.lang.annotation.Target;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;

import static io.github.rawvoid.protovia.processor.gen.json.JsonBindingResolver.JSON_FIELD_ANN;

/**
 * Validates {@code @JsonField} annotation placement across POJOs, records, mixin superclasses,
 * and implemented interfaces, including the JDK-8267996 record-accessor duplicate heuristic.
 *
 * @author Rawvoid
 */
final class JsonFieldPlacementValidator {

    private final Types types;
    private final Elements elements;
    private final BiConsumer<Element, String> onError;

    JsonFieldPlacementValidator(Types types, Elements elements, BiConsumer<Element, String> onError) {
        this.types = types;
        this.elements = elements;
        this.onError = onError;
    }

    void validate(MessageModel model, List<TypeElement> ancestors) {
        Set<Element> validHosts = new HashSet<>();
        for (FieldModel field : model.fields) {
            if (field.kind != FieldKind.ONEOF && field.origin != null) {
                validHosts.add(field.origin);
            }
        }
        for (TypeElement ancestor : ancestors) {
            checkClassPlacement(ancestor, validHosts);
        }
        if (model.type.getKind() == ElementKind.RECORD) {
            checkRecordPlacement(model.type, validHosts);
        } else {
            checkClassPlacement(model.type, validHosts);
        }
        checkInterfacePlacement(model.type, ancestors);
    }

    private void checkRecordPlacement(TypeElement recordType, Set<Element> validHosts) {
        Map<String, VariableElement> backingFields = new HashMap<>();
        List<VariableElement> fields = ElementFilter.fieldsIn(recordType.getEnclosedElements());
        for (VariableElement field : fields) {
            if (!field.getModifiers().contains(Modifier.STATIC)) {
                backingFields.put(field.getSimpleName().toString(), field);
            }
        }
        Set<ExecutableElement> recordAccessors = new HashSet<>();
        for (RecordComponentElement comp : recordType.getRecordComponents()) {
            AnnotationMirror onComp = ModelElements.findAnnotation(comp, JSON_FIELD_ANN);
            ExecutableElement accessor = comp.getAccessor();
            AnnotationMirror onAccessor = accessor != null
                ? ModelElements.findAnnotation(accessor, JSON_FIELD_ANN)
                : null;
            if (accessor != null) {
                recordAccessors.add(accessor);
            }
            if (onComp == null && onAccessor == null) {
                continue;
            }
            if (!validHosts.contains(comp)) {
                error(onComp != null ? comp : accessor, "@JsonField requires @ProtoField on the same member");
            } else if (isDuplicateRecordJsonField(
                comp, backingFields.get(comp.getSimpleName().toString()), accessor, onComp, onAccessor)) {
                error(comp, "duplicate @JsonField on record component and accessor '" + comp.getSimpleName() + "'");
            }
        }
        for (VariableElement field : fields) {
            // Skip mandated non-static record component backing fields (JLS 8.10.2).
            if (!field.getModifiers().contains(Modifier.STATIC)) {
                continue;
            }
            if (ModelElements.findAnnotation(field, JSON_FIELD_ANN) != null) {
                error(field, "@JsonField requires @ProtoField on the same member");
            }
        }
        for (ExecutableElement method : ElementFilter.methodsIn(recordType.getEnclosedElements())) {
            if (recordAccessors.contains(method)) {
                continue;
            }
            if (ModelElements.findAnnotation(method, JSON_FIELD_ANN) != null) {
                error(method, "@JsonField requires @ProtoField on the same member");
            }
        }
    }

    /**
     * Detects whether {@code @JsonField} was explicitly placed on BOTH a record component header
     * and an explicit user-declared accessor method, working around OpenJDK javac bug
     * JDK-8267996.
     *
     * <p>Under JLS §8.10.3 / §9.7.4, javac copies {@code @JsonField} (which targets
     * {@code RECORD_COMPONENT}, {@code FIELD}, and {@code METHOD}) from the record header onto
     * the synthesized implicit accessor, yet reports {@code Elements.Origin.EXPLICIT} rather than
     * {@code MANDATED} for that implicit accessor (JDK-8267996). We distinguish an explicit
     * accessor carrying a duplicate {@code @JsonField} from an implicit accessor via:
     * <ol>
     *   <li>Fast exits: if {@code Origin.MANDATED} -> implicit; if {@code @JsonField} mirrors
     *       differ -> duplicate.</li>
     *   <li>Forward propagation: an implicit accessor mirrors every {@code METHOD}-applicable
     *       annotation present on the component.</li>
     *   <li>Reverse propagation: an implicit accessor never carries {@code @Override} or any
     *       {@code RECORD_COMPONENT} / {@code FIELD} annotation absent from the component or
     *       mandated backing field.</li>
     * </ol>
     */
    private boolean isDuplicateRecordJsonField(
        RecordComponentElement comp,
        VariableElement backingField,
        ExecutableElement accessor,
        AnnotationMirror onComp,
        AnnotationMirror onAccessor) {
        if (onComp == null || onAccessor == null || accessor == null) {
            return false;
        }
        if (elements.getOrigin(accessor) == Elements.Origin.MANDATED) {
            return false;
        }
        if (!onComp.toString().equals(onAccessor.toString())) {
            return true;
        }
        // Forward propagation check (JLS §8.10.3 / §9.7.4): an implicit accessor mirrors every
        // component annotation applicable to METHOD.
        for (AnnotationMirror compMirror : comp.getAnnotationMirrors()) {
            Element annEl = compMirror.getAnnotationType().asElement();
            if (annEl instanceof TypeElement te
                && allowsTarget(te, ElementType.METHOD)
                && !hasEqualAnnotation(accessor, compMirror, te.getQualifiedName().toString())) {
                return true;
            }
        }
        // Reverse propagation check: an implicit accessor never carries any RECORD_COMPONENT /
        // FIELD annotation absent from the component / backing field. Treating @Override as
        // explicit is a pragmatic JDK-8267996 heuristic: pure javax.lang.model cannot
        // distinguish an @Override placed directly on a record component header implementing
        // an interface.
        for (AnnotationMirror accMirror : accessor.getAnnotationMirrors()) {
            Element annEl = accMirror.getAnnotationType().asElement();
            if (!(annEl instanceof TypeElement te)) {
                continue;
            }
            String fqcn = te.getQualifiedName().toString();
            if (fqcn.equals("java.lang.Override")) {
                return true;
            }
            if (allowsTarget(te, ElementType.RECORD_COMPONENT)
                && !hasEqualAnnotation(comp, accMirror, fqcn)) {
                return true;
            }
            if (allowsTarget(te, ElementType.FIELD)
                && backingField != null
                && !hasEqualAnnotation(backingField, accMirror, fqcn)) {
                return true;
            }
        }
        return false;
    }

    private static boolean allowsTarget(TypeElement annType, ElementType expected) {
        Target target = annType.getAnnotation(Target.class);
        if (target == null) {
            return true;
        }
        for (ElementType allowed : target.value()) {
            if (allowed == expected) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasEqualAnnotation(
        Element element,
        AnnotationMirror targetMirror,
        String targetFqcn) {
        if (element == null) {
            return false;
        }
        String expected = targetMirror.toString();
        for (AnnotationMirror mirror : element.getAnnotationMirrors()) {
            Element annEl = mirror.getAnnotationType().asElement();
            if (annEl instanceof TypeElement te
                && te.getQualifiedName().contentEquals(targetFqcn)
                && mirror.toString().equals(expected)) {
                return true;
            }
        }
        return false;
    }

    private void checkClassPlacement(TypeElement classType, Set<Element> validHosts) {
        for (VariableElement field : ElementFilter.fieldsIn(classType.getEnclosedElements())) {
            if (ModelElements.findAnnotation(field, JSON_FIELD_ANN) != null && !validHosts.contains(field)) {
                error(field, "@JsonField requires @ProtoField on the same member");
            }
        }
        for (ExecutableElement method : ElementFilter.methodsIn(classType.getEnclosedElements())) {
            if (ModelElements.findAnnotation(method, JSON_FIELD_ANN) != null && !validHosts.contains(method)) {
                error(method, "@JsonField requires @ProtoField on the same member");
            }
        }
    }

    private void checkInterfacePlacement(TypeElement leaf, List<TypeElement> ancestors) {
        Set<TypeElement> seenInterfaces = new HashSet<>();
        for (TypeMirror iface : leaf.getInterfaces()) {
            walkInterfacePlacement(iface, seenInterfaces);
        }
        for (int i = ancestors.size() - 1; i >= 0; i--) {
            for (TypeMirror iface : ancestors.get(i).getInterfaces()) {
                walkInterfacePlacement(iface, seenInterfaces);
            }
        }
    }

    private void walkInterfacePlacement(TypeMirror iface, Set<TypeElement> seenInterfaces) {
        TypeElement ifaceEl = ModelElements.asTypeElement(types, iface);
        if (ifaceEl == null || !seenInterfaces.add(ifaceEl)) {
            return;
        }
        for (VariableElement field : ElementFilter.fieldsIn(ifaceEl.getEnclosedElements())) {
            if (ModelElements.findAnnotation(field, JSON_FIELD_ANN) != null) {
                error(field, "@JsonField is not supported on interface members");
            }
        }
        for (ExecutableElement method : ElementFilter.methodsIn(ifaceEl.getEnclosedElements())) {
            if (ModelElements.findAnnotation(method, JSON_FIELD_ANN) != null) {
                error(method, "@JsonField is not supported on interface members");
            }
        }
        for (TypeMirror parent : ifaceEl.getInterfaces()) {
            walkInterfacePlacement(parent, seenInterfaces);
        }
    }

    private void error(Element origin, String message) {
        onError.accept(origin, message);
    }
}
