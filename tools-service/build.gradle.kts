import org.gradle.api.file.SourceDirectorySet

plugins {
    kotlin("jvm") version "2.3.20"
    id("org.jetbrains.kotlinx.rpc.plugin") version "0.11.0-grpc-187"
    application
}

group = "com.example"
version = "1.0.0"

repositories {
    mavenCentral()
    maven("https://redirector.kotlinlang.org/maven/kxrpc-grpc")
}

kotlin { jvmToolchain(21) }

dependencies {
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0-rc01")
    implementation("org.jetbrains.kotlinx:kotlinx-rpc-grpc-core:0.11.0-grpc-187")
    implementation("org.jetbrains.kotlinx:kotlinx-rpc-protobuf-core:0.11.0-grpc-187")
    implementation("org.jetbrains.kotlinx:kotlinx-rpc-grpc-server:0.11.0-grpc-187")
    implementation("org.jetbrains.kotlinx:kotlinx-rpc-grpc-ktor-server:0.11.0-grpc-187")
    implementation("io.ktor:ktor-server-core:3.0.3")
    implementation("io.ktor:ktor-server-netty:3.0.3")
    implementation("io.grpc:grpc-netty:1.68.1")
    implementation("org.slf4j:slf4j-simple:2.0.13")
}

// Canonical proto contract lives at repo-root `proto/`. Point the kotlinx.rpc
// plugin's proto source set there directly — no staging, no duplicate files.
sourceSets["main"].extensions.getByName<SourceDirectorySet>("proto").apply {
    setSrcDirs(listOf("../proto"))
}
rpc { protoc() }

application { mainClass.set("com.example.tools.MainKt") }
