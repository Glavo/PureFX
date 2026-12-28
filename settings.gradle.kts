pluginManagement {
    includeBuild("build-logic")
}

dependencyResolutionManagement {
    versionCatalogs {
        create("libs") {
            val arch = when (providers.systemProperty("os.arch").get()) {
                "aarch64", "arm64" -> "aarch64"
                else -> "x86_64"
            }
            val platform = providers.systemProperty("os.name").get().let {
                when {
                    it.startsWith("Mac") -> "cocoa.macosx.$arch"
                    it.startsWith("Linux") -> "gtk.linux.$arch"
                    else -> "win32.win32.x86_64"
                }
            }
            library("hostSWT", "org.eclipse.platform", "org.eclipse.swt.$platform").versionRef("swt")
        }
    }
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        mavenCentral()
    }
}

rootProject.name = "PureFX"

for (module in listOf(
    "javafx-base", "javafx-graphics", "javafx-controls", "javafx-fxml", "javafx-swing", "javafx-swt",
    "javafx-web", "jdk-jsobject", "javafx-media",
    "jfx-incubator-input", "jfx-incubator-richtext", "purefx-bom"
)) {
    include(":$module")
    project(":$module").projectDir = file("modules/$module")
}

include(":purefx-jslc")
project(":purefx-jslc").projectDir = file("tools/purefx-jslc")

for (module in listOf("purefx-arch-checks", "purefx-benchmarks", "purefx-manual-tests", "purefx-smoke", "purefx-system-tests")) {
    include(":$module")
    project(":$module").projectDir = file("internal/$module")
}
