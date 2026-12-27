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

dependencies {
    testImplementation(project(":javafx-controls"))
    testImplementation(project(":javafx-swing"))
}

tasks.test {
    enabled = providers.gradleProperty("purefx.system.test").orNull == "true"
    forkEvery = 1
    maxParallelForks = 1
    jvmArgs("--enable-native-access=ALL-UNNAMED")
    systemProperty("prism.order", providers.gradleProperty("purefx.gpu.backend").orElse("sw").get())
    providers.systemProperty("purefx.xdg.backend").orNull?.let { systemProperty("purefx.xdg.backend", it) }
    doFirst {
        systemProperty("purefx.system.classpath", classpath.asPath)
    }
    outputs.upToDateWhen { false }
}
