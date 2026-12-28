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

package org.glavo.purefx.arch;

import com.google.gson.*;

import java.lang.foreign.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/// Read ABI tables without initializing the native libraries of the target OS.
final class ForeignMetadata {
    private final Set<JsonObject> down = new LinkedHashSet<>();
    private final Set<JsonObject> up = new LinkedHashSet<>();
    private final ClassLoader loader;
    private final Path sources;

    ForeignMetadata(ClassLoader loader, Path sources) {
        this.loader = loader;
        this.sources = sources;
    }

    private Class<?> internal(String name) throws Exception {
        return loader.loadClass("org.glavo.purefx.internal." + name);
    }

    private static Object field(Class<?> type, String name) throws Exception {
        var field = type.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(null);
    }

    private static String type(MemoryLayout layout) {
        return switch (layout) {
            case StructLayout struct -> struct.memberLayouts().stream().map(ForeignMetadata::type)
                    .collect(Collectors.joining(", ", "struct(", ")"));
            case AddressLayout _ -> "void*";
            case ValueLayout.OfByte _ -> "char";
            case ValueLayout.OfShort _ -> "short";
            case ValueLayout.OfInt _ -> "int";
            case ValueLayout.OfLong _ -> "long long";
            case ValueLayout.OfFloat _ -> "float";
            case ValueLayout.OfDouble _ -> "double";
            default -> throw new AssertionError(layout);
        };
    }

    private static JsonObject signature(String result, List<String> arguments) {
        var entry = new JsonObject();
        entry.addProperty("returnType", result);
        var params = new JsonArray();
        arguments.forEach(params::add);
        entry.add("parameterTypes", params);
        return entry;
    }

    private static JsonObject signature(FunctionDescriptor fd) {
        return signature(fd.returnLayout().map(ForeignMetadata::type).orElse("void"),
                fd.argumentLayouts().stream().map(ForeignMetadata::type).toList());
    }

    private void register(String name, FunctionDescriptor fd) {
        var entry = signature(fd);
        var options = new JsonObject();
        switch (name) {
            case "poll", "read", "write", "wl_display_flush" -> options.addProperty("captureCallState", true);
            case "fcntl", "ioctl", "open" -> options.addProperty("firstVariadicArg", 2);
            case "CGEventCreateScrollWheelEvent" -> options.addProperty("firstVariadicArg", 4);
        }
        if (!options.isEmpty())
            entry.add("options", options);
        down.add(entry);
    }

    private void tables() throws Exception {
        for (String name : List.of("glass.win32.internal.Call", "prism.hal.vulkan.VkCall")) {
            var method = internal(name).getDeclaredMethod("metadata");
            method.setAccessible(true);
            var table = JsonParser.parseString((String) method.invoke(null)).getAsJsonObject()
                    .getAsJsonObject("foreign");
            table.getAsJsonArray("downcalls").forEach(e -> down.add(e.getAsJsonObject()));
            if (table.has("upcalls"))
                table.getAsJsonArray("upcalls").forEach(e -> up.add(e.getAsJsonObject()));
        }
        var dx = internal("prism.hal.d3d11.Call");
        var descriptor = dx.getDeclaredMethod("signature");
        descriptor.setAccessible(true);
        for (var call : dx.getEnumConstants())
            down.add(signature((FunctionDescriptor) descriptor.invoke(call)));
        var metal = internal("prism.hal.metal.MetalCalls").getDeclaredMethod("downcalls");
        metal.setAccessible(true);
        for (var call : (List<?>) metal.invoke(null))
            down.add(signature((FunctionDescriptor) call));
    }

    private void cocoa() throws Exception {
        var objc = internal("glass.macos.internal.MacOSObjC");
        var descriptor = objc.getDeclaredMethod("descriptor", String.class);
        descriptor.setAccessible(true);
        for (var entry : ((Map<?, ?>) field(objc, "FUNCTIONS")).entrySet()) {
            register(entry.getKey().toString(), (FunctionDescriptor) descriptor.invoke(null, entry.getValue()));
        }
        for (var value : (List<?>) field(objc, "MESSAGES")) {
            String code = value.toString();
            down.add(
                    signature((FunctionDescriptor) descriptor.invoke(null, code.charAt(0) + "pp" + code.substring(1))));
        }
        for (var code : (List<?>) field(objc, "CALLBACKS")) {
            up.add(signature((FunctionDescriptor) descriptor.invoke(null, code)));
        }
        String source = Files.readString(sources.resolve("glass/macos/internal/MacOSObjC.java"));
        var links = Pattern.compile("(?:link\\(\"\\w+\", |descriptor\\()\"(\\w+)\"").matcher(source);
        while (links.find())
            down.add(signature((FunctionDescriptor) descriptor.invoke(null, links.group(1))));
    }

    private void xdg() throws Exception {
        var descriptor = internal("glass.xdg.internal.XDGCall").getMethod("descriptor", String.class);
        var call = Pattern.compile("\"(\\w+)\"\\s*,\\s*\"([viplsb]+)\"");
        var callback = Pattern.compile("XDGCall\\.descriptor\\(\"(\\w+)\"\\)");
        for (String directory : List.of("glass/xdg", "prism/hal/gl")) {
            try (var files = Files.walk(sources.resolve(directory))) {
                for (var file : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                    var source = Files.readString(file);
                    var bindings = call.matcher(source);
                    while (bindings.find()) {
                        register(bindings.group(1), (FunctionDescriptor) descriptor.invoke(null, bindings.group(2)));
                    }
                    var callbacks = callback.matcher(source);
                    while (callbacks.find()) {
                        up.add(signature((FunctionDescriptor) descriptor.invoke(null, callbacks.group(1))));
                    }
                }
            }
        }
        register("poll", (FunctionDescriptor) descriptor.invoke(null, "ipii"));
    }

    private static List<String> layouts(String args, String width) {
        if (args.isBlank())
            return List.of();
        return Arrays.stream(args.split(",")).map(String::strip).map(arg -> switch (arg) {
            case "ADDRESS" -> "void*";
            case "JAVA_INT" -> "int";
            case "JAVA_SHORT" -> "short";
            case "JAVA_BYTE" -> "char";
            case "JAVA_FLOAT" -> "float";
            case "JAVA_LONG" -> "long long";
            case "JAVA_DOUBLE" -> "double";
            case "GL_SIZEIPTR" -> width;
            case "Win32ABI.POINT_LAYOUT" -> "struct(int, int)";
            default -> throw new AssertionError(arg);
        }).toList();
    }

    private void literals() throws Exception {
        var direct = Pattern.compile("FunctionDescriptor\\.of(Void)?\\(([^()]*)\\)");
        for (String file : List.of("ffi/FontConfig", "glass/macos/internal/MacOSFontDiscovery",
                "prism/hal/gl/GLBindings", "prism/hal/gl/WGLPlatform", "prism/hal/gl/EGLPlatform")) {
            var matcher = direct.matcher(Files.readString(sources.resolve(file + ".java")));
            while (matcher.find()) {
                for (String width : List.of("long long", "int")) {
                    var types = new ArrayList<>(layouts(matcher.group(2), width));
                    down.add(signature(matcher.group(1) == null ? types.removeFirst() : "void", types));
                }
            }
        }
        // Initializing this enum would allocate platform-specific upcall stubs.
        String ole = Files.readString(sources.resolve("glass/win32/internal/OLETransfer.java"));
        var methods = Pattern.compile("([A-Z_]+)\\(([^)]*)\\)").matcher(ole.split("enum Method \\{")[1].split(";")[0]);
        while (methods.find()) {
            var args = new ArrayList<>(List.of("void*"));
            args.addAll(layouts(methods.group(2), ""));
            var entry = signature("int", args);
            up.add(entry);
            if (methods.group(1).equals("GET"))
                down.add(entry);
        }
    }

    Map<String, Set<JsonObject>> collect() throws Exception {
        tables();
        cocoa();
        xdg();
        literals();
        return Map.of("downcalls", down, "upcalls", up);
    }

    public static void main(String[] args) throws Exception {
        var entries = new ForeignMetadata(ForeignMetadata.class.getClassLoader(), Path.of(args[0])).collect();
        System.out.println(new Gson().toJson(entries));
    }
}
