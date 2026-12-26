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
 * Lookahead token kinds reported by {@link JsonReader#peek()}.
 *
 * @author Rawvoid
 */
public enum JsonToken {
    /** Opening object delimiter <code>'{'</code>. */
    BEGIN_OBJECT,
    /** Closing object delimiter <code>'}'</code>. */
    END_OBJECT,
    /** Opening array delimiter {@code '['}. */
    BEGIN_ARRAY,
    /** Closing array delimiter {@code ']'}. */
    END_ARRAY,
    /** Quoted JSON string literal (or object field name). */
    STRING,
    /** Unquoted JSON number literal. */
    NUMBER,
    /** Unquoted JSON boolean literal ({@code true} or {@code false}). */
    BOOLEAN,
    /** Unquoted JSON {@code null} literal. */
    NULL,
    /** End of JSON input. */
    EOF
}
