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

import io.github.rawvoid.protovia.annotation.ProtoEnum;
import io.github.rawvoid.protovia.annotation.ProtoMessage;
import io.github.rawvoid.protovia.processor.gen.NativeMetadataWriter;
import io.github.rawvoid.protovia.processor.gen.json.JsonBindingResolver;
import io.github.rawvoid.protovia.processor.gen.json.JsonCodecGenerator;
import io.github.rawvoid.protovia.processor.gen.json.JsonMessagePlan;
import io.github.rawvoid.protovia.processor.gen.wire.WireCodecGenerator;
import io.github.rawvoid.protovia.processor.gen.wire.WireMessagePlan;
import io.github.rawvoid.protovia.processor.model.EnumModel;
import io.github.rawvoid.protovia.processor.model.MessageModel;
import io.github.rawvoid.protovia.processor.model.Names;
import io.github.rawvoid.protovia.processor.parse.SchemaParser;
import io.github.rawvoid.protovia.processor.proto.ProtoFileWriter;
import io.github.rawvoid.protovia.processor.proto.ProtoPrinter;

import javax.annotation.processing.AbstractProcessor;
import javax.annotation.processing.RoundEnvironment;
import javax.annotation.processing.SupportedAnnotationTypes;
import javax.annotation.processing.SupportedOptions;
import javax.lang.model.SourceVersion;
import javax.lang.model.element.Element;
import javax.lang.model.element.TypeElement;
import javax.tools.Diagnostic;
import javax.tools.JavaFileObject;
import java.io.IOException;
import java.io.Writer;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Isolating annotation processor that writes {@code XxxProtoCodec}, optional {@code XxxJsonCodec}
 * (when {@code protovia-json} is on the compile classpath or controlled via {@code -Aprotovia.json}),
 * per-type GraalVM {@code reflect-config.json} files under {@code CLASS_OUTPUT/META-INF/native-image/}
 * (including conditional JSON entries when JSON codecs are generated), and a {@code .proto} file
 * under {@code SOURCE_OUTPUT/proto/} for each {@code @ProtoMessage} / {@code @ProtoEnum}.
 *
 * @author Rawvoid
 */
@SupportedAnnotationTypes({
    "io.github.rawvoid.protovia.annotation.ProtoMessage",
    "io.github.rawvoid.protovia.annotation.ProtoEnum"
})
@SupportedOptions({
    ProtoFileWriter.PROTO_OUT_OPTION,
    NativeMetadataWriter.NATIVE_METADATA_OPTION,
    ProtoviaProcessor.JSON_OPTION
})
public final class ProtoviaProcessor extends AbstractProcessor {

    public static final String JSON_OPTION = "protovia.json";
    private static final String JSON_CODEC_CLASS = "io.github.rawvoid.protovia.json.JsonCodec";

    private final WireCodecGenerator wireGenerator = new WireCodecGenerator();
    private final JsonCodecGenerator jsonGenerator = new JsonCodecGenerator();
    private final Set<String> deferredMessages = new LinkedHashSet<>();
    private final Set<String> allAnnotatedMessages = new LinkedHashSet<>();
    private Boolean jsonEnabled;
    private ProtoFileWriter protoFiles;
    private NativeMetadataWriter nativeMetadata;

    @Override
    public SourceVersion getSupportedSourceVersion() {
        return SourceVersion.latestSupported();
    }

    @Override
    public boolean process(Set<? extends TypeElement> annotations, RoundEnvironment roundEnv) {
        if (roundEnv.processingOver()) {
            if (!deferredMessages.isEmpty()) {
                SchemaParser parser = new SchemaParser(
                    processingEnv.getTypeUtils(),
                    processingEnv.getElementUtils(),
                    processingEnv.getMessager());
                for (String fqcn : deferredMessages) {
                    TypeElement type = processingEnv.getElementUtils().getTypeElement(fqcn);
                    if (type != null) {
                        parser.parseMessage(type, false);
                    }
                }
            }
            return false;
        }
        SchemaParser parser = new SchemaParser(
            processingEnv.getTypeUtils(),
            processingEnv.getElementUtils(),
            processingEnv.getMessager());

        if (protoFiles == null) {
            protoFiles = new ProtoFileWriter(processingEnv);
        }
        if (nativeMetadata == null) {
            nativeMetadata = new NativeMetadataWriter(processingEnv);
        }
        if (jsonEnabled == null) {
            jsonEnabled = parseJsonEnabled();
        }

        for (Element element : roundEnv.getElementsAnnotatedWith(ProtoEnum.class)) {
            if (element instanceof TypeElement type) {
                EnumModel model = parser.parseEnum(type);
                if (model != null) {
                    protoFiles.write(type, model.protoFullName(), ProtoPrinter.print(model));
                }
            }
        }

        Map<String, TypeElement> messages = new LinkedHashMap<>();
        for (String fqcn : deferredMessages) {
            TypeElement type = processingEnv.getElementUtils().getTypeElement(fqcn);
            if (type != null) {
                messages.put(fqcn, type);
            }
        }
        for (Element element : roundEnv.getElementsAnnotatedWith(ProtoMessage.class)) {
            if (element instanceof TypeElement type) {
                String fqcn = type.getQualifiedName().toString();
                allAnnotatedMessages.add(fqcn);
                messages.put(fqcn, type);
            }
        }
        for (TypeElement type : messages.values()) {
            handleMessage(parser, type);
        }
        return false;
    }

    private void handleMessage(SchemaParser parser, TypeElement type) {
        String fqcn = type.getQualifiedName().toString();
        boolean retry = deferredMessages.contains(fqcn);
        MessageModel model = parser.parseMessage(type, !retry);
        if (parser.wasDeferred()) {
            deferredMessages.add(fqcn);
            return;
        }
        deferredMessages.remove(fqcn);
        if (model == null) {
            return;
        }
        WireMessagePlan wirePlan = WireMessagePlan.of(model);
        String protoCodecFqcn = Names.protoCodecFqcn(processingEnv.getElementUtils(), type);
        writeSource(type, protoCodecFqcn, wireGenerator.generate(wirePlan));
        nativeMetadata.writeProto(type, protoCodecFqcn);
        protoFiles.write(type, model.protoFullName(), ProtoPrinter.print(model));
        if (jsonEnabled) {
            JsonMessagePlan jsonPlan = JsonBindingResolver.resolve(
                model,
                processingEnv.getTypeUtils(),
                processingEnv.getElementUtils(),
                processingEnv.getMessager(),
                allAnnotatedMessages);
            if (jsonPlan != null) {
                String jsonCodecFqcn = Names.jsonCodecFqcn(processingEnv.getElementUtils(), type);
                writeSource(type, jsonCodecFqcn, jsonGenerator.generate(jsonPlan));
                nativeMetadata.writeJson(type, jsonCodecFqcn);
            }
        }
    }

    private void writeSource(TypeElement type, String fqcn, String source) {
        try {
            JavaFileObject file = processingEnv.getFiler().createSourceFile(fqcn, type);
            try (Writer writer = file.openWriter()) {
                writer.write(source);
            }
        } catch (IOException e) {
            processingEnv.getMessager().printMessage(
                Diagnostic.Kind.ERROR,
                "failed to write " + fqcn + ": " + e.getMessage(),
                type);
        }
    }

    private boolean parseJsonEnabled() {
        String raw = processingEnv.getOptions().get(JSON_OPTION);
        boolean available = processingEnv.getElementUtils().getTypeElement(JSON_CODEC_CLASS) != null;
        if (raw == null || raw.isBlank()) {
            return available;
        }
        String normalized = raw.trim();
        if ("auto".equalsIgnoreCase(normalized)) {
            return available;
        }
        if ("true".equalsIgnoreCase(normalized)) {
            if (!available) {
                processingEnv.getMessager().printMessage(
                    Diagnostic.Kind.ERROR,
                    "-A" + JSON_OPTION + "=true requires " + JSON_CODEC_CLASS
                        + " on the compile classpath (add protovia-json dependency)");
                return false;
            }
            return true;
        }
        if ("false".equalsIgnoreCase(normalized)) {
            return false;
        }
        processingEnv.getMessager().printMessage(
            Diagnostic.Kind.ERROR,
            "invalid value for -A" + JSON_OPTION + ": '" + raw + "' (expected auto, true, or false)");
        return false;
    }
}
