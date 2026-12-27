plugins {
    application
}

repositories {
    mavenLocal {
        content { includeGroup("org.glavo.purefx") }
    }
    mavenCentral()
}

val purefxVersion = providers.gradleProperty("purefxVersion").getOrElse("27.0.1.1-pure.1-SNAPSHOT")

configurations.configureEach {
    resolutionStrategy.dependencySubstitution {
        for (name in listOf("javafx-base", "javafx-graphics", "javafx-controls", "javafx-fxml")) {
            substitute(module("org.openjfx:$name")).using(module("org.glavo.purefx:$name:$purefxVersion"))
        }
    }
}

dependencies {
    implementation(platform("org.glavo.purefx:purefx-bom:$purefxVersion"))
    implementation("com.dlsc.formsfx:formsfx-core:11.6.0")
}

java.toolchain.languageVersion = JavaLanguageVersion.of(25)

application {
    mainModule = "org.glavo.purefx.migration"
    mainClass = "org.glavo.purefx.migration.MigrationTest"
    applicationDefaultJvmArgs = listOf("--enable-native-access=javafx.graphics")
}

tasks.check {
    dependsOn(tasks.run)
}
