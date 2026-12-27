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

plugins {
    id("purefx.java-plain")
}

val monkey = sourceSets.create("monkey")
val interaction = sourceSets.create("interaction")

dependencies {
    for (name in listOf("javafx-base", "javafx-graphics", "javafx-controls", "javafx-swing",
            "jfx-incubator-input", "jfx-incubator-richtext")) {
        add(monkey.implementationConfigurationName, project(":$name"))
    }
    add(interaction.implementationConfigurationName, project(":javafx-controls"))
}

fun manualTest(name: String, source: SourceSet, entry: String) = tasks.register<JavaExec>(name) {
    group = "application"
    classpath = source.runtimeClasspath
    mainClass.set(entry)
    if (source == monkey) mainModule.set("monkey_tester")
    jvmArgs("--enable-native-access=" + if (source == monkey) "javafx.graphics" else "ALL-UNNAMED")
    providers.gradleProperty("purefx.gpu.backend").orNull?.let { systemProperty("prism.order", it) }
    providers.systemProperty("purefx.xdg.backend").orNull?.let { systemProperty("purefx.xdg.backend", it) }
}

manualTest("monkeyTester", monkey, "com.oracle.tools.fx.monkey.MonkeyTesterApp")
manualTest("clipboardImage", interaction, "ClipboardExtImageTest")
manualTest("dragAndDrop", interaction, "DndBasic")
