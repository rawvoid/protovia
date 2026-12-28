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

package io.github.rawvoid.protovia.processor.gen;

import io.github.rawvoid.protovia.runtime.CodecLookup;

import javax.annotation.processing.ProcessingEnvironment;
import javax.lang.model.element.TypeElement;
import javax.tools.Diagnostic;
import javax.tools.FileObject;
import javax.tools.StandardLocation;
import java.io.IOException;
import java.io.Writer;

/**
 * Writes Isolating-APT-safe per-codec GraalVM Native Image {@code reflect-config.json} files under
 * {@code CLASS_OUTPUT/META-INF/native-image/io.github.rawvoid.protovia/<pkg>/<CodecSimpleName>/}
 * and {@code CLASS_OUTPUT/META-INF/native-image/io.github.rawvoid.protovia.json/<pkg>/<JsonCodecSimpleName>/}.
 *
 * <p>Each entry registers only the generated codec class and its {@code INSTANCE} field, guarded by
 * {@code condition.typeReachable} on {@code CodecLookup} or {@code JsonCodecLookup}. Applications
 * using direct codec methods (e.g. {@code UserProtoCodec.INSTANCE.toBytes(...)}) never reach lookup
 * helpers, allowing Native Image to tree-shake all generated reflection entries.
 *
 * <p>Enabled by default; disable with {@code -Aprotovia.nativeMetadata=false}.
 *
 * @author Rawvoid
 */
public final class NativeMetadataWriter {

    public static final String NATIVE_METADATA_OPTION = "protovia.nativeMetadata";

    private static final String RESOURCE_ROOT = "META-INF/native-image/io.github.rawvoid.protovia/";
    private static final String CONDITION_TYPE = CodecLookup.class.getName();
    private static final String JSON_RESOURCE_ROOT = "META-INF/native-image/io.github.rawvoid.protovia.json/";
    private static final String JSON_CONDITION_TYPE = "io.github.rawvoid.protovia.json.runtime.JsonCodecLookup";

    private final ProcessingEnvironment env;
    private final boolean enabled;

    public NativeMetadataWriter(ProcessingEnvironment env) {
        this.env = env;
        this.enabled = parseEnabled(env);
    }

    public void writeProto(TypeElement origin, String protoCodecFqcn) {
        writeReflectConfig(origin, RESOURCE_ROOT, CONDITION_TYPE, protoCodecFqcn);
    }

    public void writeJson(TypeElement origin, String jsonCodecFqcn) {
        writeReflectConfig(origin, JSON_RESOURCE_ROOT, JSON_CONDITION_TYPE, jsonCodecFqcn);
    }

    private void writeReflectConfig(
        TypeElement origin, String resourceRoot, String conditionType, String codecFqcn) {
        if (!enabled) {
            return;
        }
        String resource = resourcePath(resourceRoot, codecFqcn);
        try {
            FileObject file = env.getFiler().createResource(
                StandardLocation.CLASS_OUTPUT, "", resource, origin);
            try (Writer writer = file.openWriter()) {
                writer.write(renderReflectConfig(conditionType, codecFqcn));
            }
        } catch (IOException e) {
            env.getMessager().printMessage(
                Diagnostic.Kind.ERROR,
                "failed to write " + resource + ": " + e.getMessage(),
                origin);
        }
    }

    private static String resourcePath(String resourceRoot, String codecFqcn) {
        return resourceRoot + codecFqcn.replace('.', '/') + "/reflect-config.json";
    }

    private static String renderReflectConfig(String conditionType, String codecFqcn) {
        return """
            [
              {
                "condition": {
                  "typeReachable": "%s"
                },
                "name": "%s",
                "fields": [
                  {
                    "name": "INSTANCE"
                  }
                ]
              }
            ]
            """.formatted(conditionType, codecFqcn);
    }

    private static boolean parseEnabled(ProcessingEnvironment env) {
        String raw = env.getOptions().get(NATIVE_METADATA_OPTION);
        if (raw == null || raw.isBlank()) {
            return true;
        }
        String normalized = raw.trim();
        if ("true".equalsIgnoreCase(normalized)) {
            return true;
        }
        if ("false".equalsIgnoreCase(normalized)) {
            return false;
        }
        env.getMessager().printMessage(
            Diagnostic.Kind.ERROR,
            "invalid value for -A" + NATIVE_METADATA_OPTION + ": '" + raw + "' (expected true or false)");
        return false;
    }
}
