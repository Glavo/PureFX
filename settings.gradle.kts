pluginManagement {
    includeBuild("build-logic")
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        mavenCentral()
    }
}

rootProject.name = "PureFX"

for (module in listOf(
    "javafx-base", "javafx-graphics", "javafx-controls", "javafx-fxml", "javafx-swing", "javafx-swt",
    "jfx-incubator-input", "jfx-incubator-richtext", "purefx-bom"
)) {
    include(":$module")
    project(":$module").projectDir = file("modules/$module")
}

include(":purefx-jslc")
project(":purefx-jslc").projectDir = file("tools/purefx-jslc")

for (module in listOf("purefx-arch-checks", "purefx-benchmarks", "purefx-smoke", "purefx-system-tests")) {
    include(":$module")
    project(":$module").projectDir = file("internal/$module")
}
