plugins {
    id("purefx.java-module")
    id("purefx.publish")
}

dependencies {
    api(project(":javafx-base"))
    implementation(project(":javafx-graphics"))
    add("fixtureDependencies", project(":javafx-controls"))
}

tasks.test {
    systemProperty("javafx.toolkit", "test.com.sun.javafx.pgstub.StubToolkit")
}
