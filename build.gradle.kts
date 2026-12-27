plugins {
    id("java")
    id("org.glavo.gradle-wrapper-neo") version "0.4.0"
}

group = "org.glavo.purefx"
version = "27.0.1.1-pure.1" + "-SNAPSHOT"

repositories {
    mavenCentral()
}

dependencies {
    testImplementation(platform("org.junit:junit-bom:6.0.0"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
}