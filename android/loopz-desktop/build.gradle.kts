// VTLoopz for Windows and Linux: the shared scene in a Swing window, Java Sound output.
plugins {
    id("org.jetbrains.kotlin.jvm")
    application
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

application {
    mainClass.set("com.vtlo.loopz.desktop.MainKt")
    applicationName = "vtloopz"
}

dependencies {
    implementation(project(":loopz-ui"))
    // MP3 files through Java Sound (the usual DJ format); WAV, AIFF and AU need nothing.
    runtimeOnly("com.googlecode.soundlibs:mp3spi:1.9.5.4")
    testImplementation("junit:junit:4.13.2")
}

tasks.jar {
    manifest { attributes("Main-Class" to "com.vtlo.loopz.desktop.MainKt") }
}
