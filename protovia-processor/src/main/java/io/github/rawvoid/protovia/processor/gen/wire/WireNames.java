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

package io.github.rawvoid.protovia.processor.gen.wire;

import io.github.rawvoid.protovia.processor.model.EnumModel;
import io.github.rawvoid.protovia.processor.model.FieldModel;
import io.github.rawvoid.protovia.processor.model.Names;

/**
 * Binary wire codec-specific generated constant and helper method names, mirroring
 * {@code JsonNames}.
 *
 * @author Rawvoid
 */
final class WireNames {

    private WireNames() {
    }

    static String tagConstant(int fieldNumber) {
        return "TAG_" + fieldNumber;
    }

    static String packedTagConstant(int fieldNumber) {
        return "TAG_" + fieldNumber + "_PACKED";
    }

    static String twoByteLeConstant(String tagConstant) {
        return tagConstant + "_LE";
    }

    static String oneofEnumConst(int firstCaseNumber) {
        return "ONEOF_ENUMS_" + firstCaseNumber;
    }

    static String oneofEnumExcludedConst(int firstCaseNumber, int excludedCaseNumber) {
        return "ONEOF_ENUMS_" + firstCaseNumber + "_EX_" + excludedCaseNumber;
    }

    static String enumFrom(EnumModel model) {
        return "_enumFrom_" + Names.sanitizeFqn(Names.enumFqn(model));
    }

    static String packedSizeOf(FieldModel field) {
        return "_packedSize_" + field.number;
    }

    static String unpackedListSize(FieldModel field) {
        return "_sizeList_" + field.number;
    }

    static String unpackedListWrite(FieldModel field) {
        return "_writeList_" + field.number;
    }

    static String mapEntrySizeOf(FieldModel field) {
        return "_sizeMapEntry_" + field.number;
    }

    static String mapEntryWrite(FieldModel field) {
        return "_writeMapEntry_" + field.number;
    }

    static String mapEntryRead(FieldModel field) {
        return "_readMapEntry_" + field.number;
    }
}
