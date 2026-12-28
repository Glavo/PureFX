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

package org.glavo.purefx.migration;

import com.dlsc.formsfx.model.structure.Field;
import com.dlsc.formsfx.model.structure.Form;
import com.dlsc.formsfx.model.structure.Group;
import com.dlsc.formsfx.view.renderer.FormRenderer;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.TextField;

import java.io.File;
import java.lang.module.ModuleFinder;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

public final class MigrationTest {
    public static void main(String[] args) throws Exception {
        checkModules();
        System.setProperty("glass.platform", "headless");
        System.setProperty("prism.order", "sw");
        var task = new FutureTask<Void>(() -> {
            var form = Form.of(Group.of(Field.ofStringType("PureFX").label("Runtime")));
            var renderer = new FormRenderer(form);
            new Scene(renderer, 400, 200);
            renderer.applyCss();
            renderer.layout();
            if (!(renderer.lookup(".text-field") instanceof TextField field) || !"PureFX".equals(field.getText())) {
                throw new AssertionError("FormsFX did not initialize the form field");
            }
            return null;
        });
        Platform.startup(task);
        try {
            task.get(30, TimeUnit.SECONDS);
            System.out.println("Verified FormsFX with PureFX on the module path");
        } finally {
            Platform.exit();
        }
    }

    // JPMS may silently choose the first of two modules with the same name.
    private static void checkModules() {
        var expected = Set.of("javafx.base", "javafx.graphics", "javafx.controls", "javafx.fxml");
        var found = new HashSet<String>();
        for (String entry : System.getProperty("jdk.module.path").split(File.pathSeparator)) {
            for (var ref : ModuleFinder.of(Path.of(entry)).findAll()) {
                String name = ref.descriptor().name();
                if (name.startsWith("javafx.") && !found.add(name)) {
                    throw new AssertionError("Duplicate module " + name + " at " + entry);
                }
            }
        }
        if (!expected.equals(found))
            throw new AssertionError("Unexpected JavaFX modules " + found);
        if (!Platform.class.getModule().getPackages().contains("org.glavo.purefx.internal.prism.hal")) {
            throw new AssertionError("Expected PureFX graphics");
        }
    }
}
