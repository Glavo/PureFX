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

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.io.InputStreamReader;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.*;
import java.util.jar.JarFile;

import static org.junit.jupiter.api.Assertions.*;

final class AOTMetadataGuardrailsTest {
    private static final String ROOT = "META-INF/native-image/org.glavo.purefx/";

    @Test
    void publishedResourcesAndCalls() throws Exception {
        List<URL> urls = new ArrayList<>();
        JsonObject foreign = null;
        for (String path : System.getProperty("purefx.jars").split(File.pathSeparator)) {
            urls.add(Path.of(path).toUri().toURL());
            try (var jar = new JarFile(path, false)) {
                String artifact = Path.of(path).getFileName().toString().replaceFirst("-[0-9].*", "");
                var entry = jar.getJarEntry(ROOT + artifact + "/reachability-metadata.json");
                assertNotNull(entry, path);
                JsonObject metadata;
                try (var reader = new InputStreamReader(jar.getInputStream(entry), StandardCharsets.UTF_8)) {
                    metadata = JsonParser.parseReader(reader).getAsJsonObject();
                }
                var prefixes = new ArrayList<String>();
                if (metadata.has("resources")) {
                    for (var resource : metadata.getAsJsonArray("resources")) {
                        var config = resource.getAsJsonObject();
                        if (config.has("glob")) {
                            String glob = config.get("glob").getAsString();
                            assertTrue(glob.endsWith("/**") && !glob.startsWith("/") && glob.length() > 3, glob);
                            prefixes.add(glob.substring(0, glob.length() - 2));
                        }
                    }
                }
                jar.stream().filter(file -> !file.isDirectory()).forEach(file -> {
                    String name = file.getName();
                    if (!name.startsWith("META-INF/") && !name.endsWith(".class")) {
                        assertTrue(prefixes.stream().anyMatch(name::startsWith), name);
                    }
                });
                if (artifact.equals("javafx-graphics"))
                    foreign = metadata.getAsJsonObject("foreign");
            }
        }
        assertNotNull(foreign);
        try (var loader = new URLClassLoader(urls.toArray(URL[]::new))) {
            var tables = new ForeignMetadata(loader, Path.of(System.getProperty("purefx.sources")));
            for (var expected : tables.collect().entrySet()) {
                var actual = new HashSet<JsonObject>();
                for (var entry : foreign.getAsJsonArray(expected.getKey())) {
                    assertTrue(actual.add(entry.getAsJsonObject()), "Duplicate " + entry);
                }
                for (var entry : expected.getValue()) {
                    assertTrue(actual.stream().anyMatch(entry::equals),
                            () -> "Missing " + expected.getKey() + " entry " + entry);
                }
            }
        }
    }
}
