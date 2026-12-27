plugins {
    id("purefx.java-module")
    id("purefx.publish")
}

dependencies {
    api(project(":javafx-base"))
    api(project(":javafx-graphics"))
    api(project(":javafx-controls"))
    api(project(":jfx-incubator-input"))
}

tasks.test {
    systemProperty("javafx.toolkit", "test.com.sun.javafx.pgstub.StubToolkit")
}
