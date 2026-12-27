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

import org.gradle.plugins.signing.SigningExtension

plugins {
    `maven-publish`
    signing
}

val isBOM = project.name == "purefx-bom"
if (!isBOM) {
    extensions.configure<JavaPluginExtension> {
        withSourcesJar()
        withJavadocJar()
    }
    tasks.withType<Javadoc>().configureEach {
        val options = options as StandardJavadocDocletOptions
        options.encoding = "UTF-8"
        options.charSet = "UTF-8"
        options.addBooleanOption("Xdoclint:none", true)
        options.addBooleanOption("notimestamp", true)
        maxMemory = "1536m"
    }
}

val publication = publishing.publications.create<MavenPublication>("purefx") {
    from(components[if (isBOM) "javaPlatform" else "java"])
    pom {
        name.set("PureFX " + project.name)
        description.set("Pure Java implementation of JavaFX for Java 25 and later")
        url.set("https://github.com/Glavo/PureFX")
        licenses {
            license {
                name.set("GNU General Public License, version 2, with the Classpath Exception")
                url.set("https://github.com/Glavo/PureFX/blob/main/LICENSE")
                distribution.set("repo")
            }
        }
        developers {
            developer {
                id.set("Glavo")
                name.set("Glavo")
                url.set("https://github.com/Glavo")
            }
        }
        scm {
            url.set("https://github.com/Glavo/PureFX")
            connection.set("scm:git:https://github.com/Glavo/PureFX.git")
            developerConnection.set("scm:git:ssh://git@github.com/Glavo/PureFX.git")
        }
    }
}

publishing.repositories.maven {
    name = "staging"
    url = rootProject.layout.buildDirectory.dir("staging").get().asFile.toURI()
}

if (providers.gradleProperty("purefx.sign").orNull == "true") {
    extensions.configure<SigningExtension> {
        useInMemoryPgpKeys(providers.environmentVariable("PUREFX_SIGNING_KEY").get(),
            providers.environmentVariable("PUREFX_SIGNING_PASSWORD").orElse("").get())
        sign(publication)
    }
}
