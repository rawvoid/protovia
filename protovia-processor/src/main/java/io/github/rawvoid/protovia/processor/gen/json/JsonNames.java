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

import io.github.rawvoid.protovia.processor.model.EnumModel;
import io.github.rawvoid.protovia.processor.model.FieldModel;
import io.github.rawvoid.protovia.processor.model.Names;

/**
 * Proto3 JSON codec-specific generated constant and helper method names, mirroring
 * {@code WireNames}.
 *
 * @author Rawvoid
 */
final class JsonNames {

    private JsonNames() {
    }

    static String enumJsonNameOf(EnumModel model) {
        return "_enumName_" + Names.sanitizeFqn(Names.enumFqn(model));
    }

    static String enumJsonRead(EnumModel model) {
        return "_readEnum_" + Names.sanitizeFqn(Names.enumFqn(model));
    }

    static String enumJsonWrite(EnumModel model) {
        return "_writeEnum_" + Names.sanitizeFqn(Names.enumFqn(model));
    }

    static String enumConstField(EnumModel model, String constantName) {
        return "ENUM_" + Names.sanitizeFqn(Names.enumFqn(model) + "." + constantName);
    }

    static String mapWrite(FieldModel field) {
        return "_writeMap_" + field.number;
    }

    static String mapRead(FieldModel field) {
        return "_readMap_" + field.number;
    }

    static String repeatedRead(FieldModel field) {
        return "_readRepeated_" + field.number;
    }

    static String listWrite(FieldModel field) {
        return "_writeList_" + field.number;
    }
}
