/*
 * Copyright (c) 2026 Glavo
 *
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation. Glavo designates this
 * particular file as subject to the "Classpath" exception as provided
 * in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE. See the GNU General Public License
 * version 2 for more details (a copy is included in the LICENSE file that
 * accompanied this code).
 *
 * You should have received a copy of the GNU General Public License version
 * 2 along with this work; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 */

package org.glavo.purefx.internal.glass.web.net;

import java.lang.reflect.Array;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Strict JSON for bounded browser messages. Integers use signed long precision.
@NotNullByDefault
public final class JsonCodec {
    private final String source;
    private int index;

    private JsonCodec(String source) { this.source = source; }

    /// Parses one complete JSON document.
    public static @Nullable Object parse(String text) {
        var parser = new JsonCodec(text);
        @Nullable Object result = parser.value(0);
        parser.space();
        if (parser.index != text.length()) throw parser.error();
        return result;
    }

    @SuppressWarnings("unchecked")
    public static Map<String, @Nullable Object> parseObject(String text) {
        if (parse(text) instanceof Map<?, ?> map) return (Map<String, @Nullable Object>) map;
        throw new IllegalArgumentException("Expected JSON object");
    }

    /// Encodes string-keyed maps, collections, arrays, strings, finite numbers, booleans and null.
    public static String stringify(@Nullable Object value) {
        var out = new StringBuilder();
        write(out, value, 0);
        return out.toString();
    }

    /// Bounds recursion even for accidental cyclic input.
    private static void write(StringBuilder out, @Nullable Object value, int depth) {
        if (depth > 64) throw new IllegalArgumentException("JSON depth limit");
        switch (value) {
            case null -> out.append("null");
            case String s -> quote(out, s);
            case Boolean b -> out.append(b);
            case Number n -> {
                if (!Double.isFinite(n.doubleValue())) throw new IllegalArgumentException("Invalid JSON number");
                out.append(n);
            }
            case Map<?, ?> map -> {
                out.append('{');
                boolean comma = false;
                for (var entry : map.entrySet()) {
                    if (!(entry.getKey() instanceof String key)) throw new IllegalArgumentException("Non-string key");
                    if (comma) out.append(',');
                    quote(out, key);
                    out.append(':');
                    write(out, entry.getValue(), depth + 1);
                    comma = true;
                }
                out.append('}');
            }
            case Iterable<?> list -> {
                out.append('[');
                boolean comma = false;
                for (@Nullable Object item : list) {
                    if (comma) out.append(',');
                    write(out, item, depth + 1);
                    comma = true;
                }
                out.append(']');
            }
            default -> {
                if (!value.getClass().isArray()) throw new IllegalArgumentException("Unsupported JSON type");
                out.append('[');
                for (int i = 0, length = Array.getLength(value); i < length; i++) {
                    if (i != 0) out.append(',');
                    write(out, Array.get(value, i), depth + 1);
                }
                out.append(']');
            }
        }
    }

    /// Escapes lone surrogates as well as paired UTF-16 units.
    private static void quote(StringBuilder out, String s) {
        out.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\\') out.append('\\').append(c);
            else if (c < 32 || Character.isSurrogate(c)) {
                out.append("\\u");
                for (int shift = 12; shift >= 0; shift -= 4) out.append(Character.forDigit((c >> shift) & 15, 16));
            } else out.append(c);
        }
        out.append('"');
    }

    /// Avoids including potentially sensitive text in diagnostics.
    private IllegalArgumentException error() {
        return new IllegalArgumentException("Invalid JSON at offset " + index);
    }

    private void space() {
        while (index < source.length() && " \r\n\t".indexOf(source.charAt(index)) >= 0) index++;
    }

    private boolean take(char c) {
        if (index >= source.length() || source.charAt(index) != c) return false;
        index++;
        return true;
    }

    private char next() {
        if (index >= source.length()) throw error();
        return source.charAt(index++);
    }

    private String string() {
        var out = new StringBuilder();
        while (true) {
            char c = next();
            if (c == '"') return out.toString();
            if (c < 32) throw error();
            if (c == '\\') {
                char escaped = next();
                c = switch (escaped) {
                    case '"', '\\', '/' -> escaped;
                    case 'b' -> '\b';
                    case 'f' -> '\f';
                    case 'r' -> '\r';
                    case 'n' -> '\n';
                    case 't' -> '\t';
                    case 'u' -> {
                        int n = 0;
                        for (int i = 0; i < 4; i++) {
                            char digit = next();
                            int d = Character.digit(digit, 16);
                            if (digit > 127 || d < 0) throw error();
                            n = n * 16 + d;
                        }
                        yield (char) n;
                    }
                    default -> throw error();
                };
            }
            out.append(c);
        }
    }

    private void digits() {
        int start = index;
        while (index < source.length() && source.charAt(index) >= '0' && source.charAt(index) <= '9') index++;
        if (start == index) throw error();
    }

    /// Preserves integer identifiers without converting through double.
    private Number number() {
        int start = index;
        take('-');
        if (!take('0')) digits();
        boolean decimal = take('.');
        if (decimal) digits();
        if (take('e') || take('E')) {
            decimal = true;
            if (!take('+')) take('-');
            digits();
        }
        String text = source.substring(start, index);
        try {
            if (!decimal) return Long.valueOf(text);
            double n = Double.parseDouble(text);
            if (!Double.isFinite(n)) throw error();
            return n;
        } catch (NumberFormatException bad) {
            throw error();
        }
    }

    /// Parses nested values, rejecting duplicate keys and trailing separators.
    private @Nullable Object value(int depth) {
        space();
        if (depth > 64) throw error();
        if (take('"')) return string();
        if (take('[')) {
            var result = new ArrayList<@Nullable Object>();
            space();
            if (!take(']')) {
                do {
                    result.add(value(depth + 1));
                    space();
                } while (take(','));
                if (!take(']')) throw error();
            }
            return result;
        }
        if (take('{')) {
            var result = new LinkedHashMap<String, @Nullable Object>();
            space();
            if (!take('}')) {
                do {
                    space();
                    if (!take('"')) throw error();
                    String key = string();
                    space();
                    if (result.containsKey(key) || !take(':')) throw error();
                    result.put(key, value(depth + 1));
                    space();
                } while (take(','));
                if (!take('}')) throw error();
            }
            return result;
        }
        if (source.startsWith("null", index)) { index += 4; return null; }
        if (source.startsWith("true", index)) { index += 4; return true; }
        if (source.startsWith("false", index)) { index += 5; return false; }
        return number();
    }
}
