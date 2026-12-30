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

package io.github.rawvoid.protovia.json.io;

/**
 * Package-private facade for zero-allocation IEEE-754 floating-point ASCII formatting
 * ({@link JsonDoubleWriter}) and parsing ({@link JsonDoubleParser}).
 *
 * @author Rawvoid
 */
final class JsonDoubles {

    static final int MAX_DOUBLE_BYTES = 24;
    static final int MAX_FLOAT_BYTES = 15;

    private JsonDoubles() {
    }

    static int writeDouble(double v, byte[] buf, int pos) {
        return JsonDoubleWriter.writeDouble(v, buf, pos);
    }

    static int writeFloat(float v, byte[] buf, int pos) {
        return JsonDoubleWriter.writeFloat(v, buf, pos);
    }

    static int writeDouble(double v, char[] buf, int pos) {
        return JsonDoubleWriter.writeDouble(v, buf, pos);
    }

    static int writeFloat(float v, char[] buf, int pos) {
        return JsonDoubleWriter.writeFloat(v, buf, pos);
    }

    static double tryParseDouble(boolean negative, long sig, int exp10) {
        return JsonDoubleParser.tryParseDouble(negative, sig, exp10);
    }

    static float tryParseFloat(boolean negative, long sig, int exp10) {
        return JsonDoubleParser.tryParseFloat(negative, sig, exp10);
    }

    static double tryParseDouble(byte[] buf, int start, int end) {
        return JsonDoubleParser.tryParseDouble(buf, start, end);
    }

    static float tryParseFloat(byte[] buf, int start, int end) {
        return JsonDoubleParser.tryParseFloat(buf, start, end);
    }
}
