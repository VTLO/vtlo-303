// VTLoopz: the user interface as one scene drawn through a tiny graphics interface, so the desktop (Java 2D) and
// Android (Canvas) apps share every pixel and every control.
plugins {
    id("org.jetbrains.kotlin.jvm")
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

dependencies {
    api(project(":loopz-core"))
    testImplementation("junit:junit:4.13.2")
}
