// VTLoopz: the two-deck DJ engine (pure JVM, shared by the desktop and Android apps).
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

sourceSets {
    // The demo loops ship once, in the drum module's assets (loops/*.wav); the built-in library tiles them into tracks.
    main { resources { srcDir("../drums/src/main/assets"); include("loops/**"); include("tracks/**") } }
}

dependencies {
    api(project(":engine"))
    testImplementation("junit:junit:4.13.2")
}
